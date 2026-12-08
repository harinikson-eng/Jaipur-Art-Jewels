package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.ImageCompressionUtils
import com.example.data.model.Employee
import com.example.domain.LOCAL_EMBEDDING_MODEL_VERSION
import com.example.domain.LocalFaceEngine
import com.example.ui.camera.LiveFaceCameraView
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder

@Composable
fun FaceEnrollmentScreen(
    employee: Employee,
    isBusy: Boolean,
    onBack: () -> Unit,
    onSaveEnrollment: (
        referencePortraitBase64: String,
        localEmbedding: List<Double>,
        embeddingModelVersion: String,
        consentGiven: Boolean
    ) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var consentChecked by remember { mutableStateOf(false) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var resetTrigger by remember { mutableIntStateOf(0) }

    var isExtractingEmbedding by remember { mutableStateOf(false) }
    var extractedEmbedding by remember { mutableStateOf<List<Double>?>(null) }
    var extractionSummary by remember { mutableStateOf<String?>(null) }
    var extractionError by remember { mutableStateOf<String?>(null) }

    // Pre-warm on-device MobileFaceNet model once when opening enrollment screen
    LaunchedEffect(Unit) {
        try {
            LocalFaceEngine.getInstance(context).warmUp()
        } catch (_: Exception) {
        }
    }

    // Automatically run on-device face alignment & MobileFaceNet 192-d embedding extraction on capture
    LaunchedEffect(capturedBitmap) {
        val bmp = capturedBitmap
        if (bmp == null) {
            isExtractingEmbedding = false
            extractedEmbedding = null
            extractionSummary = null
            extractionError = null
            return@LaunchedEffect
        }
        isExtractingEmbedding = true
        extractedEmbedding = null
        extractionSummary = null
        extractionError = null

        val result = LocalFaceEngine.getInstance(context).extractEnrollmentEmbedding(bmp)
        result.fold(
            onSuccess = { output ->
                if (!output.alignedFaceBitmap.isRecycled) {
                    output.alignedFaceBitmap.recycle()
                }
                val totalMs = output.detectionMs + output.alignmentMs + output.preprocessingMs + output.inferenceMs
                extractedEmbedding = output.embedding.map { it.toDouble() }
                extractionSummary = "${output.embeddingDimensions}-D Local MobileFaceNet Embedding Verified (${totalMs} ms • L2 Unit Norm • ${output.engineLabel})"
                extractionError = null
            },
            onFailure = { err ->
                extractedEmbedding = null
                extractionSummary = null
                extractionError = err.localizedMessage ?: "Could not extract a clear local face embedding. Please retake in clear light."
            }
        )
        isExtractingEmbedding = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column {
                Text("Face Enrollment (Local AI)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${employee.fullName} (${employee.employeeId})", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Biometric Consent Card (Mandatory before camera activation)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = SoftPink,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Checkbox(
                        checked = consentChecked,
                        onCheckedChange = { consentChecked = it },
                        colors = CheckboxDefaults.colors(checkedColor = RosePink),
                        modifier = Modifier.testTag("biometric_consent_checkbox")
                    )
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Security, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Employee Biometric Consent",
                                style = MaterialTheme.typography.titleSmall,
                                color = DarkCharcoal
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "I confirm ${employee.fullName} has consented to capturing their live face and generating an on-device MobileFaceNet biometric embedding exclusively for Jaipur Art Jewels attendance. Zero external AI APIs are called.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            if (!consentChecked) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Confirm consent above to start live on-device face enrollment.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SecondaryGrey
                        )
                    }
                }
            } else if (capturedBitmap == null) {
                LiveFaceCameraView(
                    isProcessing = isBusy,
                    autoCaptureOnLiveness = false,
                    resetTrigger = resetTrigger,
                    onLivenessCaptured = { bmp ->
                        capturedBitmap = bmp
                    }
                )
            } else {
                // Captured Portrait & Local Embedding Review
                val reviewedBitmap = capturedBitmap
                if (reviewedBitmap != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = SoftPink,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MintGreenText)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Live Liveness Portrait Captured",
                                style = MaterialTheme.typography.titleSmall,
                                color = MintGreenText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Image(
                            bitmap = reviewedBitmap.asImageBitmap(),
                            contentDescription = "Captured enrollment face",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(240.dp)
                                .clip(RoundedCornerShape(20.dp))
                        )
                        Spacer(Modifier.height(12.dp))

                        // On-device MobileFaceNet embedding extraction status banner
                        val currentSummary = extractionSummary
                        val currentError = extractionError
                        when {
                            isExtractingEmbedding -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = PureWhite
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = RosePink, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            "Aligning face & generating 192-D local embedding...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DarkCharcoal
                                        )
                                    }
                                }
                            }
                            currentSummary != null -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MintGreen
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MintGreenText, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            currentSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MintGreenText,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            currentError != null -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = AbsentBg
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = AbsentText, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            currentError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AbsentText,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    capturedBitmap = null
                                    resetTrigger++
                                },
                                enabled = !isBusy && !isExtractingEmbedding,
                                modifier = Modifier.weight(1f).height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, RosePink)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, tint = RosePink, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retake", color = RosePink)
                            }
                            Button(
                                onClick = {
                                    val emb = extractedEmbedding
                                    if (emb != null && !reviewedBitmap.isRecycled) {
                                        val base64 = ImageCompressionUtils.bitmapToCompressedBase64(reviewedBitmap, 360, 76)
                                        onSaveEnrollment(base64, emb, LOCAL_EMBEDDING_MODEL_VERSION, consentChecked)
                                    }
                                },
                                enabled = !isBusy && !isExtractingEmbedding && extractedEmbedding != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("confirm_face_enrollment_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = PureWhite, strokeWidth = 2.dp)
                                } else {
                                    Text("Save Enrollment")
                                }
                            }
                        }
                    }
                }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
