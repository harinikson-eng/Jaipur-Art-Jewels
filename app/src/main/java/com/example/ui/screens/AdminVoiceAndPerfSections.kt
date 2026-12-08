package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppCheckManager
import com.example.core.AppCheckTokenCheckResult
import kotlinx.coroutines.launch
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.domain.AttendanceRulesEngine
import com.example.domain.FaceRecognitionSelfTestReport
import com.example.domain.LocalFaceMatcher
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.IncompleteBg
import com.example.ui.theme.IncompleteText
import com.example.ui.theme.LateBg
import com.example.ui.theme.LateText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder
import java.util.Locale

private fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0 ms"
    return if (ms >= 1000L) {
        String.format(Locale.US, "%.2f s (%d ms)", ms / 1000.0, ms)
    } else {
        "$ms ms"
    }
}

/**
 * Admin-Only Face Recognition Speed & Stage Performance Diagnostics Panel.
 * Displays strictly real measured timings recorded by the Office Kiosk pipeline.
 */
@Composable
fun RecognitionPerformanceCard(
    metrics: RecognitionPerformanceMetrics,
    settings: CompanySettings
) {
    val status = metrics.performanceStatus
    val (statusBg, statusFg) = when (status) {
        "Excellent", "Good" -> MintGreen to MintGreenText
        "Needs Optimization" -> LateBg to LateText
        "Slow" -> AbsentBg to AbsentText
        else -> IncompleteBg to IncompleteText
    }
    val hasData = metrics.totalVerifiedScans > 0L || metrics.failedRecognitionCount > 0L
    val updatedMillis = metrics.updatedAt?.toDate()?.time ?: 0L

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_recognition_performance_card"),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder),
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Speed, contentDescription = null, tint = RosePink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Recognition Speed Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = statusBg) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Target: 2–3s (Excellent 0–2s • Good 2–3s • Needs Opt 3–4s • Slow >4s)",
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryGrey
            )

            if (!hasData) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = SoftPink
                ) {
                    Text(
                        text = "No live Kiosk scans measured yet. Complete a face scan at the Office Kiosk to inspect real per-stage latency timings here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryGrey,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PerfMetricTile(
                        label = "Last Total",
                        value = formatDurationMs(metrics.totalVerificationMs),
                        bg = SoftPink,
                        fg = RosePink,
                        modifier = Modifier.weight(1f)
                    )
                    PerfMetricTile(
                        label = "Average (${metrics.totalVerifiedScans})",
                        value = formatDurationMs(metrics.averageVerificationMs),
                        bg = MintGreen,
                        fg = MintGreenText,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = SoftPinkBorder)

                PerfStageRow("Camera Initialization", formatDurationMs(metrics.cameraInitMs))
                PerfStageRow("Face Detection (ML Kit)", formatDurationMs(metrics.faceDetectionMs))
                if (metrics.faceAlignmentMs > 0L || metrics.facePreprocessingMs > 0L || metrics.embeddingInferenceMs > 0L) {
                    PerfStageRow("Face Alignment (Eye Roll)", formatDurationMs(metrics.faceAlignmentMs))
                    PerfStageRow("Face Preprocessing (112×112)", formatDurationMs(metrics.facePreprocessingMs))
                    PerfStageRow("Embedding Inference (LiteRT)", formatDurationMs(metrics.embeddingInferenceMs))
                } else {
                    PerfStageRow("Descriptor & Embedding Pipeline", formatDurationMs(metrics.descriptorGenerationMs))
                }
                PerfStageRow("Liveness Verification", formatDurationMs(metrics.livenessVerificationMs))
                PerfStageRow(
                    "Biometric Reference Lookup",
                    "${formatDurationMs(metrics.referenceLookupMs)} (${if (metrics.cacheHit) "Cache Hit" else "Cold Sync"})"
                )
                PerfStageRow("Face Matching (Cosine)", formatDurationMs(metrics.faceMatchingMs))
                PerfStageRow("Attendance Batch Commit", formatDurationMs(metrics.attendanceCommitMs))

                HorizontalDivider(color = SoftPinkBorder)

                if (metrics.embeddingDimensions > 0) {
                    val integrityLabel = buildString {
                        append("${metrics.embeddingDimensions}D")
                        append(if (metrics.embeddingValid) " • Valid" else " • Invalid")
                        append(if (metrics.embeddingNormalized) " • L2 Unit Norm" else " • Unnormalized")
                    }
                    PerfStageRow("Embedding Status (Private)", integrityLabel)
                }
                if (metrics.lastMatchingThreshold > 0.0 || metrics.lastSimilarityScore > 0.0) {
                    val outcomeLabel = if (metrics.lastMatchSucceeded) "Matched" else "Not Recognized"
                    PerfStageRow("Last Match Result", outcomeLabel)
                    PerfStageRow(
                        "Last Similarity vs Threshold",
                        String.format(
                            Locale.US,
                            "%.3f / %.2f",
                            metrics.lastSimilarityScore,
                            if (metrics.lastMatchingThreshold > 0.0) metrics.lastMatchingThreshold else settings.faceMatchThreshold
                        )
                    )
                    if (metrics.lastSecondBestScore > 0.0) {
                        PerfStageRow(
                            "Runner-Up Similarity",
                            String.format(Locale.US, "%.3f", metrics.lastSecondBestScore)
                        )
                    }
                }
                if (metrics.lastFailureReason.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = AbsentBg
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = AbsentText, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Last Failure Reason: ${metrics.lastFailureReason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AbsentText
                            )
                        }
                    }
                }

                PerfStageRow("Cached Active Faces Indexed", "${metrics.cachedIndexSize}")
                PerfStageRow("Failed Recognition Count", "${metrics.failedRecognitionCount}")
                if (metrics.lastModelUsed.isNotBlank()) {
                    PerfStageRow("Verification Engine", metrics.lastModelUsed)
                }
                if (updatedMillis > 0L) {
                    PerfStageRow(
                        "Last Measured",
                        AttendanceRulesEngine.formatEpochToDateTime(updatedMillis, settings)
                    )
                }
            }
        }
    }
}

/**
 * Admin-Only Local Face Recognition Self-Test & Threshold Calibration Card.
 * Runs controlled on-device verification against existing enrolled employees without writing
 * attendance records or exposing raw embedding vectors.
 */
@Composable
fun FaceRecognitionSelfTestCard(
    settings: CompanySettings,
    employeesById: Map<String, Employee>,
    isBusy: Boolean,
    selfTestRunning: Boolean,
    selfTestReport: FaceRecognitionSelfTestReport?,
    onSaveSettings: (CompanySettings) -> Unit,
    onRunSelfTest: () -> Unit,
    onEnrollFace: (Employee) -> Unit
) {
    val savedThreshold = LocalFaceMatcher.sanitizeThreshold(settings.faceMatchThreshold.toFloat())
    var thresholdDraft by remember(savedThreshold) { mutableFloatStateOf(savedThreshold) }
    val thresholdChanged = kotlin.math.abs(thresholdDraft - savedThreshold) >= 0.005f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_face_self_test_card"),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder),
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Science, contentDescription = null, tint = RosePink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Recognition Calibration & Self-Test",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )
                }
            }

            // Configurable validated Face Matching Threshold
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SoftPink
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Tune, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Cosine Match Threshold",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = DarkCharcoal
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.2f", thresholdDraft),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = RosePink
                        )
                    }
                    Slider(
                        value = thresholdDraft,
                        onValueChange = { raw ->
                            val rounded = kotlin.math.round(raw * 100f) / 100f
                            thresholdDraft = LocalFaceMatcher.sanitizeThreshold(rounded)
                        },
                        valueRange = LocalFaceMatcher.MIN_CONFIGURABLE_THRESHOLD..LocalFaceMatcher.MAX_CONFIGURABLE_THRESHOLD,
                        colors = SliderDefaults.colors(thumbColor = RosePink, activeTrackColor = RosePink),
                        modifier = Modifier.testTag("face_threshold_slider")
                    )
                    Text(
                        text = "Recommended: 0.60–0.65 (Default 0.62). Lower = more tolerant of lighting; higher = stricter verification.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryGrey
                    )
                    if (thresholdChanged) {
                        Button(
                            onClick = {
                                val sanitized = LocalFaceMatcher.sanitizeThreshold(thresholdDraft).toDouble()
                                onSaveSettings(settings.copy(faceMatchThreshold = sanitized))
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_face_threshold_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(String.format(Locale.US, "Save Threshold (%.2f)", thresholdDraft))
                        }
                    }
                }
            }

            Text(
                text = "Runs the exact shared preprocessing + MobileFaceNet-192 pipeline locally against enrolled employee portraits to verify alignment consistency and cross-employee separation. Does not record attendance.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )

            Button(
                onClick = onRunSelfTest,
                enabled = !selfTestRunning && !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("admin_test_face_recognition_button")
            ) {
                if (selfTestRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = PureWhite, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Testing Local Recognition Pipeline...")
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test Face Recognition")
                }
            }

            if (selfTestReport != null) {
                val allPassed = selfTestReport.totalActiveEnrolled > 0 &&
                    selfTestReport.needsReEnrollCount == 0 &&
                    selfTestReport.crossSeparationPassed
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (allPassed) MintGreen else LateBg
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (allPassed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                contentDescription = null,
                                tint = if (allPassed) MintGreenText else LateText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = selfTestReport.summaryMessage,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (allPassed) MintGreenText else LateText
                            )
                        }
                        PerfStageRow("Engine", selfTestReport.engineLabel)
                        PerfStageRow("Threshold Tested", String.format(Locale.US, "%.2f", selfTestReport.thresholdUsed))
                        PerfStageRow("Total Diagnostic Time", formatDurationMs(selfTestReport.totalDurationMs))
                        selfTestReport.highestCrossEmployeeSimilarity?.let { cross ->
                            PerfStageRow(
                                "Highest Cross-Employee Similarity",
                                String.format(
                                    Locale.US,
                                    "%.3f (%s)",
                                    cross,
                                    if (selfTestReport.crossSeparationPassed) "Distinct" else "Overlap Risk"
                                )
                            )
                        }
                    }
                }

                selfTestReport.entries.forEach { entry ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, if (entry.selfMatchPassed) MintGreen else LateBg)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${entry.employeeName} (${entry.employeeId})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = DarkCharcoal
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (entry.selfMatchPassed) MintGreen else AbsentBg
                                ) {
                                    Text(
                                        text = if (entry.selfMatchPassed) {
                                            String.format(Locale.US, "PASS %.3f", entry.selfMatchScore)
                                        } else {
                                            String.format(Locale.US, "RE-ENROLL %.3f", entry.selfMatchScore)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.selfMatchPassed) MintGreenText else AbsentText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                            if (entry.embeddingDimensions > 0) {
                                Text(
                                    text = "${entry.embeddingDimensions}D • ${if (entry.embeddingNormalized) "L2 Unit Norm" else "Unnormalized"} • Det ${entry.detectionMs}ms • Align ${entry.alignmentMs}ms • Inf ${entry.inferenceMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SecondaryGrey
                                )
                            }
                            if (!entry.selfMatchPassed) {
                                val emp = employeesById[entry.employeeId]
                                if (emp != null) {
                                    OutlinedButton(
                                        onClick = { onEnrollFace(emp) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Filled.Face, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Re-Enroll ${emp.fullName} Now", color = RosePink)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PerfMetricTile(
    label: String,
    value: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = bg) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}

@Composable
private fun PerfStageRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        Text(value, style = MaterialTheme.typography.bodySmall, color = DarkCharcoal, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Admin-Only Firebase App Check Security & Token Diagnostics Card.
 * Never exposes secret keys or raw JWT token values — displays only provider health & attestation status.
 */
@Composable
fun AppCheckDiagnosticsCard(
    settings: CompanySettings
) {
    val snapshot by AppCheckManager.diagnostics.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var isTesting by remember { mutableStateOf(false) }
    var testResultBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val (badgeLabel, badgeBg, badgeFg) = when {
        !snapshot.initialized -> Triple("Init Error", AbsentBg, AbsentText)
        snapshot.lastTokenHealthy == true -> Triple("Token Valid", MintGreen, MintGreenText)
        snapshot.lastTokenHealthy == false -> Triple("Action Needed", AbsentBg, AbsentText)
        else -> Triple("Ready", SoftPink, RosePink)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_app_check_diagnostics_card"),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder),
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = RosePink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Firebase App Check Status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            PerfStageRow("Active Provider", snapshot.providerMode.displayLabel)
            PerfStageRow("Auto Token Refresh", if (snapshot.autoRefreshEnabled) "Enabled" else "Disabled")
            PerfStageRow("reCAPTCHA Site Key", if (snapshot.recaptchaSiteKeyConfigured) "Configured" else "Missing")
            if (snapshot.projectId.isNotBlank()) {
                PerfStageRow("Firebase Project", snapshot.projectId)
            }
            if (snapshot.lastTokenExpiresAtMillis > 0L) {
                PerfStageRow(
                    "Token Valid Until",
                    AttendanceRulesEngine.formatEpochToDateTime(snapshot.lastTokenExpiresAtMillis, settings)
                )
            }

            val errorSummary = snapshot.lastErrorSummary
            if (!errorSummary.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = AbsentBg
                ) {
                    Text(
                        text = "Last Issue: $errorSummary",
                        style = MaterialTheme.typography.bodySmall,
                        color = AbsentText,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            testResultBanner?.let { (ok, msg) ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = if (ok) MintGreen else AbsentBg
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (ok) MintGreenText else AbsentText,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    if (!isTesting) {
                        isTesting = true
                        testResultBanner = null
                        scope.launch {
                            when (val res = AppCheckManager.ensureValidAppCheckToken(forceRefreshFirst = true)) {
                                is AppCheckTokenCheckResult.Valid -> {
                                    val expText = AttendanceRulesEngine.formatEpochToDateTime(res.expireTimeMillis, settings)
                                    testResultBanner = true to "App Check token verified via ${res.providerMode.displayLabel} (valid until $expText)."
                                }
                                is AppCheckTokenCheckResult.Invalid -> {
                                    testResultBanner = false to res.userMessage
                                }
                            }
                            isTesting = false
                        }
                    }
                },
                enabled = !isTesting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verify_app_check_token_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = RosePink, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Verifying App Check Token...", color = RosePink)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = RosePink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verify App Check Token", color = RosePink)
                }
            }
        }
    }
}
