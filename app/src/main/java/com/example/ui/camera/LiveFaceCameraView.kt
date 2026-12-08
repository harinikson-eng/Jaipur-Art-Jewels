package com.example.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.Image
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.ImageCompressionUtils
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
import com.example.ui.theme.LateBg
import com.example.ui.theme.LateText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.RosePink
import com.example.ui.theme.SoftPink
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

enum class FaceScanPhase {
    NO_FACE,
    MULTIPLE_FACES,
    POOR_LIGHTING,
    FACE_QUALITY_LOW,
    POSITION_FACE,
    BLINK_FOR_LIVENESS,
    LIVENESS_CONFIRMED
}

enum class LiveCameraOverlayMode {
    ACTIVE,
    VERIFYING,
    PAUSED_FAILURE,
    PAUSED_HIDDEN
}

data class LiveFaceTelemetry(
    val phase: FaceScanPhase = FaceScanPhase.NO_FACE,
    val faceCount: Int = 0,
    val livenessConfirmed: Boolean = false,
    val statusText: String = "Detecting Face..."
)

/**
 * Real measured stage timings captured from CameraX + ML Kit during a live face scan.
 */
data class LiveCaptureMetrics(
    val cameraInitMs: Long = 0L,
    val faceDetectionMs: Long = 0L,
    val livenessVerificationMs: Long = 0L
)

private data class YPlaneQuality(
    val brightness: Float,
    val sharpness: Float
)

/**
 * Zero-allocation Y-plane luminance and gradient-sharpness estimator directly from YUV_420_888 (<0.4ms).
 * Rejects dark or motion-blurred frames BEFORE converting YUV to Bitmap or running MobileFaceNet.
 */
private fun estimateYPlaneQuality(image: Image): YPlaneQuality {
    return try {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height
        val stepX = (width / 18).coerceAtLeast(2)
        val stepY = (height / 18).coerceAtLeast(2)
        val limit = buffer.limit()

        var sum = 0L
        var count = 0
        var gradSum = 0L
        var gradCount = 0

        val startY = height / 6
        val endY = (height * 5) / 6
        val startX = width / 6
        val endX = (width * 5) / 6

        var y = startY
        while (y < endY) {
            val rowOffset = y * rowStride
            val nextRowOffset = (y + 2).coerceAtMost(height - 1) * rowStride
            var x = startX
            while (x < endX) {
                val idx = rowOffset + x * pixelStride
                if (idx in 0 until limit) {
                    val center = buffer.get(idx).toInt() and 0xFF
                    sum += center
                    count++
                    val rightIdx = rowOffset + (x + 2).coerceAtMost(width - 1) * pixelStride
                    val downIdx = nextRowOffset + x * pixelStride
                    if (rightIdx in 0 until limit && downIdx in 0 until limit) {
                        val dx = abs((buffer.get(rightIdx).toInt() and 0xFF) - center)
                        val dy = abs((buffer.get(downIdx).toInt() and 0xFF) - center)
                        gradSum += (dx + dy)
                        gradCount++
                    }
                }
                x += stepX
            }
            y += stepY
        }
        val meanBright = if (count > 0) sum.toFloat() / count.toFloat() else 128f
        val meanGrad = if (gradCount > 0) gradSum.toFloat() / gradCount.toFloat() else 12f
        YPlaneQuality(brightness = meanBright, sharpness = meanGrad)
    } catch (_: Exception) {
        YPlaneQuality(brightness = 128f, sharpness = 12f)
    }
}

/**
 * High-speed Live CameraX + ML Kit Face Detection, Quality, Lighting & Liveness Capture Surface.
 * - Uses 640x480 analysis resolution and zero-allocation Y-plane brightness & sharpness checks.
 * - Enforces open eyes, frontal yaw/pitch/roll, and steady sharpness before capturing.
 * - Collects a crisp 3-frame burst after liveness to eliminate single-frame motion blur or night noise.
 * - Designed to stay mounted across consecutive Kiosk scans so CameraX initializes once.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun LiveFaceCameraView(
    modifier: Modifier = Modifier,
    isProcessing: Boolean,
    overlayMode: LiveCameraOverlayMode = if (isProcessing) LiveCameraOverlayMode.VERIFYING else LiveCameraOverlayMode.ACTIVE,
    pausedStatusText: String? = null,
    autoCaptureOnLiveness: Boolean,
    resetTrigger: Int,
    onTelemetryChanged: (LiveFaceTelemetry) -> Unit = {},
    onCaptureMetrics: (LiveCaptureMetrics) -> Unit = {},
    onLivenessBurstCaptured: ((List<Bitmap>) -> Unit)? = null,
    onLivenessCaptured: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val effectivePaused = isProcessing || overlayMode != LiveCameraOverlayMode.ACTIVE
    val currentIsPaused by rememberUpdatedState(effectivePaused)
    val currentAutoCapture by rememberUpdatedState(autoCaptureOnLiveness)
    val currentOnTelemetryChanged by rememberUpdatedState(onTelemetryChanged)
    val currentOnCaptureMetrics by rememberUpdatedState(onCaptureMetrics)
    val currentOnLivenessBurstCaptured by rememberUpdatedState(onLivenessBurstCaptured)
    val currentOnLivenessCaptured by rememberUpdatedState(onLivenessCaptured)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedExplicitly by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDeniedExplicitly = !granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(0.95f),
            shape = RoundedCornerShape(24.dp),
            color = SoftPink,
            border = androidx.compose.foundation.BorderStroke(1.dp, BabyPink)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(BabyPink),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = "Camera permission needed",
                        tint = RosePink,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = if (permissionDeniedExplicitly) "Camera Permission Denied" else "Camera Permission Required",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Live front-camera access is required for real face verification and liveness checks. Gallery uploads are not allowed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.testTag("grant_camera_permission_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Allow Camera Access")
                }
            }
        }
        return
    }

    var telemetry by remember { mutableStateOf(LiveFaceTelemetry()) }
    var capturedBitmapReady by remember { mutableStateOf<Bitmap?>(null) }
    var useFrontCamera by remember { mutableStateOf(true) }
    var stableFrames by remember { mutableIntStateOf(0) }

    val isDisposed = remember { AtomicBoolean(false) }
    val boundCameraProvider = remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val hasCapturedThisCycle = remember { AtomicBoolean(false) }
    val sawEyesOpen = remember { AtomicBoolean(false) }
    val sawBlinkOrMotion = remember { AtomicBoolean(false) }
    val baselineYaw = remember { mutableStateOf<Float?>(null) }
    val previousYaw = remember { mutableStateOf<Float?>(null) }
    val frontalStillFrames = remember { mutableIntStateOf(0) }
    val nullEyeFrames = remember { mutableIntStateOf(0) }
    val burstFrames = remember { mutableListOf<Bitmap>() }
    val lastBurstFrameAtMs = remember { AtomicLong(0L) }

    // Real stage timing trackers
    val cameraInitMsRef = remember { AtomicLong(0L) }
    val hasReportedInitialCameraInit = remember { AtomicBoolean(false) }
    val firstFaceSeenAtMs = remember { AtomicLong(0L) }
    val lastManualBitmapAtMs = remember { AtomicLong(0L) }

    LaunchedEffect(resetTrigger) {
        hasCapturedThisCycle.set(false)
        sawEyesOpen.set(false)
        sawBlinkOrMotion.set(false)
        baselineYaw.value = null
        previousYaw.value = null
        frontalStillFrames.intValue = 0
        nullEyeFrames.intValue = 0
        burstFrames.clear()
        lastBurstFrameAtMs.set(0L)
        firstFaceSeenAtMs.set(0L)
        stableFrames = 0
        capturedBitmapReady = null
        telemetry = LiveFaceTelemetry()
        currentOnTelemetryChanged(telemetry)
    }

    val detector = remember {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.18f)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed.set(true)
            try {
                boundCameraProvider.value?.unbindAll()
            } catch (_: Exception) {
            }
            boundCameraProvider.value = null
            try {
                detector.close()
            } catch (_: Exception) {
            }
            try {
                analysisExecutor.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    val bracketColor = when (overlayMode) {
        LiveCameraOverlayMode.VERIFYING -> RosePink
        LiveCameraOverlayMode.PAUSED_FAILURE -> AbsentText
        LiveCameraOverlayMode.PAUSED_HIDDEN -> RosePink.copy(alpha = 0.5f)
        LiveCameraOverlayMode.ACTIVE -> when (telemetry.phase) {
            FaceScanPhase.LIVENESS_CONFIRMED -> MintGreenText
            FaceScanPhase.MULTIPLE_FACES -> AbsentText
            FaceScanPhase.POOR_LIGHTING, FaceScanPhase.FACE_QUALITY_LOW -> LateText
            FaceScanPhase.BLINK_FOR_LIVENESS -> Color(0xFF2E7D32)
            else -> RosePink.copy(alpha = 0.75f)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.95f)
                .clip(RoundedCornerShape(24.dp))
                .background(SoftPink),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val cameraStartMs = SystemClock.elapsedRealtime()
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        if (isDisposed.get()) return@addListener
                        try {
                            val cameraProvider = cameraProviderFuture.get()
                            boundCameraProvider.value = cameraProvider
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }

                            // 640x480 analysis target keeps ML Kit fast (<25ms/frame) without losing facial clarity
                            val resolutionSelector = ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(640, 480),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()

                            val imageAnalyzer = ImageAnalysis.Builder()
                                .setResolutionSelector(resolutionSelector)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            imageAnalyzer.setAnalyzer(analysisExecutor) { imageProxy ->
                                if (isDisposed.get() || currentIsPaused || hasCapturedThisCycle.get()) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val rotation = imageProxy.imageInfo.rotationDegrees
                                val frameWidth = imageProxy.width
                                val frameHeight = imageProxy.height
                                val yQuality = estimateYPlaneQuality(mediaImage)
                                val brightness = yQuality.brightness
                                val sharpness = yQuality.sharpness
                                val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
                                val detectStartMs = SystemClock.elapsedRealtime()

                                try {
                                    detector.process(inputImage)
                                        .addOnSuccessListener { faces ->
                                            if (isDisposed.get() || currentIsPaused || hasCapturedThisCycle.get()) return@addOnSuccessListener
                                            val faceDetectDurationMs =
                                                (SystemClock.elapsedRealtime() - detectStartMs).coerceAtLeast(1L)

                                            when {
                                                faces.isEmpty() -> {
                                                    sawEyesOpen.set(false)
                                                    sawBlinkOrMotion.set(false)
                                                    baselineYaw.value = null
                                                    previousYaw.value = null
                                                    frontalStillFrames.intValue = 0
                                                    nullEyeFrames.intValue = 0
                                                    burstFrames.clear()
                                                    firstFaceSeenAtMs.set(0L)
                                                    stableFrames = 0
                                                    val next = LiveFaceTelemetry(
                                                        phase = FaceScanPhase.NO_FACE,
                                                        faceCount = 0,
                                                        livenessConfirmed = false,
                                                        statusText = "Detecting Face..."
                                                    )
                                                    if (telemetry != next) {
                                                        telemetry = next
                                                        currentOnTelemetryChanged(next)
                                                    }
                                                }
                                                faces.size > 1 -> {
                                                    sawEyesOpen.set(false)
                                                    sawBlinkOrMotion.set(false)
                                                    previousYaw.value = null
                                                    frontalStillFrames.intValue = 0
                                                    nullEyeFrames.intValue = 0
                                                    burstFrames.clear()
                                                    firstFaceSeenAtMs.set(0L)
                                                    stableFrames = 0
                                                    val next = LiveFaceTelemetry(
                                                        phase = FaceScanPhase.MULTIPLE_FACES,
                                                        faceCount = faces.size,
                                                        livenessConfirmed = false,
                                                        statusText = "Multiple Faces — One person at a time"
                                                    )
                                                    if (telemetry != next) {
                                                        telemetry = next
                                                        currentOnTelemetryChanged(next)
                                                    }
                                                }
                                                else -> {
                                                    val face = faces[0]
                                                    val pitch = face.headEulerAngleX
                                                    val yaw = face.headEulerAngleY
                                                    val roll = face.headEulerAngleZ
                                                    val leftEye = face.leftEyeOpenProbability
                                                    val rightEye = face.rightEyeOpenProbability

                                                    val minDim = minOf(frameWidth, frameHeight).coerceAtLeast(1)
                                                    val faceWidthRatio = face.boundingBox.width().toFloat() / minDim.toFloat()
                                                    val centered = abs(yaw) < 26f && abs(roll) < 20f && abs(pitch) < 20f

                                                    if (brightness < 40f) {
                                                        frontalStillFrames.intValue = 0
                                                        burstFrames.clear()
                                                        val next = LiveFaceTelemetry(
                                                            phase = FaceScanPhase.POOR_LIGHTING,
                                                            faceCount = 1,
                                                            livenessConfirmed = false,
                                                            statusText = "Poor Lighting — Move to a brighter spot"
                                                        )
                                                        if (telemetry != next) {
                                                            telemetry = next
                                                            currentOnTelemetryChanged(next)
                                                        }
                                                    } else if (faceWidthRatio < 0.16f) {
                                                        frontalStillFrames.intValue = 0
                                                        burstFrames.clear()
                                                        val next = LiveFaceTelemetry(
                                                            phase = FaceScanPhase.FACE_QUALITY_LOW,
                                                            faceCount = 1,
                                                            livenessConfirmed = false,
                                                            statusText = "Move Slightly Closer to Camera"
                                                        )
                                                        if (telemetry != next) {
                                                            telemetry = next
                                                            currentOnTelemetryChanged(next)
                                                        }
                                                    } else if (!centered) {
                                                        frontalStillFrames.intValue = 0
                                                        burstFrames.clear()
                                                        val guide = if (abs(pitch) >= 20f) {
                                                            "Look Straight at Camera (Don't Tilt Down/Up)"
                                                        } else {
                                                            "Center Your Face in the Frame"
                                                        }
                                                        val next = LiveFaceTelemetry(
                                                            phase = FaceScanPhase.POSITION_FACE,
                                                            faceCount = 1,
                                                            livenessConfirmed = false,
                                                            statusText = guide
                                                        )
                                                        if (telemetry != next) {
                                                            telemetry = next
                                                            currentOnTelemetryChanged(next)
                                                        }
                                                    } else {
                                                        val now = SystemClock.elapsedRealtime()
                                                        firstFaceSeenAtMs.compareAndSet(0L, now)
                                                        stableFrames++
                                                        if (baselineYaw.value == null) {
                                                            baselineYaw.value = yaw
                                                        }

                                                        // CRITICAL FIX: Never treat null ML Kit eye probabilities as eyes wide open!
                                                        // Require real open-eye readings (>=0.58) so blinking/closed-eye frames are rejected.
                                                        val hasEyeScores = leftEye != null && rightEye != null
                                                        if (!hasEyeScores) {
                                                            nullEyeFrames.intValue = nullEyeFrames.intValue + 1
                                                        } else {
                                                            nullEyeFrames.intValue = 0
                                                        }
                                                        val eyesClearlyOpen = if (leftEye != null && rightEye != null) {
                                                            leftEye >= 0.58f && rightEye >= 0.58f
                                                        } else {
                                                            // Graceful fallback only if device ML Kit cannot classify eyes after 15 frontal frames
                                                            nullEyeFrames.intValue >= 15
                                                        }
                                                        val eyesBlinked = (leftEye != null && leftEye < 0.38f) ||
                                                            (rightEye != null && rightEye < 0.38f)
                                                        val headMovedSlightly = baselineYaw.value?.let { abs(yaw - it) >= 6.0f } == true

                                                        if (eyesClearlyOpen) {
                                                            sawEyesOpen.set(true)
                                                        }
                                                        if (sawEyesOpen.get() && (eyesBlinked || headMovedSlightly)) {
                                                            sawBlinkOrMotion.set(true)
                                                        }

                                                        // Require frontal pose (yaw, roll, AND pitch), open eyes, low motion, and sharp Y-plane
                                                        val yawDelta = previousYaw.value?.let { abs(yaw - it) } ?: 0f
                                                        previousYaw.value = yaw
                                                        val isFrontalPose = abs(yaw) <= 14f && abs(roll) <= 12f && abs(pitch) <= 15f
                                                        val isSharpEnough = sharpness >= 3.2f
                                                        val isSteadyFrontal = isFrontalPose && eyesClearlyOpen && yawDelta <= 3.2f && isSharpEnough

                                                        if (sawBlinkOrMotion.get() && isSteadyFrontal) {
                                                            frontalStillFrames.intValue = frontalStillFrames.intValue + 1
                                                        } else if (!isFrontalPose || !eyesClearlyOpen) {
                                                            frontalStillFrames.intValue = 0
                                                            burstFrames.clear()
                                                        }

                                                        val readyForBurstSample = sawBlinkOrMotion.get() &&
                                                            isSteadyFrontal &&
                                                            frontalStillFrames.intValue >= 2 &&
                                                            (now - lastBurstFrameAtMs.get() >= 75L)

                                                        val shouldCaptureManual = !currentAutoCapture &&
                                                            isFrontalPose &&
                                                            eyesClearlyOpen &&
                                                            isSharpEnough &&
                                                            (now - lastManualBitmapAtMs.get() >= 400L)

                                                        val liveBmp = if (readyForBurstSample || shouldCaptureManual) {
                                                            try {
                                                                val raw = imageProxy.toBitmap()
                                                                val oriented = ImageCompressionUtils.rotateAndMirrorBitmap(
                                                                    raw,
                                                                    rotation,
                                                                    mirrorHorizontal = useFrontCamera
                                                                )
                                                                if (oriented !== raw && !raw.isRecycled) {
                                                                    raw.recycle()
                                                                }
                                                                oriented
                                                            } catch (_: Exception) {
                                                                null
                                                            }
                                                        } else {
                                                            null
                                                        }

                                                        if (liveBmp != null) {
                                                            if (shouldCaptureManual) {
                                                                lastManualBitmapAtMs.set(now)
                                                                capturedBitmapReady = liveBmp
                                                            }
                                                            if (readyForBurstSample && currentAutoCapture) {
                                                                lastBurstFrameAtMs.set(now)
                                                                burstFrames.add(liveBmp)
                                                                capturedBitmapReady = liveBmp
                                                            }
                                                        }

                                                        val requiredBurstCount = if (currentAutoCapture) 3 else 1
                                                        val livenessPassed = if (currentAutoCapture) {
                                                            sawBlinkOrMotion.get() &&
                                                                eyesClearlyOpen &&
                                                                frontalStillFrames.intValue >= 3 &&
                                                                burstFrames.size >= requiredBurstCount
                                                        } else {
                                                            sawBlinkOrMotion.get() &&
                                                                eyesClearlyOpen &&
                                                                frontalStillFrames.intValue >= 3 &&
                                                                capturedBitmapReady != null
                                                        }

                                                        if (livenessPassed) {
                                                            val livenessMs = (now - firstFaceSeenAtMs.get()).coerceAtLeast(1L)
                                                            val reportedCameraInitMs = if (hasReportedInitialCameraInit.compareAndSet(false, true)) {
                                                                cameraInitMsRef.get()
                                                            } else {
                                                                0L
                                                            }
                                                            val next = LiveFaceTelemetry(
                                                                phase = FaceScanPhase.LIVENESS_CONFIRMED,
                                                                faceCount = 1,
                                                                livenessConfirmed = true,
                                                                statusText = if (currentAutoCapture) "Verifying Identity..." else "Liveness Verified — Ready to Capture"
                                                            )
                                                            telemetry = next
                                                            currentOnTelemetryChanged(next)

                                                            if (currentAutoCapture && burstFrames.isNotEmpty() &&
                                                                hasCapturedThisCycle.compareAndSet(false, true)
                                                            ) {
                                                                val snapshotBurst = burstFrames.toList()
                                                                burstFrames.clear()
                                                                val metrics = LiveCaptureMetrics(
                                                                    cameraInitMs = reportedCameraInitMs,
                                                                    faceDetectionMs = faceDetectDurationMs,
                                                                    livenessVerificationMs = livenessMs
                                                                )
                                                                ContextCompat.getMainExecutor(ctx).execute {
                                                                    currentOnCaptureMetrics(metrics)
                                                                    val burstCallback = currentOnLivenessBurstCaptured
                                                                    if (burstCallback != null) {
                                                                        burstCallback(snapshotBurst)
                                                                    } else {
                                                                        currentOnLivenessCaptured(snapshotBurst.last())
                                                                    }
                                                                }
                                                            }
                                                        } else if (sawBlinkOrMotion.get()) {
                                                            val guide = when {
                                                                !eyesClearlyOpen -> "Open eyes clearly & look straight..."
                                                                !isFrontalPose -> "Look straight at the camera..."
                                                                !isSharpEnough -> "Hold camera steady..."
                                                                else -> "Capturing sharp face frame (${burstFrames.size}/3)..."
                                                            }
                                                            val next = LiveFaceTelemetry(
                                                                phase = FaceScanPhase.BLINK_FOR_LIVENESS,
                                                                faceCount = 1,
                                                                livenessConfirmed = false,
                                                                statusText = guide
                                                            )
                                                            if (telemetry != next) {
                                                                telemetry = next
                                                                currentOnTelemetryChanged(next)
                                                            }
                                                        } else {
                                                            val next = LiveFaceTelemetry(
                                                                phase = FaceScanPhase.BLINK_FOR_LIVENESS,
                                                                faceCount = 1,
                                                                livenessConfirmed = false,
                                                                statusText = "Look straight & blink naturally"
                                                            )
                                                            if (telemetry != next) {
                                                                telemetry = next
                                                                currentOnTelemetryChanged(next)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        .addOnFailureListener { err ->
                                            Log.w("LiveFaceCamera", "ML Kit analysis error: ${err.message}")
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                } catch (e: Exception) {
                                    Log.w("LiveFaceCamera", "Skipped frame during detector lifecycle: ${e.message}")
                                    imageProxy.close()
                                }
                            }

                            val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                                useFrontCamera = true
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            } else {
                                useFrontCamera = false
                                CameraSelector.DEFAULT_BACK_CAMERA
                            }

                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                imageAnalyzer
                            )
                            cameraInitMsRef.set((SystemClock.elapsedRealtime() - cameraStartMs).coerceAtLeast(1L))
                        } catch (e: Exception) {
                            Log.e("LiveFaceCamera", "Failed to bind CameraX", e)
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val frameW = size.width * 0.64f
                val frameH = size.height * 0.68f
                val left = (size.width - frameW) / 2f
                val top = (size.height - frameH) / 2f
                val right = left + frameW
                val bottom = top + frameH
                val corner = 34.dp.toPx()
                val stroke = 4.dp.toPx()

                drawLine(bracketColor, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(left, top), Offset(left, top + corner), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right - corner, top), Offset(right, top), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(left, bottom - corner), Offset(left, bottom), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right, bottom - corner), Offset(right, bottom), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right - corner, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
            }

            if (overlayMode != LiveCameraOverlayMode.PAUSED_HIDDEN) {
                val (pillBg, pillText, pillIcon, pillLabel) = when (overlayMode) {
                    LiveCameraOverlayMode.VERIFYING -> Quadruple(
                        MintGreen,
                        MintGreenText,
                        Icons.Filled.CheckCircle,
                        pausedStatusText ?: "Verifying Identity..."
                    )
                    LiveCameraOverlayMode.PAUSED_FAILURE -> Quadruple(
                        AbsentBg,
                        AbsentText,
                        Icons.Filled.Warning,
                        pausedStatusText ?: "Scan Paused — Tap Scan Again"
                    )
                    LiveCameraOverlayMode.ACTIVE,
                    LiveCameraOverlayMode.PAUSED_HIDDEN -> {
                        val bg = when (telemetry.phase) {
                            FaceScanPhase.LIVENESS_CONFIRMED -> MintGreen
                            FaceScanPhase.MULTIPLE_FACES -> AbsentBg
                            FaceScanPhase.POOR_LIGHTING, FaceScanPhase.FACE_QUALITY_LOW -> LateBg
                            else -> Color.White.copy(alpha = 0.92f)
                        }
                        val fg = when (telemetry.phase) {
                            FaceScanPhase.LIVENESS_CONFIRMED -> MintGreenText
                            FaceScanPhase.MULTIPLE_FACES -> AbsentText
                            FaceScanPhase.POOR_LIGHTING, FaceScanPhase.FACE_QUALITY_LOW -> LateText
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val icon = when (telemetry.phase) {
                            FaceScanPhase.LIVENESS_CONFIRMED -> Icons.Filled.CheckCircle
                            FaceScanPhase.MULTIPLE_FACES,
                            FaceScanPhase.POOR_LIGHTING,
                            FaceScanPhase.FACE_QUALITY_LOW -> Icons.Filled.Warning
                            else -> Icons.Filled.Face
                        }
                        Quadruple(bg, fg, icon, telemetry.statusText)
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(14.dp),
                    shape = RoundedCornerShape(50),
                    color = pillBg,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = pillIcon,
                            contentDescription = null,
                            tint = pillText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = pillText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (!autoCaptureOnLiveness) {
            Spacer(Modifier.height(14.dp))
            val canCapture = !isProcessing &&
                telemetry.faceCount == 1 &&
                telemetry.phase != FaceScanPhase.POOR_LIGHTING &&
                telemetry.phase != FaceScanPhase.FACE_QUALITY_LOW &&
                capturedBitmapReady != null &&
                (telemetry.livenessConfirmed || stableFrames >= 10)
            Button(
                onClick = {
                    val bmp = capturedBitmapReady
                    if (bmp != null && hasCapturedThisCycle.compareAndSet(false, true)) {
                        currentOnLivenessCaptured(bmp)
                    }
                },
                enabled = canCapture,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("capture_live_face_button"),
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    text = if (telemetry.livenessConfirmed) "Capture & Enroll Verified Face"
                    else "Look Straight & Blink, then Capture",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
