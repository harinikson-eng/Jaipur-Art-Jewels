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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.DeviceVoiceOption
import com.example.core.KioskVoiceSpeaker
import com.example.core.RoleConfig
import com.example.core.VoiceDiagnosticsSnapshot
import com.example.data.model.CompanySettings
import com.example.domain.VoiceGreetingEngine
import com.example.domain.VoiceSelectionPolicy
import com.example.ui.components.WrapChipsLayout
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
import java.util.Locale

/**
 * Admin Dashboard -> Settings -> Voice & Greetings configuration & real-device diagnostics panel.
 * Persists global voice preferences into the existing `settings/company` Firestore document
 * (Admin-only write; Office Kiosk harinikson@gmail.com uses settings read-only).
 * Zero paid AI voice APIs — uses native Android TextToSpeech with genuine installed voices.
 */
@Composable
fun VoiceAndGreetingsSettingsSection(
    settings: CompanySettings,
    isBusy: Boolean,
    onSaveSettings: (CompanySettings) -> Unit
) {
    val context = LocalContext.current
    val previewSpeaker = remember { KioskVoiceSpeaker(context) }
    DisposableEffect(Unit) {
        onDispose { previewSpeaker.shutdown() }
    }

    val isReady by previewSpeaker.isReady.collectAsStateWithLifecycle()
    val isSpeaking by previewSpeaker.isSpeaking.collectAsStateWithLifecycle()
    val voiceUnavailable by previewSpeaker.engineUnavailable.collectAsStateWithLifecycle()
    val activeVoiceLabel by previewSpeaker.activeVoiceLabel.collectAsStateWithLifecycle()
    val availableVoices by previewSpeaker.availableVoices.collectAsStateWithLifecycle()
    val diagnostics by previewSpeaker.diagnostics.collectAsStateWithLifecycle()

    var voiceEnabled by remember(settings) { mutableStateOf(settings.voiceEnabled) }
    var checkInEnabled by remember(settings) { mutableStateOf(settings.checkInGreetingEnabled) }
    var checkOutEnabled by remember(settings) { mutableStateOf(settings.checkOutGreetingEnabled) }
    var voiceType by remember(settings) { mutableStateOf(settings.voiceType.ifBlank { "FEMALE_IN" }) }
    var selectedVoiceName by remember(settings) { mutableStateOf(settings.selectedVoiceName.trim()) }
    var preferredLanguage by remember(settings) {
        mutableStateOf(VoiceSelectionPolicy.sanitizeLanguage(settings.preferredLanguage))
    }
    var speakingRate by remember(settings) {
        mutableFloatStateOf(VoiceSelectionPolicy.sanitizeRate(settings.speakingRate))
    }
    var voicePitch by remember(settings) {
        mutableFloatStateOf(VoiceSelectionPolicy.sanitizePitch(settings.voicePitch))
    }
    var voiceVolume by remember(settings) {
        mutableFloatStateOf(settings.voiceVolume.toFloat().coerceIn(0.0f, 1.0f))
    }
    var customCheckInTemplate by remember(settings) {
        mutableStateOf(settings.greetingTemplates["checkIn"].orEmpty())
    }
    var customCheckOutTemplate by remember(settings) {
        mutableStateOf(settings.greetingTemplates["checkOut"].orEmpty())
    }
    var showAllDeviceVoices by remember { mutableStateOf(false) }
    var installerFeedback by remember { mutableStateOf<String?>(null) }

    val checkInValidation = remember(customCheckInTemplate) {
        VoiceGreetingEngine.validateTemplate(customCheckInTemplate)
    }
    val checkOutValidation = remember(customCheckOutTemplate) {
        VoiceGreetingEngine.validateTemplate(customCheckOutTemplate)
    }

    val draftSettings = remember(
        settings,
        voiceEnabled,
        checkInEnabled,
        checkOutEnabled,
        voiceType,
        selectedVoiceName,
        preferredLanguage,
        speakingRate,
        voicePitch,
        voiceVolume,
        customCheckInTemplate,
        customCheckOutTemplate
    ) {
        val templates = buildMap {
            if (customCheckInTemplate.trim().isNotEmpty()) put("checkIn", customCheckInTemplate.trim())
            if (customCheckOutTemplate.trim().isNotEmpty()) put("checkOut", customCheckOutTemplate.trim())
        }
        settings.copy(
            companyName = RoleConfig.normalizeCompanyName(settings.companyName),
            voiceEnabled = voiceEnabled,
            checkInGreetingEnabled = checkInEnabled,
            checkOutGreetingEnabled = checkOutEnabled,
            voiceType = voiceType,
            selectedVoiceName = selectedVoiceName,
            preferredLanguage = preferredLanguage,
            speakingRate = speakingRate.toDouble(),
            voicePitch = voicePitch.toDouble(),
            voiceVolume = voiceVolume.toDouble(),
            greetingTemplates = templates
        )
    }

    LaunchedEffect(draftSettings, isReady) {
        if (isReady) {
            previewSpeaker.syncSettings(draftSettings)
        }
    }

    val checkInPreviewText = remember(draftSettings) {
        VoiceGreetingEngine.buildPreviewMessage(isCheckIn = true, settings = draftSettings, sampleName = "Jayant")
    }
    val checkOutPreviewText = remember(draftSettings) {
        VoiceGreetingEngine.buildPreviewMessage(isCheckIn = false, settings = draftSettings, sampleName = "Jayant")
    }
    val voiceSampleLine = remember(draftSettings.companyName) {
        val brand = RoleConfig.normalizeCompanyName(draftSettings.companyName)
        "Good Morning, Jayant! Welcome to $brand. Thank you for coming to work today. Have a wonderful day!"
    }

    val filteredVoices = remember(availableVoices, preferredLanguage, showAllDeviceVoices) {
        val languageFiltered = availableVoices.filter {
            it.localeTag.equals(preferredLanguage, ignoreCase = true)
        }
        val primaryPool = if (showAllDeviceVoices || languageFiltered.isEmpty()) availableVoices else languageFiltered
        primaryPool.take(12)
    }

    // Header Card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = SoftPink,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, tint = RosePink, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Smart Voice Greeting System", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "Plays a warm, natural receptionist greeting on the Office Kiosk using free on-device Android speech synthesis (zero paid voice APIs).",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = if (voiceUnavailable) AbsentBg else MintGreen
            ) {
                Text(
                    text = if (voiceUnavailable) "TTS Engine Unavailable on Device" else "Active: $activeVoiceLabel",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (voiceUnavailable) AbsentText else MintGreenText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Text(
                text = "Global preferences save to Firebase (Admin only). Specific voice selection applies to devices where that voice is installed, with automatic natural fallback on other Kiosk tablets.",
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryGrey
            )
        }
    }

    // 1–3. Master & Per-Event Toggles
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VoiceToggleRow(
                title = "Enable Voice Greetings",
                subtitle = "Speak personalized greetings automatically at the Kiosk",
                checked = voiceEnabled,
                onCheckedChange = { voiceEnabled = it },
                tag = "voice_master_toggle"
            )
            HorizontalDivider(color = SoftPinkBorder)
            VoiceToggleRow(
                title = "Check-In Voice Greeting",
                subtitle = "IST Morning / Afternoon / Evening / Night welcome",
                checked = checkInEnabled,
                enabled = voiceEnabled,
                onCheckedChange = { checkInEnabled = it },
                tag = "voice_checkin_toggle"
            )
            HorizontalDivider(color = SoftPinkBorder)
            VoiceToggleRow(
                title = "Check-Out Voice Greeting",
                subtitle = "Warm thank-you and safe journey goodbye",
                checked = checkOutEnabled,
                enabled = voiceEnabled,
                onCheckedChange = { checkOutEnabled = it },
                tag = "voice_checkout_toggle"
            )
        }
    }

    // 4–8. Language, Installed Device Voice Picker, Speed, Pitch, Volume
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Language, contentDescription = null, tint = RosePink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Preferred Language & Voice Style", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }

            WrapChipsLayout(horizontalSpacing = 8.dp, verticalSpacing = 6.dp) {
                VoiceSelectionPolicy.SUPPORTED_LANGUAGES.forEach { (tag, label) ->
                    FilterChip(
                        selected = preferredLanguage == tag,
                        onClick = { preferredLanguage = tag },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BabyPink),
                        modifier = Modifier.testTag("preferred_language_${tag.lowercase(Locale.US)}")
                    )
                }
            }

            WrapChipsLayout(horizontalSpacing = 8.dp, verticalSpacing = 6.dp) {
                listOf(
                    "FEMALE_IN" to "Warm Female (Recommended)",
                    "MALE_IN" to "Warm Male",
                    "SYSTEM_DEFAULT" to "System Default"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = voiceType == key,
                        onClick = { voiceType = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BabyPink),
                        modifier = Modifier.testTag("voice_type_${key.lowercase(Locale.US)}")
                    )
                }
            }

            HorizontalDivider(color = SoftPinkBorder)

            // Actual Device-Installed Voices List (Zero fabricated voices)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Available Device Voices (${availableVoices.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )
                    Text(
                        text = "Showing actual voices reported by ${diagnostics.engineName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryGrey
                    )
                }
                IconButton(
                    onClick = { previewSpeaker.refreshDeviceVoices() },
                    modifier = Modifier.testTag("refresh_device_voices_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh installed voices", tint = RosePink)
                }
            }

            // Automatic Best Natural Voice Option
            Surface(
                onClick = { selectedVoiceName = "" },
                shape = RoundedCornerShape(12.dp),
                color = if (selectedVoiceName.isBlank()) SoftPink else PureWhite,
                border = BorderStroke(1.dp, if (selectedVoiceName.isBlank()) RosePink else SoftPinkBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_option_auto")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedVoiceName.isBlank(),
                        onClick = { selectedVoiceName = "" },
                        colors = RadioButtonDefaults.colors(selectedColor = RosePink)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Select Best Natural Voice",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = DarkCharcoal
                        )
                        Text(
                            text = "Automatically chooses highest-quality $preferredLanguage voice installed on each Kiosk device.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SecondaryGrey
                        )
                    }
                }
            }

            if (filteredVoices.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = LateBg
                ) {
                    Text(
                        text = "No installed English speech voices were reported by this device's TTS engine yet. Install Google Speech Services and download English (India) voice data below for a natural human-like receptionist voice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = LateText,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                filteredVoices.forEach { voice ->
                    InstalledVoiceRow(
                        voice = voice,
                        selected = selectedVoiceName.equals(voice.voiceId, ignoreCase = true),
                        isSpeaking = isSpeaking,
                        voiceUnavailable = voiceUnavailable,
                        onSelect = { selectedVoiceName = voice.voiceId },
                        onPreview = {
                            if (isSpeaking) {
                                previewSpeaker.stop()
                            } else {
                                previewSpeaker.speakPreview(
                                    message = voiceSampleLine,
                                    settings = draftSettings,
                                    overrideVoiceId = voice.voiceId
                                )
                            }
                        }
                    )
                }
                if (availableVoices.size > filteredVoices.size) {
                    OutlinedButton(
                        onClick = { showAllDeviceVoices = !showAllDeviceVoices },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (showAllDeviceVoices) "Show $preferredLanguage Voices Only" else "Show All Installed English Voices (${availableVoices.size})",
                            color = RosePink
                        )
                    }
                }
            }

            if (!diagnostics.hasHighQualityIndianVoice) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = LateBg
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Upgrade Device Voice Quality (Free)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = LateText
                        )
                        Text(
                            text = "Voice naturalness depends on the Android speech pack installed on the Kiosk device. For the most natural Indian English female voice, select Google Speech Services and download English (India) voice data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DarkCharcoal
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    val opened = KioskVoiceSpeaker.openVoiceDataInstaller(context)
                    installerFeedback = if (opened) {
                        "Opened Android Speech Voice Installer. After downloading English (India) voices, tap Refresh above."
                    } else {
                        "Open Android Settings → Accessibility / System → Text-to-Speech → Preferred Engine → Google Speech Services → Install voice data (English India)."
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("install_voice_data_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, tint = RosePink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Download / Manage Device Voice Data", color = RosePink)
            }
            installerFeedback?.let { feedback ->
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }

            HorizontalDivider(color = SoftPinkBorder)

            // Speaking Speed Slider
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Speaking Speed", style = MaterialTheme.typography.labelMedium, color = DarkCharcoal)
                    Text(
                        String.format(Locale.US, "%.2fx", speakingRate),
                        style = MaterialTheme.typography.labelMedium,
                        color = RosePink,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = speakingRate,
                    onValueChange = { speakingRate = it },
                    valueRange = VoiceSelectionPolicy.MIN_RATE..VoiceSelectionPolicy.MAX_RATE,
                    colors = SliderDefaults.colors(thumbColor = RosePink, activeTrackColor = RosePink),
                    modifier = Modifier.testTag("voice_speed_slider")
                )
                Text(
                    text = "Recommended: 0.92x–0.98x for calm, warm receptionist pacing.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }

            // Voice Pitch Slider
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Voice Pitch", style = MaterialTheme.typography.labelMedium, color = DarkCharcoal)
                    Text(
                        String.format(Locale.US, "%.2f", voicePitch),
                        style = MaterialTheme.typography.labelMedium,
                        color = RosePink,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = voicePitch,
                    onValueChange = { voicePitch = it },
                    valueRange = VoiceSelectionPolicy.MIN_PITCH..VoiceSelectionPolicy.MAX_PITCH,
                    colors = SliderDefaults.colors(thumbColor = RosePink, activeTrackColor = RosePink),
                    modifier = Modifier.testTag("voice_pitch_slider")
                )
                Text(
                    text = "Recommended: 1.00 (natural undistorted tone).",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }

            // Volume Slider
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Greeting Volume", style = MaterialTheme.typography.labelMedium, color = DarkCharcoal)
                    Text(
                        "${(voiceVolume * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = RosePink,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = voiceVolume,
                    onValueChange = { voiceVolume = it },
                    valueRange = 0.0f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = RosePink, activeTrackColor = RosePink),
                    modifier = Modifier.testTag("voice_volume_slider")
                )
            }
        }
    }

    // 9–12. Custom Greeting Templates + Preview / Test / Reset
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Greeting Messages & Live Audio Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "Leave blank to use warm IST Morning / Afternoon / Evening / Night receptionist messages automatically. Tap a variable chip to customize.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )

            OutlinedTextField(
                value = customCheckInTemplate,
                onValueChange = { customCheckInTemplate = it },
                label = { Text("Custom Check-In Message (Optional)") },
                placeholder = { Text(VoiceGreetingEngine.DEFAULT_CUSTOM_CHECK_IN_HINT) },
                isError = !checkInValidation.valid,
                supportingText = checkInValidation.error?.let { err -> { Text(err, color = AbsentText) } },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_checkin_template_input")
            )
            WrapChipsLayout(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                listOf("{name}", "{employeeId}", "{time}", "{checkInTime}").forEach { token ->
                    AssistChip(
                        onClick = { customCheckInTemplate = (customCheckInTemplate + " $token").trim() },
                        label = { Text(token, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            OutlinedTextField(
                value = customCheckOutTemplate,
                onValueChange = { customCheckOutTemplate = it },
                label = { Text("Custom Check-Out Message (Optional)") },
                placeholder = { Text(VoiceGreetingEngine.DEFAULT_CUSTOM_CHECK_OUT_HINT) },
                isError = !checkOutValidation.valid,
                supportingText = checkOutValidation.error?.let { err -> { Text(err, color = AbsentText) } },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_checkout_template_input")
            )
            WrapChipsLayout(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                listOf("{name}", "{employeeId}", "{checkOutTime}", "{workingHours}").forEach { token ->
                    AssistChip(
                        onClick = { customCheckOutTemplate = (customCheckOutTemplate + " $token").trim() },
                        label = { Text(token, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SoftPink
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Live Greeting Preview (IST)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Text("Check-In: \"$checkInPreviewText\"", style = MaterialTheme.typography.bodySmall, color = DarkCharcoal)
                    Text("Check-Out: \"$checkOutPreviewText\"", style = MaterialTheme.typography.bodySmall, color = DarkCharcoal)
                }
            }

            OutlinedButton(
                onClick = {
                    if (isSpeaking) {
                        previewSpeaker.stop()
                    } else {
                        previewSpeaker.speakPreview(message = voiceSampleLine, settings = draftSettings)
                    }
                },
                enabled = !voiceUnavailable,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_selected_voice_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    if (isSpeaking) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = RosePink,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isSpeaking) "Stop Voice Preview" else "Preview Selected Voice", color = RosePink)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        if (isSpeaking) {
                            previewSpeaker.stop()
                        } else {
                            previewSpeaker.speakPreview(message = checkInPreviewText, settings = draftSettings)
                        }
                    },
                    enabled = !voiceUnavailable,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("test_checkin_voice_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        if (isSpeaking) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = RosePink,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Test Check-In", color = RosePink)
                }
                OutlinedButton(
                    onClick = {
                        if (isSpeaking) {
                            previewSpeaker.stop()
                        } else {
                            previewSpeaker.speakPreview(message = checkOutPreviewText, settings = draftSettings)
                        }
                    },
                    enabled = !voiceUnavailable,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("test_checkout_voice_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        if (isSpeaking) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = RosePink,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Test Check-Out", color = RosePink)
                }
            }

            OutlinedButton(
                onClick = {
                    previewSpeaker.stop()
                    voiceEnabled = true
                    checkInEnabled = true
                    checkOutEnabled = true
                    voiceType = "FEMALE_IN"
                    selectedVoiceName = ""
                    preferredLanguage = "en-IN"
                    speakingRate = VoiceSelectionPolicy.DEFAULT_RATE
                    voicePitch = VoiceSelectionPolicy.DEFAULT_PITCH
                    voiceVolume = 1.0f
                    customCheckInTemplate = ""
                    customCheckOutTemplate = ""
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reset_default_greetings_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = DarkCharcoal, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Default Greeting Messages", color = DarkCharcoal)
            }
        }
    }

    // Admin-Only Real-Time Voice Quality Diagnostics Card (Part 8)
    VoiceQualityDiagnosticsCard(
        diagnostics = diagnostics,
        voiceUnavailable = voiceUnavailable,
        isSpeaking = isSpeaking,
        onPreviewVoice = {
            if (isSpeaking) previewSpeaker.stop()
            else previewSpeaker.speakPreview(message = voiceSampleLine, settings = draftSettings)
        },
        onTestCheckIn = {
            if (isSpeaking) previewSpeaker.stop()
            else previewSpeaker.speakPreview(message = checkInPreviewText, settings = draftSettings)
        },
        onTestCheckOut = {
            if (isSpeaking) previewSpeaker.stop()
            else previewSpeaker.speakPreview(message = checkOutPreviewText, settings = draftSettings)
        }
    )

    Button(
        onClick = { onSaveSettings(draftSettings) },
        enabled = !isBusy && checkInValidation.valid && checkOutValidation.valid,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("save_voice_settings_button"),
        colors = ButtonDefaults.buttonColors(containerColor = RosePink),
        shape = RoundedCornerShape(16.dp)
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = PureWhite, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Save Voice & Greeting Settings")
        }
    }
}

@Composable
private fun InstalledVoiceRow(
    voice: DeviceVoiceOption,
    selected: Boolean,
    isSpeaking: Boolean,
    voiceUnavailable: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit
) {
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SoftPink else PureWhite,
        border = BorderStroke(1.dp, if (selected) RosePink else SoftPinkBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(selectedColor = RosePink)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = voice.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = DarkCharcoal
                )
                Text(
                    text = "${voice.localeTag} • ${voice.engineName} • ${voice.availabilityLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
                Text(
                    text = "ID: ${voice.voiceId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }
            OutlinedButton(
                onClick = onPreview,
                enabled = !voiceUnavailable && !voice.isNotInstalled,
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = if (isSpeaking && selected) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = "Preview ${voice.displayName}",
                    tint = RosePink,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text("Preview", style = MaterialTheme.typography.labelSmall, color = RosePink)
            }
        }
    }
}

@Composable
private fun VoiceQualityDiagnosticsCard(
    diagnostics: VoiceDiagnosticsSnapshot,
    voiceUnavailable: Boolean,
    isSpeaking: Boolean,
    onPreviewVoice: () -> Unit,
    onTestCheckIn: () -> Unit,
    onTestCheckOut: () -> Unit
) {
    val (badgeText, badgeBg, badgeFg) = when {
        voiceUnavailable -> Triple("Unavailable", AbsentBg, AbsentText)
        diagnostics.selectedVoiceMissing -> Triple("Fallback Active", LateBg, LateText)
        else -> Triple(diagnostics.playbackStatus, MintGreen, MintGreenText)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_voice_diagnostics_card"),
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
                    Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = RosePink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Voice Quality Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DarkCharcoal
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (diagnostics.selectedVoiceMissing) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = LateBg
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = LateText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "The previously saved voice is not installed on this device. Choose another installed voice above or download English (India) voice data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = LateText
                        )
                    }
                }
            }

            VoiceDiagRow("Current Speech Engine", diagnostics.engineName)
            VoiceDiagRow("Selected Voice Name", diagnostics.selectedVoiceDisplay)
            if (diagnostics.selectedVoiceId.isNotBlank()) {
                VoiceDiagRow("System Voice ID", diagnostics.selectedVoiceId)
            }
            VoiceDiagRow("Voice Language", diagnostics.voiceLanguage)
            VoiceDiagRow("Voice Availability", diagnostics.voiceAvailability)
            VoiceDiagRow("Speaking Rate", String.format(Locale.US, "%.2fx", diagnostics.speakingRate))
            VoiceDiagRow("Voice Pitch", String.format(Locale.US, "%.2f", diagnostics.voicePitch))
            VoiceDiagRow("Volume", "${(diagnostics.voiceVolume * 100).toInt()}%")
            VoiceDiagRow("Playback Status", diagnostics.playbackStatus)
            VoiceDiagRow(
                "Available Voice Count",
                "${diagnostics.availableVoiceCount} English (${diagnostics.indianVoiceCount} en-IN)"
            )

            HorizontalDivider(color = SoftPinkBorder)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onPreviewVoice,
                    enabled = !voiceUnavailable,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isSpeaking) "Stop" else "Preview", style = MaterialTheme.typography.labelSmall, color = RosePink)
                }
                OutlinedButton(
                    onClick = onTestCheckIn,
                    enabled = !voiceUnavailable,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Check-In", style = MaterialTheme.typography.labelSmall, color = RosePink)
                }
                OutlinedButton(
                    onClick = onTestCheckOut,
                    enabled = !voiceUnavailable,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Check-Out", style = MaterialTheme.typography.labelSmall, color = RosePink)
                }
            }
        }
    }
}

@Composable
private fun VoiceDiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = DarkCharcoal, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun VoiceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = DarkCharcoal)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PureWhite,
                checkedTrackColor = RosePink
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}
