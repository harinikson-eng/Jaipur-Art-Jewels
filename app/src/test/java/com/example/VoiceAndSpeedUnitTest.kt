package com.example

import com.example.core.KioskPasswordHasher
import com.example.core.RoleConfig
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.data.model.ScanSuccessResult
import com.example.domain.BiometricDescriptorMath
import com.example.domain.GreetingTimeOfDay
import com.example.domain.SpokenEventDeduplicator
import com.example.domain.VoiceCandidateInfo
import com.example.domain.VoiceGreetingEngine
import com.example.domain.VoiceSelectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class VoiceAndSpeedUnitTest {

    private val defaultSettings = CompanySettings(
        companyName = "Jaipur Art Jewels",
        timezone = "Asia/Kolkata",
        voiceEnabled = true,
        checkInGreetingEnabled = true,
        checkOutGreetingEnabled = true,
        voiceType = "FEMALE_IN",
        preferredLanguage = "en-IN",
        speakingRate = 0.95,
        voicePitch = 1.0,
        voiceVolume = 1.0
    )

    private val sampleEmployee = Employee(
        employeeId = "EMP001",
        fullName = "Jayant Sharma",
        email = "jayant@gmail.com",
        designation = "Karigar"
    )

    private fun istMillis(hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, 8, hour, minute, 0, 0, ZoneId.of("Asia/Kolkata"))
            .toInstant().toEpochMilli()

    // -------------------------------------------------------------------------
    // 0. Official Brand & Account Configuration Verification
    // -------------------------------------------------------------------------
    @Test
    fun `official brand and admin or kiosk emails are strictly enforced and legacy brand is normalized`() {
        assertEquals("Jaipur Art Jewels", RoleConfig.OFFICIAL_BRAND_NAME)
        assertEquals("jaipurartjewels@gmail.com", RoleConfig.ADMIN_EMAIL)
        assertEquals("harinikson@gmail.com", RoleConfig.KIOSK_EMAIL)
        assertEquals("Jaipur Art Jewels", RoleConfig.normalizeCompanyName("Jaipur Art Jewellers"))
        assertEquals("Jaipur Art Jewels", RoleConfig.normalizeCompanyName("   "))
        assertEquals("Jaipur Art Jewels", RoleConfig.normalizeCompanyName("JAIPUR ART JEWELLERS"))
    }

    // -------------------------------------------------------------------------
    // 1. Kiosk Password Hashing, Rotation & Verification
    // -------------------------------------------------------------------------
    @Test
    fun `kiosk password hashes cleanly, rejects wrong password, and invalidates old password on change`() {
        val initial = KioskPasswordHasher.hashPassword("Jaipur@2026")
        assertTrue(
            KioskPasswordHasher.verifyPassword("Jaipur@2026", initial.hashBase64, initial.saltBase64, initial.iterations)
        )
        assertFalse(
            KioskPasswordHasher.verifyPassword("WrongPass99", initial.hashBase64, initial.saltBase64, initial.iterations)
        )
        val rotated = KioskPasswordHasher.hashPassword("Jewels#2027")
        assertFalse(
            KioskPasswordHasher.verifyPassword("Jaipur@2026", rotated.hashBase64, rotated.saltBase64, rotated.iterations)
        )
        assertTrue(
            KioskPasswordHasher.verifyPassword("Jewels#2027", rotated.hashBase64, rotated.saltBase64, rotated.iterations)
        )
    }

    // -------------------------------------------------------------------------
    // 2. Biometric Descriptor Vector Math & Speed Pre-Ranking
    // -------------------------------------------------------------------------
    @Test
    fun `L2 normalization produces unit vector and exact cosine similarity ranking`() {
        val rawA = floatArrayOf(3f, 4f, 0f, 0f)
        val rawB = floatArrayOf(0f, 0f, 5f, 12f)
        val normA = BiometricDescriptorMath.l2Normalize(rawA)
        val normB = BiometricDescriptorMath.l2Normalize(rawB)

        assertEquals(1.0f, BiometricDescriptorMath.cosineSimilarity(normA, normA), 0.0001f)
        assertEquals(0.0f, BiometricDescriptorMath.cosineSimilarity(normA, normB), 0.0001f)

        val slightPerturbation = BiometricDescriptorMath.l2Normalize(floatArrayOf(3.1f, 3.9f, 0.1f, 0f))
        val simClose = BiometricDescriptorMath.cosineSimilarity(normA, slightPerturbation)
        val simFar = BiometricDescriptorMath.cosineSimilarity(normA, normB)
        assertTrue("Closer face vector must rank strictly higher ($simClose vs $simFar)", simClose > 0.99f && simClose > simFar)
    }

    // -------------------------------------------------------------------------
    // 3. Performance Diagnostics Status Grading
    // -------------------------------------------------------------------------
    @Test
    fun `performance status classifies 0-2s Excellent, 2-3s Good, 3-4s Needs Optimization, over 4s Slow`() {
        assertEquals("No Scans Yet", RecognitionPerformanceMetrics().performanceStatus)
        assertEquals("Excellent", RecognitionPerformanceMetrics(totalVerificationMs = 1850L, averageVerificationMs = 1850L).performanceStatus)
        assertEquals("Good", RecognitionPerformanceMetrics(totalVerificationMs = 2650L, averageVerificationMs = 2650L).performanceStatus)
        assertEquals("Needs Optimization", RecognitionPerformanceMetrics(totalVerificationMs = 3500L, averageVerificationMs = 3500L).performanceStatus)
        assertEquals("Slow", RecognitionPerformanceMetrics(totalVerificationMs = 5200L, averageVerificationMs = 5200L).performanceStatus)
    }

    // -------------------------------------------------------------------------
    // 4. Smart Voice Greeting: All IST Check-In & Check-Out Time Windows
    // -------------------------------------------------------------------------
    @Test
    fun `check-in greetings adapt accurately to Morning, Afternoon, Evening, and Night IST`() {
        val scan = ScanSuccessResult(
            eventId = "EV_IN_1",
            employee = sampleEmployee,
            eventType = "IN",
            formattedTime = "09:15 AM",
            checkInTime = "09:15 AM",
            workingMinutes = 0L
        )

        val morning = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(9, 15))
        assertEquals(GreetingTimeOfDay.MORNING, morning.timeOfDay)
        assertEquals("GOOD MORNING!", morning.headline)
        assertEquals(
            "Good Morning, Jayant! Welcome to Jaipur Art Jewels. Thank you for coming to work today. Have a wonderful day!",
            morning.spokenMessage
        )
        assertTrue(morning.shouldSpeak)

        val afternoon = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(13, 30))
        assertEquals(GreetingTimeOfDay.AFTERNOON, afternoon.timeOfDay)
        assertEquals("GOOD AFTERNOON!", afternoon.headline)
        assertEquals(
            "Good Afternoon, Jayant! Thank you for coming to our office. Wishing you a productive day!",
            afternoon.spokenMessage
        )

        val evening = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(18, 10))
        assertEquals(GreetingTimeOfDay.EVENING, evening.timeOfDay)
        assertEquals("GOOD EVENING!", evening.headline)
        assertEquals(
            "Good Evening, Jayant! Welcome to Jaipur Art Jewels. Thank you for joining us today!",
            evening.spokenMessage
        )

        val night = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(22, 45))
        assertEquals(GreetingTimeOfDay.NIGHT, night.timeOfDay)
        assertEquals("HELLO!", night.headline)
        assertEquals(
            "Hello, Jayant! Welcome to Jaipur Art Jewels. Thank you for coming to work today!",
            night.spokenMessage
        )
    }

    @Test
    fun `check-out greetings generate personalized Morning, Afternoon, Evening, and Night IST messages`() {
        val scan = ScanSuccessResult(
            eventId = "EV_OUT_1",
            employee = sampleEmployee,
            eventType = "OUT",
            formattedTime = "06:35 PM",
            checkInTime = "09:15 AM",
            checkOutTime = "06:35 PM",
            workingMinutes = 500L
        )

        val morningOut = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(10, 30))
        assertEquals(
            "Thank you, Jayant! Your working day is complete. Have a wonderful day ahead!",
            morningOut.spokenMessage
        )

        val afternoonOut = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(14, 0))
        assertEquals(
            "Goodbye, Jayant! Thank you for your hard work today. Have a great day!",
            afternoonOut.spokenMessage
        )

        val eveningOut = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(18, 35))
        assertEquals("THANK YOU!", eveningOut.headline)
        assertEquals("Goodbye, Jayant!", eveningOut.subheadline)
        assertEquals(
            "Goodbye, Jayant! Thank you so much for your hard work today. Have a safe journey home!",
            eveningOut.spokenMessage
        )
        assertTrue(eveningOut.shouldSpeak)

        val nightOut = VoiceGreetingEngine.buildGreeting(scan, defaultSettings, istMillis(21, 30))
        assertEquals(
            "Goodnight, Jayant! Thank you for your work today. See you tomorrow!",
            nightOut.spokenMessage
        )
    }

    // -------------------------------------------------------------------------
    // 5. Natural Voice Ranking, Missing Voice Fallback & Conversational Clauses
    // -------------------------------------------------------------------------
    @Test
    fun `voice selection policy prioritizes natural Indian English female local voice over robotic legacy voices`() {
        val voices = listOf(
            VoiceCandidateInfo("pico-en-us-robot", "en", "US", quality = 200, isNetworkRequired = false),
            VoiceCandidateInfo("en-in-x-end-local", "en", "IN", quality = 400, isNetworkRequired = false),
            VoiceCandidateInfo("en-in-x-ene-local", "en", "IN", quality = 400, isNetworkRequired = false),
            VoiceCandidateInfo("en-in-x-enc-network", "en", "IN", quality = 400, isNetworkRequired = true)
        )

        val autoResult = VoiceSelectionPolicy.selectBestVoice(
            candidates = voices,
            selectedVoiceName = "",
            preferredLanguage = "en-IN",
            voiceType = "FEMALE_IN"
        )
        assertFalse(autoResult.requestedVoiceMissing)
        assertEquals("en-in-x-ene-local", autoResult.selected?.voiceId)

        // Exact Admin-selected voice wins when installed
        val exactResult = VoiceSelectionPolicy.selectBestVoice(
            candidates = voices,
            selectedVoiceName = "en-in-x-enc-network",
            preferredLanguage = "en-IN",
            voiceType = "FEMALE_IN"
        )
        assertFalse(exactResult.requestedVoiceMissing)
        assertEquals("en-in-x-enc-network", exactResult.selected?.voiceId)

        // Missing saved voice flags diagnostic warning & falls back cleanly to best available voice
        val missingResult = VoiceSelectionPolicy.selectBestVoice(
            candidates = voices,
            selectedVoiceName = "non-existent-voice-id",
            preferredLanguage = "en-IN",
            voiceType = "FEMALE_IN"
        )
        assertTrue(missingResult.requestedVoiceMissing)
        assertEquals("en-in-x-ene-local", missingResult.selected?.voiceId)
    }

    @Test
    fun `natural clause splitting preserves sentences for realistic receptionist pauses`() {
        val clauses = VoiceSelectionPolicy.splitIntoNaturalClauses(
            "Good Morning, Jayant! Welcome to Jaipur Art Jewels. Have a wonderful day!"
        )
        assertEquals(3, clauses.size)
        assertEquals("Good Morning, Jayant!", clauses[0])
        assertEquals("Welcome to Jaipur Art Jewels.", clauses[1])
        assertEquals("Have a wonderful day!", clauses[2])
    }

    // -------------------------------------------------------------------------
    // 6. Custom Template Variable Substitution & Validation
    // -------------------------------------------------------------------------
    @Test
    fun `custom greeting templates substitute all supported variables and reject unknown placeholders`() {
        val validCheck = VoiceGreetingEngine.validateTemplate(
            "Namaste {name} ({employeeId}), checked out at {checkOutTime} after {workingHours}."
        )
        assertTrue(validCheck.valid)

        val invalidCheck = VoiceGreetingEngine.validateTemplate("Hello {name}, your {salary} is due")
        assertFalse(invalidCheck.valid)
        assertNotNull(invalidCheck.error)

        val customSettings = defaultSettings.copy(
            greetingTemplates = mapOf(
                "checkOut" to "Thank you {name} ({employeeId}). Checked out at {checkOutTime}. Total {workingHours}."
            )
        )
        val scan = ScanSuccessResult(
            eventId = "EV_OUT_CUSTOM",
            employee = sampleEmployee,
            eventType = "OUT",
            formattedTime = "06:30 PM",
            checkInTime = "09:30 AM",
            checkOutTime = "06:30 PM",
            workingMinutes = 480L
        )
        val payload = VoiceGreetingEngine.buildGreeting(scan, customSettings, istMillis(18, 30))
        assertEquals(
            "Thank you Jayant (EMP001). Checked out at 06:30 PM. Total 8 hours.",
            payload.spokenMessage
        )
    }

    @Test
    fun `invalid custom template safely falls back to built-in time-based greeting`() {
        val brokenSettings = defaultSettings.copy(
            greetingTemplates = mapOf("checkIn" to "Hi {unknownVar}")
        )
        val scan = ScanSuccessResult(
            eventId = "EV_IN_FALLBACK",
            employee = sampleEmployee,
            eventType = "IN",
            formattedTime = "09:00 AM",
            workingMinutes = 0L
        )
        val payload = VoiceGreetingEngine.buildGreeting(scan, brokenSettings, istMillis(9, 0))
        assertTrue(payload.spokenMessage.contains("Good Morning, Jayant!"))
    }

    // -------------------------------------------------------------------------
    // 7. Audio Disabled / Toggle Protection & Duplicate Event Guard
    // -------------------------------------------------------------------------
    @Test
    fun `voice toggles and zero volume cleanly disable speech without breaking greeting payload`() {
        val scanIn = ScanSuccessResult(
            eventId = "EV_SILENT_1",
            employee = sampleEmployee,
            eventType = "IN",
            formattedTime = "09:10 AM",
            workingMinutes = 0L
        )
        assertFalse(
            VoiceGreetingEngine.buildGreeting(scanIn, defaultSettings.copy(voiceEnabled = false), istMillis(9, 10)).shouldSpeak
        )
        assertFalse(
            VoiceGreetingEngine.buildGreeting(scanIn, defaultSettings.copy(checkInGreetingEnabled = false), istMillis(9, 10)).shouldSpeak
        )
        assertFalse(
            VoiceGreetingEngine.buildGreeting(scanIn, defaultSettings.copy(voiceVolume = 0.0), istMillis(9, 10)).shouldSpeak
        )
    }

    @Test
    fun `duplicate event guard ensures each unique attendance event speaks at most once`() {
        val dedup = SpokenEventDeduplicator()
        assertTrue("First trigger for EV_101 must speak", dedup.markIfUnspoken("EV_101"))
        assertFalse("Duplicate trigger for EV_101 must be blocked", dedup.markIfUnspoken("EV_101"))
        assertTrue("Distinct event EV_102 must speak", dedup.markIfUnspoken("EV_102"))
        assertFalse("Blank eventId must be ignored", dedup.markIfUnspoken("   "))
    }
}
