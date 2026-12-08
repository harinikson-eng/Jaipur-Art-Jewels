package com.example.domain

import com.example.core.RoleConfig
import com.example.data.model.CompanySettings
import com.example.data.model.ScanSuccessResult
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

enum class GreetingTimeOfDay(
    val checkInHeadline: String,
    val label: String
) {
    MORNING("GOOD MORNING!", "Morning (05:00 – 11:59)"),
    AFTERNOON("GOOD AFTERNOON!", "Afternoon (12:00 – 16:59)"),
    EVENING("GOOD EVENING!", "Evening (17:00 – 20:59)"),
    NIGHT("HELLO!", "Night (21:00 – 04:59)")
}

data class GreetingTemplateValidation(
    val valid: Boolean,
    val error: String? = null
)

data class PersonalizedGreetingPayload(
    val headline: String,
    val subheadline: String,
    val spokenMessage: String,
    val timeOfDay: GreetingTimeOfDay,
    val shouldSpeak: Boolean
)

/**
 * Pure-Kotlin representation of an actual speech voice reported by the Android TTS engine,
 * enabling deterministic, JVM-unit-testable natural-voice ranking without hardcoding fake voices.
 */
data class VoiceCandidateInfo(
    val voiceId: String,
    val language: String,
    val country: String,
    val quality: Int,
    val isNetworkRequired: Boolean,
    val isNotInstalled: Boolean = false,
    val features: Set<String> = emptySet()
) {
    val localeTag: String
        get() = if (country.isNotBlank()) "${language.lowercase(Locale.US)}-${country.uppercase(Locale.US)}"
        else language.lowercase(Locale.US)
}

data class VoiceSelectionResult(
    val selected: VoiceCandidateInfo?,
    val requestedVoiceMissing: Boolean
)

/**
 * Ranks genuinely installed Android TTS voices to prefer the warmest, most natural-sounding
 * Indian English (or configured language) voice while avoiding robotic legacy engines.
 */
object VoiceSelectionPolicy {

    const val MIN_RATE = 0.70f
    const val MAX_RATE = 1.40f
    const val DEFAULT_RATE = 0.95f

    const val MIN_PITCH = 0.75f
    const val MAX_PITCH = 1.25f
    const val DEFAULT_PITCH = 1.0f

    val SUPPORTED_LANGUAGES = listOf(
        "en-IN" to "English (India)",
        "en-GB" to "English (UK)",
        "en-US" to "English (US)"
    )

    // Known Google Speech Services Android voice identifiers for Indian English / English female & male voices
    private val FEMALE_HINTS = listOf(
        "female", "ene", "enc", "ena", "eoa", "sfg", "tpf", "fis", "gba", "gbb", "gbc", "gbd",
        "wavenet-a", "wavenet-d", "neural2-a", "neural2-d", "studio-a", "iob", "iog"
    )
    private val MALE_HINTS = listOf(
        "male", "end", "enb", "enf", "eob", "iom", "iol",
        "wavenet-b", "wavenet-c", "neural2-b", "neural2-c", "studio-b"
    )
    private val ROBOTIC_LEGACY_HINTS = listOf("pico", "espeak", "flite", "svox", "legacy", "robot")
    private val HIGH_QUALITY_HINTS = listOf("neural", "wavenet", "studio", "natural", "enhanced", "network", "local")

    fun sanitizeRate(rate: Double): Float = rate.toFloat().takeIf { it.isFinite() }?.coerceIn(MIN_RATE, MAX_RATE) ?: DEFAULT_RATE

    fun sanitizePitch(pitch: Double): Float = pitch.toFloat().takeIf { it.isFinite() }?.coerceIn(MIN_PITCH, MAX_PITCH) ?: DEFAULT_PITCH

    fun sanitizeLanguage(tag: String?): String {
        val clean = tag?.trim().orEmpty()
        return SUPPORTED_LANGUAGES.firstOrNull { it.first.equals(clean, ignoreCase = true) }?.first ?: "en-IN"
    }

    fun isLikelyFemale(voiceId: String): Boolean {
        val lower = voiceId.lowercase(Locale.US)
        if (FEMALE_HINTS.any { it in lower }) return true
        if (MALE_HINTS.any { it in lower }) return false
        return false
    }

    fun isLikelyNatural(candidate: VoiceCandidateInfo): Boolean {
        val lower = candidate.voiceId.lowercase(Locale.US)
        if (ROBOTIC_LEGACY_HINTS.any { it in lower }) return false
        if (candidate.quality >= 400) return true
        return candidate.quality >= 300 && HIGH_QUALITY_HINTS.any { it in lower }
    }

    fun qualityLabel(quality: Int): String = when {
        quality >= 500 -> "Very High"
        quality >= 400 -> "High"
        quality >= 300 -> "Normal"
        quality >= 200 -> "Low"
        else -> "Very Low"
    }

    fun selectBestVoice(
        candidates: List<VoiceCandidateInfo>,
        selectedVoiceName: String,
        preferredLanguage: String,
        voiceType: String
    ): VoiceSelectionResult {
        if (candidates.isEmpty()) {
            return VoiceSelectionResult(selected = null, requestedVoiceMissing = selectedVoiceName.isNotBlank())
        }

        val installed = candidates.filter { !it.isNotInstalled }
        val pool = installed.ifEmpty { candidates }

        val cleanRequested = selectedVoiceName.trim()
        if (cleanRequested.isNotEmpty()) {
            val exact = pool.firstOrNull { it.voiceId.equals(cleanRequested, ignoreCase = true) }
            if (exact != null) {
                return VoiceSelectionResult(selected = exact, requestedVoiceMissing = false)
            }
        }

        val englishPool = pool.filter { it.language.equals("en", ignoreCase = true) }.ifEmpty { pool }
        val targetLocale = sanitizeLanguage(preferredLanguage)
        val targetCountry = targetLocale.substringAfter("-", "IN")
        val preferFemale = voiceType != "MALE_IN"

        val ranked = englishPool.sortedWith(
            compareByDescending<VoiceCandidateInfo> { v ->
                when {
                    v.country.equals(targetCountry, ignoreCase = true) -> 4
                    v.country.equals("IN", ignoreCase = true) -> 3
                    v.country.equals("GB", ignoreCase = true) -> 2
                    v.country.equals("US", ignoreCase = true) -> 1
                    else -> 0
                }
            }.thenByDescending { v ->
                if (!v.isNotInstalled) 2 else 0
            }.thenByDescending { v ->
                val lower = v.voiceId.lowercase(Locale.US)
                if (ROBOTIC_LEGACY_HINTS.any { it in lower }) -5 else 0
            }.thenByDescending { v ->
                // Prefer high-quality natural voices over low-quality legacy voices
                when {
                    v.quality >= 500 -> 4
                    v.quality >= 400 -> 3
                    v.quality >= 300 -> 1
                    else -> 0
                }
            }.thenByDescending { v ->
                if (voiceType == "SYSTEM_DEFAULT") {
                    0
                } else {
                    val lower = v.voiceId.lowercase(Locale.US)
                    val targetHints = if (preferFemale) FEMALE_HINTS else MALE_HINTS
                    val oppositeHints = if (preferFemale) MALE_HINTS else FEMALE_HINTS
                    when {
                        targetHints.any { it in lower } -> 3
                        oppositeHints.any { it in lower } -> -1
                        else -> 0
                    }
                }
            }.thenByDescending { v ->
                // Prefer offline local voices so Kiosk never stalls on showroom Wi-Fi hiccups
                if (!v.isNetworkRequired) 2 else 0
            }.thenByDescending { v ->
                v.quality
            }.thenBy { v ->
                v.voiceId
            }
        )

        return VoiceSelectionResult(
            selected = ranked.firstOrNull(),
            requestedVoiceMissing = cleanRequested.isNotEmpty()
        )
    }

    /**
     * Splits a greeting into short conversational clauses so Android TextToSpeech can insert
     * brief natural receptionist pauses between sentences instead of rushing flatly.
     */
    fun splitIntoNaturalClauses(message: String): List<String> {
        val cleaned = message.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return emptyList()
        val parts = cleaned
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (parts.isEmpty()) listOf(cleaned) else parts
    }
}

/**
 * Thread-safe event deduplicator guaranteeing each unique attendance eventId
 * triggers at most one voice greeting across recompositions or duplicate callbacks.
 */
class SpokenEventDeduplicator(private val maxEntries: Int = 200) {
    private val spokenIds = LinkedHashSet<String>()

    @Synchronized
    fun markIfUnspoken(eventId: String): Boolean {
        val clean = eventId.trim()
        if (clean.isEmpty()) return false
        if (spokenIds.contains(clean)) return false
        if (spokenIds.size >= maxEntries) {
            val first = spokenIds.iterator().next()
            spokenIds.remove(first)
        }
        spokenIds.add(clean)
        return true
    }

    @Synchronized
    fun hasSpoken(eventId: String): Boolean = spokenIds.contains(eventId.trim())

    @Synchronized
    fun clear() {
        spokenIds.clear()
    }
}

/**
 * Pure Kotlin Smart Voice Greeting generator for Jaipur Art Jewels.
 * Supports IST time-based Check-In & Check-Out messages, custom Admin templates
 * with variable substitution, validation, and safe fallbacks.
 */
object VoiceGreetingEngine {

    val SUPPORTED_VARIABLES = setOf(
        "{name}",
        "{employeeId}",
        "{time}",
        "{checkInTime}",
        "{checkOutTime}",
        "{workingHours}"
    )

    private val PLACEHOLDER_REGEX = Regex("\\{[a-zA-Z0-9_]+\\}")

    const val DEFAULT_CUSTOM_CHECK_IN_HINT =
        "Good Morning, {name}! Welcome to Jaipur Art Jewels. Thank you for coming to work today. Have a wonderful day!"

    const val DEFAULT_CUSTOM_CHECK_OUT_HINT =
        "Goodbye, {name}! Thank you so much for your hard work today. Total hours {workingHours}. Have a safe journey home!"

    fun resolveTimeOfDay(
        epochMillis: Long = System.currentTimeMillis(),
        timezoneId: String = AttendanceRulesEngine.IST_ZONE_ID
    ): GreetingTimeOfDay {
        val zone = try {
            ZoneId.of(timezoneId.ifBlank { AttendanceRulesEngine.IST_ZONE_ID })
        } catch (_: Exception) {
            ZoneId.of(AttendanceRulesEngine.IST_ZONE_ID)
        }
        val hour = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone).hour
        return resolveTimeOfDayFromHour(hour)
    }

    fun resolveTimeOfDayFromHour(hour24: Int): GreetingTimeOfDay = when (hour24.coerceIn(0, 23)) {
        in 5..11 -> GreetingTimeOfDay.MORNING
        in 12..16 -> GreetingTimeOfDay.AFTERNOON
        in 17..20 -> GreetingTimeOfDay.EVENING
        else -> GreetingTimeOfDay.NIGHT
    }

    /**
     * Extracts a clean, natural display/spoken first name from an employee's full name.
     */
    fun extractPreferredName(fullName: String): String {
        val cleaned = fullName.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return "Team Member"
        val firstToken = cleaned.substringBefore(" ").trim()
        return if (firstToken.length >= 2) firstToken else cleaned
    }

    fun validateTemplate(template: String): GreetingTemplateValidation {
        val trimmed = template.trim()
        if (trimmed.isEmpty()) {
            // Blank template means "use built-in time-based default" — valid!
            return GreetingTemplateValidation(valid = true)
        }
        if (trimmed.length > 260) {
            return GreetingTemplateValidation(
                valid = false,
                error = "Greeting template must be 260 characters or fewer."
            )
        }
        val foundPlaceholders = PLACEHOLDER_REGEX.findAll(trimmed).map { it.value }.toSet()
        val unknown = foundPlaceholders - SUPPORTED_VARIABLES
        if (unknown.isNotEmpty()) {
            return GreetingTemplateValidation(
                valid = false,
                error = "Unsupported variable(s): ${unknown.joinToString(", ")}. Allowed: ${SUPPORTED_VARIABLES.joinToString(", ")}"
            )
        }
        return GreetingTemplateValidation(valid = true)
    }

    fun defaultCheckInSpeech(
        name: String,
        timeOfDay: GreetingTimeOfDay,
        companyName: String = RoleConfig.OFFICIAL_BRAND_NAME
    ): String {
        val safeCompany = RoleConfig.normalizeCompanyName(companyName)
        return when (timeOfDay) {
            GreetingTimeOfDay.MORNING ->
                "Good Morning, $name! Welcome to $safeCompany. Thank you for coming to work today. Have a wonderful day!"
            GreetingTimeOfDay.AFTERNOON ->
                "Good Afternoon, $name! Thank you for coming to our office. Wishing you a productive day!"
            GreetingTimeOfDay.EVENING ->
                "Good Evening, $name! Welcome to $safeCompany. Thank you for joining us today!"
            GreetingTimeOfDay.NIGHT ->
                "Hello, $name! Welcome to $safeCompany. Thank you for coming to work today!"
        }
    }

    fun defaultCheckOutSpeech(name: String, timeOfDay: GreetingTimeOfDay): String {
        return when (timeOfDay) {
            GreetingTimeOfDay.MORNING ->
                "Thank you, $name! Your working day is complete. Have a wonderful day ahead!"
            GreetingTimeOfDay.AFTERNOON ->
                "Goodbye, $name! Thank you for your hard work today. Have a great day!"
            GreetingTimeOfDay.EVENING ->
                "Goodbye, $name! Thank you so much for your hard work today. Have a safe journey home!"
            GreetingTimeOfDay.NIGHT ->
                "Goodnight, $name! Thank you for your work today. See you tomorrow!"
        }
    }

    fun applyTemplateVariables(
        template: String,
        name: String,
        employeeId: String,
        time: String,
        checkInTime: String,
        checkOutTime: String,
        workingHours: String
    ): String {
        return RoleConfig.normalizeCompanyName(
            template
                .replace("{name}", name)
                .replace("{employeeId}", employeeId)
                .replace("{time}", time)
                .replace("{checkInTime}", checkInTime.ifBlank { time })
                .replace("{checkOutTime}", checkOutTime.ifBlank { time })
                .replace("{workingHours}", workingHours.ifBlank { "0 minutes" })
                .replace(Regex("\\s+"), " ")
                .trim()
        )
    }

    fun formatSpokenWorkingHours(minutes: Long): String {
        val safe = minutes.coerceAtLeast(0L)
        val hours = safe / 60L
        val mins = safe % 60L
        return when {
            hours > 0L && mins > 0L -> "$hours ${if (hours == 1L) "hour" else "hours"} $mins ${if (mins == 1L) "minute" else "minutes"}"
            hours > 0L -> "$hours ${if (hours == 1L) "hour" else "hours"}"
            else -> "$mins ${if (mins == 1L) "minute" else "minutes"}"
        }
    }

    /**
     * Builds the complete UI headline + spoken message for a committed attendance ScanSuccessResult.
     */
    fun buildGreeting(
        result: ScanSuccessResult,
        settings: CompanySettings,
        nowMillis: Long = System.currentTimeMillis()
    ): PersonalizedGreetingPayload {
        val timeOfDay = resolveTimeOfDay(nowMillis, settings.timezone)
        val isCheckIn = result.eventType.equals("IN", ignoreCase = true)
        val preferredName = extractPreferredName(result.employee.fullName)
        val companyName = RoleConfig.normalizeCompanyName(settings.companyName)
        val workingHoursSpoken = formatSpokenWorkingHours(result.workingMinutes)

        val customKey = if (isCheckIn) "checkIn" else "checkOut"
        val rawCustom = settings.greetingTemplates[customKey]?.trim().orEmpty()
        val useCustom = rawCustom.isNotBlank() && validateTemplate(rawCustom).valid

        val spoken = if (useCustom) {
            applyTemplateVariables(
                template = rawCustom,
                name = preferredName,
                employeeId = result.employee.employeeId,
                time = result.formattedTime,
                checkInTime = result.checkInTime.ifBlank { result.formattedTime },
                checkOutTime = result.checkOutTime.ifBlank { result.formattedTime },
                workingHours = workingHoursSpoken
            )
        } else if (isCheckIn) {
            defaultCheckInSpeech(preferredName, timeOfDay, companyName)
        } else {
            defaultCheckOutSpeech(preferredName, timeOfDay)
        }

        val shouldSpeak = settings.voiceEnabled &&
            settings.voiceVolume > 0.01 &&
            ((isCheckIn && settings.checkInGreetingEnabled) || (!isCheckIn && settings.checkOutGreetingEnabled))

        return if (isCheckIn) {
            PersonalizedGreetingPayload(
                headline = timeOfDay.checkInHeadline,
                subheadline = "Welcome to $companyName!",
                spokenMessage = spoken,
                timeOfDay = timeOfDay,
                shouldSpeak = shouldSpeak
            )
        } else {
            PersonalizedGreetingPayload(
                headline = "THANK YOU!",
                subheadline = "Goodbye, $preferredName!",
                spokenMessage = spoken,
                timeOfDay = timeOfDay,
                shouldSpeak = shouldSpeak
            )
        }
    }

    /**
     * Generates a sample greeting message for Admin Settings live preview & audio testing.
     */
    fun buildPreviewMessage(
        isCheckIn: Boolean,
        settings: CompanySettings,
        sampleName: String = "Jayant",
        sampleEmployeeId: String = "EMP001",
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val timeOfDay = resolveTimeOfDay(nowMillis, settings.timezone)
        val customKey = if (isCheckIn) "checkIn" else "checkOut"
        val rawCustom = settings.greetingTemplates[customKey]?.trim().orEmpty()
        val useCustom = rawCustom.isNotBlank() && validateTemplate(rawCustom).valid
        val sampleTime = AttendanceRulesEngine.formatEpochToClock(nowMillis, settings)
        return if (useCustom) {
            applyTemplateVariables(
                template = rawCustom,
                name = sampleName,
                employeeId = sampleEmployeeId,
                time = sampleTime,
                checkInTime = if (isCheckIn) sampleTime else "09:30 AM",
                checkOutTime = if (!isCheckIn) sampleTime else "06:30 PM",
                workingHours = "8 hours 30 minutes"
            )
        } else if (isCheckIn) {
            defaultCheckInSpeech(sampleName, timeOfDay, settings.companyName)
        } else {
            defaultCheckOutSpeech(sampleName, timeOfDay)
        }
    }
}
