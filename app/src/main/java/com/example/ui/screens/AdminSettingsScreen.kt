package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.KioskPasswordHasher
import com.example.data.model.AuditLog
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.FaceEnrollment
import com.example.data.model.FaceEnrollmentState
import com.example.data.model.KioskSecuritySettings
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.data.model.UiState
import com.example.domain.AttendanceRulesEngine
import com.example.domain.FaceRecognitionSelfTestReport
import com.example.ui.components.WrapChipsLayout
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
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

private enum class AdminSettingsSection(val label: String) {
    COMPANY("Company Rules"),
    VOICE("Voice & Greetings"),
    SECURITY("Security"),
    DIAGNOSTICS("Face Diagnostics"),
    AUDIT("Audit Logs")
}

@Composable
fun AdminSettingsTab(
    settings: CompanySettings,
    kioskSecurity: KioskSecuritySettings,
    recognitionMetrics: RecognitionPerformanceMetrics,
    employeesState: UiState<List<Employee>>,
    faceEnrollmentsState: UiState<List<FaceEnrollment>>,
    auditLogsState: UiState<List<AuditLog>>,
    isBusy: Boolean,
    selfTestRunning: Boolean = false,
    selfTestReport: FaceRecognitionSelfTestReport? = null,
    onSaveSettings: (CompanySettings) -> Unit,
    onUpdateKioskPassword: (String, Boolean, () -> Unit) -> Unit,
    onClearKioskPassword: (() -> Unit) -> Unit,
    onEnrollFace: (Employee) -> Unit,
    onOpenEmployee: (String) -> Unit,
    onRunFaceSelfTest: () -> Unit = {}
) {
    var activeSection by remember { mutableStateOf(AdminSettingsSection.COMPANY) }
    val scrollState = rememberScrollState()

    androidx.compose.runtime.LaunchedEffect(activeSection) {
        scrollState.scrollTo(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Settings & Security", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Company policies, voice greetings, Kiosk security, speed diagnostics & audit trail",
            style = MaterialTheme.typography.bodySmall,
            color = SecondaryGrey
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(AdminSettingsSection.entries) { section ->
                FilterChip(
                    selected = activeSection == section,
                    onClick = { activeSection = section },
                    label = { Text(section.label) },
                    leadingIcon = {
                        val icon = when (section) {
                            AdminSettingsSection.COMPANY -> Icons.Filled.Settings
                            AdminSettingsSection.VOICE -> Icons.Filled.RecordVoiceOver
                            AdminSettingsSection.SECURITY -> Icons.Filled.Security
                            AdminSettingsSection.DIAGNOSTICS -> Icons.Filled.Face
                            AdminSettingsSection.AUDIT -> Icons.Filled.History
                        }
                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BabyPink,
                        selectedLabelColor = DarkCharcoal,
                        selectedLeadingIconColor = RosePink
                    ),
                    modifier = Modifier.testTag("settings_section_${section.name.lowercase()}")
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeSection) {
                AdminSettingsSection.COMPANY -> CompanySettingsSection(
                    settings = settings,
                    isBusy = isBusy,
                    onSaveSettings = onSaveSettings
                )
                AdminSettingsSection.VOICE -> VoiceAndGreetingsSettingsSection(
                    settings = settings,
                    isBusy = isBusy,
                    onSaveSettings = onSaveSettings
                )
                AdminSettingsSection.SECURITY -> KioskPasswordSecuritySection(
                    kioskSecurity = kioskSecurity,
                    settings = settings,
                    isBusy = isBusy,
                    onUpdateKioskPassword = onUpdateKioskPassword,
                    onClearKioskPassword = onClearKioskPassword
                )
                AdminSettingsSection.DIAGNOSTICS -> FaceRecognitionDiagnosticsSection(
                    recognitionMetrics = recognitionMetrics,
                    employeesState = employeesState,
                    faceEnrollmentsState = faceEnrollmentsState,
                    settings = settings,
                    isBusy = isBusy,
                    selfTestRunning = selfTestRunning,
                    selfTestReport = selfTestReport,
                    onSaveSettings = onSaveSettings,
                    onRunFaceSelfTest = onRunFaceSelfTest,
                    onEnrollFace = onEnrollFace,
                    onOpenEmployee = onOpenEmployee
                )
                AdminSettingsSection.AUDIT -> AuditLogsSection(
                    auditLogsState = auditLogsState,
                    settings = settings
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CompanySettingsSection(
    settings: CompanySettings,
    isBusy: Boolean,
    onSaveSettings: (CompanySettings) -> Unit
) {
    var companyName by remember(settings) { mutableStateOf(settings.companyName) }
    var expectedCheckIn by remember(settings) { mutableStateOf(settings.expectedCheckIn) }
    var expectedCheckOut by remember(settings) { mutableStateOf(settings.expectedCheckOut) }
    var workingHours by remember(settings) { mutableStateOf((settings.expectedWorkingMinutes / 60).toString()) }
    var defaultBreak by remember(settings) { mutableStateOf(settings.defaultBreakMinutes.toString()) }
    var gracePeriod by remember(settings) { mutableStateOf(settings.gracePeriodMinutes.toString()) }
    var dayClosingTime by remember(settings) { mutableStateOf(settings.dayClosingTime) }
    var timezone by remember(settings) { mutableStateOf(settings.timezone) }
    var retentionDays by remember(settings) { mutableStateOf(settings.photoRetentionDays.toString()) }
    var weeklyHolidays by remember(settings) { mutableStateOf(settings.weeklyHolidays.toSet()) }

    val daysOfWeek = listOf("SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY")

    OutlinedTextField(
        value = companyName,
        onValueChange = { companyName = it },
        label = { Text("Company Name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = expectedCheckIn,
            onValueChange = { expectedCheckIn = it },
            label = { Text("Default Check-In (HH:mm)") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = expectedCheckOut,
            onValueChange = { expectedCheckOut = it },
            label = { Text("Default Check-Out (HH:mm)") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = workingHours,
            onValueChange = { workingHours = it.filter { c -> c.isDigit() } },
            label = { Text("Daily Hours") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = defaultBreak,
            onValueChange = { defaultBreak = it.filter { c -> c.isDigit() } },
            label = { Text("Default Break (min)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = gracePeriod,
            onValueChange = { gracePeriod = it.filter { c -> c.isDigit() } },
            label = { Text("Grace Period (min)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = dayClosingTime,
            onValueChange = { dayClosingTime = it },
            label = { Text("Day Closing (HH:mm)") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = timezone,
            onValueChange = { timezone = it },
            label = { Text("Time Zone") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = retentionDays,
            onValueChange = { retentionDays = it.filter { c -> c.isDigit() } },
            label = { Text("Photo Retention (Days)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }

    Text("Default Weekly Holidays", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    WrapChipsLayout(
        horizontalSpacing = 8.dp,
        verticalSpacing = 6.dp
    ) {
        daysOfWeek.forEach { day ->
            val selected = day in weeklyHolidays
            FilterChip(
                selected = selected,
                onClick = {
                    weeklyHolidays = if (selected) weeklyHolidays - day else weeklyHolidays + day
                },
                label = { Text(day.take(3).lowercase().replaceFirstChar { it.uppercase() }) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BabyPink)
            )
        }
    }

    Button(
        onClick = {
            val updated = settings.copy(
                companyName = companyName.trim().ifBlank { "Jaipur Art Jewels" },
                expectedCheckIn = expectedCheckIn.trim().take(5).ifBlank { "09:30" },
                expectedCheckOut = expectedCheckOut.trim().take(5).ifBlank { "18:30" },
                expectedWorkingMinutes = ((workingHours.toLongOrNull() ?: 9L) * 60L).coerceIn(60L, 1440L),
                defaultBreakMinutes = (defaultBreak.toLongOrNull() ?: 0L).coerceIn(0L, 480L),
                gracePeriodMinutes = (gracePeriod.toLongOrNull() ?: 15L).coerceIn(0L, 180L),
                weeklyHolidays = weeklyHolidays.toList(),
                dayClosingTime = dayClosingTime.trim().take(5).ifBlank { "23:00" },
                timezone = timezone.trim().ifBlank { "Asia/Kolkata" },
                photoRetentionDays = (retentionDays.toLongOrNull() ?: 180L).coerceIn(7L, 1095L)
            )
            onSaveSettings(updated)
        },
        enabled = !isBusy,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("save_settings_button"),
        colors = ButtonDefaults.buttonColors(containerColor = RosePink),
        shape = RoundedCornerShape(16.dp)
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = PureWhite, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Save Company Settings")
        }
    }
}

@Composable
private fun KioskPasswordSecuritySection(
    kioskSecurity: KioskSecuritySettings,
    settings: CompanySettings,
    isBusy: Boolean,
    onUpdateKioskPassword: (String, Boolean, () -> Unit) -> Unit,
    onClearKioskPassword: (() -> Unit) -> Unit
) {
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var confirmationMessage by remember { mutableStateOf<String?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val strength = remember(newPassword) { KioskPasswordHasher.evaluateStrength(newPassword) }
    val isConfigured = kioskSecurity.passwordConfigured && kioskSecurity.kioskPasswordHash.isNotBlank()
    val passwordUpdatedMillis = kioskSecurity.passwordUpdatedAt?.toDate()?.time ?: 0L

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = SoftPink,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = RosePink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Kiosk Password Management", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isConfigured) MintGreen else IncompleteBg
                ) {
                    Text(
                        text = if (isConfigured) "Configured" else "Not Set",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isConfigured) MintGreenText else IncompleteText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = "Status: ${kioskSecurity.kioskStatus}  •  PBKDF2-HMAC-SHA256 Salted Hash",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
            Text(
                text = "Last Password Updated: ${
                    if (passwordUpdatedMillis > 0L)
                        AttendanceRulesEngine.formatEpochToDateTime(passwordUpdatedMillis, settings)
                    else "Not yet configured"
                }",
                style = MaterialTheme.typography.bodySmall,
                color = DarkCharcoal,
                fontWeight = FontWeight.Medium
            )
            if (kioskSecurity.updatedBy.isNotBlank()) {
                Text(
                    text = "Updated By: ${kioskSecurity.updatedBy}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }
            Text(
                text = "Separate from harinikson@gmail.com Google login • Admin-only (${com.example.core.RoleConfig.ADMIN_EMAIL}) • Saved password is never displayed.",
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryGrey
            )
        }
    }

    confirmationMessage?.let { msg ->
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("kiosk_password_confirmation_banner"),
            shape = RoundedCornerShape(14.dp),
            color = MintGreen
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MintGreenText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MintGreenText
                )
            }
        }
    }

    OutlinedTextField(
        value = newPassword,
        onValueChange = {
            newPassword = it
            validationError = null
        },
        label = { Text(if (isConfigured) "New Kiosk Password" else "Set Kiosk Password") },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
                Icon(
                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (showPassword) "Hide password" else "Show password"
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("new_kiosk_password_input")
    )

    if (newPassword.isNotEmpty()) {
        val pillBg = when {
            !strength.valid -> AbsentBg
            strength.label == "Strong" -> MintGreen
            else -> IncompleteBg
        }
        val pillFg = when {
            !strength.valid -> AbsentText
            strength.label == "Strong" -> MintGreenText
            else -> IncompleteText
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = pillBg
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strength.feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = pillFg,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strength.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = pillFg
                )
            }
        }
    }

    OutlinedTextField(
        value = confirmPassword,
        onValueChange = {
            confirmPassword = it
            validationError = null
        },
        label = { Text("Confirm Kiosk Password") },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("confirm_kiosk_password_input")
    )

    validationError?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = AbsentText,
            fontWeight = FontWeight.Medium
        )
    }

    Button(
        onClick = {
            val trimmed = newPassword.trim()
            val confirmTrimmed = confirmPassword.trim()
            val wasConfigured = isConfigured
            when {
                !strength.valid -> validationError = strength.feedback
                trimmed != confirmTrimmed -> validationError = "Passwords do not match."
                else -> {
                    confirmationMessage = null
                    onUpdateKioskPassword(trimmed, false) {
                        newPassword = ""
                        confirmPassword = ""
                        validationError = null
                        confirmationMessage = if (wasConfigured) {
                            "Kiosk password changed securely. Previous password is no longer valid."
                        } else {
                            "Kiosk password set securely and active immediately on the Office Kiosk."
                        }
                    }
                }
            }
        },
        enabled = !isBusy && newPassword.isNotBlank() && confirmPassword.isNotBlank(),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("update_kiosk_password_button"),
        colors = ButtonDefaults.buttonColors(containerColor = RosePink),
        shape = RoundedCornerShape(16.dp)
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = PureWhite, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (isConfigured) "Change Kiosk Password" else "Set New Kiosk Password")
        }
    }

    if (isConfigured) {
        OutlinedButton(
            onClick = { showResetConfirm = true },
            enabled = !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("reset_kiosk_password_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, tint = AbsentText, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Reset Kiosk Password", color = AbsentText)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Security Architecture Notes", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(
                "• Passwords are salted & hashed with PBKDF2-HMAC-SHA256 (120,000 iterations) and stored in kiosk_settings/security. Plain-text passwords are never stored.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
            Text(
                "• Kiosk exit automatically rate-limits failed attempts (5 failed attempts trigger a 60-second cooldown).",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
            Text(
                "• This protects application-level Kiosk exit. For hardware-level home/power-button lockdown on a dedicated showroom tablet, enable Android Screen Pinning / Lock Task Mode in device settings.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = PureWhite,
            title = { Text("Reset Kiosk Password?") },
            text = {
                Text("This clears the current Kiosk password hash in Firebase and records an audit log entry. Set a new password right afterward before locking the office Kiosk.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        onClearKioskPassword {
                            newPassword = ""
                            confirmPassword = ""
                            confirmationMessage = "Kiosk password reset. Set a new Kiosk password above to re-enable Kiosk exit protection."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AbsentText)
                ) {
                    Text("Reset Password")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel", color = SecondaryGrey)
                }
            }
        )
    }
}

@Composable
private fun FaceRecognitionDiagnosticsSection(
    recognitionMetrics: RecognitionPerformanceMetrics,
    employeesState: UiState<List<Employee>>,
    faceEnrollmentsState: UiState<List<FaceEnrollment>>,
    settings: CompanySettings,
    isBusy: Boolean,
    selfTestRunning: Boolean,
    selfTestReport: FaceRecognitionSelfTestReport?,
    onSaveSettings: (CompanySettings) -> Unit,
    onRunFaceSelfTest: () -> Unit,
    onEnrollFace: (Employee) -> Unit,
    onOpenEmployee: (String) -> Unit
) {
    val employees = (employeesState as? UiState.Success)?.data ?: emptyList()
    val enrollments = (faceEnrollmentsState as? UiState.Success)?.data ?: emptyList()
    val employeesById = remember(employees) { employees.associateBy { it.employeeId } }
    val enrollmentMap = remember(enrollments) { enrollments.associateBy { it.employeeId } }

    val activeReadyCount = remember(employees, enrollmentMap) {
        employees.count { emp ->
            val fe = enrollmentMap[emp.employeeId]
            emp.active && fe != null && fe.isReadyForLocalRecognition
        }
    }
    val legacyReEnrollCount = remember(employees, enrollmentMap) {
        employees.count { emp ->
            val fe = enrollmentMap[emp.employeeId]
            emp.active && fe != null && fe.needsLocalReEnrollment
        }
    }
    val missingCount = remember(employees, enrollmentMap) {
        employees.count { emp ->
            val fe = enrollmentMap[emp.employeeId]
            emp.active && fe == null
        }
    }

    // Independent section error / loading banners so Settings never crashes or fails silently
    if (employeesState is UiState.Error) {
        SettingsStateBanner(message = employeesState.message, isError = true)
    } else if (employeesState is UiState.Loading) {
        SettingsStateBanner(message = "Loading employee roster...", isError = false)
    }
    if (faceEnrollmentsState is UiState.Error) {
        SettingsStateBanner(message = faceEnrollmentsState.message, isError = true)
    } else if (faceEnrollmentsState is UiState.Loading) {
        SettingsStateBanner(message = "Loading biometric enrollment records...", isError = false)
    }

    // Firebase App Check Security & Token Health Diagnostics (Admin Only)
    AppCheckDiagnosticsCard(settings = settings)

    // Real-time Kiosk Verification Speed & Per-Stage Timing Diagnostics (Admin Only)
    RecognitionPerformanceCard(
        metrics = recognitionMetrics,
        settings = settings
    )

    // Admin-Only Threshold Calibration & Controlled Local Recognition Self-Test
    FaceRecognitionSelfTestCard(
        settings = settings,
        employeesById = employeesById,
        isBusy = isBusy,
        selfTestRunning = selfTestRunning,
        selfTestReport = selfTestReport,
        onSaveSettings = onSaveSettings,
        onRunSelfTest = onRunFaceSelfTest,
        onEnrollFace = onEnrollFace
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SoftPink,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Local AI Enrollment Diagnostics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "On-device MobileFaceNet 192-D embedding status & Kiosk telemetry. Daily attendance runs 100% locally with zero Gemini API calls.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagnosticCountChip("Local Ready: $activeReadyCount", MintGreen, MintGreenText)
                if (legacyReEnrollCount > 0) {
                    DiagnosticCountChip("Re-Enroll: $legacyReEnrollCount", LateBg, LateText)
                }
                DiagnosticCountChip("Not Enrolled: $missingCount", IncompleteBg, IncompleteText)
            }
            if (legacyReEnrollCount > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = LateBg
                ) {
                    Text(
                        text = "$legacyReEnrollCount employee(s) have older pre-migration face enrollments without a local MobileFaceNet 192-D embedding. Tap 'Re-Enroll for Local AI' below — all attendance history and employee IDs remain preserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = LateText,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }

    if (employees.isEmpty()) {
        Text("No employees registered yet.", style = MaterialTheme.typography.bodyMedium, color = SecondaryGrey)
        return
    }

    employees.sortedBy { it.employeeId }.forEach { emp ->
        val fe = enrollmentMap[emp.employeeId]
        val hasLocalEmbedding = fe != null && fe.hasCompatibleLocalEmbedding
        val state = when {
            fe == null -> FaceEnrollmentState.NOT_ENROLLED
            fe.enrollmentStatus == "DISABLED" || fe.enrollmentStatus == "REVOKED" -> FaceEnrollmentState.DISABLED
            fe.isReadyForLocalRecognition -> FaceEnrollmentState.ENROLLED_ACTIVE
            fe.needsLocalReEnrollment -> FaceEnrollmentState.NEEDS_RE_ENROLLMENT
            else -> FaceEnrollmentState.ENROLLMENT_FAILED
        }
        val (badgeBg, badgeFg) = when (state) {
            FaceEnrollmentState.ENROLLED_ACTIVE -> MintGreen to MintGreenText
            FaceEnrollmentState.NEEDS_RE_ENROLLMENT -> LateBg to LateText
            FaceEnrollmentState.NOT_ENROLLED, FaceEnrollmentState.ENROLLMENT_IN_PROGRESS -> IncompleteBg to IncompleteText
            FaceEnrollmentState.ENROLLMENT_FAILED, FaceEnrollmentState.DISABLED -> AbsentBg to AbsentText
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${emp.fullName} (${emp.employeeId})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (emp.active) emp.designation else "${emp.designation} • INACTIVE ACCOUNT",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (emp.active) SecondaryGrey else AbsentText
                        )
                    }
                    Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                        Text(
                            state.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                val enrolledAtMs = fe?.enrolledAt?.toDate()?.time ?: fe?.createdAt?.toDate()?.time ?: 0L
                val lastVerifiedMs = fe?.lastVerifiedAt?.toDate()?.time ?: 0L
                val enrolledDateStr = if (enrolledAtMs > 0L) {
                    AttendanceRulesEngine.formatEpochToDateTime(enrolledAtMs, settings)
                } else {
                    "Not Enrolled"
                }
                val bioStatus = when {
                    hasLocalEmbedding -> "MobileFaceNet 192-D Embedding Ready (Private)"
                    fe != null && fe.needsLocalReEnrollment -> "Legacy Portrait Only — Re-Enroll for Local AI"
                    else -> "Biometric Embedding Missing"
                }
                val lastVerifyTime = if (lastVerifiedMs > 0L) {
                    AttendanceRulesEngine.formatEpochToDateTime(lastVerifiedMs, settings)
                } else {
                    "No Kiosk scan recorded yet"
                }

                DiagnosticInfoLine("Enrollment Date", enrolledDateStr)
                DiagnosticInfoLine("Local Biometric Model", bioStatus)
                DiagnosticInfoLine("Last Verification Attempt", lastVerifyTime)
                DiagnosticInfoLine("Last Verification Result", fe?.lastVerificationStatus?.ifBlank { "—" } ?: "—")
                val failureReason = fe?.lastFailureReason
                if (!failureReason.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = AbsentText, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Last Failure: $failureReason",
                            style = MaterialTheme.typography.labelSmall,
                            color = AbsentText
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onEnrollFace(emp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Face, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                state == FaceEnrollmentState.NEEDS_RE_ENROLLMENT -> "Re-Enroll (Local AI)"
                                hasLocalEmbedding -> "Re-Enroll"
                                else -> "Enroll Face"
                            },
                            color = RosePink
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenEmployee(emp.employeeId) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Open Profile", color = DarkCharcoal)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCountChip(label: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(50), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DiagnosticInfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        Text(value, style = MaterialTheme.typography.bodySmall, color = DarkCharcoal, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsStateBanner(message: String, isError: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) AbsentBg else SoftPink,
        border = BorderStroke(1.dp, if (isError) AbsentText.copy(alpha = 0.25f) else SoftPinkBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isError) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = AbsentText, modifier = Modifier.size(18.dp))
            } else {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = RosePink, strokeWidth = 2.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) AbsentText else DarkCharcoal
            )
        }
    }
}

@Composable
private fun AuditLogsSection(
    auditLogsState: UiState<List<AuditLog>>,
    settings: CompanySettings
) {
    when (auditLogsState) {
        is UiState.Loading -> {
            SettingsStateBanner(message = "Loading immutable admin audit logs...", isError = false)
            return
        }
        is UiState.Error -> {
            SettingsStateBanner(message = auditLogsState.message, isError = true)
            return
        }
        is UiState.Success -> Unit
    }
    val logs = auditLogsState.data
    Text("Immutable Admin Audit Trail (${logs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    if (logs.isEmpty()) {
        Text("No audit entries recorded yet.", style = MaterialTheme.typography.bodyMedium, color = SecondaryGrey)
        return
    }
    logs.forEach { log ->
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SoftPink,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(log.action, style = MaterialTheme.typography.labelLarge, color = RosePink, fontWeight = FontWeight.Bold)
                    Text(log.employeeId, style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
                }
                Text(log.reason, style = MaterialTheme.typography.bodySmall, color = DarkCharcoal)
                if (!log.previousValue.isNullOrBlank() || !log.newValue.isNullOrBlank()) {
                    Text(
                        text = "${log.previousValue ?: "—"} → ${log.newValue ?: "—"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = DarkCharcoal
                    )
                }
                val logMs = log.timestamp?.toDate()?.time ?: 0L
                val timeStr = if (logMs > 0L) {
                    AttendanceRulesEngine.formatEpochToDateTime(logMs, settings)
                } else ""
                Text(
                    buildString {
                        append(log.adminEmail)
                        if (log.adminUid.isNotBlank()) append(" (${log.adminUid.take(8)}…)")
                        if (!log.targetDate.isNullOrBlank()) append(" • Date: ${log.targetDate}")
                        if (timeStr.isNotBlank()) append(" • $timeStr")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryGrey
                )
            }
        }
    }
}
