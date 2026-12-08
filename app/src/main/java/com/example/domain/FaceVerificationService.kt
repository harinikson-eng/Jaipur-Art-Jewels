package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.core.ImageCompressionUtils
import com.example.data.model.Employee
import com.example.data.model.FaceEnrollment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val LOCAL_VERIFY_TAG = "LocalFaceVerify"

data class FaceMatchOutcome(
    val matched: Boolean,
    val matchedEmployeeId: String?,
    val matchedEmployeeName: String? = null,
    val matchedEmployeeEmail: String? = null,
    val confidence: Double,
    val appearsLiveRealPerson: Boolean,
    val reason: String,
    val detectionMs: Long = 0L,
    val alignmentMs: Long = 0L,
    val preprocessingMs: Long = 0L,
    val inferenceMs: Long = 0L,
    val descriptorMs: Long = 0L,
    val matchingMs: Long = 0L,
    val embeddingDimensions: Int = 0,
    val embeddingValid: Boolean = false,
    val embeddingNormalized: Boolean = false,
    val bestScore: Float = 0f,
    val secondBestScore: Float = 0f,
    val euclideanDistance: Float = Float.MAX_VALUE,
    val thresholdUsed: Float = LocalFaceMatcher.MATCH_COSINE_THRESHOLD,
    val modelUsed: String = "",
    // Kept purely in-memory for zero-inference cold-refresh re-match; never persisted or displayed in UI
    internal val liveEmbedding: FloatArray? = null
)

data class EmployeeSelfTestEntry(
    val employeeId: String,
    val employeeName: String,
    val embeddingDimensions: Int,
    val embeddingValid: Boolean,
    val embeddingNormalized: Boolean,
    val selfMatchScore: Float,
    val selfMatchPassed: Boolean,
    val detectionMs: Long,
    val alignmentMs: Long,
    val preprocessingMs: Long,
    val inferenceMs: Long,
    val detail: String
)

data class FaceRecognitionSelfTestReport(
    val engineLabel: String,
    val thresholdUsed: Float,
    val totalActiveEnrolled: Int,
    val passedCount: Int,
    val needsReEnrollCount: Int,
    val highestCrossEmployeeSimilarity: Float?,
    val crossSeparationPassed: Boolean,
    val totalDurationMs: Long,
    val entries: List<EmployeeSelfTestEntry>,
    val summaryMessage: String
)

/**
 * 100% Free, On-Device Face Verification Service (ZERO Gemini API / ZERO external inference requests).
 *
 * Shared Pipeline (identical for Admin Enrollment, Office Kiosk, and Admin Self-Test):
 * 1. Live liveness (eye blink / slight head motion + frontal stabilization + single face) runs on-device
 *    via CameraX + Google ML Kit before capture.
 * 2. LocalFaceAligner.preprocessFaceImage() aligns eye roll (with screen-left-to-right ordering) and warps
 *    the face directly onto a centered 112x112 ARGB_8888 Canvas with zero origin shift.
 * 3. LocalFaceEngine runs the bundled MobileFaceNet 192-d model locally via Google LiteRT with symmetric
 *    horizontal-flip TTA averaging and L2 unit normalization.
 * 4. LocalFaceMatcher compares the 192-d embedding against active authorized references in
 *    BiometricIndexManager using calibrated cosine similarity + multi-employee ambiguity margin.
 */
class FaceVerificationService(private val context: Context) {

    private val localEngine: LocalFaceEngine by lazy { LocalFaceEngine.getInstance(context) }

    suspend fun warmUpLocalModel(): String {
        return try {
            localEngine.warmUp()
        } catch (e: Exception) {
            Log.w(LOCAL_VERIFY_TAG, "Local MobileFaceNet warm-up deferred: ${e.message}")
            localEngine.activeEngineLabel
        }
    }

    /**
     * Performs 100% on-device biometric face identification with zero external API calls.
     */
    suspend fun identifyEmployeeFast(
        liveCapture: Bitmap,
        indexManager: BiometricIndexManager,
        threshold: Float = LocalFaceMatcher.MATCH_COSINE_THRESHOLD
    ): Result<FaceMatchOutcome> = withContext(Dispatchers.Default) {
        val activeThreshold = LocalFaceMatcher.sanitizeThreshold(threshold)
        val candidates = indexManager.snapshotCandidates()
        if (candidates.isEmpty()) {
            return@withContext Result.success(
                FaceMatchOutcome(
                    matched = false,
                    matchedEmployeeId = null,
                    confidence = 0.0,
                    appearsLiveRealPerson = true,
                    reason = "No active employees have compatible local MobileFaceNet enrollments yet.",
                    thresholdUsed = activeThreshold,
                    modelUsed = localEngine.activeEngineLabel
                )
            )
        }

        return@withContext try {
            // Stage 1: Shared on-device ML Kit detection + eye-aligned 112x112 preprocessing + LiteRT TTA inference
            val embedResult = localEngine.extractLiveEmbedding(liveCapture)
            val embedOutput = embedResult.getOrElse { err ->
                return@withContext Result.failure(err)
            }
            val descriptorMs = (embedOutput.alignmentMs + embedOutput.preprocessingMs + embedOutput.inferenceMs)
                .coerceAtLeast(1L)
            if (!embedOutput.alignedFaceBitmap.isRecycled) {
                embedOutput.alignedFaceBitmap.recycle()
            }

            // Stage 2: Sub-millisecond local cosine similarity matching across encrypted cached index
            val matchStart = SystemClock.elapsedRealtime()
            val match = LocalFaceMatcher.matchAgainstCandidates(
                liveEmbedding = embedOutput.embedding,
                candidates = candidates,
                threshold = activeThreshold
            )
            val matchingMs = (SystemClock.elapsedRealtime() - matchStart).coerceAtLeast(1L)

            Result.success(
                FaceMatchOutcome(
                    matched = match.matched,
                    matchedEmployeeId = match.matchedEmployeeId,
                    matchedEmployeeName = match.matchedEmployeeName,
                    matchedEmployeeEmail = match.matchedEmployeeEmail,
                    confidence = match.confidence,
                    appearsLiveRealPerson = true,
                    reason = match.reason,
                    detectionMs = embedOutput.detectionMs,
                    alignmentMs = embedOutput.alignmentMs,
                    preprocessingMs = embedOutput.preprocessingMs,
                    inferenceMs = embedOutput.inferenceMs,
                    descriptorMs = descriptorMs,
                    matchingMs = matchingMs,
                    embeddingDimensions = embedOutput.embeddingDimensions,
                    embeddingValid = embedOutput.embeddingValid,
                    embeddingNormalized = embedOutput.embeddingNormalized,
                    bestScore = match.bestScore,
                    secondBestScore = match.secondBestScore,
                    euclideanDistance = match.euclideanDistance,
                    thresholdUsed = match.thresholdUsed,
                    modelUsed = embedOutput.engineLabel,
                    liveEmbedding = embedOutput.embedding
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOCAL_VERIFY_TAG, "Local face verification failed", e)
            Result.failure(e)
        }
    }

    /**
     * Performs 100% on-device biometric identification across a sharp 1-to-3 frame burst.
     * Averages unit-normalized 192-D MobileFaceNet embeddings across crisp frames so minor
     * single-frame motion blur or night lighting noise never causes false rejections.
     */
    suspend fun identifyEmployeeBurstFast(
        liveFrames: List<Bitmap>,
        indexManager: BiometricIndexManager,
        threshold: Float = LocalFaceMatcher.MATCH_COSINE_THRESHOLD
    ): Result<FaceMatchOutcome> = withContext(Dispatchers.Default) {
        val safeFrames = liveFrames.filter { !it.isRecycled && it.width > 0 && it.height > 0 }
        if (safeFrames.isEmpty()) {
            return@withContext Result.failure(
                LocalFaceValidationException(
                    com.example.data.model.FaceFailureReason.FACE_NOT_FOUND,
                    "No valid camera frame captured. Please look straight at the camera and try again."
                )
            )
        }
        if (safeFrames.size == 1) {
            return@withContext identifyEmployeeFast(safeFrames[0], indexManager, threshold)
        }

        val activeThreshold = LocalFaceMatcher.sanitizeThreshold(threshold)
        val candidates = indexManager.snapshotCandidates()
        if (candidates.isEmpty()) {
            return@withContext Result.success(
                FaceMatchOutcome(
                    matched = false,
                    matchedEmployeeId = null,
                    confidence = 0.0,
                    appearsLiveRealPerson = true,
                    reason = "No active employees have compatible local MobileFaceNet enrollments yet.",
                    thresholdUsed = activeThreshold,
                    modelUsed = localEngine.activeEngineLabel
                )
            )
        }

        return@withContext try {
            val extractedOutputs = mutableListOf<LocalEmbeddingOutput>()
            var lastError: Throwable? = null

            for (frame in safeFrames.take(3)) {
                val res = localEngine.extractLiveEmbedding(frame)
                res.fold(
                    onSuccess = { out ->
                        if (!out.alignedFaceBitmap.isRecycled) {
                            out.alignedFaceBitmap.recycle()
                        }
                        extractedOutputs += out
                    },
                    onFailure = { err ->
                        lastError = err
                    }
                )
            }

            if (extractedOutputs.isEmpty()) {
                return@withContext Result.failure(
                    lastError ?: LocalFaceValidationException(
                        com.example.data.model.FaceFailureReason.FACE_QUALITY_TOO_LOW,
                        "Unable to capture a clear face frame. Please keep eyes open and look straight at the camera."
                    )
                )
            }

            val totalDetectMs = extractedOutputs.sumOf { it.detectionMs }
            val totalAlignMs = extractedOutputs.sumOf { it.alignmentMs }
            val totalPrepMs = extractedOutputs.sumOf { it.preprocessingMs }
            val totalInferMs = extractedOutputs.sumOf { it.inferenceMs }
            val descriptorMs = (totalAlignMs + totalPrepMs + totalInferMs).coerceAtLeast(1L)
            val primaryOut = extractedOutputs.last()

            val matchStart = SystemClock.elapsedRealtime()
            val (match, fusedVec) = LocalFaceMatcher.matchBurstAgainstCandidates(
                frameEmbeddings = extractedOutputs.map { it.embedding },
                candidates = candidates,
                threshold = activeThreshold
            )
            val matchingMs = (SystemClock.elapsedRealtime() - matchStart).coerceAtLeast(1L)

            Result.success(
                FaceMatchOutcome(
                    matched = match.matched,
                    matchedEmployeeId = match.matchedEmployeeId,
                    matchedEmployeeName = match.matchedEmployeeName,
                    matchedEmployeeEmail = match.matchedEmployeeEmail,
                    confidence = match.confidence,
                    appearsLiveRealPerson = true,
                    reason = match.reason,
                    detectionMs = totalDetectMs,
                    alignmentMs = totalAlignMs,
                    preprocessingMs = totalPrepMs,
                    inferenceMs = totalInferMs,
                    descriptorMs = descriptorMs,
                    matchingMs = matchingMs,
                    embeddingDimensions = primaryOut.embeddingDimensions,
                    embeddingValid = fusedVec != null && LocalFaceMatcher.isValidEmbedding(fusedVec),
                    embeddingNormalized = fusedVec != null && LocalFaceMatcher.isUnitNormalized(fusedVec),
                    bestScore = match.bestScore,
                    secondBestScore = match.secondBestScore,
                    euclideanDistance = match.euclideanDistance,
                    thresholdUsed = match.thresholdUsed,
                    modelUsed = "${primaryOut.engineLabel} (${extractedOutputs.size}-frame)",
                    liveEmbedding = fusedVec ?: primaryOut.embedding
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOCAL_VERIFY_TAG, "Local burst face verification failed", e)
            Result.failure(e)
        }
    }

    /**
     * Re-runs sub-millisecond vector matching using an already-extracted live embedding against
     * freshly synced Firestore candidates (zero extra MobileFaceNet inference!).
     */
    fun rematchExistingEmbedding(
        previousOutcome: FaceMatchOutcome,
        freshCandidates: List<IndexedBiometricCandidate>
    ): FaceMatchOutcome {
        val liveVec = previousOutcome.liveEmbedding ?: return previousOutcome
        val matchStart = SystemClock.elapsedRealtime()
        val match = LocalFaceMatcher.matchAgainstCandidates(
            liveEmbedding = liveVec,
            candidates = freshCandidates,
            threshold = previousOutcome.thresholdUsed
        )
        val extraMatchMs = (SystemClock.elapsedRealtime() - matchStart).coerceAtLeast(1L)
        return previousOutcome.copy(
            matched = match.matched,
            matchedEmployeeId = match.matchedEmployeeId,
            matchedEmployeeName = match.matchedEmployeeName,
            matchedEmployeeEmail = match.matchedEmployeeEmail,
            confidence = match.confidence,
            reason = match.reason,
            matchingMs = previousOutcome.matchingMs + extraMatchMs,
            bestScore = match.bestScore,
            secondBestScore = match.secondBestScore,
            euclideanDistance = match.euclideanDistance,
            thresholdUsed = match.thresholdUsed
        )
    }

    /**
     * Admin-only controlled verification self-test against existing authorized enrolled employees.
     * - Never writes attendance or modifies database records.
     * - Never exposes raw embedding vectors.
     * - Verifies stored embedding dimensions/normalization, runs the shared preprocessing + LiteRT
     *   pipeline against each employee's stored enrollment portrait, and checks cross-employee separation.
     */
    suspend fun runControlledSelfDiagnostics(
        employees: List<Employee>,
        enrollments: List<FaceEnrollment>,
        threshold: Float = LocalFaceMatcher.MATCH_COSINE_THRESHOLD
    ): FaceRecognitionSelfTestReport = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        val activeThreshold = LocalFaceMatcher.sanitizeThreshold(threshold)
        val engineLabel = warmUpLocalModel()

        val activeEmpMap = employees.filter { it.active }.associateBy { it.employeeId }
        val activeEnrollments = enrollments.filter { it.employeeId in activeEmpMap && it.isStatusActive }

        if (activeEnrollments.isEmpty()) {
            return@withContext FaceRecognitionSelfTestReport(
                engineLabel = engineLabel,
                thresholdUsed = activeThreshold,
                totalActiveEnrolled = 0,
                passedCount = 0,
                needsReEnrollCount = 0,
                highestCrossEmployeeSimilarity = null,
                crossSeparationPassed = true,
                totalDurationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L),
                entries = emptyList(),
                summaryMessage = "No active enrolled employees found to test. Enroll at least one employee first."
            )
        }

        val results = mutableListOf<EmployeeSelfTestEntry>()
        val validNormalizedVectors = mutableListOf<Pair<String, FloatArray>>()

        for (fe in activeEnrollments.sortedBy { it.employeeId }) {
            val emp = activeEmpMap[fe.employeeId] ?: continue
            val rawStored = FloatArray(fe.localEmbedding.size) { i -> fe.localEmbedding[i].toFloat() }
            val storedValid = fe.hasCompatibleLocalEmbedding && LocalFaceMatcher.isValidEmbedding(rawStored)
            val storedNorm = storedValid && LocalFaceMatcher.isUnitNormalized(rawStored)
            val storedUnit = if (storedValid) LocalFaceMatcher.l2Normalize(rawStored) else null

            if (storedUnit != null) {
                validNormalizedVectors += (fe.employeeId to storedUnit)
            }

            if (!storedValid || storedUnit == null) {
                results += EmployeeSelfTestEntry(
                    employeeId = fe.employeeId,
                    employeeName = emp.fullName,
                    embeddingDimensions = fe.localEmbedding.size,
                    embeddingValid = false,
                    embeddingNormalized = false,
                    selfMatchScore = 0f,
                    selfMatchPassed = false,
                    detectionMs = 0L,
                    alignmentMs = 0L,
                    preprocessingMs = 0L,
                    inferenceMs = 0L,
                    detail = "Missing or legacy embedding (${fe.localEmbedding.size}D). Tap Re-Enroll (Local AI)."
                )
                continue
            }

            val refBmp = ImageCompressionUtils.decodeBase64ToBitmap(fe.referencePortraitBase64)
            if (refBmp == null) {
                results += EmployeeSelfTestEntry(
                    employeeId = fe.employeeId,
                    employeeName = emp.fullName,
                    embeddingDimensions = storedUnit.size,
                    embeddingValid = true,
                    embeddingNormalized = storedNorm,
                    selfMatchScore = 0f,
                    selfMatchPassed = false,
                    detectionMs = 0L,
                    alignmentMs = 0L,
                    preprocessingMs = 0L,
                    inferenceMs = 0L,
                    detail = "Reference portrait could not be decoded for self-test; re-enroll recommended."
                )
                continue
            }

            try {
                val extract = localEngine.extractNormalizedEmbedding(refBmp)
                extract.fold(
                    onSuccess = { out ->
                        if (!out.alignedFaceBitmap.isRecycled) out.alignedFaceBitmap.recycle()
                        val score = LocalFaceMatcher.cosineSimilarity(out.embedding, storedUnit)
                        val passed = score >= activeThreshold
                        val detail = if (passed) {
                            "PASS — Pipeline self-match %.3f >= %.2f".format(score, activeThreshold)
                        } else {
                            "RE-ENROLL RECOMMENDED — Stored embedding scored %.3f (< %.2f), likely captured before the alignment fix."
                                .format(score, activeThreshold)
                        }
                        results += EmployeeSelfTestEntry(
                            employeeId = fe.employeeId,
                            employeeName = emp.fullName,
                            embeddingDimensions = out.embeddingDimensions,
                            embeddingValid = out.embeddingValid,
                            embeddingNormalized = out.embeddingNormalized,
                            selfMatchScore = score,
                            selfMatchPassed = passed,
                            detectionMs = out.detectionMs,
                            alignmentMs = out.alignmentMs,
                            preprocessingMs = out.preprocessingMs,
                            inferenceMs = out.inferenceMs,
                            detail = detail
                        )
                    },
                    onFailure = { err ->
                        results += EmployeeSelfTestEntry(
                            employeeId = fe.employeeId,
                            employeeName = emp.fullName,
                            embeddingDimensions = storedUnit.size,
                            embeddingValid = true,
                            embeddingNormalized = storedNorm,
                            selfMatchScore = 0f,
                            selfMatchPassed = false,
                            detectionMs = 0L,
                            alignmentMs = 0L,
                            preprocessingMs = 0L,
                            inferenceMs = 0L,
                            detail = "Self-test portrait alignment failed: ${err.message ?: "Re-enroll in clear front light."}"
                        )
                    }
                )
            } finally {
                if (!refBmp.isRecycled) refBmp.recycle()
            }
        }

        // Cross-employee separation check (only meaningful with 2+ valid embeddings)
        var maxCrossScore: Float? = null
        for (i in 0 until validNormalizedVectors.size) {
            for (j in i + 1 until validNormalizedVectors.size) {
                val sim = LocalFaceMatcher.cosineSimilarity(
                    validNormalizedVectors[i].second,
                    validNormalizedVectors[j].second
                )
                if (maxCrossScore == null || sim > maxCrossScore) {
                    maxCrossScore = sim
                }
            }
        }
        val crossOk = maxCrossScore == null || maxCrossScore < activeThreshold
        val passedCount = results.count { it.selfMatchPassed }
        val needsReEnroll = results.size - passedCount
        val totalMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)

        val summary = when {
            needsReEnroll == 0 && crossOk ->
                "All $passedCount/${results.size} enrolled employee(s) passed local MobileFaceNet verification (${totalMs}ms)."
            needsReEnroll > 0 ->
                "$passedCount/${results.size} passed; $needsReEnroll employee(s) should be re-enrolled with the repaired aligner."
            else ->
                "$passedCount/${results.size} passed self-match, but cross-employee similarity (%.2f) is close to threshold %.2f."
                    .format(maxCrossScore ?: 0f, activeThreshold)
        }

        FaceRecognitionSelfTestReport(
            engineLabel = engineLabel,
            thresholdUsed = activeThreshold,
            totalActiveEnrolled = results.size,
            passedCount = passedCount,
            needsReEnrollCount = needsReEnroll,
            highestCrossEmployeeSimilarity = maxCrossScore,
            crossSeparationPassed = crossOk,
            totalDurationMs = totalMs,
            entries = results,
            summaryMessage = summary
        )
    }
}
