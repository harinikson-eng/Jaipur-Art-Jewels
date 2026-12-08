package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class UserRole {
    ADMIN,
    KIOSK,
    STAFF,
    UNREGISTERED
}

enum class EmploymentStatus {
    ACTIVE,
    INACTIVE;

    companion object {
        fun fromRaw(raw: String?): EmploymentStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class AttendanceStatus {
    PRESENT,
    WORKING,
    LATE,
    INCOMPLETE,
    ABSENT,
    HOLIDAY;

    companion object {
        fun fromRaw(raw: String?): AttendanceStatus =
            entries.firstOrNull { it.name == raw } ?: PRESENT
    }
}

enum class FaceEnrollmentState(val label: String) {
    NOT_ENROLLED("Not Enrolled"),
    ENROLLMENT_IN_PROGRESS("Enrollment In Progress"),
    ENROLLED_ACTIVE("Enrolled and Active (Local AI)"),
    NEEDS_RE_ENROLLMENT("Needs Re-Enrollment (Local AI)"),
    ENROLLMENT_FAILED("Enrollment Failed"),
    DISABLED("Face Enrollment Disabled");

    companion object {
        fun fromRaw(raw: String?, faceEnrolledFlag: Boolean): FaceEnrollmentState = when (raw) {
            "ENROLLED", "ENROLLED_ACTIVE" -> ENROLLED_ACTIVE
            "DISABLED", "REVOKED" -> DISABLED
            "ENROLLMENT_IN_PROGRESS" -> ENROLLMENT_IN_PROGRESS
            "ENROLLMENT_FAILED" -> ENROLLMENT_FAILED
            else -> if (faceEnrolledFlag) ENROLLED_ACTIVE else NOT_ENROLLED
        }
    }
}

enum class FaceFailureReason(val label: String) {
    NONE("None"),
    FACE_NOT_FOUND("Face Not Found"),
    MULTIPLE_FACES_DETECTED("Multiple Faces Detected"),
    POOR_LIGHTING("Poor Lighting"),
    FACE_QUALITY_TOO_LOW("Face Quality Too Low"),
    NO_ENROLLMENT_RECORD("No Enrollment Record"),
    ENROLLMENT_INACTIVE("Enrollment Inactive"),
    EMPLOYEE_INACTIVE("Employee Inactive"),
    BIOMETRIC_REFERENCE_MISSING("Biometric Reference Missing"),
    DATABASE_PERMISSION_DENIED("Database Permission Denied"),
    RECOGNITION_SERVICE_UNAVAILABLE("Recognition Service Unavailable"),
    FACE_MATCH_FAILED("Face Match Failed");

    companion object {
        fun fromRaw(raw: String?): FaceFailureReason =
            entries.firstOrNull { it.name == raw || it.label.equals(raw, ignoreCase = true) } ?: NONE
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class Employee(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val fullName: String = "",
    val email: String = "",
    val boundUid: String? = null,
    val phone: String = "",
    val designation: String = "",
    val joiningDate: String = "",
    val monthlySalary: Double? = null,
    val profilePhotoBase64: String? = null,
    val status: String = EmploymentStatus.ACTIVE.name,
    val faceEnrolled: Boolean = false,
    @ServerTimestamp val enrolledAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val active: Boolean get() = status == EmploymentStatus.ACTIVE.name
}

@Keep
@IgnoreExtraProperties
data class FaceEnrollment(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val referencePortraitBase64: String = "",
    val localEmbedding: List<Double> = emptyList(),
    val embeddingModelVersion: String = "",
    val consentGiven: Boolean = false,
    val enrollmentStatus: String = "ENROLLED", // ENROLLED, ENROLLED_ACTIVE, DISABLED, REVOKED
    val enrolledBy: String = "",
    val lastVerificationStatus: String? = null, // VERIFIED, FAILED, NEVER_VERIFIED
    val lastFailureReason: String? = null,
    val lastVerifiedAt: Timestamp? = null,
    @ServerTimestamp val enrolledAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val hasCompatibleLocalEmbedding: Boolean
        get() = embeddingModelVersion == com.example.domain.LOCAL_EMBEDDING_MODEL_VERSION &&
            localEmbedding.size == com.example.domain.LOCAL_EMBEDDING_DIM

    val isStatusActive: Boolean
        get() = enrollmentStatus == "ENROLLED" || enrollmentStatus == "ENROLLED_ACTIVE"

    val isReadyForLocalRecognition: Boolean
        get() = isStatusActive && hasCompatibleLocalEmbedding

    val needsLocalReEnrollment: Boolean
        get() = isStatusActive && !hasCompatibleLocalEmbedding

    val isActiveEnrollment: Boolean
        get() = isReadyForLocalRecognition
}

@Keep
@IgnoreExtraProperties
data class DaySchedule(
    val working: Boolean = true,
    val checkInTime: String = "09:30",
    val checkOutTime: String = "18:30",
    val breakDurationMinutes: Long = 60L,
    val expectedWorkingMinutes: Long = 480L,
    val overnightShift: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class EmployeeSchedule(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val employeeEmail: String = "",
    val checkInTime: String = "09:30",
    val checkOutTime: String = "18:30",
    val breakDurationMinutes: Long = 60L,
    val gracePeriodMinutes: Long = 15L,
    val expectedWorkingMinutes: Long = 480L,
    val overtimeEnabled: Boolean = true,
    val overnightShift: Boolean = false,
    val weeklySchedule: Map<String, DaySchedule> = emptyMap(),
    val weeklyOffDays: List<String> = listOf("SUNDAY"),
    val effectiveFrom: String = "",
    val effectiveTo: String? = null,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AttendanceRecord(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val employeeEmail: String = "",
    val date: String = "",
    val checkInTime: String = "",
    val checkInMillis: Long = 0L,
    val checkOutTime: String? = null,
    val checkOutMillis: Long = 0L,
    val workingMinutes: Long = 0L,
    val expectedWorkingMinutes: Long = 0L,
    val actualWorkingMinutes: Long = 0L,
    val overtimeMinutes: Long = 0L,
    val shortMinutes: Long = 0L,
    val breakDurationMinutes: Long = 0L,
    val calculationStatus: String = "PENDING", // PENDING or FINALIZED
    val lateMinutes: Long = 0L,
    val earlyDepartureMinutes: Long = 0L,
    val status: String = AttendanceStatus.WORKING.name,
    val checkInPhotoId: String? = null,
    val checkOutPhotoId: String? = null,
    val manualCorrection: Boolean = false,
    val lastCorrectionReason: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    /** Net actual working minutes (backwards-compatible with older records where only workingMinutes was saved). */
    val effectiveActualMinutes: Long
        get() = if (actualWorkingMinutes > 0L) actualWorkingMinutes else workingMinutes
}

@Keep
@IgnoreExtraProperties
data class AttendanceEvent(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val employeeEmail: String = "",
    val date: String = "",
    val eventType: String = "IN",
    val verificationStatus: String = "VERIFIED_AI",
    val confidenceScore: Double = 0.0,
    val deviceId: String = "",
    val photoId: String? = null,
    @ServerTimestamp val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AttendancePhoto(
    @DocumentId val docId: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val employeeEmail: String = "",
    val date: String = "",
    val eventType: String = "IN",
    val photoBase64: String = "",
    val verificationStatus: String = "VERIFIED_AI",
    val deviceId: String = "",
    @ServerTimestamp val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CompanySettings(
    @DocumentId val docId: String = "",
    val companyName: String = "Jaipur Art Jewels",
    val expectedCheckIn: String = "09:30",
    val expectedCheckOut: String = "18:30",
    val expectedWorkingMinutes: Long = 480L,
    val defaultBreakMinutes: Long = 60L,
    val gracePeriodMinutes: Long = 15L,
    val weeklyHolidays: List<String> = listOf("SUNDAY"),
    val dayClosingTime: String = "23:00",
    val timezone: String = "Asia/Kolkata",
    val photoRetentionDays: Long = 180L,
    // Local MobileFaceNet matching threshold (validated 0.55..0.80, default 0.62)
    val faceMatchThreshold: Double = 0.62,
    // Smart Voice & Greetings Settings (stored inside existing settings/company document)
    val voiceEnabled: Boolean = true,
    val checkInGreetingEnabled: Boolean = true,
    val checkOutGreetingEnabled: Boolean = true,
    val voiceType: String = "FEMALE_IN", // FEMALE_IN, MALE_IN, SYSTEM_DEFAULT
    val selectedVoiceName: String = "", // Exact device Android TTS Voice.name (blank = auto-pick best natural voice)
    val preferredLanguage: String = "en-IN", // en-IN, en-GB, en-US
    val speakingRate: Double = 0.95,
    val voicePitch: Double = 1.0,
    val voiceVolume: Double = 1.0,
    val greetingTemplates: Map<String, String> = emptyMap(), // optional keys: "checkIn", "checkOut"
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class KioskConfig(
    @DocumentId val docId: String = "",
    val kioskExitPin: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class KioskSecuritySettings(
    @DocumentId val docId: String = "",
    val kioskPasswordHash: String = "",
    val kioskPasswordSalt: String = "",
    val passwordIterations: Int = 120_000,
    val passwordConfigured: Boolean = false,
    val kioskStatus: String = "ACTIVE", // ACTIVE, LOCKED, DISABLED
    val updatedBy: String = "",
    @ServerTimestamp val passwordUpdatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RecognitionPerformanceMetrics(
    @DocumentId val docId: String = "",
    val cameraInitMs: Long = 0L,
    val faceDetectionMs: Long = 0L,
    val faceAlignmentMs: Long = 0L,
    val facePreprocessingMs: Long = 0L,
    val embeddingInferenceMs: Long = 0L,
    val descriptorGenerationMs: Long = 0L,
    val referenceLookupMs: Long = 0L,
    val faceMatchingMs: Long = 0L,
    val livenessVerificationMs: Long = 0L,
    val attendanceCommitMs: Long = 0L,
    val totalVerificationMs: Long = 0L,
    val averageVerificationMs: Long = 0L,
    val totalVerifiedScans: Long = 0L,
    val failedRecognitionCount: Long = 0L,
    val cachedIndexSize: Int = 0,
    val cacheHit: Boolean = false,
    val lastModelUsed: String = "",
    val embeddingDimensions: Int = 0,
    val embeddingValid: Boolean = false,
    val embeddingNormalized: Boolean = false,
    val lastSimilarityScore: Double = 0.0,
    val lastSecondBestScore: Double = 0.0,
    val lastMatchingThreshold: Double = 0.62,
    val lastMatchSucceeded: Boolean = false,
    val lastFailureReason: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val performanceStatus: String
        get() = when {
            totalVerificationMs <= 0L && averageVerificationMs <= 0L -> "No Scans Yet"
            (if (averageVerificationMs > 0L) averageVerificationMs else totalVerificationMs) <= 2000L -> "Excellent"
            (if (averageVerificationMs > 0L) averageVerificationMs else totalVerificationMs) <= 3000L -> "Good"
            (if (averageVerificationMs > 0L) averageVerificationMs else totalVerificationMs) <= 4000L -> "Needs Optimization"
            else -> "Slow"
        }
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val docId: String = "",
    val adminUid: String = "",
    val adminEmail: String = "",
    val action: String = "",
    val employeeId: String = "",
    val targetDate: String? = null,
    val previousValue: String? = null,
    val newValue: String? = null,
    val reason: String = "",
    @ServerTimestamp val timestamp: Timestamp? = null
)

data class EffectiveDaySchedule(
    val dayOfWeek: String,
    val isWeeklyOff: Boolean,
    val checkInTime: String,
    val checkOutTime: String,
    val breakDurationMinutes: Long,
    val gracePeriodMinutes: Long,
    val expectedWorkingMinutes: Long,
    val overtimeEnabled: Boolean,
    val overnightShift: Boolean
)

data class DailyHoursCalculation(
    val expectedWorkingMinutes: Long,
    val grossElapsedMinutes: Long,
    val breakDurationMinutes: Long,
    val actualWorkingMinutes: Long,
    val overtimeMinutes: Long,
    val shortMinutes: Long,
    val lateMinutes: Long,
    val earlyDepartureMinutes: Long,
    val calculationStatus: String // PENDING or FINALIZED
)

data class MonthlySummary(
    val totalWorkingDays: Int = 0,
    val presentDays: Int = 0,
    val absentDays: Int = 0,
    val incompleteDays: Int = 0,
    val holidayDays: Int = 0,
    val lateArrivals: Int = 0,
    val earlyDepartures: Int = 0,
    val totalWorkingMinutes: Long = 0L,
    val averageDailyMinutes: Long = 0L,
    val totalExpectedMinutes: Long = 0L,
    val totalActualMinutes: Long = 0L,
    val totalOvertimeMinutes: Long = 0L,
    val totalShortMinutes: Long = 0L,
    val netDifferenceMinutes: Long = 0L
)

data class ScanSuccessResult(
    val eventId: String = "",
    val employee: Employee,
    val eventType: String, // "IN" or "OUT"
    val formattedTime: String,
    val checkInTime: String = "",
    val checkOutTime: String = "",
    val attendanceStatus: String = "PRESENT",
    val workingMinutes: Long,
    val expectedWorkingMinutes: Long = 0L,
    val overtimeMinutes: Long = 0L,
    val shortMinutes: Long = 0L,
    val lateMinutes: Long = 0L,
    val queuedOffline: Boolean = false,
    val evidencePhotoBase64: String = "",
    val verificationDurationMs: Long = 0L
)
