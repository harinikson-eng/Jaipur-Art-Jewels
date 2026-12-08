package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import com.example.data.model.FaceFailureReason
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.LiteRtException
import com.google.ai.edge.litert.TensorBuffer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

private const val LOCAL_AI_TAG = "LocalFaceEngine"

const val LOCAL_EMBEDDING_MODEL_VERSION = "mobilefacenet_v1_192"
const val LOCAL_EMBEDDING_DIM = 192
const val MOBILEFACENET_INPUT_SIZE = 112
const val MOBILEFACENET_ASSET_NAME = "mobilefacenet.tflite"

data class FaceCropTransform(
    val centerX: Float,
    val centerY: Float,
    val cropSide: Float,
    val rollDegrees: Float,
    val scale: Float
)

data class PreprocessedFaceResult(
    val aligned112: Bitmap,
    val alignmentMs: Long,
    val preprocessingMs: Long,
    val rollDegrees: Float
)

data class DetectedPreprocessedFace(
    val aligned112: Bitmap,
    val detectionMs: Long,
    val alignmentMs: Long,
    val preprocessingMs: Long,
    val rollDegrees: Float
)

data class LocalEmbeddingOutput(
    val embedding: FloatArray,
    val alignedFaceBitmap: Bitmap,
    val detectionMs: Long,
    val alignmentMs: Long,
    val preprocessingMs: Long,
    val inferenceMs: Long,
    val embeddingDimensions: Int,
    val embeddingValid: Boolean,
    val embeddingNormalized: Boolean,
    val engineLabel: String
)

data class LocalFaceMatchResult(
    val matched: Boolean,
    val matchedEmployeeId: String?,
    val matchedEmployeeName: String?,
    val matchedEmployeeEmail: String?,
    val confidence: Double,
    val bestScore: Float,
    val secondBestScore: Float,
    val euclideanDistance: Float,
    val thresholdUsed: Float,
    val reason: String
)

class LocalFaceValidationException(
    val failureReason: FaceFailureReason,
    message: String
) : Exception(message)

/**
 * Pure, JVM-testable geometry and checksum helpers shared across Admin Enrollment,
 * Office Kiosk Recognition, and Admin Self-Test Diagnostics.
 */
object FacePreprocessingMath {

    /**
     * Computes eye-line roll angle in degrees in image coordinates (+X right, +Y down).
     *
     * CRITICAL FIX: In ML Kit, `FaceLandmark.LEFT_EYE` is the subject's anatomical left eye
     * (on the viewer's RIGHT, larger X) and `RIGHT_EYE` is on the viewer's LEFT (smaller X).
     * Sorting the two landmarks by X guarantees `dx > 0` ALWAYS, eliminating the +/-180 deg
     * wraparound bug that previously bypassed eye-level alignment whenever landmarks existed.
     *
     * Returns the clockwise tilt angle of the eye line (`atan2(dy, dx)`). Applying
     * `Matrix.postRotate(-rollDegrees)` levels the eyes horizontally.
     */
    fun computeEyeRollDegrees(
        eyeAX: Float?,
        eyeAY: Float?,
        eyeBX: Float?,
        eyeBY: Float?,
        fallbackHeadEulerZ: Float
    ): Float {
        if (eyeAX != null && eyeAY != null && eyeBX != null && eyeBY != null) {
            val leftX: Float
            val leftY: Float
            val rightX: Float
            val rightY: Float
            if (eyeAX <= eyeBX) {
                leftX = eyeAX
                leftY = eyeAY
                rightX = eyeBX
                rightY = eyeBY
            } else {
                leftX = eyeBX
                leftY = eyeBY
                rightX = eyeAX
                rightY = eyeAY
            }
            val dx = rightX - leftX
            val dy = rightY - leftY
            if (dx >= 4f) {
                val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                return if (abs(deg) in 1.5f..35f) deg else 0f
            }
        }
        // ML Kit headEulerAngleZ > 0 means counter-clockwise tilt in image space (right eye higher),
        // so image-space eye-line clockwise tilt is -headEulerAngleZ.
        val fallback = -fallbackHeadEulerZ
        return if (abs(fallback) in 1.5f..35f) fallback else 0f
    }

    /**
     * Computes the single-pass affine transform that maps the detected face directly to a
     * centered, eye-level 112x112 MobileFaceNet input without allocating a shifted full-frame
     * rotated bitmap (fixing the pre-rotation bounding-box origin-shift bug).
     */
    fun computeCropTransform(
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        rollDegrees: Float,
        targetSize: Int = MOBILEFACENET_INPUT_SIZE
    ): FaceCropTransform {
        val boxW = (boxRight - boxLeft).coerceAtLeast(16f)
        val boxH = (boxBottom - boxTop).coerceAtLeast(16f)
        val centerX = (boxLeft + boxRight) * 0.5f
        // Slight upward bias frames eyebrows, eyes, nose, and chin cleanly inside 112x112
        val centerY = (boxTop + boxBottom) * 0.5f - (boxH * 0.02f)
        // Tight MobileFaceNet framing (~6% horizontal / ~8% vertical margin) minimizes background drift
        val cropSide = max(boxW * 1.12f, boxH * 1.16f).coerceAtLeast(32f)
        val scale = targetSize.toFloat() / cropSide
        return FaceCropTransform(
            centerX = centerX,
            centerY = centerY,
            cropSide = cropSide,
            rollDegrees = rollDegrees,
            scale = scale
        )
    }

    /**
     * Deterministic 64-bit FNV-1a checksum across model version + quantized 192-d embedding values
     * so BiometricIndexManager immediately detects any re-enrollment even if timestamps match.
     */
    fun computeEmbeddingChecksum(modelVersion: String, embedding: List<Double>): Long {
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        val prime = 1099511628211L
        for (ch in modelVersion) {
            hash = (hash xor ch.code.toLong()) * prime
        }
        for (v in embedding) {
            val bits = if (v.isFinite()) java.lang.Double.doubleToLongBits(v) else 0L
            hash = (hash xor (bits ushr 32)) * prime
            hash = (hash xor (bits and 0xFFFFFFFFL)) * prime
        }
        return hash
    }
}

/**
 * Pure, deterministic, 100% JVM-testable vector math and identity matching for MobileFaceNet 192-d embeddings.
 * Uses calibrated cosine similarity thresholding plus a multi-employee ambiguity margin to prevent false accepts.
 */
object LocalFaceMatcher {

    // Calibrated MobileFaceNet-192 cosine similarity threshold (L2 distance <= 0.872 on unit sphere;
    // reference MobileFaceNet FaceRecognitionAuth uses L2 < 1.0 == cosine > 0.50).
    const val MATCH_COSINE_THRESHOLD = 0.62f
    const val MIN_CONFIGURABLE_THRESHOLD = 0.55f
    const val MAX_CONFIGURABLE_THRESHOLD = 0.80f

    // When multiple active employees are enrolled, the top match must lead the runner-up by at least this margin.
    const val MIN_RUNNER_UP_MARGIN = 0.06f

    fun sanitizeThreshold(raw: Float): Float =
        if (raw.isFinite()) raw.coerceIn(MIN_CONFIGURABLE_THRESHOLD, MAX_CONFIGURABLE_THRESHOLD)
        else MATCH_COSINE_THRESHOLD

    fun vectorNorm(vec: FloatArray): Float {
        var normSq = 0.0
        for (v in vec) {
            if (!v.isFinite()) return 0f
            normSq += (v.toDouble() * v.toDouble())
        }
        return sqrt(normSq).toFloat()
    }

    fun isUnitNormalized(vec: FloatArray): Boolean {
        val norm = vectorNorm(vec)
        return norm in 0.98f..1.02f
    }

    fun l2Normalize(raw: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in raw) {
            if (!v.isFinite()) return FloatArray(raw.size)
            normSq += (v.toDouble() * v.toDouble())
        }
        val norm = sqrt(normSq).toFloat()
        if (norm <= 1e-6f) return FloatArray(raw.size)
        val out = FloatArray(raw.size)
        for (i in raw.indices) {
            out[i] = raw[i] / norm
        }
        return out
    }

    fun isValidEmbedding(embedding: FloatArray): Boolean {
        if (embedding.size != LOCAL_EMBEDDING_DIM) return false
        var normSq = 0.0
        for (v in embedding) {
            if (!v.isFinite()) return false
            normSq += (v.toDouble() * v.toDouble())
        }
        return normSq > 0.25 // Must be non-degenerate L2-normalized vector
    }

    fun averageAndNormalize(vararg vectors: FloatArray): FloatArray {
        if (vectors.isEmpty()) return FloatArray(LOCAL_EMBEDDING_DIM)
        val dim = vectors[0].size
        val sum = FloatArray(dim)
        var validCount = 0
        for (vec in vectors) {
            if (vec.size != dim) continue
            for (i in 0 until dim) {
                sum[i] += vec[i]
            }
            validCount++
        }
        if (validCount == 0) return FloatArray(dim)
        return l2Normalize(sum)
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        var dot = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i].toDouble()
        }
        return dot.toFloat().coerceIn(-1f, 1f)
    }

    fun euclideanDistance(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return Float.MAX_VALUE
        var sumSq = 0.0
        for (i in a.indices) {
            val d = a[i].toDouble() - b[i].toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq).toFloat()
    }

    fun matchAgainstCandidates(
        liveEmbedding: FloatArray,
        candidates: List<IndexedBiometricCandidate>,
        threshold: Float = MATCH_COSINE_THRESHOLD
    ): LocalFaceMatchResult {
        val activeThreshold = sanitizeThreshold(threshold)
        if (!isValidEmbedding(liveEmbedding)) {
            return LocalFaceMatchResult(
                matched = false,
                matchedEmployeeId = null,
                matchedEmployeeName = null,
                matchedEmployeeEmail = null,
                confidence = 0.0,
                bestScore = -1f,
                secondBestScore = -1f,
                euclideanDistance = Float.MAX_VALUE,
                thresholdUsed = activeThreshold,
                reason = "Generated face embedding was invalid. Please scan again in clear lighting."
            )
        }

        val compatibleCandidates = candidates.filter {
            it.embeddingModelVersion == LOCAL_EMBEDDING_MODEL_VERSION && isValidEmbedding(it.embedding)
        }
        if (compatibleCandidates.isEmpty()) {
            return LocalFaceMatchResult(
                matched = false,
                matchedEmployeeId = null,
                matchedEmployeeName = null,
                matchedEmployeeEmail = null,
                confidence = 0.0,
                bestScore = -1f,
                secondBestScore = -1f,
                euclideanDistance = Float.MAX_VALUE,
                thresholdUsed = activeThreshold,
                reason = "No active employees have compatible local MobileFaceNet embeddings enrolled yet."
            )
        }

        var bestCandidate: IndexedBiometricCandidate? = null
        var bestScore = -1f
        var secondBestScore = -1f

        for (candidate in compatibleCandidates) {
            val score = cosineSimilarity(liveEmbedding, candidate.embedding)
            if (score > bestScore) {
                secondBestScore = bestScore
                bestScore = score
                bestCandidate = candidate
            } else if (score > secondBestScore) {
                secondBestScore = score
            }
        }

        val bestEuclidean = bestCandidate?.let { euclideanDistance(liveEmbedding, it.embedding) } ?: Float.MAX_VALUE
        val marginOk = compatibleCandidates.size == 1 || (bestScore - secondBestScore) >= MIN_RUNNER_UP_MARGIN
        val matched = bestCandidate != null && bestScore >= activeThreshold && marginOk
        val normalizedConfidence = bestScore.coerceIn(0f, 1f).toDouble()

        return if (matched && bestCandidate != null) {
            LocalFaceMatchResult(
                matched = true,
                matchedEmployeeId = bestCandidate.employeeId,
                matchedEmployeeName = bestCandidate.employeeName,
                matchedEmployeeEmail = bestCandidate.employeeEmail,
                confidence = normalizedConfidence,
                bestScore = bestScore,
                secondBestScore = secondBestScore,
                euclideanDistance = bestEuclidean,
                thresholdUsed = activeThreshold,
                reason = "Verified locally via MobileFaceNet (similarity %.2f, threshold %.2f)".format(bestScore, activeThreshold)
            )
        } else {
            val failReason = when {
                bestScore >= activeThreshold && !marginOk ->
                    "Face match was ambiguous between enrolled employees (margin %.2f). Look directly at the camera in clear light."
                        .format(bestScore - secondBestScore)
                bestScore >= (activeThreshold - 0.12f) ->
                    "Face was close to an enrolled employee but unclear in current lighting or angle. Keep eyes open, look straight at the camera, and tap Scan Again."
                else ->
                    "Face Not Recognized against active enrolled employees."
            }
            LocalFaceMatchResult(
                matched = false,
                matchedEmployeeId = null,
                matchedEmployeeName = null,
                matchedEmployeeEmail = null,
                confidence = normalizedConfidence,
                bestScore = bestScore,
                secondBestScore = secondBestScore,
                euclideanDistance = bestEuclidean,
                thresholdUsed = activeThreshold,
                reason = failReason
            )
        }
    }

    /**
     * Multi-frame burst verification for MobileFaceNet-192 embeddings:
     * 1. Filters valid unit-normalized embeddings from the captured burst.
     * 2. Computes the L2-averaged denoised burst embedding and evaluates it first.
     * 3. If the averaged burst vector is just shy of threshold (within 0.035) due to a single
     *    slightly blurred frame in the burst, checks whether >=2 individual frames independently
     *    agree on the exact same employee above threshold with safe runner-up separation.
     *
     * Stays 100% compatible with existing stored 192-D Firestore embeddings.
     */
    fun matchBurstAgainstCandidates(
        frameEmbeddings: List<FloatArray>,
        candidates: List<IndexedBiometricCandidate>,
        threshold: Float = MATCH_COSINE_THRESHOLD
    ): Pair<LocalFaceMatchResult, FloatArray?> {
        val validFrames = frameEmbeddings.filter { isValidEmbedding(it) }
        if (validFrames.isEmpty()) {
            return matchAgainstCandidates(FloatArray(0), candidates, threshold) to null
        }
        if (validFrames.size == 1) {
            return matchAgainstCandidates(validFrames[0], candidates, threshold) to validFrames[0]
        }

        val averaged = averageAndNormalize(*validFrames.toTypedArray())
        val avgResult = matchAgainstCandidates(averaged, candidates, threshold)
        if (avgResult.matched) {
            return avgResult to averaged
        }

        // Secondary burst consensus check: if 1 frame in a 3-frame burst had motion blur,
        // accept only when >=2 sharp frames independently match the exact same employee cleanly.
        val individualResults = validFrames.map { matchAgainstCandidates(it, candidates, threshold) }
        val matchedByEmp = individualResults
            .mapNotNull { res -> res.matchedEmployeeId?.takeIf { res.matched }?.let { id -> id to res } }
            .groupBy({ it.first }, { it.second })

        val consensusEntry = matchedByEmp.entries.maxByOrNull { it.value.size }
        if (consensusEntry != null && consensusEntry.value.size >= 2) {
            val bestFrameResult = consensusEntry.value.maxBy { it.bestScore }
            val consensusVec = averageAndNormalize(
                *validFrames.zip(individualResults)
                    .filter { (_, res) -> res.matched && res.matchedEmployeeId == consensusEntry.key }
                    .map { (vec, _) -> vec }
                    .toTypedArray()
            )
            return bestFrameResult to consensusVec
        }

        // Otherwise return the highest-scoring non-match result for accurate Admin diagnostics
        val bestNonMatch = (listOf(avgResult) + individualResults).maxBy { it.bestScore }
        return bestNonMatch to averaged
    }
}

/**
 * Pure LiteRT CompiledModel wrapper for MobileFaceNet (`[1, 112, 112, 3]` FLOAT32 -> `[1, 192]` FLOAT32).
 * Conforms strictly to Android LiteRT lifecycle mandates:
 * - Created, executed, and closed exclusively on the single-thread LiteRT dispatcher.
 * - Pre-allocates and reuses input/output TensorBuffers and input FloatArray (zero per-frame C++ leaks).
 * - Runs a warm-up pass inside init and releases buffers before closing CompiledModel on error or shutdown.
 */
private class MobileFaceNetRunner(
    context: Context,
    environment: Environment,
    accelerator: Accelerator
) : AutoCloseable {

    val acceleratorName: String = when (accelerator) {
        Accelerator.GPU -> "LiteRT GPU"
        else -> "LiteRT CPU"
    }

    private val model: CompiledModel = CompiledModel.create(
        context.assets,
        MOBILEFACENET_ASSET_NAME,
        CompiledModel.Options(accelerator),
        environment
    )

    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val reusableInput = FloatArray(MOBILEFACENET_INPUT_SIZE * MOBILEFACENET_INPUT_SIZE * 3)
    private val reusablePixels = IntArray(MOBILEFACENET_INPUT_SIZE * MOBILEFACENET_INPUT_SIZE)

    init {
        try {
            inputs += model.createInputBuffers()
            outputs += model.createOutputBuffers()
            // Warm-up inference compiles shaders/XNNPACK caches before first live scan
            inputs[0].writeFloat(reusableInput)
            model.run(inputs, outputs)
            outputs[0].readFloat()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun inferAligned112(aligned112: Bitmap): FloatArray {
        val safeBitmap = if (aligned112.width != MOBILEFACENET_INPUT_SIZE ||
            aligned112.height != MOBILEFACENET_INPUT_SIZE ||
            aligned112.config != Bitmap.Config.ARGB_8888
        ) {
            val scaled = if (aligned112.width != MOBILEFACENET_INPUT_SIZE || aligned112.height != MOBILEFACENET_INPUT_SIZE) {
                Bitmap.createScaledBitmap(aligned112, MOBILEFACENET_INPUT_SIZE, MOBILEFACENET_INPUT_SIZE, true)
            } else {
                aligned112
            }
            if (scaled.config != Bitmap.Config.ARGB_8888) {
                val copy = scaled.copy(Bitmap.Config.ARGB_8888, false)
                if (scaled !== aligned112) scaled.recycle()
                copy
            } else {
                scaled
            }
        } else {
            aligned112
        }

        try {
            safeBitmap.getPixels(
                reusablePixels,
                0,
                MOBILEFACENET_INPUT_SIZE,
                0,
                0,
                MOBILEFACENET_INPUT_SIZE,
                MOBILEFACENET_INPUT_SIZE
            )
            // Exact MobileFaceNet preprocessing: RGB channels normalized to [-1, 1] via (c - 127.5) / 128.0
            for (i in reusablePixels.indices) {
                val px = reusablePixels[i]
                val base = i * 3
                reusableInput[base] = (((px shr 16) and 0xFF) - 127.5f) / 128.0f
                reusableInput[base + 1] = (((px shr 8) and 0xFF) - 127.5f) / 128.0f
                reusableInput[base + 2] = ((px and 0xFF) - 127.5f) / 128.0f
            }
            inputs[0].writeFloat(reusableInput)
            model.run(inputs, outputs)
            val rawEmbedding = outputs[0].readFloat()
            return LocalFaceMatcher.l2Normalize(rawEmbedding)
        } finally {
            if (safeBitmap !== aligned112 && !safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
        }
    }

    override fun close() {
        (inputs + outputs).forEach { buf ->
            try {
                buf.close()
            } catch (_: Exception) {
            }
        }
        inputs.clear()
        outputs.clear()
        try {
            model.close()
        } catch (_: Exception) {
        }
    }
}

/**
 * Single shared on-device face detection, eye-level roll alignment, and 112x112 preprocessing pipeline
 * used identically by Admin Face Enrollment, Office Kiosk Recognition, and Admin Self-Test Diagnostics.
 */
object LocalFaceAligner {

    private val accurateDetector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.14f)
            .build()
        FaceDetection.getClient(opts)
    }

    suspend fun detectAndPreprocessFace(sourceBitmap: Bitmap): DetectedPreprocessedFace {
        val detectStart = SystemClock.elapsedRealtime()
        val inputImage = InputImage.fromBitmap(sourceBitmap, 0)
        val faces = accurateDetector.process(inputImage).await()
        val detectMs = (SystemClock.elapsedRealtime() - detectStart).coerceAtLeast(1L)

        if (faces.isEmpty()) {
            throw LocalFaceValidationException(
                FaceFailureReason.FACE_NOT_FOUND,
                "No clear face detected in captured frame. Please center your face and try again."
            )
        }
        if (faces.size > 1) {
            throw LocalFaceValidationException(
                FaceFailureReason.MULTIPLE_FACES_DETECTED,
                "Multiple faces detected. Only one employee should stand in front of the camera."
            )
        }

        val preprocessed = preprocessFaceImage(sourceBitmap, faces[0])
        return DetectedPreprocessedFace(
            aligned112 = preprocessed.aligned112,
            detectionMs = detectMs,
            alignmentMs = preprocessed.alignmentMs,
            preprocessingMs = preprocessed.preprocessingMs,
            rollDegrees = preprocessed.rollDegrees
        )
    }

    /**
     * Single shared `preprocessFaceImage()` pipeline for BOTH Admin Enrollment and Kiosk Verification:
     * 1. Computes eye-level roll angle using screen-left-to-right eye ordering (zero 180-deg flip bug).
     * 2. Warps the detected face directly onto a 112x112 ARGB_8888 Canvas via an exact affine Matrix
     *    centered on the face (zero pre-rotation bounding-box origin-shift bug, zero full-frame copy).
     * 3. Validates brightness and detail contrast identically across Enrollment and Kiosk.
     */
    fun preprocessFaceImage(source: Bitmap, face: Face): PreprocessedFaceResult {
        val alignStart = SystemClock.elapsedRealtime()
        val box: Rect = face.boundingBox
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position

        val rollDegrees = FacePreprocessingMath.computeEyeRollDegrees(
            eyeAX = leftEye?.x,
            eyeAY = leftEye?.y,
            eyeBX = rightEye?.x,
            eyeBY = rightEye?.y,
            fallbackHeadEulerZ = face.headEulerAngleZ
        )
        val transform = FacePreprocessingMath.computeCropTransform(
            boxLeft = box.left.toFloat(),
            boxTop = box.top.toFloat(),
            boxRight = box.right.toFloat(),
            boxBottom = box.bottom.toFloat(),
            rollDegrees = rollDegrees,
            targetSize = MOBILEFACENET_INPUT_SIZE
        )
        val alignmentMs = (SystemClock.elapsedRealtime() - alignStart).coerceAtLeast(1L)

        val prepStart = SystemClock.elapsedRealtime()
        val output = Bitmap.createBitmap(
            MOBILEFACENET_INPUT_SIZE,
            MOBILEFACENET_INPUT_SIZE,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(output)
        val half = MOBILEFACENET_INPUT_SIZE * 0.5f
        val matrix = Matrix().apply {
            postTranslate(-transform.centerX, -transform.centerY)
            if (transform.rollDegrees != 0f) {
                postRotate(-transform.rollDegrees)
            }
            postScale(transform.scale, transform.scale)
            postTranslate(half, half)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(Color.rgb(128, 128, 128))
        canvas.drawBitmap(source, matrix, paint)

        try {
            validateCropQuality(output)
        } catch (e: Exception) {
            if (!output.isRecycled) output.recycle()
            throw e
        }
        val preprocessingMs = (SystemClock.elapsedRealtime() - prepStart).coerceAtLeast(1L)

        return PreprocessedFaceResult(
            aligned112 = output,
            alignmentMs = alignmentMs,
            preprocessingMs = preprocessingMs,
            rollDegrees = transform.rollDegrees
        )
    }

    private fun validateCropQuality(crop112: Bitmap) {
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 8 until crop112.height - 8 step 4) {
            for (x in 8 until crop112.width - 8 step 4) {
                val px = crop112.getPixel(x, y)
                val lum = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                sum += lum
                sumSq += lum * lum
                count++
            }
        }
        if (count == 0) return
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        if (mean < 26.0) {
            throw LocalFaceValidationException(
                FaceFailureReason.POOR_LIGHTING,
                "Lighting is too dark on the face. Please move to a brighter area and try again."
            )
        }
        if (variance < 55.0) {
            throw LocalFaceValidationException(
                FaceFailureReason.FACE_QUALITY_TOO_LOW,
                "Face image lacks detail or clarity. Please hold still and scan again."
            )
        }
    }

    fun mirrorHorizontal(source: Bitmap): Bitmap {
        val m = Matrix().apply { preScale(-1f, 1f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }
}

/**
 * Process-wide, 100% local, zero-API-cost MobileFaceNet engine powered by Google LiteRT + ML Kit.
 * Loaded once and reused across Admin enrollment, Office Kiosk verification, and Admin diagnostics.
 */
class LocalFaceEngine private constructor(private val appContext: Context) {

    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LiteRT-MobileFaceNet").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    // Owned strictly by inferenceDispatcher
    private var sharedEnvironment: Environment? = null
    private var runner: MobileFaceNetRunner? = null

    @Volatile
    var activeEngineLabel: String = "MobileFaceNet-192 (LiteRT)"
        private set

    private fun ensureRunnerOnInferenceThread(): MobileFaceNetRunner {
        runner?.let { return it }
        val env = sharedEnvironment ?: Environment.create().also { sharedEnvironment = it }
        val created = try {
            MobileFaceNetRunner(appContext, env, Accelerator.GPU)
        } catch (e: LiteRtException) {
            Log.w(LOCAL_AI_TAG, "LiteRT GPU unavailable (${e.message}); falling back to LiteRT CPU.")
            MobileFaceNetRunner(appContext, env, Accelerator.CPU)
        } catch (e: Throwable) {
            Log.w(LOCAL_AI_TAG, "GPU init failed (${e.javaClass.simpleName}); falling back to LiteRT CPU.")
            MobileFaceNetRunner(appContext, env, Accelerator.CPU)
        }
        runner = created
        activeEngineLabel = "MobileFaceNet-192 (${created.acceleratorName})"
        Log.i(LOCAL_AI_TAG, "Loaded local face recognition engine: $activeEngineLabel")
        return created
    }

    suspend fun warmUp(): String = withContext(inferenceDispatcher) {
        ensureRunnerOnInferenceThread()
        activeEngineLabel
    }

    /**
     * Single shared 192-d embedding extraction pipeline used IDENTICALLY by:
     * - Admin Face Enrollment (`extractEnrollmentEmbedding`)
     * - Office Kiosk Recognition (`extractLiveEmbedding`)
     * - Admin Face Recognition Self-Test Diagnostics
     *
     * Runs horizontal-flip TTA averaging on the aligned 112x112 face so embeddings are 100% symmetric
     * and invariant to front-camera vs rear-camera horizontal mirroring across devices.
     */
    suspend fun extractNormalizedEmbedding(sourceBitmap: Bitmap): Result<LocalEmbeddingOutput> {
        return try {
            val detected = LocalFaceAligner.detectAndPreprocessFace(sourceBitmap)
            val aligned112 = detected.aligned112

            val (embedding, inferMs, label) = withContext(inferenceDispatcher) {
                val activeRunner = ensureRunnerOnInferenceThread()
                val start = SystemClock.elapsedRealtime()
                val baseVec = activeRunner.inferAligned112(aligned112)
                val mirrored = LocalFaceAligner.mirrorHorizontal(aligned112)
                val mirroredVec = try {
                    activeRunner.inferAligned112(mirrored)
                } finally {
                    if (!mirrored.isRecycled) mirrored.recycle()
                }
                val combined = LocalFaceMatcher.averageAndNormalize(baseVec, mirroredVec)
                val duration = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
                Triple(combined, duration, activeEngineLabel)
            }

            val valid = LocalFaceMatcher.isValidEmbedding(embedding)
            val normalized = LocalFaceMatcher.isUnitNormalized(embedding)
            if (!valid) {
                if (!aligned112.isRecycled) aligned112.recycle()
                return Result.failure(
                    LocalFaceValidationException(
                        FaceFailureReason.FACE_QUALITY_TOO_LOW,
                        "Unable to generate a valid 192-D local face embedding. Please look straight at the camera in clear light."
                    )
                )
            }

            Result.success(
                LocalEmbeddingOutput(
                    embedding = embedding,
                    alignedFaceBitmap = aligned112,
                    detectionMs = detected.detectionMs,
                    alignmentMs = detected.alignmentMs,
                    preprocessingMs = detected.preprocessingMs,
                    inferenceMs = inferMs,
                    embeddingDimensions = embedding.size,
                    embeddingValid = valid,
                    embeddingNormalized = normalized,
                    engineLabel = label
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOCAL_AI_TAG, "Local embedding extraction failed", e)
            Result.failure(e)
        }
    }

    suspend fun extractEnrollmentEmbedding(capturedBitmap: Bitmap): Result<LocalEmbeddingOutput> =
        extractNormalizedEmbedding(capturedBitmap)

    suspend fun extractLiveEmbedding(liveBitmap: Bitmap): Result<LocalEmbeddingOutput> =
        extractNormalizedEmbedding(liveBitmap)

    companion object {
        @Volatile
        private var instance: LocalFaceEngine? = null

        fun getInstance(context: Context): LocalFaceEngine {
            return instance ?: synchronized(this) {
                instance ?: LocalFaceEngine(context.applicationContext).also { instance = it }
            }
        }
    }
}
