package com.example.core

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.model.CompanySettings
import com.example.domain.SpokenEventDeduplicator
import com.example.domain.VoiceCandidateInfo
import com.example.domain.VoiceSelectionPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val VOICE_TAG = "KioskVoiceSpeaker"
private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
private const val CLAUSE_PAUSE_MS = 210L

data class DeviceVoiceOption(
    val voiceId: String,
    val displayName: String,
    val localeTag: String,
    val languageDisplay: String,
    val engineName: String,
    val enginePackage: String,
    val qualityScore: Int,
    val qualityLabel: String,
    val isNetworkRequired: Boolean,
    val isNotInstalled: Boolean,
    val isLikelyFemale: Boolean,
    val isLikelyNatural: Boolean,
    val availabilityLabel: String
)

data class VoiceDiagnosticsSnapshot(
    val engineName: String = "Initializing...",
    val enginePackage: String = "",
    val selectedVoiceId: String = "",
    val selectedVoiceDisplay: String = "Detecting installed voices...",
    val voiceLanguage: String = "en-IN",
    val voiceAvailability: String = "Checking...",
    val selectedVoiceMissing: Boolean = false,
    val speakingRate: Float = VoiceSelectionPolicy.DEFAULT_RATE,
    val voicePitch: Float = VoiceSelectionPolicy.DEFAULT_PITCH,
    val voiceVolume: Float = 1.0f,
    val playbackStatus: String = "Initializing",
    val availableVoiceCount: Int = 0,
    val indianVoiceCount: Int = 0,
    val hasHighQualityIndianVoice: Boolean = false
)

/**
 * Free, on-device Android TextToSpeech speaker for Jaipur Art Jewels Kiosk & Admin Voice Settings.
 *
 * Key natural-voice & reliability guarantees:
 * - Prefers Google Speech Services (com.google.android.tts) when installed on the device, with
 *   graceful automatic fallback to the device's default Android TTS engine.
 * - Enumerates ONLY genuinely installed device voices (zero fabricated or paid cloud voices).
 * - Ranks Indian English (en-IN) high-quality / natural voices above legacy robotic voices.
 * - Inserts natural 210ms receptionist pauses between greeting sentences via playSilentUtterance.
 * - Uses QUEUE_FLUSH + SpokenEventDeduplicator so greetings never overlap or duplicate.
 * - Never blocks attendance recording or UI navigation; all TTS errors are safely isolated.
 */
class KioskVoiceSpeaker(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val deduplicator = SpokenEventDeduplicator()
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()

    private var tts: TextToSpeech? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var currentEnginePackage: String = ""
    private var currentEngineLabel: String = "Android Speech Engine"
    private var activeSettings: CompanySettings = CompanySettings()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _engineUnavailable = MutableStateFlow(false)
    val engineUnavailable: StateFlow<Boolean> = _engineUnavailable.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _localMuted = MutableStateFlow(false)
    val localMuted: StateFlow<Boolean> = _localMuted.asStateFlow()

    private val _activeVoiceLabel = MutableStateFlow("Initializing natural speech engine...")
    val activeVoiceLabel: StateFlow<String> = _activeVoiceLabel.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<DeviceVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<DeviceVoiceOption>> = _availableVoices.asStateFlow()

    private val _diagnostics = MutableStateFlow(VoiceDiagnosticsSnapshot())
    val diagnostics: StateFlow<VoiceDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    init {
        initializeEngine(preferGoogleEngine = true)
    }

    private fun isGoogleTtsInstalled(): Boolean {
        return try {
            appContext.packageManager.getPackageInfo(GOOGLE_TTS_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun initializeEngine(preferGoogleEngine: Boolean) {
        val useGoogle = preferGoogleEngine && isGoogleTtsInstalled()
        try {
            val listener = TextToSpeech.OnInitListener { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@OnInitListener
                    currentEnginePackage = resolveEnginePackage(engine, useGoogle)
                    currentEngineLabel = resolveEngineDisplayName(engine, currentEnginePackage)
                    configureAudioAttributes(engine)
                    configureUtteranceListener(engine)
                    refreshAvailableVoices(engine)
                    applyVoicePreferences(engine, activeSettings)
                    _isReady.value = true
                    _engineUnavailable.value = false
                    updatePlaybackStatus("Ready")
                } else if (useGoogle) {
                    // Safely fall back to system default TTS engine if Google TTS failed to bind
                    Log.w(VOICE_TAG, "Google TTS init returned status=$status; falling back to default engine")
                    try {
                        tts?.shutdown()
                    } catch (_: Exception) {
                    }
                    tts = null
                    initializeEngine(preferGoogleEngine = false)
                } else {
                    Log.w(VOICE_TAG, "Android TTS initialization returned status=$status")
                    markUnavailable("Voice engine unavailable on this device (status=$status)")
                }
            }
            tts = if (useGoogle) {
                TextToSpeech(appContext, listener, GOOGLE_TTS_PACKAGE)
            } else {
                TextToSpeech(appContext, listener)
            }
        } catch (e: Exception) {
            if (useGoogle) {
                initializeEngine(preferGoogleEngine = false)
            } else {
                Log.w(VOICE_TAG, "Failed to construct TextToSpeech: ${e.message}")
                markUnavailable("Voice engine unavailable on this device")
            }
        }
    }

    private fun markUnavailable(reason: String) {
        _isReady.value = false
        _engineUnavailable.value = true
        _activeVoiceLabel.value = reason
        _diagnostics.value = _diagnostics.value.copy(
            engineName = "Unavailable",
            selectedVoiceDisplay = "No Speech Engine Available",
            voiceAvailability = "Unavailable",
            playbackStatus = reason
        )
    }

    private fun resolveEnginePackage(engine: TextToSpeech, boundGoogle: Boolean): String {
        if (boundGoogle) return GOOGLE_TTS_PACKAGE
        return try {
            engine.defaultEngine.orEmpty().ifBlank { "android.speech.tts" }
        } catch (_: Exception) {
            "android.speech.tts"
        }
    }

    private fun resolveEngineDisplayName(engine: TextToSpeech, pkg: String): String {
        try {
            val matched = engine.engines.orEmpty().firstOrNull { it.name == pkg }
            if (matched != null && !matched.label.isNullOrBlank()) {
                return matched.label
            }
        } catch (_: Exception) {
        }
        return when (pkg) {
            GOOGLE_TTS_PACKAGE -> "Google Speech Services"
            "com.samsung.SMT" -> "Samsung Text-to-Speech"
            else -> pkg.ifBlank { "Android Default Speech Engine" }
        }
    }

    private fun configureAudioAttributes(engine: TextToSpeech) {
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            engine.setAudioAttributes(attrs)
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "AudioAttributes configuration skipped: ${e.message}")
        }
    }

    private fun configureUtteranceListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
                updatePlaybackStatus("Speaking")
            }

            override fun onDone(utteranceId: String?) {
                val cb = utteranceId?.let { completionCallbacks.remove(it) }
                if (cb != null) {
                    _isSpeaking.value = false
                    updatePlaybackStatus("Ready")
                    mainHandler.post { cb() }
                } else if (completionCallbacks.isEmpty()) {
                    _isSpeaking.value = false
                    updatePlaybackStatus("Ready")
                }
            }

            @Deprecated("Deprecated in Android API")
            override fun onError(utteranceId: String?) {
                val cb = utteranceId?.let { completionCallbacks.remove(it) }
                _isSpeaking.value = false
                updatePlaybackStatus("Playback Error (Attendance Unaffected)")
                if (cb != null) mainHandler.post { cb() }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(VOICE_TAG, "TTS playback error code=$errorCode for $utteranceId")
                val cb = utteranceId?.let { completionCallbacks.remove(it) }
                _isSpeaking.value = false
                updatePlaybackStatus("Playback Error (Code $errorCode)")
                if (cb != null) mainHandler.post { cb() }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                val cb = utteranceId?.let { completionCallbacks.remove(it) }
                if (completionCallbacks.isEmpty()) {
                    _isSpeaking.value = false
                    updatePlaybackStatus("Stopped")
                }
                if (cb != null) mainHandler.post { cb() }
            }
        })
    }

    private fun updatePlaybackStatus(status: String) {
        _diagnostics.value = _diagnostics.value.copy(playbackStatus = status)
    }

    fun refreshDeviceVoices() {
        val engine = tts ?: return
        if (!_isReady.value) return
        refreshAvailableVoices(engine)
        applyVoicePreferences(engine, activeSettings)
    }

    private fun refreshAvailableVoices(engine: TextToSpeech) {
        val rawVoices = try {
            engine.voices.orEmpty()
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "Unable to read TTS voices: ${e.message}")
            emptySet()
        }

        val englishVoices = rawVoices.filter { v ->
            v.locale != null && v.locale.language.equals("en", ignoreCase = true)
        }
        val pool = englishVoices.ifEmpty { rawVoices.toList() }

        voiceMap = pool.associateBy { it.name }

        val options = pool.map { voice ->
            val locale = voice.locale ?: Locale("en", "IN")
            val features = try {
                voice.features.orEmpty()
            } catch (_: Exception) {
                emptySet()
            }
            val notInstalled = features.any { it.equals(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED, ignoreCase = true) }
            val candidate = VoiceCandidateInfo(
                voiceId = voice.name,
                language = locale.language.orEmpty(),
                country = locale.country.orEmpty(),
                quality = voice.quality,
                isNetworkRequired = voice.isNetworkConnectionRequired,
                isNotInstalled = notInstalled,
                features = features
            )
            val natural = VoiceSelectionPolicy.isLikelyNatural(candidate)
            val female = VoiceSelectionPolicy.isLikelyFemale(voice.name)
            val langDisplay = buildLanguageDisplay(locale)
            val qualityText = VoiceSelectionPolicy.qualityLabel(voice.quality)
            val availLabel = when {
                notInstalled -> "Download Required"
                voice.isNetworkConnectionRequired -> "Online Enhanced"
                else -> "Installed (Offline)"
            }
            val friendlyName = buildFriendlyVoiceName(
                voiceId = voice.name,
                langDisplay = langDisplay,
                female = female,
                natural = natural,
                qualityText = qualityText
            )
            DeviceVoiceOption(
                voiceId = voice.name,
                displayName = friendlyName,
                localeTag = candidate.localeTag,
                languageDisplay = langDisplay,
                engineName = currentEngineLabel,
                enginePackage = currentEnginePackage,
                qualityScore = voice.quality,
                qualityLabel = qualityText,
                isNetworkRequired = voice.isNetworkConnectionRequired,
                isNotInstalled = notInstalled,
                isLikelyFemale = female,
                isLikelyNatural = natural,
                availabilityLabel = availLabel
            )
        }.sortedWith(
            compareByDescending<DeviceVoiceOption> { it.localeTag.equals("en-IN", ignoreCase = true) }
                .thenByDescending { !it.isNotInstalled }
                .thenByDescending { it.isLikelyNatural }
                .thenByDescending { it.qualityScore }
                .thenByDescending { it.isLikelyFemale }
                .thenByDescending { !it.isNetworkRequired }
                .thenBy { it.voiceId }
        )

        _availableVoices.value = options
        val indianVoices = options.filter { it.localeTag.equals("en-IN", ignoreCase = true) && !it.isNotInstalled }
        val hasHighQualityIndian = indianVoices.any { it.qualityScore >= Voice.QUALITY_HIGH || it.isLikelyNatural }
        _diagnostics.value = _diagnostics.value.copy(
            engineName = currentEngineLabel,
            enginePackage = currentEnginePackage,
            availableVoiceCount = options.size,
            indianVoiceCount = indianVoices.size,
            hasHighQualityIndianVoice = hasHighQualityIndian
        )
    }

    private fun buildLanguageDisplay(locale: Locale): String {
        return when {
            locale.language.equals("en", ignoreCase = true) && locale.country.equals("IN", ignoreCase = true) -> "English (India)"
            locale.language.equals("en", ignoreCase = true) && locale.country.equals("GB", ignoreCase = true) -> "English (UK)"
            locale.language.equals("en", ignoreCase = true) && locale.country.equals("US", ignoreCase = true) -> "English (US)"
            else -> locale.getDisplayName(Locale.ENGLISH).ifBlank { locale.toLanguageTag() }
        }
    }

    private fun buildFriendlyVoiceName(
        voiceId: String,
        langDisplay: String,
        female: Boolean,
        natural: Boolean,
        qualityText: String
    ): String {
        val codeSuffix = voiceId.substringAfter("-x-", "").substringBefore("-").uppercase(Locale.US)
        val styleTag = buildString {
            if (female) append("Female")
            if (natural) {
                if (isNotEmpty()) append(" • ")
                append("Natural")
            } else {
                if (isNotEmpty()) append(" • ")
                append(qualityText)
            }
        }
        return if (codeSuffix.isNotBlank()) {
            "$langDisplay ($codeSuffix — $styleTag)"
        } else {
            "$langDisplay ($styleTag)"
        }
    }

    fun syncSettings(settings: CompanySettings) {
        activeSettings = settings
        val engine = tts
        if (engine != null && _isReady.value) {
            applyVoicePreferences(engine, settings)
        }
    }

    fun setLocalMuted(muted: Boolean) {
        _localMuted.value = muted
        if (muted) {
            stop()
        }
    }

    fun toggleLocalMute() {
        setLocalMuted(!_localMuted.value)
    }

    /**
     * Speaks a greeting for a committed attendance eventId (guaranteed at-most-once per eventId).
     * Always invokes onComplete even if muted, disabled, or TTS is unavailable.
     */
    fun speakForAttendanceEvent(
        eventId: String,
        message: String,
        settings: CompanySettings,
        onComplete: () -> Unit = {}
    ) {
        if (!deduplicator.markIfUnspoken(eventId)) {
            onComplete()
            return
        }
        if (!settings.voiceEnabled || _localMuted.value || settings.voiceVolume <= 0.01) {
            onComplete()
            return
        }
        activeSettings = settings
        speakInternal(
            baseUtteranceId = "ATT_$eventId",
            message = message,
            settings = settings,
            onComplete = onComplete
        )
    }

    /**
     * Plays a live test/preview greeting from Admin Settings (ignores event deduplication).
     */
    fun speakPreview(
        message: String,
        settings: CompanySettings,
        overrideVoiceId: String? = null,
        onComplete: () -> Unit = {}
    ) {
        val effective = if (overrideVoiceId != null) {
            settings.copy(selectedVoiceName = overrideVoiceId)
        } else {
            settings
        }
        activeSettings = effective
        speakInternal(
            baseUtteranceId = "PREVIEW_${UUID.randomUUID().toString().take(8)}",
            message = message,
            settings = effective,
            onComplete = onComplete
        )
    }

    private fun speakInternal(
        baseUtteranceId: String,
        message: String,
        settings: CompanySettings,
        onComplete: () -> Unit
    ) {
        val clauses = VoiceSelectionPolicy.splitIntoNaturalClauses(message)
        val engine = tts
        if (clauses.isEmpty() || engine == null || !_isReady.value) {
            onComplete()
            return
        }

        try {
            applyVoicePreferences(engine, settings)
            val volume = settings.voiceVolume.toFloat().coerceIn(0.0f, 1.0f)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            }

            // Clear any prior pending completion callbacks when flushing active speech
            val priorCallbacks = completionCallbacks.values.toList()
            completionCallbacks.clear()
            priorCallbacks.forEach { cb -> mainHandler.post { cb() } }

            val finalUtteranceId = "${baseUtteranceId}_END"
            completionCallbacks[finalUtteranceId] = onComplete

            var queuedOk = true
            clauses.forEachIndexed { index, clause ->
                val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val isLast = index == clauses.lastIndex
                val uttId = if (isLast) finalUtteranceId else "${baseUtteranceId}_C$index"
                val res = engine.speak(clause, queueMode, params, uttId)
                if (res != TextToSpeech.SUCCESS) {
                    queuedOk = false
                }
                if (!isLast && queuedOk) {
                    engine.playSilentUtterance(CLAUSE_PAUSE_MS, TextToSpeech.QUEUE_ADD, "${baseUtteranceId}_P$index")
                }
            }

            if (!queuedOk) {
                completionCallbacks.remove(finalUtteranceId)
                _isSpeaking.value = false
                updatePlaybackStatus("Playback Failed")
                onComplete()
            } else {
                // Safety watchdog: never let a silent/stalled TTS engine hang auto-return forever
                mainHandler.postDelayed({
                    val staleCb = completionCallbacks.remove(finalUtteranceId)
                    if (staleCb != null) {
                        _isSpeaking.value = false
                        updatePlaybackStatus("Ready")
                        staleCb()
                    }
                }, 14_000L)
            }
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TTS speak exception: ${e.message}")
            completionCallbacks.clear()
            _isSpeaking.value = false
            updatePlaybackStatus("Playback Error")
            onComplete()
        }
    }

    private fun applyVoicePreferences(engine: TextToSpeech, settings: CompanySettings) {
        val rate = VoiceSelectionPolicy.sanitizeRate(settings.speakingRate)
        val pitch = VoiceSelectionPolicy.sanitizePitch(settings.voicePitch)
        val volume = settings.voiceVolume.toFloat().coerceIn(0.0f, 1.0f)
        val preferredLang = VoiceSelectionPolicy.sanitizeLanguage(settings.preferredLanguage)

        try {
            engine.setSpeechRate(rate)
            engine.setPitch(pitch)

            val currentOptions = _availableVoices.value
            val candidates = currentOptions.map { opt ->
                val parts = opt.localeTag.split("-")
                VoiceCandidateInfo(
                    voiceId = opt.voiceId,
                    language = parts.getOrElse(0) { "en" },
                    country = parts.getOrElse(1) { "" },
                    quality = opt.qualityScore,
                    isNetworkRequired = opt.isNetworkRequired,
                    isNotInstalled = opt.isNotInstalled
                )
            }

            val selection = VoiceSelectionPolicy.selectBestVoice(
                candidates = candidates,
                selectedVoiceName = settings.selectedVoiceName,
                preferredLanguage = preferredLang,
                voiceType = settings.voiceType
            )

            val chosenVoice = selection.selected?.let { voiceMap[it.voiceId] }
            val chosenOption = selection.selected?.let { sel ->
                currentOptions.firstOrNull { it.voiceId == sel.voiceId }
            }

            if (chosenVoice != null && chosenOption != null) {
                engine.voice = chosenVoice
                _activeVoiceLabel.value = "${chosenOption.displayName} • $currentEngineLabel"
                _diagnostics.value = _diagnostics.value.copy(
                    engineName = currentEngineLabel,
                    enginePackage = currentEnginePackage,
                    selectedVoiceId = chosenOption.voiceId,
                    selectedVoiceDisplay = chosenOption.displayName,
                    voiceLanguage = chosenOption.localeTag,
                    voiceAvailability = if (selection.requestedVoiceMissing) {
                        "Saved voice unavailable on this device — using ${chosenOption.availabilityLabel}"
                    } else {
                        chosenOption.availabilityLabel
                    },
                    selectedVoiceMissing = selection.requestedVoiceMissing,
                    speakingRate = rate,
                    voicePitch = pitch,
                    voiceVolume = volume
                )
            } else {
                val targetLocale = Locale.forLanguageTag(preferredLang)
                val langRes = engine.setLanguage(targetLocale)
                val fallbackApplied = langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED
                if (fallbackApplied) {
                    engine.setLanguage(Locale.US)
                }
                val finalLocale = if (fallbackApplied) "en-US" else preferredLang
                val label = if (fallbackApplied) "System English Fallback ($currentEngineLabel)" else "$preferredLang ($currentEngineLabel)"
                _activeVoiceLabel.value = label
                _diagnostics.value = _diagnostics.value.copy(
                    engineName = currentEngineLabel,
                    enginePackage = currentEnginePackage,
                    selectedVoiceId = "",
                    selectedVoiceDisplay = label,
                    voiceLanguage = finalLocale,
                    voiceAvailability = if (fallbackApplied) "Preferred voice data missing — using fallback" else "System Default Voice",
                    selectedVoiceMissing = selection.requestedVoiceMissing || fallbackApplied,
                    speakingRate = rate,
                    voicePitch = pitch,
                    voiceVolume = volume
                )
            }
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "Voice preference selection fallback: ${e.message}")
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _isSpeaking.value = false
        val callbacks = completionCallbacks.values.toList()
        completionCallbacks.clear()
        callbacks.forEach { cb -> mainHandler.post { cb() } }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        voiceMap = emptyMap()
        _isReady.value = false
    }

    companion object {
        /**
         * Opens Android's official Text-to-Speech voice data download screen so the Admin can
         * install high-quality Indian English (en-IN) voices from Google Speech Services for free.
         */
        fun openVoiceDataInstaller(context: Context): Boolean {
            val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(installIntent)
                true
            } catch (_: Exception) {
                openTtsSystemSettings(context)
            }
        }

        fun openTtsSystemSettings(context: Context): Boolean {
            val settingsIntent = Intent("com.android.settings.TTS_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(settingsIntent)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
