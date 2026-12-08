package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.KioskPasswordHasher
import com.example.core.NetworkMonitor
import com.example.core.OperationType
import com.example.core.RoleConfig
import com.example.core.handleFirestoreError
import com.example.data.local.DevicePreferences
import com.example.data.local.KioskRateLimitState
import com.example.data.local.OfflineQueueDatabase
import com.example.data.local.PendingAttendanceEntity
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.AuditLog
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.EmploymentStatus
import com.example.data.model.FaceEnrollment
import com.example.data.model.FaceFailureReason
import com.example.data.model.KioskConfig
import com.example.data.model.KioskSecuritySettings
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.data.model.ScanSuccessResult
import com.example.data.model.UserRole
import com.example.domain.AttendanceRulesEngine
import com.example.domain.BiometricIndexManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale
import java.util.UUID

data class FreshKioskRoster(
    val employees: List<Employee>,
    val enrollments: List<FaceEnrollment>,
    val schedulesByEmployeeId: Map<String, EmployeeSchedule>
)

sealed interface KioskPasswordCheckResult {
    data object Verified : KioskPasswordCheckResult
    data object NotConfigured : KioskPasswordCheckResult
    data class Incorrect(val attemptsRemaining: Int) : KioskPasswordCheckResult
    data class LockedOut(val secondsRemaining: Long) : KioskPasswordCheckResult
}

class AttendanceRepository(
    private val db: FirebaseFirestore,
    private val offlineDb: OfflineQueueDatabase,
    private val devicePreferences: DevicePreferences,
    private val networkMonitor: NetworkMonitor,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        offlineDb = OfflineQueueDatabase.getInstance(context.applicationContext),
        devicePreferences = DevicePreferences(context.applicationContext),
        networkMonitor = NetworkMonitor(context.applicationContext),
        appContext = context.applicationContext
    )

    fun createBiometricIndexManager(): BiometricIndexManager? =
        appContext?.let { BiometricIndexManager(it) }

    fun createFaceVerificationService(): com.example.domain.FaceVerificationService? =
        appContext?.let { com.example.domain.FaceVerificationService(it) }

    private val auth = Firebase.auth
    private val pendingDao = offlineDb.pendingAttendanceDao()

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun requireUserEmail(): String =
        auth.currentUser?.email?.trim()?.lowercase(Locale.US)
            ?: throw IllegalStateException("Verified Google email is required.")

    fun observeOnline(): Flow<Boolean> = networkMonitor.observeOnline()

    fun observePendingQueueCount(): Flow<Int> = pendingDao.observePendingCount()

    fun observeKioskLocked(): Flow<Boolean> = devicePreferences.kioskLockedFlow

    fun observeKioskRateLimit(): Flow<KioskRateLimitState> = devicePreferences.kioskRateLimitFlow

    suspend fun setKioskLocked(locked: Boolean) = devicePreferences.setKioskLocked(locked)

    /**
     * Resolves the signed-in user's role strictly matching server-side Firestore Security Rules.
     * For Staff, automatically binds their Firebase Auth UID to their registered employee record.
     */
    suspend fun resolveUserRoleAndProfile(): Result<Pair<UserRole, Employee?>> {
        return try {
            val uid = requireUserId()
            val email = requireUserEmail()
            when (email) {
                RoleConfig.ADMIN_EMAIL -> Result.success(UserRole.ADMIN to null)
                RoleConfig.KIOSK_EMAIL -> Result.success(UserRole.KIOSK to null)
                else -> {
                    val querySnap = db.collection("employees")
                        .whereEqualTo("email", email)
                        .get()
                        .await()
                    val employee = querySnap.documents.firstOrNull()
                        ?.safeToObject(Employee::class.java)
                    if (employee != null && employee.active) {
                        if (employee.boundUid != uid) {
                            try {
                                db.collection("employees").document(employee.employeeId)
                                    .update(
                                        mapOf(
                                            "boundUid" to uid,
                                            "updatedAt" to FieldValue.serverTimestamp()
                                        )
                                    ).await()
                            } catch (bindError: Exception) {
                                handleFirestoreError(
                                    bindError,
                                    OperationType.UPDATE,
                                    "employees/${employee.employeeId}"
                                )
                            }
                        }
                        Result.success(UserRole.STAFF to employee.copy(boundUid = uid))
                    } else {
                        Result.success(UserRole.UNREGISTERED to employee)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "employees")
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Real-time Observations (Two-Tier Cancellation-Safe Streams)
    // -------------------------------------------------------------------------
    fun observeAllEmployees(): Flow<List<Employee>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("employees")
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(Employee::class.java)
                        .sortedBy { it.employeeId }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "employees")
                    throw error
                }
        )
    }

    fun observeStaffProfileByEmail(staffEmail: String): Flow<Employee?> = flow {
        val uid = requireUserId()
        val emailLower = staffEmail.trim().lowercase(Locale.US)
        emitAll(
            db.collection("employees")
                .whereEqualTo("email", emailLower)
                .snapshots()
                .map { snap ->
                    snap.documents.firstOrNull()
                        ?.safeToObject(Employee::class.java)
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "employees")
                    throw error
                }
        )
    }

    fun observeAttendanceByDate(dateStr: String): Flow<List<AttendanceRecord>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("attendance")
                .whereEqualTo("date", dateStr)
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(AttendanceRecord::class.java)
                        .sortedBy { it.checkInMillis }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "attendance")
                    throw error
                }
        )
    }

    fun observeAllAttendance(): Flow<List<AttendanceRecord>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("attendance")
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(AttendanceRecord::class.java)
                        .sortedByDescending { "${it.date}_${it.checkInMillis}" }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "attendance")
                    throw error
                }
        )
    }

    fun observeStaffAttendance(staffEmail: String): Flow<List<AttendanceRecord>> = flow {
        val uid = requireUserId()
        val emailLower = staffEmail.trim().lowercase(Locale.US)
        emitAll(
            db.collection("attendance")
                .whereEqualTo("employeeEmail", emailLower)
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(AttendanceRecord::class.java)
                        .sortedByDescending { it.date }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "attendance")
                    throw error
                }
        )
    }

    /**
     * Observes ALL face enrollment records (active & disabled) so both Kiosk recognition
     * and Admin Face Diagnostics reflect authoritative backend state.
     */
    fun observeFaceEnrollments(): Flow<List<FaceEnrollment>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("face_enrollments")
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { parseSafeFaceEnrollment(it) }
                        .sortedBy { it.employeeId }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "face_enrollments")
                    throw error
                }
        )
    }

    fun observeAllEmployeeSchedules(): Flow<List<EmployeeSchedule>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("employee_schedules")
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(EmployeeSchedule::class.java)
                        .sortedBy { it.employeeId }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "employee_schedules")
                    throw error
                }
        )
    }

    fun observeStaffSchedule(staffEmail: String): Flow<EmployeeSchedule?> = flow {
        val uid = requireUserId()
        val emailLower = staffEmail.trim().lowercase(Locale.US)
        emitAll(
            db.collection("employee_schedules")
                .whereEqualTo("employeeEmail", emailLower)
                .snapshots()
                .map { snap ->
                    snap.documents.firstOrNull()
                        ?.safeToObject(EmployeeSchedule::class.java)
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "employee_schedules")
                    throw error
                }
        )
    }

    fun observeCompanySettings(): Flow<CompanySettings> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("settings").document("company")
                .snapshots()
                .map { snap -> parseSafeCompanySettings(snap) }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.GET, "settings/company")
                    throw error
                }
        )
    }

    fun observeKioskConfig(): Flow<KioskConfig> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("kiosk_config").document("pin")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        try {
                            snap.toObject(KioskConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                ?: KioskConfig()
                        } catch (_: Exception) {
                            KioskConfig(
                                docId = snap.id,
                                kioskExitPin = snap.getString("kioskExitPin").orEmpty()
                            )
                        }
                    } else {
                        KioskConfig()
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.GET, "kiosk_config/pin")
                    throw error
                }
        )
    }

    fun observeKioskSecuritySettings(): Flow<KioskSecuritySettings> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("kiosk_settings").document("security")
                .snapshots()
                .map { snap -> parseSafeKioskSecurity(snap) }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.GET, "kiosk_settings/security")
                    throw error
                }
        )
    }

    fun observeRecognitionMetrics(): Flow<RecognitionPerformanceMetrics> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("kiosk_settings").document("metrics")
                .snapshots()
                .map { snap -> parseSafeRecognitionMetrics(snap) }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.GET, "kiosk_settings/metrics")
                    throw error
                }
        )
    }

    suspend fun recordRecognitionMetrics(
        cameraInitMs: Long,
        faceDetectionMs: Long,
        faceAlignmentMs: Long = 0L,
        facePreprocessingMs: Long = 0L,
        embeddingInferenceMs: Long = 0L,
        descriptorGenerationMs: Long,
        referenceLookupMs: Long,
        faceMatchingMs: Long,
        livenessVerificationMs: Long,
        attendanceCommitMs: Long,
        totalVerificationMs: Long,
        verified: Boolean,
        cachedIndexSize: Int,
        cacheHit: Boolean,
        lastModelUsed: String,
        embeddingDimensions: Int = 0,
        embeddingValid: Boolean = false,
        embeddingNormalized: Boolean = false,
        lastSimilarityScore: Double = 0.0,
        lastSecondBestScore: Double = 0.0,
        lastMatchingThreshold: Double = com.example.domain.LocalFaceMatcher.MATCH_COSINE_THRESHOLD.toDouble(),
        lastFailureReason: String = ""
    ) {
        try {
            requireUserId()
            val ref = db.collection("kiosk_settings").document("metrics")
            val existing = try {
                parseSafeRecognitionMetrics(ref.get().await())
            } catch (_: Exception) {
                null
            }
            val prevVerifiedCount = existing?.totalVerifiedScans ?: 0L
            val prevAvg = existing?.averageVerificationMs ?: 0L
            val prevFailed = existing?.failedRecognitionCount ?: 0L

            val newVerifiedCount = if (verified) prevVerifiedCount + 1L else prevVerifiedCount
            val newFailedCount = if (verified) prevFailed else prevFailed + 1L
            val newAvg = if (verified && totalVerificationMs > 0L) {
                if (prevVerifiedCount <= 0L) totalVerificationMs
                else ((prevAvg * prevVerifiedCount) + totalVerificationMs) / newVerifiedCount
            } else {
                prevAvg
            }

            ref.set(
                mapOf(
                    "cameraInitMs" to cameraInitMs.coerceIn(0L, 120_000L),
                    "faceDetectionMs" to faceDetectionMs.coerceIn(0L, 120_000L),
                    "faceAlignmentMs" to faceAlignmentMs.coerceIn(0L, 120_000L),
                    "facePreprocessingMs" to facePreprocessingMs.coerceIn(0L, 120_000L),
                    "embeddingInferenceMs" to embeddingInferenceMs.coerceIn(0L, 120_000L),
                    "descriptorGenerationMs" to descriptorGenerationMs.coerceIn(0L, 120_000L),
                    "referenceLookupMs" to referenceLookupMs.coerceIn(0L, 120_000L),
                    "faceMatchingMs" to faceMatchingMs.coerceIn(0L, 120_000L),
                    "livenessVerificationMs" to livenessVerificationMs.coerceIn(0L, 120_000L),
                    "attendanceCommitMs" to attendanceCommitMs.coerceIn(0L, 120_000L),
                    "totalVerificationMs" to totalVerificationMs.coerceIn(0L, 180_000L),
                    "averageVerificationMs" to newAvg.coerceIn(0L, 180_000L),
                    "totalVerifiedScans" to newVerifiedCount.coerceAtLeast(0L),
                    "failedRecognitionCount" to newFailedCount.coerceAtLeast(0L),
                    "cachedIndexSize" to cachedIndexSize.coerceIn(0, 10_000),
                    "cacheHit" to cacheHit,
                    "lastModelUsed" to lastModelUsed.take(64),
                    "embeddingDimensions" to embeddingDimensions.coerceIn(0, 2048),
                    "embeddingValid" to embeddingValid,
                    "embeddingNormalized" to embeddingNormalized,
                    "lastSimilarityScore" to lastSimilarityScore.coerceIn(-1.0, 1.0),
                    "lastSecondBestScore" to lastSecondBestScore.coerceIn(-1.0, 1.0),
                    "lastMatchingThreshold" to lastMatchingThreshold.coerceIn(0.4, 0.99),
                    "lastMatchSucceeded" to verified,
                    "lastFailureReason" to lastFailureReason.take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (_: Exception) {
            // Performance telemetry must never block or fail attendance recording
        }
    }

    fun observeAuditLogs(): Flow<List<AuditLog>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("audit_logs")
                .snapshots()
                .map { snap ->
                    snap.safeToObjects(AuditLog::class.java)
                        .sortedByDescending { it.timestamp?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, "audit_logs")
                    throw error
                }
        )
    }

    /**
     * Authoritative cross-device fetch for Kiosk face verification.
     * Guarantees freshly enrolled faces from Phone A are immediately retrieved on Phone B
     * even before snapshot listeners warm up.
     */
    suspend fun fetchFreshKioskRoster(): Result<FreshKioskRoster> {
        return try {
            requireUserId()
            val source = if (networkMonitor.isCurrentlyOnline()) Source.SERVER else Source.CACHE
            val empSnap = try {
                db.collection("employees").get(source).await()
            } catch (_: Exception) {
                db.collection("employees").get(Source.DEFAULT).await()
            }
            val faceSnap = try {
                db.collection("face_enrollments").get(source).await()
            } catch (_: Exception) {
                db.collection("face_enrollments").get(Source.DEFAULT).await()
            }
            val schedSnap = try {
                db.collection("employee_schedules").get(source).await()
            } catch (_: Exception) {
                db.collection("employee_schedules").get(Source.DEFAULT).await()
            }

            val employees = empSnap.safeToObjects(Employee::class.java)
            val enrollments = faceSnap.documents.mapNotNull { parseSafeFaceEnrollment(it) }
            val schedules = schedSnap.safeToObjects(EmployeeSchedule::class.java)
                .associateBy { it.employeeId }

            Result.success(FreshKioskRoster(employees, enrollments, schedules))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "face_enrollments")
            Result.failure(e)
        }
    }

    suspend fun getAttendancePhoto(photoId: String): Result<AttendancePhoto?> {
        val path = "attendance_photos/$photoId"
        return try {
            requireUserId()
            if (photoId.isBlank()) return Result.success(null)
            val snap = db.collection("attendance_photos").document(photoId).get().await()
            val photo = snap.safeToObject(AttendancePhoto::class.java)
            Result.success(photo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Admin Employee Management
    // -------------------------------------------------------------------------
    fun generateNextEmployeeId(existingEmployees: List<Employee>): String {
        val maxNum = existingEmployees.mapNotNull { emp ->
            Regex("^EMP(\\d+)$").find(emp.employeeId)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        return String.format(Locale.US, "EMP%03d", maxNum + 1)
    }

    suspend fun createEmployee(
        employeeId: String,
        fullName: String,
        email: String,
        phone: String,
        designation: String,
        joiningDate: String,
        monthlySalary: Double?,
        profilePhotoBase64: String?
    ): Result<Unit> {
        val cleanId = employeeId.trim().uppercase(Locale.US)
        val path = "employees/$cleanId"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            require(cleanId.matches(Regex("^[a-zA-Z0-9_\\-]{1,32}$"))) { "Invalid Employee ID format." }
            require(fullName.trim().length in 2..80) { "Full name must be 2–80 characters." }
            require(phone.trim().length in 6..20) { "Mobile number must be 6–20 digits." }
            require(designation.trim().length in 2..60) { "Designation must be 2–60 characters." }

            val payload = mutableMapOf<String, Any?>(
                "employeeId" to cleanId,
                "fullName" to fullName.trim(),
                "email" to email.trim().lowercase(Locale.US),
                "phone" to phone.trim(),
                "designation" to designation.trim(),
                "joiningDate" to joiningDate.trim(),
                "monthlySalary" to monthlySalary,
                "profilePhotoBase64" to profilePhotoBase64?.takeIf { it.isNotBlank() },
                "status" to EmploymentStatus.ACTIVE.name,
                "faceEnrolled" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("employees").document(cleanId).set(payload).await()
            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "EMPLOYEE_CREATED",
                employeeId = cleanId,
                targetDate = null,
                previousValue = null,
                newValue = "${fullName.trim()} (${designation.trim()})",
                reason = "Added employee ${fullName.trim()} (${designation.trim()})"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateEmployee(
        employeeId: String,
        fullName: String,
        email: String,
        phone: String,
        designation: String,
        joiningDate: String,
        monthlySalary: Double?,
        profilePhotoBase64: String?
    ): Result<Unit> {
        val path = "employees/$employeeId"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            require(fullName.trim().length in 2..80) { "Full name must be 2–80 characters." }
            require(phone.trim().length in 6..20) { "Mobile number must be 6–20 digits." }
            require(designation.trim().length in 2..60) { "Designation must be 2–60 characters." }

            val cleanEmail = email.trim().lowercase(Locale.US)
            val updates = mutableMapOf<String, Any?>(
                "fullName" to fullName.trim(),
                "email" to cleanEmail,
                "phone" to phone.trim(),
                "designation" to designation.trim(),
                "joiningDate" to joiningDate.trim(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (monthlySalary != null) updates["monthlySalary"] = monthlySalary
            if (!profilePhotoBase64.isNullOrBlank()) updates["profilePhotoBase64"] = profilePhotoBase64

            db.collection("employees").document(employeeId)
                .update(updates.filterValues { it != null })
                .await()

            // Keep employeeEmail in sync on employee_schedules if schedule exists
            try {
                val schedRef = db.collection("employee_schedules").document(employeeId)
                if (schedRef.get().await().exists()) {
                    schedRef.update(
                        mapOf(
                            "employeeEmail" to cleanEmail,
                            "updatedBy" to adminEmail,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (_: Exception) {
                // Non-fatal sync
            }

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "EMPLOYEE_UPDATED",
                employeeId = employeeId,
                targetDate = null,
                previousValue = null,
                newValue = "${fullName.trim()} (${designation.trim()})",
                reason = "Updated profile details for ${fullName.trim()}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setEmployeeStatus(employeeId: String, active: Boolean, reason: String): Result<Unit> {
        val path = "employees/$employeeId"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            val newStatus = if (active) EmploymentStatus.ACTIVE.name else EmploymentStatus.INACTIVE.name
            val prevStatus = if (active) EmploymentStatus.INACTIVE.name else EmploymentStatus.ACTIVE.name
            db.collection("employees").document(employeeId)
                .update(
                    mapOf(
                        "status" to newStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = if (active) "EMPLOYEE_REACTIVATED" else "EMPLOYEE_DEACTIVATED",
                employeeId = employeeId,
                targetDate = null,
                previousValue = prevStatus,
                newValue = newStatus,
                reason = reason.ifBlank { if (active) "Employee reactivated" else "Employee deactivated" }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun resetStaffLoginBinding(employeeId: String, newEmail: String? = null): Result<Unit> {
        val path = "employees/$employeeId"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            val updates = mutableMapOf<String, Any>(
                "boundUid" to "",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!newEmail.isNullOrBlank()) {
                updates["email"] = newEmail.trim().lowercase(Locale.US)
            }
            db.collection("employees").document(employeeId).update(updates).await()
            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "STAFF_LOGIN_RESET",
                employeeId = employeeId,
                targetDate = null,
                previousValue = "BOUND",
                newValue = "UNBOUND",
                reason = "Reset Google login binding for $employeeId"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Face Enrollment & Biometric Diagnostics (Admin Only for Enrollment)
    // -------------------------------------------------------------------------
    suspend fun saveFaceEnrollment(
        employee: Employee,
        referencePortraitBase64: String,
        localEmbedding: List<Double>,
        embeddingModelVersion: String,
        consentGiven: Boolean
    ): Result<Unit> {
        val path = "face_enrollments/${employee.employeeId}"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            require(consentGiven) { "Employee biometric consent is required." }
            require(referencePortraitBase64.length in 50..350_000) {
                "Captured biometric reference size is out of valid bounds."
            }
            require(localEmbedding.size == com.example.domain.LOCAL_EMBEDDING_DIM) {
                "Invalid local biometric embedding size (${localEmbedding.size}). Expected ${com.example.domain.LOCAL_EMBEDDING_DIM}."
            }
            require(embeddingModelVersion == com.example.domain.LOCAL_EMBEDDING_MODEL_VERSION) {
                "Unsupported embedding model version: $embeddingModelVersion"
            }

            val faceRef = db.collection("face_enrollments").document(employee.employeeId)
            val existingSnap = faceRef.get().await()
            val isReEnroll = existingSnap.exists()

            if (isReEnroll) {
                faceRef.update(
                    mapOf(
                        "employeeName" to employee.fullName,
                        "referencePortraitBase64" to referencePortraitBase64,
                        "localEmbedding" to localEmbedding,
                        "embeddingModelVersion" to embeddingModelVersion,
                        "consentGiven" to true,
                        "enrollmentStatus" to "ENROLLED_ACTIVE",
                        "enrolledBy" to adminEmail,
                        "lastVerificationStatus" to "NEVER_VERIFIED",
                        "lastFailureReason" to null,
                        "enrolledAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                faceRef.set(
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "referencePortraitBase64" to referencePortraitBase64,
                        "localEmbedding" to localEmbedding,
                        "embeddingModelVersion" to embeddingModelVersion,
                        "consentGiven" to true,
                        "enrollmentStatus" to "ENROLLED_ACTIVE",
                        "enrolledBy" to adminEmail,
                        "lastVerificationStatus" to "NEVER_VERIFIED",
                        "enrolledAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Confirm backend persistence of BOTH portrait reference and 192-d local embedding
            val verifiedSnap = faceRef.get().await()
            val savedVersion = verifiedSnap.getString("embeddingModelVersion").orEmpty()
            val savedEmbedding = verifiedSnap.get("localEmbedding") as? List<*>
            if (!verifiedSnap.exists() ||
                (verifiedSnap.getString("referencePortraitBase64")?.length ?: 0) < 50 ||
                savedVersion != embeddingModelVersion ||
                savedEmbedding?.size != com.example.domain.LOCAL_EMBEDDING_DIM
            ) {
                return Result.failure(IllegalStateException("Backend local biometric embedding confirmation failed. Please retry."))
            }

            db.collection("employees").document(employee.employeeId)
                .update(
                    mapOf(
                        "faceEnrolled" to true,
                        "enrolledAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = if (isReEnroll) "FACE_RE_ENROLLED" else "FACE_ENROLLED",
                employeeId = employee.employeeId,
                targetDate = null,
                previousValue = if (isReEnroll) "ENROLLED" else "NOT_ENROLLED",
                newValue = "ENROLLED_ACTIVE ($embeddingModelVersion)",
                reason = if (isReEnroll) {
                    "Re-enrolled local MobileFaceNet 192-d face embedding with employee consent"
                } else {
                    "Completed live local MobileFaceNet 192-d face enrollment with employee consent"
                }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setFaceEnrollmentEnabled(
        employee: Employee,
        enabled: Boolean,
        reason: String
    ): Result<Unit> {
        val path = "face_enrollments/${employee.employeeId}"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            val faceRef = db.collection("face_enrollments").document(employee.employeeId)
            val snap = faceRef.get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalStateException("No face enrollment record exists for ${employee.fullName}."))
            }
            val newStatus = if (enabled) "ENROLLED_ACTIVE" else "DISABLED"
            val prevStatus = snap.getString("enrollmentStatus") ?: "UNKNOWN"

            faceRef.update(
                mapOf(
                    "enrollmentStatus" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("employees").document(employee.employeeId)
                .update(
                    mapOf(
                        "faceEnrolled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = if (enabled) "FACE_ENROLLMENT_REACTIVATED" else "FACE_ENROLLMENT_DISABLED",
                employeeId = employee.employeeId,
                targetDate = null,
                previousValue = prevStatus,
                newValue = newStatus,
                reason = reason.ifBlank { if (enabled) "Re-enabled face enrollment" else "Disabled face enrollment" }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordFaceVerificationDiagnostic(
        employeeId: String,
        verified: Boolean,
        failureReason: FaceFailureReason
    ) {
        try {
            requireUserId()
            db.collection("face_enrollments").document(employeeId)
                .update(
                    mapOf(
                        "lastVerificationStatus" to if (verified) "VERIFIED" else "FAILED",
                        "lastFailureReason" to if (verified) null else failureReason.label,
                        "lastVerifiedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
            // Diagnostics telemetry must never block attendance recording
        }
    }

    // -------------------------------------------------------------------------
    // Individual Employee Working Schedules (Admin Write, Staff Read Own)
    // -------------------------------------------------------------------------
    suspend fun saveEmployeeSchedule(
        employee: Employee,
        schedule: EmployeeSchedule,
        previousSummary: String? = null
    ): Result<Unit> {
        val path = "employee_schedules/${employee.employeeId}"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            val cleanOffDays = schedule.weeklyOffDays.map { it.uppercase(Locale.US) }.distinct().take(7)

            val weeklyMap = schedule.weeklySchedule.mapValues { (_, day) ->
                mapOf(
                    "working" to day.working,
                    "checkInTime" to day.checkInTime.take(5),
                    "checkOutTime" to day.checkOutTime.take(5),
                    "breakDurationMinutes" to day.breakDurationMinutes.coerceIn(0L, 480L),
                    "expectedWorkingMinutes" to day.expectedWorkingMinutes.coerceIn(0L, 1440L),
                    "overnightShift" to day.overnightShift
                )
            }

            val payload = mutableMapOf<String, Any?>(
                "employeeId" to employee.employeeId,
                "employeeEmail" to employee.email.trim().lowercase(Locale.US),
                "checkInTime" to schedule.checkInTime.take(5),
                "checkOutTime" to schedule.checkOutTime.take(5),
                "breakDurationMinutes" to schedule.breakDurationMinutes.coerceIn(0L, 480L),
                "gracePeriodMinutes" to schedule.gracePeriodMinutes.coerceIn(0L, 180L),
                "expectedWorkingMinutes" to schedule.expectedWorkingMinutes.coerceIn(60L, 1440L),
                "overtimeEnabled" to schedule.overtimeEnabled,
                "overnightShift" to schedule.overnightShift,
                "weeklySchedule" to weeklyMap,
                "weeklyOffDays" to cleanOffDays,
                "effectiveFrom" to schedule.effectiveFrom.ifBlank { AttendanceRulesEngine.todayDateString() },
                "effectiveTo" to schedule.effectiveTo?.takeIf { it.length == 10 },
                "updatedBy" to adminEmail,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("employee_schedules").document(employee.employeeId).set(payload).await()

            val newSummary = "${schedule.checkInTime}-${schedule.checkOutTime} (Break ${schedule.breakDurationMinutes}m, Expected ${AttendanceRulesEngine.formatWorkingDurationShort(schedule.expectedWorkingMinutes)}, Off: ${cleanOffDays.joinToString()})"
            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "SCHEDULE_UPDATED",
                employeeId = employee.employeeId,
                targetDate = schedule.effectiveFrom.takeIf { it.length == 10 },
                previousValue = previousSummary?.take(380),
                newValue = newSummary.take(380),
                reason = "Updated individual working schedule for ${employee.fullName}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Kiosk Password Security (Hashed PBKDF2-HMAC-SHA256, Rate Limited)
    // -------------------------------------------------------------------------
    suspend fun updateKioskPassword(newPlainPassword: String, isReset: Boolean = false): Result<Unit> {
        val path = "kiosk_settings/security"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            require(adminEmail.equals(RoleConfig.ADMIN_EMAIL, ignoreCase = true)) {
                "Only authorized Admin (${RoleConfig.ADMIN_EMAIL}) can manage Kiosk passwords."
            }
            val strength = KioskPasswordHasher.evaluateStrength(newPlainPassword)
            require(strength.valid) { strength.feedback }

            val hashed = KioskPasswordHasher.hashPassword(newPlainPassword.trim())
            db.collection("kiosk_settings").document("security").set(
                mapOf(
                    "kioskPasswordHash" to hashed.hashBase64,
                    "kioskPasswordSalt" to hashed.saltBase64,
                    "passwordIterations" to hashed.iterations,
                    "passwordConfigured" to true,
                    "kioskStatus" to "ACTIVE",
                    "updatedBy" to adminEmail,
                    "passwordUpdatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            devicePreferences.clearKioskExitRateLimit()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = if (isReset) "KIOSK_PASSWORD_RESET" else "KIOSK_PASSWORD_UPDATED",
                employeeId = "KIOSK",
                targetDate = null,
                previousValue = "[REDACTED_HASH]",
                newValue = "PBKDF2_SHA256_CONFIGURED",
                reason = if (isReset) "Admin reset Kiosk exit password" else "Admin updated Kiosk exit password"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearKioskPassword(): Result<Unit> {
        val path = "kiosk_settings/security"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            require(adminEmail.equals(RoleConfig.ADMIN_EMAIL, ignoreCase = true)) {
                "Only authorized Admin (${RoleConfig.ADMIN_EMAIL}) can reset the Kiosk password."
            }
            db.collection("kiosk_settings").document("security").set(
                mapOf(
                    "kioskPasswordHash" to "",
                    "kioskPasswordSalt" to "",
                    "passwordIterations" to KioskPasswordHasher.DEFAULT_ITERATIONS,
                    "passwordConfigured" to false,
                    "kioskStatus" to "ACTIVE",
                    "updatedBy" to adminEmail,
                    "passwordUpdatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            devicePreferences.clearKioskExitRateLimit()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "KIOSK_PASSWORD_RESET",
                employeeId = "KIOSK",
                targetDate = null,
                previousValue = "CONFIGURED",
                newValue = "CLEARED_AWAITING_NEW_PASSWORD",
                reason = "Admin cleared Kiosk exit password pending new password setup"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Verifies Kiosk exit password against live Firestore PBKDF2 hash with brute-force rate limiting.
     * Always checks fresh server state when online so password changes take effect immediately.
     */
    suspend fun verifyKioskExitPassword(
        enteredPassword: String,
        cachedSecurity: KioskSecuritySettings,
        currentRateLimit: KioskRateLimitState
    ): KioskPasswordCheckResult {
        val lockoutSec = currentRateLimit.remainingLockoutSeconds()
        if (lockoutSec > 0L) {
            return KioskPasswordCheckResult.LockedOut(lockoutSec)
        }

        val liveSettings = try {
            val source = if (networkMonitor.isCurrentlyOnline()) Source.SERVER else Source.DEFAULT
            val snap = db.collection("kiosk_settings").document("security").get(source).await()
            snap.safeToObject(KioskSecuritySettings::class.java) ?: cachedSecurity
        } catch (_: Exception) {
            cachedSecurity
        }

        if (!liveSettings.passwordConfigured || liveSettings.kioskPasswordHash.isBlank()) {
            return KioskPasswordCheckResult.NotConfigured
        }

        val valid = KioskPasswordHasher.verifyPassword(
            plainPassword = enteredPassword.trim(),
            expectedHashBase64 = liveSettings.kioskPasswordHash,
            saltBase64 = liveSettings.kioskPasswordSalt,
            iterations = liveSettings.passwordIterations
        )

        return if (valid) {
            devicePreferences.clearKioskExitRateLimit()
            devicePreferences.setKioskLocked(false)
            KioskPasswordCheckResult.Verified
        } else {
            val updated = devicePreferences.recordFailedKioskExitAttempt()
            val sec = updated.remainingLockoutSeconds()
            if (sec > 0L) {
                KioskPasswordCheckResult.LockedOut(sec)
            } else {
                val left = (DevicePreferences.MAX_FAILED_ATTEMPTS - updated.failedAttempts).coerceAtLeast(0)
                KioskPasswordCheckResult.Incorrect(left)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Live Kiosk Check-In / Check-Out & Offline Queue Synchronization
    // -------------------------------------------------------------------------
    suspend fun recordVerifiedAttendance(
        employee: Employee,
        evidencePhotoBase64: String,
        confidenceScore: Double,
        settings: CompanySettings,
        employeeSchedule: EmployeeSchedule?
    ): Result<ScanSuccessResult> {
        val nowMillis = System.currentTimeMillis()
        val dateStr = AttendanceRulesEngine.todayDateString(settings)
        val formattedClock = AttendanceRulesEngine.formatEpochToClock(nowMillis, settings)
        val deviceId = devicePreferences.getOrCreateDeviceId()

        if (!employee.faceEnrolled) {
            return Result.failure(IllegalStateException("${employee.fullName} has not completed face enrollment yet."))
        }
        if (!employee.active) {
            return Result.failure(IllegalStateException("${employee.fullName}'s profile is currently inactive."))
        }

        if (!networkMonitor.isCurrentlyOnline()) {
            val eventType = determineOfflineEventType(employee.employeeId, dateStr)
            val idempotencyKey = "${employee.employeeId}_${dateStr}_$eventType"
            val inserted = pendingDao.insertPending(
                PendingAttendanceEntity(
                    idempotencyKey = idempotencyKey,
                    employeeId = employee.employeeId,
                    employeeName = employee.fullName,
                    employeeEmail = employee.email.lowercase(Locale.US),
                    date = dateStr,
                    eventType = eventType,
                    capturedMillis = nowMillis,
                    formattedClock = formattedClock,
                    confidenceScore = confidenceScore,
                    deviceId = deviceId,
                    photoBase64 = evidencePhotoBase64,
                    createdLocalMillis = nowMillis
                )
            )
            if (inserted == -1L) {
                return Result.failure(IllegalStateException("Duplicate attendance already queued for sync."))
            }
            return Result.success(
                ScanSuccessResult(
                    eventId = "OFFLINE_${idempotencyKey}_${nowMillis}",
                    employee = employee,
                    eventType = eventType,
                    formattedTime = formattedClock,
                    checkInTime = if (eventType == "IN") formattedClock else "",
                    checkOutTime = if (eventType == "OUT") formattedClock else "",
                    attendanceStatus = if (eventType == "IN") AttendanceStatus.WORKING.name else AttendanceStatus.PRESENT.name,
                    workingMinutes = 0L,
                    lateMinutes = 0L,
                    queuedOffline = true,
                    evidencePhotoBase64 = evidencePhotoBase64
                )
            )
        }

        return commitAttendanceOnline(
            employee = employee,
            dateStr = dateStr,
            nowMillis = nowMillis,
            formattedClock = formattedClock,
            evidencePhotoBase64 = evidencePhotoBase64,
            confidenceScore = confidenceScore,
            deviceId = deviceId,
            verificationStatus = "VERIFIED_AI",
            settings = settings,
            employeeSchedule = employeeSchedule
        )
    }

    private suspend fun determineOfflineEventType(employeeId: String, dateStr: String): String {
        val pending = pendingDao.getAllPending().filter { it.employeeId == employeeId && it.date == dateStr }
        return if (pending.any { it.eventType == "IN" }) "OUT" else "IN"
    }

    private suspend fun commitAttendanceOnline(
        employee: Employee,
        dateStr: String,
        nowMillis: Long,
        formattedClock: String,
        evidencePhotoBase64: String,
        confidenceScore: Double,
        deviceId: String,
        verificationStatus: String,
        settings: CompanySettings,
        employeeSchedule: EmployeeSchedule?
    ): Result<ScanSuccessResult> {
        val attendanceId = "${employee.employeeId}_$dateStr"
        val path = "attendance/$attendanceId"
        return try {
            requireUserId()
            val attRef = db.collection("attendance").document(attendanceId)
            val existingSnap = attRef.get().await()
            val existing = existingSnap.safeToObject(AttendanceRecord::class.java)

            // Ensure we have employee's latest schedule for accurate rules calculation
            val resolvedSchedule = employeeSchedule ?: try {
                val sSnap = db.collection("employee_schedules").document(employee.employeeId).get().await()
                sSnap.safeToObject(EmployeeSchedule::class.java)
            } catch (_: Exception) {
                null
            }

            val photoId = "PH_${employee.employeeId}_${dateStr}_${UUID.randomUUID().toString().take(8)}"
            val eventId = "EV_${employee.employeeId}_${dateStr}_${UUID.randomUUID().toString().take(8)}"

            val photoRef = db.collection("attendance_photos").document(photoId)
            val eventRef = db.collection("attendance_events").document(eventId)

            if (existing == null) {
                val pendingCalc = AttendanceRulesEngine.calculateDailyHours(
                    checkInMillis = nowMillis,
                    checkOutMillis = 0L,
                    dateStr = dateStr,
                    employeeSchedule = resolvedSchedule,
                    companySettings = settings
                )
                val status = if (pendingCalc.lateMinutes > 0L) AttendanceStatus.LATE.name else AttendanceStatus.WORKING.name

                // Single atomic Firestore batch write reduces 3 sequential RTTs to 1 fast round trip
                val batch = db.batch()
                batch.set(
                    photoRef,
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "employeeEmail" to employee.email.lowercase(Locale.US),
                        "date" to dateStr,
                        "eventType" to "IN",
                        "photoBase64" to evidencePhotoBase64,
                        "verificationStatus" to verificationStatus,
                        "deviceId" to deviceId,
                        "timestamp" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    attRef,
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "employeeEmail" to employee.email.lowercase(Locale.US),
                        "date" to dateStr,
                        "checkInTime" to formattedClock,
                        "checkInMillis" to nowMillis,
                        "checkOutMillis" to 0L,
                        "workingMinutes" to 0L,
                        "expectedWorkingMinutes" to pendingCalc.expectedWorkingMinutes,
                        "actualWorkingMinutes" to 0L,
                        "overtimeMinutes" to 0L,
                        "shortMinutes" to 0L,
                        "breakDurationMinutes" to pendingCalc.breakDurationMinutes,
                        "calculationStatus" to "PENDING",
                        "lateMinutes" to pendingCalc.lateMinutes,
                        "earlyDepartureMinutes" to 0L,
                        "status" to status,
                        "checkInPhotoId" to photoId,
                        "manualCorrection" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    eventRef,
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "employeeEmail" to employee.email.lowercase(Locale.US),
                        "date" to dateStr,
                        "eventType" to "IN",
                        "verificationStatus" to verificationStatus,
                        "confidenceScore" to confidenceScore.coerceIn(0.0, 1.0),
                        "deviceId" to deviceId,
                        "photoId" to photoId,
                        "timestamp" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()

                Result.success(
                    ScanSuccessResult(
                        eventId = eventId,
                        employee = employee,
                        eventType = "IN",
                        formattedTime = formattedClock,
                        checkInTime = formattedClock,
                        checkOutTime = "",
                        attendanceStatus = status,
                        workingMinutes = 0L,
                        expectedWorkingMinutes = pendingCalc.expectedWorkingMinutes,
                        overtimeMinutes = 0L,
                        shortMinutes = 0L,
                        lateMinutes = pendingCalc.lateMinutes,
                        queuedOffline = false,
                        evidencePhotoBase64 = evidencePhotoBase64
                    )
                )
            } else {
                if (existing.checkOutMillis > 0L || existing.status == AttendanceStatus.PRESENT.name) {
                    return Result.failure(
                        IllegalStateException(
                            "Duplicate Attendance: ${employee.fullName} has already completed Check-In and Check-Out today."
                        )
                    )
                }
                val elapsedMs = nowMillis - existing.checkInMillis
                if (elapsedMs < 120_000L) {
                    return Result.failure(
                        IllegalStateException(
                            "Duplicate Attendance: ${employee.fullName} just checked in at ${existing.checkInTime}."
                        )
                    )
                }

                val finalizedCalc = AttendanceRulesEngine.calculateDailyHours(
                    checkInMillis = existing.checkInMillis,
                    checkOutMillis = nowMillis,
                    dateStr = dateStr,
                    employeeSchedule = resolvedSchedule,
                    companySettings = settings
                )

                // Single atomic Firestore batch write reduces 3 sequential RTTs to 1 fast round trip
                val batch = db.batch()
                batch.set(
                    photoRef,
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "employeeEmail" to employee.email.lowercase(Locale.US),
                        "date" to dateStr,
                        "eventType" to "OUT",
                        "photoBase64" to evidencePhotoBase64,
                        "verificationStatus" to verificationStatus,
                        "deviceId" to deviceId,
                        "timestamp" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    attRef,
                    mapOf(
                        "checkOutTime" to formattedClock,
                        "checkOutMillis" to nowMillis,
                        "workingMinutes" to finalizedCalc.actualWorkingMinutes,
                        "expectedWorkingMinutes" to finalizedCalc.expectedWorkingMinutes,
                        "actualWorkingMinutes" to finalizedCalc.actualWorkingMinutes,
                        "overtimeMinutes" to finalizedCalc.overtimeMinutes,
                        "shortMinutes" to finalizedCalc.shortMinutes,
                        "breakDurationMinutes" to finalizedCalc.breakDurationMinutes,
                        "calculationStatus" to finalizedCalc.calculationStatus,
                        "status" to AttendanceStatus.PRESENT.name,
                        "earlyDepartureMinutes" to finalizedCalc.earlyDepartureMinutes,
                        "checkOutPhotoId" to photoId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    eventRef,
                    mapOf(
                        "employeeId" to employee.employeeId,
                        "employeeName" to employee.fullName,
                        "employeeEmail" to employee.email.lowercase(Locale.US),
                        "date" to dateStr,
                        "eventType" to "OUT",
                        "verificationStatus" to verificationStatus,
                        "confidenceScore" to confidenceScore.coerceIn(0.0, 1.0),
                        "deviceId" to deviceId,
                        "photoId" to photoId,
                        "timestamp" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()

                Result.success(
                    ScanSuccessResult(
                        eventId = eventId,
                        employee = employee,
                        eventType = "OUT",
                        formattedTime = formattedClock,
                        checkInTime = existing.checkInTime,
                        checkOutTime = formattedClock,
                        attendanceStatus = AttendanceStatus.PRESENT.name,
                        workingMinutes = finalizedCalc.actualWorkingMinutes,
                        expectedWorkingMinutes = finalizedCalc.expectedWorkingMinutes,
                        overtimeMinutes = finalizedCalc.overtimeMinutes,
                        shortMinutes = finalizedCalc.shortMinutes,
                        lateMinutes = existing.lateMinutes,
                        queuedOffline = false,
                        evidencePhotoBase64 = evidencePhotoBase64
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncPendingOfflineEvents(
        settings: CompanySettings,
        schedulesByEmployeeId: Map<String, EmployeeSchedule> = emptyMap()
    ): Int {
        if (!networkMonitor.isCurrentlyOnline()) return 0
        if (auth.currentUser == null) return 0
        var syncedCount = 0
        val pending = pendingDao.getAllPending()
        for (item in pending) {
            val emp = Employee(
                employeeId = item.employeeId,
                fullName = item.employeeName,
                email = item.employeeEmail,
                status = EmploymentStatus.ACTIVE.name,
                faceEnrolled = true
            )
            val result = commitAttendanceOnline(
                employee = emp,
                dateStr = item.date,
                nowMillis = item.capturedMillis,
                formattedClock = item.formattedClock,
                evidencePhotoBase64 = item.photoBase64,
                confidenceScore = item.confidenceScore,
                deviceId = item.deviceId,
                verificationStatus = "QUEUED_SYNC",
                settings = settings,
                employeeSchedule = schedulesByEmployeeId[item.employeeId]
            )
            if (result.isSuccess || result.exceptionOrNull()?.message?.startsWith("Duplicate Attendance") == true) {
                pendingDao.deleteByKey(item.idempotencyKey)
                if (result.isSuccess) syncedCount++
            }
        }
        return syncedCount
    }

    // -------------------------------------------------------------------------
    // Admin Manual Attendance Correction (Mandatory Reason + Immutable Audit Log)
    // -------------------------------------------------------------------------
    suspend fun manualCorrectAttendance(
        employee: Employee,
        dateStr: String,
        checkInTime: String,
        checkInMillis: Long,
        checkOutTime: String?,
        checkOutMillis: Long,
        status: AttendanceStatus,
        reason: String,
        settings: CompanySettings,
        employeeSchedule: EmployeeSchedule? = null
    ): Result<Unit> {
        val attendanceId = "${employee.employeeId}_$dateStr"
        val path = "attendance/$attendanceId"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()
            val cleanReason = reason.trim()
            require(cleanReason.length >= 3) { "Please provide a clear reason (at least 3 characters)." }

            val resolvedSchedule = employeeSchedule ?: try {
                val sSnap = db.collection("employee_schedules").document(employee.employeeId).get().await()
                sSnap.safeToObject(EmployeeSchedule::class.java)
            } catch (_: Exception) {
                null
            }

            val calc = AttendanceRulesEngine.calculateDailyHours(
                checkInMillis = checkInMillis,
                checkOutMillis = checkOutMillis,
                dateStr = dateStr,
                employeeSchedule = resolvedSchedule,
                companySettings = settings
            )

            val attRef = db.collection("attendance").document(attendanceId)
            val snap = attRef.get().await()
            val prevSummary = if (snap.exists()) {
                "Status=${snap.getString("status")}, In=${snap.getString("checkInTime")}, Out=${snap.getString("checkOutTime") ?: "--"}"
            } else {
                "NONE"
            }

            if (snap.exists()) {
                val updates = mutableMapOf<String, Any?>(
                    "employeeName" to employee.fullName,
                    "employeeEmail" to employee.email.lowercase(Locale.US),
                    "checkInTime" to checkInTime,
                    "checkInMillis" to checkInMillis,
                    "checkOutTime" to checkOutTime?.takeIf { it.isNotBlank() },
                    "checkOutMillis" to checkOutMillis,
                    "workingMinutes" to calc.actualWorkingMinutes,
                    "expectedWorkingMinutes" to calc.expectedWorkingMinutes,
                    "actualWorkingMinutes" to calc.actualWorkingMinutes,
                    "overtimeMinutes" to calc.overtimeMinutes,
                    "shortMinutes" to calc.shortMinutes,
                    "breakDurationMinutes" to calc.breakDurationMinutes,
                    "calculationStatus" to calc.calculationStatus,
                    "lateMinutes" to calc.lateMinutes,
                    "earlyDepartureMinutes" to calc.earlyDepartureMinutes,
                    "status" to status.name,
                    "manualCorrection" to true,
                    "lastCorrectionReason" to cleanReason,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                attRef.update(updates).await()
            } else {
                val payload = mutableMapOf<String, Any?>(
                    "employeeId" to employee.employeeId,
                    "employeeName" to employee.fullName,
                    "employeeEmail" to employee.email.lowercase(Locale.US),
                    "date" to dateStr,
                    "checkInTime" to checkInTime,
                    "checkInMillis" to checkInMillis,
                    "checkOutTime" to checkOutTime?.takeIf { it.isNotBlank() },
                    "checkOutMillis" to checkOutMillis,
                    "workingMinutes" to calc.actualWorkingMinutes,
                    "expectedWorkingMinutes" to calc.expectedWorkingMinutes,
                    "actualWorkingMinutes" to calc.actualWorkingMinutes,
                    "overtimeMinutes" to calc.overtimeMinutes,
                    "shortMinutes" to calc.shortMinutes,
                    "breakDurationMinutes" to calc.breakDurationMinutes,
                    "calculationStatus" to calc.calculationStatus,
                    "lateMinutes" to calc.lateMinutes,
                    "earlyDepartureMinutes" to calc.earlyDepartureMinutes,
                    "status" to status.name,
                    "manualCorrection" to true,
                    "lastCorrectionReason" to cleanReason,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                attRef.set(payload).await()
            }

            val eventId = "EV_MAN_${employee.employeeId}_${dateStr}_${UUID.randomUUID().toString().take(8)}"
            db.collection("attendance_events").document(eventId).set(
                mapOf(
                    "employeeId" to employee.employeeId,
                    "employeeName" to employee.fullName,
                    "employeeEmail" to employee.email.lowercase(Locale.US),
                    "date" to dateStr,
                    "eventType" to "MANUAL_CORRECTION",
                    "verificationStatus" to "MANUAL_ADMIN",
                    "confidenceScore" to 1.0,
                    "deviceId" to devicePreferences.getOrCreateDeviceId(),
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "MANUAL_ATTENDANCE_CORRECTION",
                employeeId = employee.employeeId,
                targetDate = dateStr,
                previousValue = prevSummary,
                newValue = "Status=${status.name}, In=$checkInTime, Out=${checkOutTime ?: "--"}, Actual=${calc.actualWorkingMinutes}m, OT=${calc.overtimeMinutes}m, Short=${calc.shortMinutes}m",
                reason = cleanReason
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Admin Company Settings
    // -------------------------------------------------------------------------
    suspend fun saveCompanySettings(
        settings: CompanySettings,
        previousSettings: CompanySettings? = null
    ): Result<Unit> {
        val path = "settings/company"
        return try {
            val uid = requireUserId()
            val adminEmail = requireUserEmail()

            val sanitizedVoiceType = when (settings.voiceType) {
                "FEMALE_IN", "MALE_IN", "SYSTEM_DEFAULT" -> settings.voiceType
                else -> "FEMALE_IN"
            }
            val sanitizedVoiceName = settings.selectedVoiceName.trim().take(128)
            val sanitizedPreferredLanguage = com.example.domain.VoiceSelectionPolicy.sanitizeLanguage(settings.preferredLanguage)
            val sanitizedRate = settings.speakingRate.coerceIn(0.7, 1.4)
            val sanitizedPitch = settings.voicePitch.coerceIn(0.75, 1.25)
            val sanitizedTemplates = settings.greetingTemplates
                .filterKeys { it == "checkIn" || it == "checkOut" }
                .mapValues { (_, v) -> v.trim().take(260) }
                .filterValues { it.isNotBlank() }

            val sanitizedThreshold = settings.faceMatchThreshold.coerceIn(
                com.example.domain.LocalFaceMatcher.MIN_CONFIGURABLE_THRESHOLD.toDouble(),
                com.example.domain.LocalFaceMatcher.MAX_CONFIGURABLE_THRESHOLD.toDouble()
            )
            val payload = mapOf(
                "companyName" to RoleConfig.normalizeCompanyName(settings.companyName),
                "expectedCheckIn" to settings.expectedCheckIn,
                "expectedCheckOut" to settings.expectedCheckOut,
                "expectedWorkingMinutes" to settings.expectedWorkingMinutes.coerceIn(60L, 1440L),
                "defaultBreakMinutes" to settings.defaultBreakMinutes.coerceIn(0L, 480L),
                "gracePeriodMinutes" to settings.gracePeriodMinutes.coerceIn(0L, 180L),
                "weeklyHolidays" to settings.weeklyHolidays.take(7),
                "dayClosingTime" to settings.dayClosingTime,
                "timezone" to settings.timezone.ifBlank { AttendanceRulesEngine.IST_ZONE_ID },
                "photoRetentionDays" to settings.photoRetentionDays.coerceIn(7L, 1095L),
                "faceMatchThreshold" to sanitizedThreshold,
                "voiceEnabled" to settings.voiceEnabled,
                "checkInGreetingEnabled" to settings.checkInGreetingEnabled,
                "checkOutGreetingEnabled" to settings.checkOutGreetingEnabled,
                "voiceType" to sanitizedVoiceType,
                "selectedVoiceName" to sanitizedVoiceName,
                "preferredLanguage" to sanitizedPreferredLanguage,
                "speakingRate" to sanitizedRate,
                "voicePitch" to sanitizedPitch,
                "voiceVolume" to settings.voiceVolume.coerceIn(0.0, 1.0),
                "greetingTemplates" to sanitizedTemplates,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("settings").document("company").set(payload).await()

            writeAuditLogInternal(
                adminUid = uid,
                adminEmail = adminEmail,
                action = "ATTENDANCE_RULES_UPDATED",
                employeeId = "SYSTEM",
                targetDate = null,
                previousValue = previousSettings?.let { "${it.expectedCheckIn}-${it.expectedCheckOut}, break ${it.defaultBreakMinutes}m, grace ${it.gracePeriodMinutes}m" },
                newValue = "${settings.expectedCheckIn}-${settings.expectedCheckOut}, break ${settings.defaultBreakMinutes}m, grace ${settings.gracePeriodMinutes}m, matchThreshold=%.2f".format(Locale.US, sanitizedThreshold),
                reason = "Updated default attendance rules (${settings.expectedCheckIn}-${settings.expectedCheckOut}), holidays ${settings.weeklyHolidays.joinToString()}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Defensive Field-by-Field Firestore Parsers (Immune to null/missing/legacy fields)
    // -------------------------------------------------------------------------
    private fun DocumentSnapshot.safeLong(field: String, default: Long): Long =
        (get(field) as? Number)?.toLong() ?: default

    private fun DocumentSnapshot.safeInt(field: String, default: Int): Int =
        (get(field) as? Number)?.toInt() ?: default

    private fun DocumentSnapshot.safeDouble(field: String, default: Double): Double =
        (get(field) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: default

    private fun DocumentSnapshot.safeBool(field: String, default: Boolean): Boolean =
        (get(field) as? Boolean) ?: default

    private fun DocumentSnapshot.safeString(field: String, default: String): String =
        (get(field) as? String)?.takeIf { it.isNotBlank() } ?: default

    private fun parseSafeCompanySettings(snap: DocumentSnapshot): CompanySettings {
        if (!snap.exists()) return CompanySettings()
        val rawHolidays = (snap.get("weeklyHolidays") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() }
            ?: listOf("SUNDAY")
        val rawTemplates = (snap.get("greetingTemplates") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) ->
                val ks = k as? String
                val vs = v as? String
                if (!ks.isNullOrBlank() && vs != null) ks to vs else null
            }
            ?.toMap()
            ?: emptyMap()
        return CompanySettings(
            docId = snap.id,
            companyName = RoleConfig.normalizeCompanyName(snap.safeString("companyName", RoleConfig.OFFICIAL_BRAND_NAME)),
            expectedCheckIn = snap.safeString("expectedCheckIn", "09:30"),
            expectedCheckOut = snap.safeString("expectedCheckOut", "18:30"),
            expectedWorkingMinutes = snap.safeLong("expectedWorkingMinutes", 480L).coerceIn(60L, 1440L),
            defaultBreakMinutes = snap.safeLong("defaultBreakMinutes", 60L).coerceIn(0L, 480L),
            gracePeriodMinutes = snap.safeLong("gracePeriodMinutes", 15L).coerceIn(0L, 180L),
            weeklyHolidays = rawHolidays,
            dayClosingTime = snap.safeString("dayClosingTime", "23:00"),
            timezone = snap.safeString("timezone", AttendanceRulesEngine.IST_ZONE_ID),
            photoRetentionDays = snap.safeLong("photoRetentionDays", 180L).coerceIn(7L, 1095L),
            faceMatchThreshold = snap.safeDouble("faceMatchThreshold", 0.62).coerceIn(0.55, 0.80),
            voiceEnabled = snap.safeBool("voiceEnabled", true),
            checkInGreetingEnabled = snap.safeBool("checkInGreetingEnabled", true),
            checkOutGreetingEnabled = snap.safeBool("checkOutGreetingEnabled", true),
            voiceType = snap.safeString("voiceType", "FEMALE_IN"),
            selectedVoiceName = (snap.get("selectedVoiceName") as? String)?.trim()?.take(128).orEmpty(),
            preferredLanguage = com.example.domain.VoiceSelectionPolicy.sanitizeLanguage(snap.get("preferredLanguage") as? String),
            speakingRate = snap.safeDouble("speakingRate", 0.95).coerceIn(0.7, 1.4),
            voicePitch = snap.safeDouble("voicePitch", 1.0).coerceIn(0.75, 1.25),
            voiceVolume = snap.safeDouble("voiceVolume", 1.0).coerceIn(0.0, 1.0),
            greetingTemplates = rawTemplates,
            updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private fun parseSafeKioskSecurity(snap: DocumentSnapshot): KioskSecuritySettings {
        if (!snap.exists()) return KioskSecuritySettings()
        return KioskSecuritySettings(
            docId = snap.id,
            kioskPasswordHash = (snap.get("kioskPasswordHash") as? String).orEmpty(),
            kioskPasswordSalt = (snap.get("kioskPasswordSalt") as? String).orEmpty(),
            passwordIterations = snap.safeInt("passwordIterations", KioskPasswordHasher.DEFAULT_ITERATIONS),
            passwordConfigured = snap.safeBool("passwordConfigured", false),
            kioskStatus = snap.safeString("kioskStatus", "ACTIVE"),
            updatedBy = (snap.get("updatedBy") as? String).orEmpty(),
            passwordUpdatedAt = snap.getTimestamp("passwordUpdatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private fun parseSafeRecognitionMetrics(snap: DocumentSnapshot): RecognitionPerformanceMetrics {
        if (!snap.exists()) return RecognitionPerformanceMetrics()
        return RecognitionPerformanceMetrics(
            docId = snap.id,
            cameraInitMs = snap.safeLong("cameraInitMs", 0L),
            faceDetectionMs = snap.safeLong("faceDetectionMs", 0L),
            faceAlignmentMs = snap.safeLong("faceAlignmentMs", 0L),
            facePreprocessingMs = snap.safeLong("facePreprocessingMs", 0L),
            embeddingInferenceMs = snap.safeLong("embeddingInferenceMs", 0L),
            descriptorGenerationMs = snap.safeLong("descriptorGenerationMs", 0L),
            referenceLookupMs = snap.safeLong("referenceLookupMs", 0L),
            faceMatchingMs = snap.safeLong("faceMatchingMs", 0L),
            livenessVerificationMs = snap.safeLong("livenessVerificationMs", 0L),
            attendanceCommitMs = snap.safeLong("attendanceCommitMs", 0L),
            totalVerificationMs = snap.safeLong("totalVerificationMs", 0L),
            averageVerificationMs = snap.safeLong("averageVerificationMs", 0L),
            totalVerifiedScans = snap.safeLong("totalVerifiedScans", 0L),
            failedRecognitionCount = snap.safeLong("failedRecognitionCount", 0L),
            cachedIndexSize = snap.safeInt("cachedIndexSize", 0),
            cacheHit = snap.safeBool("cacheHit", false),
            lastModelUsed = (snap.get("lastModelUsed") as? String).orEmpty(),
            embeddingDimensions = snap.safeInt("embeddingDimensions", 0),
            embeddingValid = snap.safeBool("embeddingValid", false),
            embeddingNormalized = snap.safeBool("embeddingNormalized", false),
            lastSimilarityScore = snap.safeDouble("lastSimilarityScore", 0.0),
            lastSecondBestScore = snap.safeDouble("lastSecondBestScore", 0.0),
            lastMatchingThreshold = snap.safeDouble("lastMatchingThreshold", 0.62),
            lastMatchSucceeded = snap.safeBool("lastMatchSucceeded", false),
            lastFailureReason = (snap.get("lastFailureReason") as? String).orEmpty(),
            updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private fun parseSafeFaceEnrollment(snap: DocumentSnapshot): FaceEnrollment? {
        if (!snap.exists()) return null
        val empId = snap.safeString("employeeId", snap.id)
        val rawVec = (snap.get("localEmbedding") as? List<*>)
            ?.mapNotNull { (it as? Number)?.toDouble() }
            ?: emptyList()
        return FaceEnrollment(
            docId = snap.id,
            employeeId = empId,
            employeeName = (snap.get("employeeName") as? String).orEmpty(),
            referencePortraitBase64 = (snap.get("referencePortraitBase64") as? String).orEmpty(),
            localEmbedding = rawVec,
            embeddingModelVersion = (snap.get("embeddingModelVersion") as? String).orEmpty(),
            consentGiven = snap.safeBool("consentGiven", false),
            enrollmentStatus = snap.safeString("enrollmentStatus", "ENROLLED"),
            enrolledBy = (snap.get("enrolledBy") as? String).orEmpty(),
            lastVerificationStatus = snap.get("lastVerificationStatus") as? String,
            lastFailureReason = snap.get("lastFailureReason") as? String,
            lastVerifiedAt = snap.getTimestamp("lastVerifiedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            enrolledAt = snap.getTimestamp("enrolledAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            createdAt = snap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    private suspend fun writeAuditLogInternal(
        adminUid: String,
        adminEmail: String,
        action: String,
        employeeId: String,
        targetDate: String?,
        previousValue: String?,
        newValue: String?,
        reason: String
    ) {
        val logId = "LOG_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val payload = mutableMapOf<String, Any?>(
            "adminUid" to adminUid,
            "adminEmail" to adminEmail,
            "action" to action,
            "employeeId" to employeeId,
            "targetDate" to targetDate?.takeIf { it.length == 10 },
            "previousValue" to previousValue?.take(400),
            "newValue" to newValue?.take(400),
            "reason" to reason.take(300),
            "timestamp" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("audit_logs").document(logId).set(payload).await()
    }

    private fun <T : Any> DocumentSnapshot.safeToObject(clazz: Class<T>): T? {
        if (!exists()) return null
        return runCatching {
            toObject(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull()
    }

    private fun <T : Any> com.google.firebase.firestore.QuerySnapshot.safeToObjects(clazz: Class<T>): List<T> {
        return documents.mapNotNull { doc ->
            runCatching {
                doc.toObject(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        expectedUid: String,
        op: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
