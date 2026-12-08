package com.example

import com.example.core.AppCheckProviderMode
import com.example.core.AppCheckProviderResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCheckConfigUnitTest {

    @Test
    fun debugBuild_withLaunchIntentToken_usesAuthorizedDebugProvider() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = true,
            intentDebugToken = "11111111-2222-3333-4444-555555555555",
            hasAuthorizedPersistedDebugToken = false,
            recaptchaSiteKey = "6LfYSkIuAAAAAA-YAWB-VAPKP0S3cU1hIXCNR6G5"
        )
        assertEquals(AppCheckProviderMode.DEBUG_INTENT_TOKEN, mode)
    }

    @Test
    fun debugBuild_withPersistedAuthorizedToken_usesAuthorizedDebugProvider() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = true,
            intentDebugToken = null,
            hasAuthorizedPersistedDebugToken = true,
            recaptchaSiteKey = "6LfYSkIuAAAAAA-YAWB-VAPKP0S3cU1hIXCNR6G5"
        )
        assertEquals(AppCheckProviderMode.DEBUG_INTENT_TOKEN, mode)
    }

    @Test
    fun debugBuild_physicalDeviceWithoutIntentToken_switchesToRecaptchaEnterprise() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = true,
            intentDebugToken = null,
            hasAuthorizedPersistedDebugToken = false,
            recaptchaSiteKey = "6LfYSkIuAAAAAA-YAWB-VAPKP0S3cU1hIXCNR6G5"
        )
        assertEquals(AppCheckProviderMode.RECAPTCHA_ENTERPRISE, mode)
    }

    @Test
    fun debugBuild_withoutIntentTokenOrRecaptchaKey_marksLocalUnregistered() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = true,
            intentDebugToken = "   ",
            hasAuthorizedPersistedDebugToken = false,
            recaptchaSiteKey = ""
        )
        assertEquals(AppCheckProviderMode.DEBUG_LOCAL_UNREGISTERED, mode)
    }

    @Test
    fun releaseBuild_neverUsesDebugProviderEvenIfIntentExtraInjected() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = false,
            intentDebugToken = "11111111-2222-3333-4444-555555555555",
            hasAuthorizedPersistedDebugToken = true,
            recaptchaSiteKey = "6LfYSkIuAAAAAA-YAWB-VAPKP0S3cU1hIXCNR6G5"
        )
        assertEquals(AppCheckProviderMode.RECAPTCHA_ENTERPRISE, mode)
    }

    @Test
    fun releaseBuild_withoutRecaptchaKey_reportsUnconfigured() {
        val mode = AppCheckProviderResolver.resolveProviderMode(
            isDebugBuild = false,
            intentDebugToken = null,
            hasAuthorizedPersistedDebugToken = false,
            recaptchaSiteKey = null
        )
        assertEquals(AppCheckProviderMode.UNCONFIGURED, mode)
    }

    @Test
    fun tokenExpiryCheck_handlesExpiredNearExpiryAndValidTokens() {
        val now = 1_700_000_000_000L
        assertTrue(AppCheckProviderResolver.isTokenNearExpiry(0L, now))
        assertTrue(AppCheckProviderResolver.isTokenNearExpiry(now - 1_000L, now))
        assertTrue(AppCheckProviderResolver.isTokenNearExpiry(now + 20_000L, now))
        assertFalse(AppCheckProviderResolver.isTokenNearExpiry(now + 300_000L, now))
    }

    @Test
    fun appCheckErrorClassifier_identifiesTokenFailuresAndIgnoresTransientQuotaErrors() {
        assertTrue(AppCheckProviderResolver.isAppCheckAuthError("Firebase App Check token is invalid."))
        assertTrue(AppCheckProviderResolver.isAppCheckAuthError("HTTP 403: X-Firebase-AppCheck header rejected"))
        assertTrue(AppCheckProviderResolver.isAppCheckAuthError("Attestation failed with 403"))
        assertFalse(AppCheckProviderResolver.isAppCheckAuthError("HTTP 429 Resource exhausted"))
        assertFalse(AppCheckProviderResolver.isAppCheckAuthError("SocketTimeoutException"))
    }

    @Test
    fun sanitizeErrorDetail_redactsJwtSecrets() {
        val raw = "Rejected token eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjMifQ.signature123 from server"
        val sanitized = AppCheckProviderResolver.sanitizeErrorDetail(raw)
        assertFalse(sanitized.contains("eyJhbGci"))
        assertTrue(sanitized.contains("[redacted-token]"))
    }
}
