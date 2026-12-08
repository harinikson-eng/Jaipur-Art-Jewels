package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

private const val TAG = "AppCheckInit"

// Official Firebase App Check SDK & AI Studio harness contract keys (do not rename).
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

// Private app state tracking whether a backend-registered debug token was explicitly supplied via Intent.
private const val APPCHECK_STATE_PREFS = "jaj_appcheck_provider_state"
private const val KEY_AUTHORIZED_DEBUG_HASH = "authorized_debug_token_sha256"

private const val TOKEN_EXPIRY_SAFETY_BUFFER_MS = 30_000L

enum class AppCheckProviderMode(val displayLabel: String) {
    DEBUG_INTENT_TOKEN("Debug Provider (Authorized Token)"),
    RECAPTCHA_ENTERPRISE("reCAPTCHA Enterprise (Android)"),
    DEBUG_LOCAL_UNREGISTERED("Debug Provider (Unregistered Local Token)"),
    UNCONFIGURED("Not Configured")
}

data class AppCheckDiagnosticsSnapshot(
    val initialized: Boolean = false,
    val providerMode: AppCheckProviderMode = AppCheckProviderMode.UNCONFIGURED,
    val autoRefreshEnabled: Boolean = false,
    val projectId: String = "",
    val packageName: String = "",
    val recaptchaSiteKeyConfigured: Boolean = false,
    val lastTokenHealthy: Boolean? = null,
    val lastTokenVerifiedAtMillis: Long = 0L,
    val lastTokenExpiresAtMillis: Long = 0L,
    val lastErrorSummary: String? = null
)

sealed interface AppCheckTokenCheckResult {
    data class Valid(
        val expireTimeMillis: Long,
        val refreshed: Boolean,
        val providerMode: AppCheckProviderMode
    ) : AppCheckTokenCheckResult

    data class Invalid(
        val providerMode: AppCheckProviderMode,
        val userMessage: String,
        val diagnosticDetail: String
    ) : AppCheckTokenCheckResult
}

/**
 * Pure, JVM-testable provider selection and token validation rules for Firebase App Check.
 */
object AppCheckProviderResolver {

    /**
     * Chooses the safest, valid App Check provider for the current build and launch environment:
     * - Release builds ALWAYS use reCAPTCHA Enterprise (never Debug provider, even if an intent extra is injected).
     * - Debug builds launched with an authorized `FIREBASE_APPCHECK_DEBUG_TOKEN` intent extra (or reopening on the
     *   same harness device where that authorized token was persisted) use `DebugAppCheckProviderFactory`.
     * - Debug builds installed directly on physical office devices (no launch intent debug token) use
     *   `RecaptchaAppCheckProviderFactory` whenever `recaptcha_site_key` is provisioned, avoiding unregistered random
     *   debug UUIDs that Firebase App Check rejects with HTTP 403 ("Firebase App Check token is invalid").
     */
    fun resolveProviderMode(
        isDebugBuild: Boolean,
        intentDebugToken: String?,
        hasAuthorizedPersistedDebugToken: Boolean,
        recaptchaSiteKey: String?
    ): AppCheckProviderMode {
        val hasIntentToken = !intentDebugToken.isNullOrBlank()
        val hasRecaptchaKey = !recaptchaSiteKey.isNullOrBlank()

        if (!isDebugBuild) {
            return if (hasRecaptchaKey) {
                AppCheckProviderMode.RECAPTCHA_ENTERPRISE
            } else {
                AppCheckProviderMode.UNCONFIGURED
            }
        }

        return when {
            hasIntentToken || hasAuthorizedPersistedDebugToken -> AppCheckProviderMode.DEBUG_INTENT_TOKEN
            hasRecaptchaKey -> AppCheckProviderMode.RECAPTCHA_ENTERPRISE
            else -> AppCheckProviderMode.DEBUG_LOCAL_UNREGISTERED
        }
    }

    fun isTokenNearExpiry(
        expireTimeMillis: Long,
        nowMillis: Long,
        bufferMillis: Long = TOKEN_EXPIRY_SAFETY_BUFFER_MS
    ): Boolean {
        if (expireTimeMillis <= 0L) return true
        return expireTimeMillis <= (nowMillis + bufferMillis)
    }

    fun isAppCheckAuthError(message: String?): Boolean {
        val normalized = message.orEmpty().lowercase()
        if (normalized.isBlank()) return false
        return "app check" in normalized ||
            "appcheck" in normalized ||
            "x-firebase-appcheck" in normalized ||
            ("attestation" in normalized && ("403" in normalized || "invalid" in normalized || "failed" in normalized))
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun buildUserDiagnosticMessage(
        providerMode: AppCheckProviderMode,
        rawReason: String?
    ): String {
        val detail = sanitizeErrorDetail(rawReason)
        return when (providerMode) {
            AppCheckProviderMode.UNCONFIGURED ->
                "App Check is not configured for this build (missing reCAPTCHA site key). Reinstall the official app build."
            AppCheckProviderMode.DEBUG_LOCAL_UNREGISTERED ->
                "App Check debug token is not registered for this device. Install a release build or register this device's debug token in Firebase Console ($detail)."
            AppCheckProviderMode.DEBUG_INTENT_TOKEN ->
                "Firebase App Check token validation failed ($detail). Restart the app session or verify Firebase App Check debug token registration."
            AppCheckProviderMode.RECAPTCHA_ENTERPRISE ->
                "Firebase App Check attestation failed ($detail). Ensure Google Play Services and internet time sync are enabled on this device."
        }
    }

    fun sanitizeErrorDetail(rawReason: String?): String {
        val cleaned = rawReason.orEmpty()
            .replace(Regex("eyJ[A-Za-z0-9_\\-\\.]+"), "[redacted-token]")
            .trim()
        return if (cleaned.isBlank()) "App Check token invalid or expired" else cleaned.take(180)
    }
}

/**
 * Singleton manager coordinating idempotent Firebase App Check initialization, automatic token refresh,
 * single-retry expired-token recovery, and safe Admin-visible diagnostics (never exposing secret tokens).
 */
object AppCheckManager {
    private val lock = Any()

    @Volatile
    private var installedMode: AppCheckProviderMode? = null

    @Volatile
    private var installedDebugTokenHash: String? = null

    private val _diagnostics = MutableStateFlow(AppCheckDiagnosticsSnapshot())
    val diagnostics: StateFlow<AppCheckDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    fun configure(context: Context, intent: Intent?) {
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            try {
                // 1. Ensure FirebaseApp is initialized before touching FirebaseAppCheck
                if (FirebaseApp.getApps(appContext).isEmpty()) {
                    FirebaseApp.initializeApp(appContext)
                }
                val firebaseApp = FirebaseApp.getInstance()
                val projectId = firebaseApp.options.projectId.orEmpty()
                val packageName = appContext.packageName
                val persistenceKey = firebaseApp.persistenceKey

                val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim().orEmpty()
                val recaptchaSiteKey = resolveRecaptchaSiteKey(appContext)

                val debugStorePrefs = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                val statePrefs = appContext.getSharedPreferences(
                    APPCHECK_STATE_PREFS,
                    Context.MODE_PRIVATE
                )

                val persistedDebugSecret = debugStorePrefs.getString(DEBUG_SECRET_KEY, null)?.trim().orEmpty()
                val persistedAuthorizedHash = statePrefs.getString(KEY_AUTHORIZED_DEBUG_HASH, null).orEmpty()
                val hasAuthorizedPersistedDebugToken =
                    BuildConfig.DEBUG &&
                        persistedDebugSecret.isNotBlank() &&
                        persistedAuthorizedHash.isNotBlank() &&
                        AppCheckProviderResolver.sha256Hex(persistedDebugSecret) == persistedAuthorizedHash

                val targetMode = AppCheckProviderResolver.resolveProviderMode(
                    isDebugBuild = BuildConfig.DEBUG,
                    intentDebugToken = intentDebugToken,
                    hasAuthorizedPersistedDebugToken = hasAuthorizedPersistedDebugToken,
                    recaptchaSiteKey = recaptchaSiteKey
                )

                // Handle incoming intent debug token synchronously BEFORE installing provider factory
                var newDebugHash: String? = null
                if (BuildConfig.DEBUG && intentDebugToken.isNotBlank()) {
                    newDebugHash = AppCheckProviderResolver.sha256Hex(intentDebugToken)
                    if (newDebugHash != persistedAuthorizedHash || persistedDebugSecret != intentDebugToken) {
                        // CRITICAL: Synchronous commit() avoids race with DebugAppCheckProviderFactory reading DEBUG_SECRET
                        debugStorePrefs.edit()
                            .putString(DEBUG_SECRET_KEY, intentDebugToken)
                            .commit()
                        statePrefs.edit()
                            .putString(KEY_AUTHORIZED_DEBUG_HASH, newDebugHash)
                            .commit()
                        Log.d(TAG, "Authorized App Check debug secret persisted synchronously.")
                    }
                } else if (targetMode == AppCheckProviderMode.RECAPTCHA_ENTERPRISE && persistedDebugSecret.isNotBlank()) {
                    // Clean up any stale auto-generated unregistered debug secret from earlier runs on physical devices
                    debugStorePrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                    statePrefs.edit().remove(KEY_AUTHORIZED_DEBUG_HASH).commit()
                    Log.d(TAG, "Cleared stale unregistered debug secret before switching to reCAPTCHA Enterprise.")
                }

                val effectiveDebugHash = when (targetMode) {
                    AppCheckProviderMode.DEBUG_INTENT_TOKEN -> newDebugHash ?: persistedAuthorizedHash
                    else -> null
                }

                // Idempotency guard: avoid re-installing the same provider repeatedly on Activity recreation
                if (installedMode == targetMode && installedDebugTokenHash == effectiveDebugHash) {
                    Log.d(TAG, "App Check already configured with ${targetMode.displayLabel}; skipping duplicate init.")
                    return
                }

                val appCheck = FirebaseAppCheck.getInstance()
                var autoRefreshEnabled = false
                var initError: String? = null

                when (targetMode) {
                    AppCheckProviderMode.DEBUG_INTENT_TOKEN,
                    AppCheckProviderMode.DEBUG_LOCAL_UNREGISTERED -> {
                        appCheck.installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance(),
                            true
                        )
                        appCheck.setTokenAutoRefreshEnabled(true)
                        autoRefreshEnabled = true
                        if (targetMode == AppCheckProviderMode.DEBUG_LOCAL_UNREGISTERED) {
                            Log.w(TAG, "DebugAppCheckProviderFactory installed without intent token or reCAPTCHA site key.")
                        } else {
                            Log.d(TAG, "DebugAppCheckProviderFactory installed with authorized token (auto-refresh ON).")
                        }
                    }

                    AppCheckProviderMode.RECAPTCHA_ENTERPRISE -> {
                        if (!recaptchaSiteKey.isNullOrBlank()) {
                            appCheck.installAppCheckProviderFactory(
                                RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey),
                                true
                            )
                            appCheck.setTokenAutoRefreshEnabled(true)
                            autoRefreshEnabled = true
                            Log.d(TAG, "RecaptchaAppCheckProviderFactory installed (auto-refresh ON).")
                        } else {
                            initError = "recaptcha_site_key string resource is blank."
                            Log.e(TAG, initError)
                        }
                    }

                    AppCheckProviderMode.UNCONFIGURED -> {
                        initError = "recaptcha_site_key resource missing or blank for release build."
                        Log.e(TAG, initError)
                    }
                }

                installedMode = targetMode
                installedDebugTokenHash = effectiveDebugHash
                _diagnostics.value = _diagnostics.value.copy(
                    initialized = initError == null,
                    providerMode = targetMode,
                    autoRefreshEnabled = autoRefreshEnabled,
                    projectId = projectId,
                    packageName = packageName,
                    recaptchaSiteKeyConfigured = !recaptchaSiteKey.isNullOrBlank(),
                    lastErrorSummary = initError
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Firebase App Check", e)
                _diagnostics.value = _diagnostics.value.copy(
                    initialized = false,
                    lastTokenHealthy = false,
                    lastErrorSummary = AppCheckProviderResolver.sanitizeErrorDetail(e.message)
                )
            }
        }
    }

    /**
     * Validates that a fresh, non-expired Firebase App Check token can be acquired via the official SDK.
     * - If the cached token is missing or within 30s of expiry, performs at most ONE `forceRefresh = true` call.
     * - Never logs or returns raw token values.
     */
    suspend fun ensureValidAppCheckToken(forceRefreshFirst: Boolean = false): AppCheckTokenCheckResult {
        val mode = installedMode ?: AppCheckProviderMode.UNCONFIGURED
        if (mode == AppCheckProviderMode.UNCONFIGURED) {
            val userMsg = AppCheckProviderResolver.buildUserDiagnosticMessage(mode, "Missing reCAPTCHA site key")
            recordTokenResult(healthy = false, expireTimeMillis = 0L, errorSummary = userMsg)
            return AppCheckTokenCheckResult.Invalid(
                providerMode = mode,
                userMessage = userMsg,
                diagnosticDetail = "App Check provider not configured"
            )
        }

        val appCheck = try {
            FirebaseAppCheck.getInstance()
        } catch (e: Exception) {
            val detail = AppCheckProviderResolver.sanitizeErrorDetail(e.message)
            val userMsg = AppCheckProviderResolver.buildUserDiagnosticMessage(mode, detail)
            recordTokenResult(healthy = false, expireTimeMillis = 0L, errorSummary = detail)
            return AppCheckTokenCheckResult.Invalid(mode, userMsg, detail)
        }

        // Attempt 1: Use cached token unless explicit force-refresh requested
        if (!forceRefreshFirst) {
            try {
                val cached = appCheck.getAppCheckToken(false).await()
                val nowMs = System.currentTimeMillis()
                if (cached.token.isNotBlank() && !AppCheckProviderResolver.isTokenNearExpiry(cached.expireTimeMillis, nowMs)) {
                    recordTokenResult(healthy = true, expireTimeMillis = cached.expireTimeMillis, errorSummary = null)
                    return AppCheckTokenCheckResult.Valid(
                        expireTimeMillis = cached.expireTimeMillis,
                        refreshed = false,
                        providerMode = mode
                    )
                }
                Log.w(TAG, "Cached App Check token blank or near expiry; performing single force-refresh.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cached App Check token fetch failed (${e.javaClass.simpleName}); attempting single force-refresh.")
            }
        }

        // Attempt 2 (final): Single forced refresh via official SDK
        return try {
            val refreshed = appCheck.getAppCheckToken(true).await()
            val nowMs = System.currentTimeMillis()
            if (refreshed.token.isBlank() || refreshed.expireTimeMillis <= nowMs) {
                val detail = "Refreshed App Check token was blank or already expired"
                val userMsg = AppCheckProviderResolver.buildUserDiagnosticMessage(mode, detail)
                recordTokenResult(healthy = false, expireTimeMillis = 0L, errorSummary = detail)
                AppCheckTokenCheckResult.Invalid(mode, userMsg, detail)
            } else {
                recordTokenResult(healthy = true, expireTimeMillis = refreshed.expireTimeMillis, errorSummary = null)
                AppCheckTokenCheckResult.Valid(
                    expireTimeMillis = refreshed.expireTimeMillis,
                    refreshed = true,
                    providerMode = mode
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = AppCheckProviderResolver.sanitizeErrorDetail(e.message)
            val userMsg = AppCheckProviderResolver.buildUserDiagnosticMessage(mode, detail)
            Log.e(TAG, "App Check token force-refresh failed [${mode.displayLabel}]: $detail")
            recordTokenResult(healthy = false, expireTimeMillis = 0L, errorSummary = detail)
            AppCheckTokenCheckResult.Invalid(mode, userMsg, detail)
        }
    }

    /**
     * Records a backend attestation rejection (e.g., HTTP 403 from Firebase AI Logic) into Admin diagnostics.
     */
    fun recordBackendRejection(rawError: String?) {
        val detail = AppCheckProviderResolver.sanitizeErrorDetail(rawError)
        recordTokenResult(healthy = false, expireTimeMillis = 0L, errorSummary = detail)
    }

    private fun recordTokenResult(healthy: Boolean, expireTimeMillis: Long, errorSummary: String?) {
        _diagnostics.value = _diagnostics.value.copy(
            lastTokenHealthy = healthy,
            lastTokenVerifiedAtMillis = System.currentTimeMillis(),
            lastTokenExpiresAtMillis = if (healthy) expireTimeMillis else 0L,
            lastErrorSummary = errorSummary
        )
    }

    private fun resolveRecaptchaSiteKey(context: Context): String? {
        val resId = context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            context.packageName
        )
        if (resId == 0) return null
        return context.getString(resId).trim().takeIf { it.isNotBlank() }
    }
}

/**
 * Top-level entry point called from MainActivity.onCreate() and MainActivity.onNewIntent()
 * before Compose UI, ViewModels, or any Firebase operations execute.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    AppCheckManager.configure(context, intent)
}
