package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ImageCompressionUtils
import com.example.core.friendlyFirestoreMessage
import com.example.data.local.KioskRateLimitState
import com.example.data.model.AttendanceRecord
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.EmploymentStatus
import com.example.data.model.FaceEnrollment
import com.example.data.model.FaceFailureReason
import com.example.data.model.KioskSecuritySettings
import com.example.data.model.ScanSuccessResult
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.KioskPasswordCheckResult
import com.example.domain.AttendanceRulesEngine
import com.example.domain.FaceVerificationService
import com.example.domain.LocalFaceValidationException
import com.example.ui.camera.LiveCaptureMetrics
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

sealed interface KioskScanState {
    data object Ready : KioskScanState
    data class Verifying(
        val stageText: String = "Verifying Locally...",
        val isSlowNetwork: Boolean = false
    ) : KioskScanState
    data class Success(val result: ScanSuccessResult) : KioskScanState
    data class NotRecognized(val reason: String, val livePhotoBase64: String) : KioskScanState
    data class Error(val message: String) : KioskScanState
}

class KioskViewModel(
    private val repository: AttendanceRepository,
    private val faceVerificationService: FaceVerificationService? = repository.createFaceVerificationService()
) : ViewModel() {

    private val biometricIndexManager = repository.createBiometricIndexManager()

    private val _rosterSyncError = MutableStateFlow<String?>(null)
    val rosterSyncError: StateFlow<String?> = _rosterSyncError.asStateFlow()

    private val _cachedIndexSize = MutableStateFlow(0)
    val cachedIndexSize: StateFlow<Int> = _cachedIndexSize.asStateFlow()

    private val _legacyIncompatibleCount = MutableStateFlow(0)
    val legacyIncompatibleCount: StateFlow<Int> = _legacyIncompatibleCount.asStateFlow()

    private val _activeEngineLabel = MutableStateFlow("MobileFaceNet-192 (On-Device)")
    val activeEngineLabel: StateFlow<String> = _activeEngineLabel.asStateFlow()

    @Volatile
    private var lastCaptureMetrics = LiveCaptureMetrics()

    // SharingStarted.Eagerly guarantees Kiosk Firestore snapshot listeners warm up immediately
    val settings: StateFlow<CompanySettings> = repository.observeCompanySettings()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(CompanySettings())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CompanySettings())

    val kioskSecurity: StateFlow<KioskSecuritySettings> = repository.observeKioskSecuritySettings()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(KioskSecuritySettings())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, KioskSecuritySettings())

    private val employeesSnapshotLoaded = AtomicBoolean(false)
    private val enrollmentsSnapshotLoaded = AtomicBoolean(false)

    val employees: StateFlow<List<Employee>> = repository.observeAllEmployees()
        .onEach { employeesSnapshotLoaded.set(true) }
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            _rosterSyncError.value = friendlyFirestoreMessage(fs ?: error, "Unable to read employee roster.")
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val faceEnrollments: StateFlow<List<FaceEnrollment>> = repository.observeFaceEnrollments()
        .onEach { enrollmentsSnapshotLoaded.set(true) }
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            _rosterSyncError.value = friendlyFirestoreMessage(fs ?: error, "Unable to read face enrollments.")
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val schedulesByEmployeeId: StateFlow<Map<String, EmployeeSchedule>> = repository.observeAllEmployeeSchedules()
        .map { list -> list.associateBy { it.employeeId } }
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(emptyMap())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _currentDateStr = MutableStateFlow(AttendanceRulesEngine.todayDateString())

    @OptIn(ExperimentalCoroutinesApi::class)
    val todayAttendance: StateFlow<List<AttendanceRecord>> =
        _currentDateStr
            .flatMapLatest { dateStr ->
                repository.observeAttendanceByDate(dateStr)
                    .catch { error ->
                        val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                        if (fs == null && error is CancellationException) throw error
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isOnline: StateFlow<Boolean> = repository.observeOnline()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val pendingSyncCount: StateFlow<Int> = repository.observePendingQueueCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val kioskLocked: StateFlow<Boolean> = repository.observeKioskLocked()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val rateLimitState: StateFlow<KioskRateLimitState> = repository.observeKioskRateLimit()
        .stateIn(viewModelScope, SharingStarted.Eagerly, KioskRateLimitState())

    private val _scanState = MutableStateFlow<KioskScanState>(KioskScanState.Ready)
    val scanState: StateFlow<KioskScanState> = _scanState.asStateFlow()

    private val _resetTrigger = MutableStateFlow(0)
    val resetTrigger: StateFlow<Int> = _resetTrigger.asStateFlow()

    init {
        // 1. Pre-compile & warm up local MobileFaceNet LiteRT model ONCE on startup (0 Gemini API calls)
        viewModelScope.launch(Dispatchers.Default) {
            faceVerificationService?.let { svc ->
                _activeEngineLabel.value = svc.warmUpLocalModel()
            }
        }

        // 2. Hydrate AES-256-GCM encrypted local embedding index immediately for offline/instant startup
        viewModelScope.launch(Dispatchers.IO) {
            val warmedCount = biometricIndexManager?.warmupFromEncryptedCache() ?: 0
            if (warmedCount > 0) {
                _cachedIndexSize.value = warmedCount
            }
        }

        // 3. Keep local embedding index diff-synced ONLY after BOTH Firestore collections have emitted
        // (prevents early employees emission from wiping the encrypted local cache with an empty enrollments list)
        viewModelScope.launch(Dispatchers.Default) {
            combine(employees, faceEnrollments) { emps, faces -> emps to faces }
                .collectLatest { (emps, faces) ->
                    val mgr = biometricIndexManager ?: return@collectLatest
                    if (employeesSnapshotLoaded.get() && enrollmentsSnapshotLoaded.get()) {
                        val summary = mgr.syncFromRoster(emps, faces)
                        _cachedIndexSize.value = summary.activeLocalReadyCount
                        _legacyIncompatibleCount.value = summary.legacyIncompatibleCount
                    }
                }
        }

        // 4. Sync any queued offline attendance events when connectivity returns
        viewModelScope.launch {
            isOnline.collectLatest { online ->
                if (online) {
                    repository.syncPendingOfflineEvents(settings.value, schedulesByEmployeeId.value)
                }
            }
        }

        // 5. Keep todayAttendance automatically rolling over at midnight / timezone change
        viewModelScope.launch {
            while (true) {
                val today = AttendanceRulesEngine.todayDateString(settings.value)
                if (_currentDateStr.value != today) {
                    _currentDateStr.value = today
                }
                delay(60_000L)
            }
        }
    }

    fun onCaptureMetricsReported(metrics: LiveCaptureMetrics) {
        lastCaptureMetrics = metrics
    }

    fun onLiveLivenessCaptured(liveBitmap: Bitmap) {
        onLiveLivenessBurstCaptured(listOf(liveBitmap))
    }

    fun onLiveLivenessBurstCaptured(liveFrames: List<Bitmap>) {
        if (_scanState.value is KioskScanState.Verifying) return
        val validFrames = liveFrames.filter { !it.isRecycled && it.width > 0 && it.height > 0 }
        if (validFrames.isEmpty()) return
        val primaryEvidenceFrame = validFrames.last()

        viewModelScope.launch {
            val scanStartMs = SystemClock.elapsedRealtime()
            val captureMetrics = lastCaptureMetrics
            val configuredThreshold = com.example.domain.LocalFaceMatcher.sanitizeThreshold(
                settings.value.faceMatchThreshold.toFloat()
            )
            _scanState.value = KioskScanState.Verifying(stageText = "Verifying Locally...", isSlowNetwork = false)

            val slowNetworkJob = launch {
                delay(4000L)
                val current = _scanState.value
                if (current is KioskScanState.Verifying) {
                    _scanState.value = current.copy(
                        stageText = "Saving attendance record...",
                        isSlowNetwork = true
                    )
                }
            }

            try {
                kotlinx.coroutines.withTimeout(15_000L) {
                    // Compress attendance evidence photo in parallel with local MobileFaceNet burst inference
                    val evidenceDeferred = async(Dispatchers.Default) {
                        ImageCompressionUtils.bitmapToCompressedBase64(primaryEvidenceFrame, 360, 72)
                    }

                    // Stage: Local Biometric Reference Lookup (Fast Cached Path vs Online Cold-Start Fallback)
                    val lookupStartMs = SystemClock.elapsedRealtime()
                    var rosterEmployees = employees.value
                    var rosterEnrollments = faceEnrollments.value
                    var rosterSchedules = schedulesByEmployeeId.value
                    val indexMgr = biometricIndexManager

                    var cacheHit = indexMgr != null && indexMgr.size > 0
                    if (!cacheHit && isOnline.value) {
                        val freshResult = repository.fetchFreshKioskRoster()
                        freshResult.fold(
                            onSuccess = { fresh ->
                                _rosterSyncError.value = null
                                if (fresh.employees.isNotEmpty() || fresh.enrollments.isNotEmpty()) {
                                    rosterEmployees = fresh.employees
                                    rosterEnrollments = fresh.enrollments
                                    rosterSchedules = fresh.schedulesByEmployeeId
                                    if (indexMgr != null) {
                                        val summary = indexMgr.syncFromRoster(rosterEmployees, rosterEnrollments)
                                        _cachedIndexSize.value = summary.activeLocalReadyCount
                                        _legacyIncompatibleCount.value = summary.legacyIncompatibleCount
                                    }
                                }
                            },
                            onFailure = { err ->
                                val fs = generateSequence(err) { it.cause }
                                    .filterIsInstance<FirebaseFirestoreException>()
                                    .firstOrNull()
                                if (fs?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                                    _scanState.value = KioskScanState.Error(
                                        "${FaceFailureReason.DATABASE_PERMISSION_DENIED.label}: Verify this device is signed in with the authorized Office Kiosk account."
                                    )
                                    return@withTimeout
                                }
                            }
                        )
                    } else if (indexMgr != null && indexMgr.size == 0 && rosterEnrollments.isNotEmpty()) {
                        val summary = indexMgr.syncFromRoster(rosterEmployees, rosterEnrollments)
                        _cachedIndexSize.value = summary.activeLocalReadyCount
                        _legacyIncompatibleCount.value = summary.legacyIncompatibleCount
                        cacheHit = false
                    }
                    var referenceLookupMs = (SystemClock.elapsedRealtime() - lookupStartMs).coerceAtLeast(1L)

                    var employeeById = rosterEmployees.associateBy { it.employeeId }
                    var activeCount = indexMgr?.size ?: 0
                    val legacyCount = indexMgr?.legacyIncompatibleCount ?: _legacyIncompatibleCount.value

                    if (indexMgr == null || activeCount == 0) {
                        val diagnosticMessage = when {
                            legacyCount > 0 ->
                                "Local AI Re-Enrollment Required: $legacyCount existing employee face enrollment(s) use the legacy format and must be re-enrolled by Admin to generate local MobileFaceNet embeddings."
                            rosterEmployees.isEmpty() ->
                                "${FaceFailureReason.NO_ENROLLMENT_RECORD.label}: No employees found in the local cache or database yet."
                            rosterEnrollments.isEmpty() ->
                                "${FaceFailureReason.NO_ENROLLMENT_RECORD.label}: No employees have completed face enrollment yet. Ask Admin to enroll faces first."
                            rosterEnrollments.all { !it.isStatusActive } ->
                                "${FaceFailureReason.ENROLLMENT_INACTIVE.label}: All enrolled face profiles are currently disabled."
                            else ->
                                "${FaceFailureReason.EMPLOYEE_INACTIVE.label}: Enrolled employee accounts are currently marked inactive."
                        }
                        _scanState.value = KioskScanState.Error(diagnosticMessage)
                        return@withTimeout
                    }

                    val verifier = faceVerificationService
                    if (verifier == null) {
                        _scanState.value = KioskScanState.Error("Local MobileFaceNet verification engine is unavailable on this device.")
                        return@withTimeout
                    }

                    // Stage: 100% On-Device Shared Alignment + MobileFaceNet 192-D Burst Embedding + Cosine Matching
                    val aiResult = verifier.identifyEmployeeBurstFast(
                        liveFrames = validFrames,
                        indexManager = indexMgr,
                        threshold = configuredThreshold
                    )
                    val evidenceBase64 = evidenceDeferred.await()

                    aiResult.fold(
                        onSuccess = { initialOutcome ->
                            var outcome = initialOutcome

                            // If cached lookup missed while online, fetch latest Firestore enrollments ONCE
                            // and re-match the already-extracted live embedding (<1ms, zero extra inference!)
                            if (!outcome.matched && cacheHit && isOnline.value) {
                                val refreshStart = SystemClock.elapsedRealtime()
                                val freshResult = repository.fetchFreshKioskRoster()
                                freshResult.onSuccess { fresh ->
                                    if (fresh.employees.isNotEmpty() || fresh.enrollments.isNotEmpty()) {
                                        rosterEmployees = fresh.employees
                                        rosterEnrollments = fresh.enrollments
                                        rosterSchedules = fresh.schedulesByEmployeeId
                                        employeeById = rosterEmployees.associateBy { it.employeeId }
                                        val summary = indexMgr.syncFromRoster(rosterEmployees, rosterEnrollments)
                                        _cachedIndexSize.value = summary.activeLocalReadyCount
                                        _legacyIncompatibleCount.value = summary.legacyIncompatibleCount
                                        activeCount = summary.activeLocalReadyCount
                                        if (summary.changed) {
                                            cacheHit = false
                                            outcome = verifier.rematchExistingEmbedding(
                                                previousOutcome = outcome,
                                                freshCandidates = indexMgr.snapshotCandidates()
                                            )
                                        }
                                    }
                                }
                                referenceLookupMs += (SystemClock.elapsedRealtime() - refreshStart).coerceAtLeast(1L)
                            }

                            val matchedId = outcome.matchedEmployeeId
                            val matchedEmp = if (matchedId != null) {
                                employeeById[matchedId] ?: indexMgr.getCandidate(matchedId)?.let { cached ->
                                    Employee(
                                        employeeId = cached.employeeId,
                                        fullName = cached.employeeName,
                                        email = cached.employeeEmail,
                                        status = EmploymentStatus.ACTIVE.name,
                                        faceEnrolled = true
                                    )
                                }
                            } else {
                                null
                            }

                            if (!outcome.matched || matchedEmp == null) {
                                val totalMs = (SystemClock.elapsedRealtime() - scanStartMs).coerceAtLeast(1L)
                                val failureDetail = "${FaceFailureReason.FACE_MATCH_FAILED.label}: ${outcome.reason.ifBlank { "Please try again in clear lighting." }}"
                                publishMetricsAsync(
                                    captureMetrics = captureMetrics,
                                    faceDetectionMs = maxOf(captureMetrics.faceDetectionMs, outcome.detectionMs),
                                    faceAlignmentMs = outcome.alignmentMs,
                                    facePreprocessingMs = outcome.preprocessingMs,
                                    embeddingInferenceMs = outcome.inferenceMs,
                                    descriptorMs = outcome.descriptorMs,
                                    referenceLookupMs = referenceLookupMs,
                                    matchingMs = outcome.matchingMs,
                                    commitMs = 0L,
                                    totalMs = totalMs,
                                    verified = false,
                                    indexSize = activeCount,
                                    cacheHit = cacheHit,
                                    modelUsed = outcome.modelUsed,
                                    embeddingDimensions = outcome.embeddingDimensions,
                                    embeddingValid = outcome.embeddingValid,
                                    embeddingNormalized = outcome.embeddingNormalized,
                                    similarityScore = outcome.bestScore.toDouble(),
                                    secondBestScore = outcome.secondBestScore.toDouble(),
                                    matchingThreshold = outcome.thresholdUsed.toDouble(),
                                    failureReason = failureDetail
                                )
                                _scanState.value = KioskScanState.NotRecognized(
                                    reason = failureDetail,
                                    livePhotoBase64 = evidenceBase64
                                )
                                return@fold
                            }

                            if (!matchedEmp.active) {
                                viewModelScope.launch(Dispatchers.IO) {
                                    repository.recordFaceVerificationDiagnostic(
                                        matchedEmp.employeeId,
                                        verified = false,
                                        failureReason = FaceFailureReason.EMPLOYEE_INACTIVE
                                    )
                                }
                                _scanState.value = KioskScanState.Error(
                                    "${FaceFailureReason.EMPLOYEE_INACTIVE.label}: ${matchedEmp.fullName}'s profile is currently inactive."
                                )
                                return@fold
                            }

                            _scanState.value = KioskScanState.Verifying(
                                stageText = "Face Verified Locally!",
                                isSlowNetwork = false
                            )

                            // Stage: Atomic Single-Batch Attendance Commit (or encrypted offline queue if offline)
                            val commitStartMs = SystemClock.elapsedRealtime()
                            val recordRes = repository.recordVerifiedAttendance(
                                employee = matchedEmp,
                                evidencePhotoBase64 = evidenceBase64,
                                confidenceScore = outcome.confidence,
                                settings = settings.value,
                                employeeSchedule = rosterSchedules[matchedEmp.employeeId]
                            )
                            val commitMs = (SystemClock.elapsedRealtime() - commitStartMs).coerceAtLeast(1L)
                            val totalVerificationMs = (SystemClock.elapsedRealtime() - scanStartMs).coerceAtLeast(1L)

                            recordRes.fold(
                                onSuccess = { success ->
                                    _scanState.value = KioskScanState.Success(
                                        success.copy(verificationDurationMs = totalVerificationMs)
                                    )
                                    viewModelScope.launch(Dispatchers.IO) {
                                        repository.recordFaceVerificationDiagnostic(
                                            matchedEmp.employeeId,
                                            verified = true,
                                            failureReason = FaceFailureReason.NONE
                                        )
                                    }
                                    publishMetricsAsync(
                                        captureMetrics = captureMetrics,
                                        faceDetectionMs = maxOf(captureMetrics.faceDetectionMs, outcome.detectionMs),
                                        faceAlignmentMs = outcome.alignmentMs,
                                        facePreprocessingMs = outcome.preprocessingMs,
                                        embeddingInferenceMs = outcome.inferenceMs,
                                        descriptorMs = outcome.descriptorMs,
                                        referenceLookupMs = referenceLookupMs,
                                        matchingMs = outcome.matchingMs,
                                        commitMs = commitMs,
                                        totalMs = totalVerificationMs,
                                        verified = true,
                                        indexSize = activeCount,
                                        cacheHit = cacheHit,
                                        modelUsed = outcome.modelUsed,
                                        embeddingDimensions = outcome.embeddingDimensions,
                                        embeddingValid = outcome.embeddingValid,
                                        embeddingNormalized = outcome.embeddingNormalized,
                                        similarityScore = outcome.bestScore.toDouble(),
                                        secondBestScore = outcome.secondBestScore.toDouble(),
                                        matchingThreshold = outcome.thresholdUsed.toDouble(),
                                        failureReason = ""
                                    )
                                },
                                onFailure = { err ->
                                    _scanState.value = KioskScanState.Error(
                                        err.message ?: friendlyFirestoreMessage(err, "Unable to record attendance.")
                                    )
                                }
                            )
                        },
                        onFailure = { err ->
                            val totalMs = (SystemClock.elapsedRealtime() - scanStartMs).coerceAtLeast(1L)
                            val reasonText = if (err is LocalFaceValidationException) {
                                "${err.failureReason.label}: ${err.message}"
                            } else {
                                err.localizedMessage ?: "Local face verification error"
                            }
                            publishMetricsAsync(
                                captureMetrics = captureMetrics,
                                faceDetectionMs = captureMetrics.faceDetectionMs,
                                faceAlignmentMs = 0L,
                                facePreprocessingMs = 0L,
                                embeddingInferenceMs = 0L,
                                descriptorMs = 0L,
                                referenceLookupMs = referenceLookupMs,
                                matchingMs = totalMs,
                                commitMs = 0L,
                                totalMs = totalMs,
                                verified = false,
                                indexSize = activeCount,
                                cacheHit = cacheHit,
                                modelUsed = _activeEngineLabel.value,
                                embeddingDimensions = 0,
                                embeddingValid = false,
                                embeddingNormalized = false,
                                similarityScore = 0.0,
                                secondBestScore = 0.0,
                                matchingThreshold = configuredThreshold.toDouble(),
                                failureReason = reasonText
                            )
                            if (err is LocalFaceValidationException) {
                                _scanState.value = KioskScanState.NotRecognized(
                                    reason = reasonText,
                                    livePhotoBase64 = evidenceBase64
                                )
                            } else {
                                _scanState.value = KioskScanState.Error(
                                    "Local Face Recognition Error: $reasonText"
                                )
                            }
                        }
                    )
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                _scanState.value = KioskScanState.Error(
                    "Verification timed out due to slow device/network response. Tap Try Again to scan cleanly."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _scanState.value = KioskScanState.Error(
                    "Unexpected Kiosk error: ${e.localizedMessage ?: "Please tap Try Again."}"
                )
            } finally {
                slowNetworkJob.cancel()
            }
        }
    }

    private fun publishMetricsAsync(
        captureMetrics: LiveCaptureMetrics,
        faceDetectionMs: Long,
        faceAlignmentMs: Long,
        facePreprocessingMs: Long,
        embeddingInferenceMs: Long,
        descriptorMs: Long,
        referenceLookupMs: Long,
        matchingMs: Long,
        commitMs: Long,
        totalMs: Long,
        verified: Boolean,
        indexSize: Int,
        cacheHit: Boolean,
        modelUsed: String,
        embeddingDimensions: Int,
        embeddingValid: Boolean,
        embeddingNormalized: Boolean,
        similarityScore: Double,
        secondBestScore: Double,
        matchingThreshold: Double,
        failureReason: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordRecognitionMetrics(
                cameraInitMs = captureMetrics.cameraInitMs,
                faceDetectionMs = faceDetectionMs,
                faceAlignmentMs = faceAlignmentMs,
                facePreprocessingMs = facePreprocessingMs,
                embeddingInferenceMs = embeddingInferenceMs,
                descriptorGenerationMs = descriptorMs,
                referenceLookupMs = referenceLookupMs,
                faceMatchingMs = matchingMs,
                livenessVerificationMs = captureMetrics.livenessVerificationMs,
                attendanceCommitMs = commitMs,
                totalVerificationMs = totalMs,
                verified = verified,
                cachedIndexSize = indexSize,
                cacheHit = cacheHit,
                lastModelUsed = modelUsed,
                embeddingDimensions = embeddingDimensions,
                embeddingValid = embeddingValid,
                embeddingNormalized = embeddingNormalized,
                lastSimilarityScore = similarityScore,
                lastSecondBestScore = secondBestScore,
                lastMatchingThreshold = matchingThreshold,
                lastFailureReason = failureReason
            )
        }
    }

    fun resetScanner() {
        _scanState.value = KioskScanState.Ready
        _resetTrigger.value = _resetTrigger.value + 1
    }

    fun lockKiosk() {
        viewModelScope.launch {
            repository.setKioskLocked(true)
        }
    }

    fun clearCachedBiometrics() {
        viewModelScope.launch(Dispatchers.IO) {
            biometricIndexManager?.clearAll()
            _cachedIndexSize.value = 0
            _legacyIncompatibleCount.value = 0
        }
    }

    suspend fun verifyKioskExitPassword(enteredPassword: String): KioskPasswordCheckResult {
        return repository.verifyKioskExitPassword(
            enteredPassword = enteredPassword,
            cachedSecurity = kioskSecurity.value,
            currentRateLimit = rateLimitState.value
        )
    }

    fun syncNow() {
        viewModelScope.launch {
            repository.syncPendingOfflineEvents(settings.value, schedulesByEmployeeId.value)
        }
    }
}
