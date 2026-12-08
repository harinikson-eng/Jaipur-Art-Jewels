package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.KioskVoiceSpeaker
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.EmployeeSchedule
import com.example.data.model.ScanSuccessResult
import com.example.data.repository.KioskPasswordCheckResult
import com.example.domain.AttendanceRulesEngine
import com.example.domain.VoiceGreetingEngine
import com.example.ui.camera.LiveCameraOverlayMode
import com.example.ui.camera.LiveFaceCameraView
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.BrandLogoImage
import com.example.ui.components.ConnectivitySyncBanner
import com.example.ui.components.EmployeeAvatar
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.LateBg
import com.example.ui.theme.LateText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder
import com.example.ui.viewmodel.KioskScanState
import com.example.ui.viewmodel.KioskViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class KioskPasswordAction {
    UNLOCK_MODE,
    EXIT_KIOSK_ACCOUNT
}

@Composable
fun KioskRootScreen(
    viewModel: KioskViewModel,
    isAdminPreview: Boolean,
    onExitAdminPreview: (() -> Unit)? = null,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Pre-initialize Indian English TextToSpeech ONCE at Kiosk startup for <50ms greeting playback
    val voiceSpeaker = remember { KioskVoiceSpeaker(context) }
    DisposableEffect(Unit) {
        onDispose {
            voiceSpeaker.shutdown()
        }
    }

    val voiceReady by voiceSpeaker.isReady.collectAsStateWithLifecycle()
    val voiceUnavailable by voiceSpeaker.engineUnavailable.collectAsStateWithLifecycle()
    val localMuted by voiceSpeaker.localMuted.collectAsStateWithLifecycle()
    val isSpeaking by voiceSpeaker.isSpeaking.collectAsStateWithLifecycle()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val employees by viewModel.employees.collectAsStateWithLifecycle()
    val faceEnrollments by viewModel.faceEnrollments.collectAsStateWithLifecycle()
    val cachedIndexSize by viewModel.cachedIndexSize.collectAsStateWithLifecycle()
    val legacyIncompatibleCount by viewModel.legacyIncompatibleCount.collectAsStateWithLifecycle()
    val activeEngineLabel by viewModel.activeEngineLabel.collectAsStateWithLifecycle()
    val schedulesByEmp by viewModel.schedulesByEmployeeId.collectAsStateWithLifecycle()
    val todayAttendance by viewModel.todayAttendance.collectAsStateWithLifecycle()
    val kioskSecurity by viewModel.kioskSecurity.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val pendingSyncCount by viewModel.pendingSyncCount.collectAsStateWithLifecycle()
    val kioskLocked by viewModel.kioskLocked.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val resetTrigger by viewModel.resetTrigger.collectAsStateWithLifecycle()

    var showSummarySheet by remember { mutableStateOf(false) }
    var passwordPromptAction by remember { mutableStateOf<KioskPasswordAction?>(null) }
    var liveClockText by remember { mutableStateOf(AttendanceRulesEngine.formatCurrentClock(settings)) }
    var liveDateText by remember {
        mutableStateOf(AttendanceRulesEngine.formatDisplayDate(AttendanceRulesEngine.todayDateString(settings), settings))
    }

    LaunchedEffect(settings, voiceReady) {
        if (voiceReady) {
            voiceSpeaker.syncSettings(settings)
        }
    }

    LaunchedEffect(settings) {
        while (true) {
            liveClockText = AttendanceRulesEngine.formatCurrentClock(settings)
            liveDateText = AttendanceRulesEngine.formatDisplayDate(AttendanceRulesEngine.todayDateString(settings), settings)
            delay(1000L)
        }
    }

    BackHandler(enabled = kioskLocked || showSummarySheet || isAdminPreview) {
        when {
            kioskLocked -> passwordPromptAction = KioskPasswordAction.UNLOCK_MODE
            showSummarySheet -> showSummarySheet = false
            isAdminPreview -> onExitAdminPreview?.invoke()
        }
    }

    val activeEnrolledCount = remember(employees, faceEnrollments, cachedIndexSize) {
        val liveCount = run {
            val activeIds = employees.filter { it.active }.map { it.employeeId }.toSet()
            faceEnrollments.count { it.employeeId in activeIds && it.isReadyForLocalRecognition }
        }
        maxOf(liveCount, cachedIndexSize)
    }
    val legacyReEnrollCount = remember(employees, faceEnrollments, legacyIncompatibleCount) {
        val liveLegacy = run {
            val activeIds = employees.filter { it.active }.map { it.employeeId }.toSet()
            faceEnrollments.count { it.employeeId in activeIds && it.needsLocalReEnrollment }
        }
        maxOf(liveLegacy, legacyIncompatibleCount)
    }

    val presentTodayCount = remember(todayAttendance) {
        todayAttendance.count {
            it.status == AttendanceStatus.PRESENT.name ||
                it.status == AttendanceStatus.WORKING.name ||
                it.status == AttendanceStatus.LATE.name
        }
    }
    val currentlyWorkingCount = remember(todayAttendance) {
        todayAttendance.count {
            it.checkOutMillis == 0L &&
                (it.status == AttendanceStatus.WORKING.name || it.status == AttendanceStatus.LATE.name)
        }
    }

    val isCameraPaused = scanState !is KioskScanState.Ready || (showSummarySheet && !kioskLocked)
    val cameraOverlayMode = when {
        (showSummarySheet && !kioskLocked) || scanState is KioskScanState.Success ->
            LiveCameraOverlayMode.PAUSED_HIDDEN
        scanState is KioskScanState.Verifying ->
            LiveCameraOverlayMode.VERIFYING
        scanState is KioskScanState.NotRecognized || scanState is KioskScanState.Error ->
            LiveCameraOverlayMode.PAUSED_FAILURE
        else ->
            LiveCameraOverlayMode.ACTIVE
    }
    val cameraPausedStatusText = when (scanState) {
        is KioskScanState.NotRecognized -> "Not Recognized — Tap Scan Again"
        is KioskScanState.Error -> "Scan Paused — Tap Try Again"
        else -> "Scan Paused"
    }
    val effectiveVoiceOn = settings.voiceEnabled && !localMuted && !voiceUnavailable

    // Root Box keeps LiveFaceCameraView permanently mounted so CameraX & ML Kit stay warm (0ms repeat init!)
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PureWhite)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (isAdminPreview && !kioskLocked) {
                        IconButton(onClick = { onExitAdminPreview?.invoke() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Return to Admin")
                        }
                    } else {
                        Surface(
                            onClick = {
                                if (kioskLocked) {
                                    passwordPromptAction = KioskPasswordAction.UNLOCK_MODE
                                } else {
                                    viewModel.lockKiosk()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (kioskLocked) BabyPink else SoftPink,
                            border = BorderStroke(1.dp, SoftPinkBorder),
                            modifier = Modifier.testTag("kiosk_lock_toggle_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (kioskLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                    contentDescription = "Toggle kiosk lock",
                                    tint = RosePink,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (kioskLocked) "Locked" else "Lock",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RosePink,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Sound quick toggle (respects Admin voice setting & device TTS availability)
                        if (settings.voiceEnabled && !voiceUnavailable) {
                            Surface(
                                onClick = { voiceSpeaker.toggleLocalMute() },
                                shape = RoundedCornerShape(12.dp),
                                color = if (effectiveVoiceOn && voiceReady) MintGreen else SoftPink,
                                border = BorderStroke(1.dp, if (effectiveVoiceOn) MintGreen else SoftPinkBorder),
                                modifier = Modifier.testTag("kiosk_sound_toggle_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (effectiveVoiceOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                        contentDescription = if (effectiveVoiceOn) "Mute voice greeting" else "Enable sound",
                                        tint = if (effectiveVoiceOn) MintGreenText else SecondaryGrey,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    if (!effectiveVoiceOn) {
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Enable Sound",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DarkCharcoal
                                        )
                                    }
                                }
                            }
                        }

                        if (!kioskLocked) {
                            Surface(
                                onClick = { showSummarySheet = true },
                                shape = RoundedCornerShape(12.dp),
                                color = SoftPink,
                                border = BorderStroke(1.dp, SoftPinkBorder),
                                modifier = Modifier.testTag("kiosk_today_summary_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.ListAlt, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Today", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                                }
                            }
                        }
                        if (!isAdminPreview) {
                            Surface(
                                onClick = {
                                    passwordPromptAction = KioskPasswordAction.EXIT_KIOSK_ACCOUNT
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = PureWhite,
                                border = BorderStroke(1.dp, SoftPinkBorder),
                                modifier = Modifier.testTag("kiosk_exit_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Exit Kiosk", tint = RosePink, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Exit", style = MaterialTheme.typography.labelSmall, color = RosePink, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                BrandLogoImage(height = 46.dp)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Attendance Kiosk",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = DarkCharcoal
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CalendarToday, contentDescription = null, tint = RosePink, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(liveDateText, style = MaterialTheme.typography.labelMedium, color = DarkCharcoal)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Schedule, contentDescription = null, tint = RosePink, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(liveClockText, style = MaterialTheme.typography.labelMedium, color = RosePink, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (activeEnrolledCount > 0) MintGreen else SoftPink
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Face,
                            contentDescription = null,
                            tint = if (activeEnrolledCount > 0) MintGreenText else RosePink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (activeEnrolledCount > 0) {
                                "$activeEnrolledCount Active Local Face(s) Ready • $activeEngineLabel"
                            } else if (legacyReEnrollCount > 0) {
                                "$legacyReEnrollCount Legacy Face(s) Need Local AI Re-Enrollment"
                            } else {
                                "Syncing Local Face Index..."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeEnrolledCount > 0) MintGreenText else RosePink
                        )
                    }
                }

                if (legacyReEnrollCount > 0 && activeEnrolledCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = LateBg
                    ) {
                        Text(
                            text = "$legacyReEnrollCount employee(s) still use legacy templates — Admin can re-enroll them in Settings → Face Diagnostics.",
                            style = MaterialTheme.typography.labelSmall,
                            color = LateText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                ConnectivitySyncBanner(
                    isOnline = isOnline,
                    pendingCount = pendingSyncCount,
                    onSyncNow = { viewModel.syncNow() }
                )

                Spacer(Modifier.height(10.dp))

                Box(modifier = Modifier.fillMaxWidth()) {
                    LiveFaceCameraView(
                        isProcessing = isCameraPaused,
                        overlayMode = cameraOverlayMode,
                        pausedStatusText = cameraPausedStatusText,
                        autoCaptureOnLiveness = true,
                        resetTrigger = resetTrigger,
                        onCaptureMetrics = { metrics ->
                            viewModel.onCaptureMetricsReported(metrics)
                        },
                        onLivenessCaptured = { bitmap ->
                            viewModel.onLiveLivenessCaptured(bitmap)
                        },
                        onLivenessBurstCaptured = { frames ->
                            viewModel.onLiveLivenessBurstCaptured(frames)
                        }
                    )

                    val verifyingState = scanState as? KioskScanState.Verifying
                    if (verifyingState != null) {
                        val isVerifiedBrief = verifyingState.stageText.startsWith("Face Verified")
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(24.dp))
                                .background(DarkCharcoal.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(shape = RoundedCornerShape(18.dp), color = PureWhite, shadowElevation = 4.dp) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (isVerifiedBrief) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = "Face Verified",
                                            tint = MintGreenText,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    } else {
                                        CircularProgressIndicator(
                                            color = RosePink,
                                            modifier = Modifier.size(30.dp),
                                            strokeWidth = 3.dp
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = verifyingState.stageText,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isVerifiedBrief) MintGreenText else DarkCharcoal
                                    )
                                    if (verifyingState.isSlowNetwork) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "Please hold still for a moment",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SecondaryGrey
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                when (val st = scanState) {
                    is KioskScanState.NotRecognized -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = AbsentBg,
                            border = BorderStroke(1.dp, AbsentText.copy(alpha = 0.3f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = AbsentText)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Face Not Recognized", style = MaterialTheme.typography.titleSmall, color = AbsentText, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(st.reason, style = MaterialTheme.typography.bodySmall, color = DarkCharcoal)
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { viewModel.resetScanner() },
                                    colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("kiosk_retry_scan_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan Again")
                                }
                            }
                        }
                    }
                    is KioskScanState.Error -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = AbsentBg
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(st.message, style = MaterialTheme.typography.bodyMedium, color = AbsentText)
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { viewModel.resetScanner() },
                                    colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Try Again")
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "Please Look at the Camera",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = DarkCharcoal
                        )
                        Text(
                            text = "First scan records Check-In • Second scan records Check-Out",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = MintGreen
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Groups, contentDescription = null, tint = MintGreenText, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Present Today", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                                Text(
                                    presentTodayCount.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MintGreenText
                                )
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = MintGreen.copy(alpha = 0.72f)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Wifi, contentDescription = null, tint = MintGreenText, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Currently Working", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                                Text(
                                    currentlyWorkingCount.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MintGreenText
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Personalized Attendance Success Overlay (renders above warm camera so next scan has 0ms camera init)
        AnimatedVisibility(
            visible = scanState is KioskScanState.Success,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val successState = scanState as? KioskScanState.Success
            if (successState != null) {
                KioskSuccessScreen(
                    result = successState.result,
                    settings = settings,
                    dateText = liveDateText,
                    voiceSpeaker = voiceSpeaker,
                    isSpeaking = isSpeaking,
                    onDone = {
                        voiceSpeaker.stop()
                        viewModel.resetScanner()
                    }
                )
            }
        }

        // Office Today's Attendance Read-Only Overlay
        AnimatedVisibility(
            visible = showSummarySheet && !kioskLocked,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            KioskOfficeSummaryScreen(
                companyName = settings.companyName,
                dateText = liveDateText,
                presentCount = presentTodayCount,
                workingCount = currentlyWorkingCount,
                records = todayAttendance,
                schedulesByEmp = schedulesByEmp,
                settings = settings,
                onBack = { showSummarySheet = false }
            )
        }
    }

    passwordPromptAction?.let { action ->
        var passwordInput by remember(action) { mutableStateOf("") }
        var showPassword by remember(action) { mutableStateOf(false) }
        var errorMessage by remember(action) { mutableStateOf<String?>(null) }
        var verifying by remember(action) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!verifying) passwordPromptAction = null },
            containerColor = PureWhite,
            title = {
                Text(
                    "Admin Authorization Required",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = DarkCharcoal
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter Kiosk Password to Exit",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SecondaryGrey
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it; errorMessage = null },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("kiosk_exit_password_input")
                    )
                    errorMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = AbsentText, fontWeight = FontWeight.SemiBold)
                    }
                    if (!kioskSecurity.passwordConfigured) {
                        Text(
                            "No Kiosk Password has been set by Admin yet. Configure one in Admin Dashboard → Settings → Security → Kiosk Password Management.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RosePink
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            verifying = true
                            val result = viewModel.verifyKioskExitPassword(passwordInput)
                            verifying = false
                            when (result) {
                                KioskPasswordCheckResult.Verified -> {
                                    passwordPromptAction = null
                                    if (action == KioskPasswordAction.EXIT_KIOSK_ACCOUNT) {
                                        voiceSpeaker.stop()
                                        viewModel.clearCachedBiometrics()
                                        onSignOut()
                                    }
                                }
                                KioskPasswordCheckResult.NotConfigured -> {
                                    errorMessage = "Kiosk Password is not configured yet. Ask Admin to set a Kiosk Password first."
                                }
                                is KioskPasswordCheckResult.Incorrect -> {
                                    errorMessage = "Incorrect Password (${result.attemptsRemaining} attempt(s) left before cooldown)."
                                }
                                is KioskPasswordCheckResult.LockedOut -> {
                                    errorMessage = "Too many failed attempts. Try again in ${result.secondsRemaining}s."
                                }
                            }
                        }
                    },
                    enabled = !verifying && passwordInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                    modifier = Modifier.testTag("verify_and_exit_kiosk_button")
                ) {
                    if (verifying) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = PureWhite, strokeWidth = 2.dp)
                    } else {
                        Text("Verify & Exit")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { passwordPromptAction = null },
                    enabled = !verifying
                ) {
                    Text("Cancel", color = SecondaryGrey)
                }
            }
        )
    }
}

@Composable
private fun KioskSuccessScreen(
    result: ScanSuccessResult,
    settings: CompanySettings,
    dateText: String,
    voiceSpeaker: KioskVoiceSpeaker,
    isSpeaking: Boolean,
    onDone: () -> Unit
) {
    val greetingPayload = remember(result.eventId, settings) {
        VoiceGreetingEngine.buildGreeting(result, settings)
    }

    var speechDone by remember(result.eventId) { mutableStateOf(!greetingPayload.shouldSpeak) }
    var minDisplayDone by remember(result.eventId) { mutableStateOf(false) }
    var secondsLeft by remember(result.eventId) { mutableIntStateOf(5) }

    // Trigger Smart Voice Greeting strictly AFTER attendance has been committed (unique eventId protected)
    LaunchedEffect(result.eventId) {
        if (greetingPayload.shouldSpeak) {
            voiceSpeaker.speakForAttendanceEvent(
                eventId = result.eventId.ifBlank { "${result.employee.employeeId}_${result.formattedTime}" },
                message = greetingPayload.spokenMessage,
                settings = settings,
                onComplete = { speechDone = true }
            )
        } else {
            speechDone = true
        }
    }

    // Readable display timer; auto-returns only after BOTH timer and voice greeting finish
    LaunchedEffect(result.eventId) {
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        }
        minDisplayDone = true
    }

    LaunchedEffect(minDisplayDone, speechDone) {
        if (minDisplayDone && speechDone) {
            delay(350L)
            onDone()
        }
    }

    val isCheckIn = result.eventType.equals("IN", ignoreCase = true)
    val statusBadgeText = when {
        isCheckIn && result.lateMinutes > 0L -> "Late Check-In (+${result.lateMinutes}m)"
        isCheckIn -> "On Time • Checked In"
        else -> "Checked Out • Present"
    }
    val statusBadgeBg = if (isCheckIn && result.lateMinutes > 0L) LateBg else MintGreen
    val statusBadgeFg = if (isCheckIn && result.lateMinutes > 0L) LateText else MintGreenText

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BrandLogoImage(height = 38.dp)
            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MintGreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Attendance confirmed",
                    tint = MintGreenText,
                    modifier = Modifier.size(40.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            // Time-of-Day Headline: GOOD MORNING! / GOOD AFTERNOON! / GOOD EVENING! / THANK YOU!
            Text(
                text = greetingPayload.headline,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = RosePink,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = if (isCheckIn) "Check-In Successful" else greetingPayload.subheadline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MintGreenText,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(16.dp))

            EmployeeAvatar(
                photoBase64 = result.evidencePhotoBase64.ifBlank { result.employee.profilePhotoBase64 },
                name = result.employee.fullName,
                size = 88.dp
            )

            Spacer(Modifier.height(10.dp))

            Text(
                text = result.employee.fullName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = DarkCharcoal,
                textAlign = TextAlign.Center
            )
            Text(
                text = "${result.employee.employeeId} • ${result.employee.designation}",
                style = MaterialTheme.typography.bodyMedium,
                color = SecondaryGrey
            )

            Spacer(Modifier.height(10.dp))

            Surface(shape = RoundedCornerShape(50), color = statusBadgeBg) {
                Text(
                    text = statusBadgeText,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusBadgeFg
                )
            }

            if (isSpeaking) {
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(50), color = SoftPink, border = BorderStroke(1.dp, SoftPinkBorder)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Playing voice greeting",
                            tint = RosePink,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Playing Voice Greeting...",
                            style = MaterialTheme.typography.labelSmall,
                            color = RosePink,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = SoftPink,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryGrey
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isCheckIn) "Check-In Time" else "Check-Out Time",
                        style = MaterialTheme.typography.labelMedium,
                        color = SecondaryGrey
                    )
                    Text(
                        text = result.formattedTime,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )

                    if (isCheckIn) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = greetingPayload.subheadline,
                            style = MaterialTheme.typography.titleSmall,
                            color = RosePink,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        if (result.workingMinutes > 0L) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Total Working Hours: ${AttendanceRulesEngine.formatWorkingDurationFull(result.workingMinutes)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = RosePink,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (result.overtimeMinutes > 0L) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Overtime: +${AttendanceRulesEngine.formatWorkingDurationShort(result.overtimeMinutes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MintGreenText,
                                fontWeight = FontWeight.Bold
                            )
                        } else if (result.shortMinutes > 0L) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Short Hours: -${AttendanceRulesEngine.formatWorkingDurationShort(result.shortMinutes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = AbsentText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (result.queuedOffline) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Saved offline — Attendance Sync Pending",
                            style = MaterialTheme.typography.labelMedium,
                            color = RosePink
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("kiosk_success_ok_button"),
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = when {
                        secondsLeft > 0 -> "Done (Returning in ${secondsLeft}s)"
                        !speechDone -> "Done (Finishing greeting...)"
                        else -> "Next Employee"
                    }
                )
            }
        }
    }
}

@Composable
private fun KioskOfficeSummaryScreen(
    companyName: String,
    dateText: String,
    presentCount: Int,
    workingCount: Int,
    records: List<AttendanceRecord>,
    schedulesByEmp: Map<String, EmployeeSchedule>,
    settings: CompanySettings,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to scanner")
            }
            Column {
                Text("Office Attendance Today", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("$companyName • $dateText (Read-Only)", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = MintGreen) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(presentCount.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MintGreenText)
                    Text("Present Today", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                }
            }
            Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = SoftPink) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(workingCount.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = RosePink)
                    Text("Currently Working", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (records.isEmpty()) {
                item {
                    Text("No check-ins recorded yet today.", color = SecondaryGrey, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                items(records, key = { it.employeeId }) { rec ->
                    val status = AttendanceRulesEngine.resolveEffectiveStatus(
                        rec,
                        rec.date,
                        settings,
                        schedulesByEmp[rec.employeeId]
                    ) ?: AttendanceStatus.WORKING
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, SoftPinkBorder)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rec.employeeName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "In: ${rec.checkInTime}   Out: ${rec.checkOutTime ?: "--"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryGrey
                                )
                            }
                            AttendanceStatusPill(status)
                        }
                    }
                }
            }
        }
    }
}
