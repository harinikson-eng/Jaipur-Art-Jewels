package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.DaySchedule
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.FaceEnrollment
import com.example.data.model.FaceEnrollmentState
import com.example.domain.AttendanceRulesEngine
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.EmployeeAvatar
import com.example.ui.components.EvidencePhotoDialog
import com.example.ui.components.KpiStatCard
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
import kotlinx.coroutines.launch
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

private enum class EmployeeProfileTab(val title: String) {
    PERSONAL("Personal Details"),
    HISTORY("Attendance History"),
    SCHEDULE("Working Schedule"),
    OVERTIME("Overtime & Short Hours"),
    FACE("Face Recognition"),
    PHOTOS("Attendance Photos")
}

@Composable
fun EmployeeProfileScreen(
    employee: Employee,
    employeeSchedule: EmployeeSchedule?,
    faceEnrollment: FaceEnrollment?,
    allRecords: List<AttendanceRecord>,
    settings: CompanySettings,
    isBusy: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onEnrollFace: () -> Unit,
    onToggleFaceEnrollment: (Boolean) -> Unit,
    onSaveSchedule: (EmployeeSchedule, String?) -> Unit,
    onResetLogin: () -> Unit,
    onToggleActive: () -> Unit,
    onLoadPhoto: suspend (String) -> AttendancePhoto?,
    onManualCorrect: (Employee, String, String, Long, String?, Long, AttendanceStatus, String, () -> Unit) -> Unit
) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    val nowCal = remember { Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings)) }
    var selectedTab by remember { mutableStateOf(EmployeeProfileTab.PERSONAL) }
    var selectedYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH)) }

    var viewerPhoto by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var showCorrectionForDate by remember { mutableStateOf<Pair<String, AttendanceRecord?>?>(null) }

    val empRecords = remember(allRecords, employee.employeeId) {
        allRecords.filter { it.employeeId == employee.employeeId }.sortedByDescending { it.date }
    }
    val monthPrefix = remember(selectedYear, selectedMonth) {
        String.format(Locale.US, "%04d-%02d", selectedYear, selectedMonth + 1)
    }
    val monthRecords = remember(empRecords, monthPrefix) {
        empRecords.filter { it.date.startsWith(monthPrefix) }
    }
    val summary = remember(selectedYear, selectedMonth, monthRecords, settings, employee.joiningDate, employeeSchedule) {
        AttendanceRulesEngine.calculateMonthlySummary(
            year = selectedYear,
            monthZeroBased = selectedMonth,
            records = monthRecords,
            settings = settings,
            joiningDate = employee.joiningDate,
            employeeSchedule = employeeSchedule
        )
    }
    val monthLabel = remember(selectedYear, selectedMonth) {
        "${DateFormatSymbols().months[selectedMonth]} $selectedYear"
    }

    val effectiveSchedule = remember(employeeSchedule, employee, settings) {
        employeeSchedule ?: AttendanceRulesEngine.defaultEmployeeSchedule(employee.employeeId, employee.email, settings)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(employee.fullName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${employee.employeeId} • ${employee.designation}", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_profile_button")) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit employee", tint = RosePink)
            }
        }

        // 6 Scrollable Tabs
        ScrollableTabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = SoftPink,
            contentColor = RosePink,
            edgePadding = 12.dp,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab.ordinal]),
                    color = RosePink
                )
            }
        ) {
            EmployeeProfileTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                            color = if (selectedTab == tab) RosePink else SecondaryGrey
                        )
                    },
                    modifier = Modifier.testTag("profile_tab_${tab.name.lowercase()}")
                )
            }
        }

        when (selectedTab) {
            EmployeeProfileTab.PERSONAL -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = SoftPink,
                            border = BorderStroke(1.dp, SoftPinkBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    EmployeeAvatar(employee.profilePhotoBase64, employee.fullName, size = 64.dp)
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(employee.fullName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text("${employee.employeeId} • ${employee.designation}", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                                        Spacer(Modifier.height(4.dp))
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (employee.active) MintGreen else AbsentBg
                                        ) {
                                            Text(
                                                text = if (employee.active) "Active Employee" else "Inactive",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (employee.active) MintGreenText else AbsentText,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                DetailKeyVal("Mobile Number", employee.phone)
                                DetailKeyVal("Google Login Email", employee.email.ifBlank { "Not assigned" })
                                DetailKeyVal("Joining Date", employee.joiningDate)
                                employee.monthlySalary?.let { sal ->
                                    DetailKeyVal("Monthly Salary", "₹${sal.toLong()}")
                                }
                            }
                        }
                    }

                    // Working Schedule Summary Card
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = PureWhite,
                            border = BorderStroke(1.dp, SoftPinkBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Working Schedule Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Edit Schedule",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = RosePink,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { selectedTab = EmployeeProfileTab.SCHEDULE }
                                    )
                                }
                                DetailKeyVal("Employee", "${employee.fullName} (${employee.employeeId})")
                                DetailKeyVal("Expected Check-In", AttendanceRulesEngine.formatClock24To12(effectiveSchedule.checkInTime))
                                DetailKeyVal("Expected Check-Out", AttendanceRulesEngine.formatClock24To12(effectiveSchedule.checkOutTime))
                                DetailKeyVal("Break Duration", "${effectiveSchedule.breakDurationMinutes} Minutes")
                                DetailKeyVal("Expected Daily Working Hours", AttendanceRulesEngine.formatWorkingDurationShort(effectiveSchedule.expectedWorkingMinutes))
                                DetailKeyVal(
                                    "Weekly Off",
                                    effectiveSchedule.weeklyOffDays.ifEmpty { listOf("None") }
                                        .joinToString(", ") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }
                                )
                            }
                        }
                    }

                    // Quick Actions
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onEnrollFace,
                                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).testTag("enroll_face_action_button")
                            ) {
                                Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (employee.faceEnrolled) "Re-Enroll Face" else "Enroll Face")
                            }
                            OutlinedButton(
                                onClick = onResetLogin,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, RosePink),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reset Login", color = RosePink)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onToggleActive,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (employee.active) AbsentText else MintGreenText),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (employee.active) "Deactivate Employee" else "Reactivate Employee",
                                color = if (employee.active) AbsentText else MintGreenText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            EmployeeProfileTab.HISTORY -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        MonthSwitcherRow(
                            monthLabel = monthLabel,
                            onPrev = { if (selectedMonth == 0) { selectedMonth = 11; selectedYear-- } else selectedMonth-- },
                            onNext = { if (selectedMonth == 11) { selectedMonth = 0; selectedYear++ } else selectedMonth++ }
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KpiStatCard(summary.presentDays.toString(), "Present", MintGreen, MintGreenText, Modifier.weight(1f))
                            KpiStatCard(summary.absentDays.toString(), "Absent", AbsentBg, AbsentText, Modifier.weight(1f))
                            KpiStatCard(summary.incompleteDays.toString(), "Incomplete", IncompleteBg, IncompleteText, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KpiStatCard(summary.lateArrivals.toString(), "Late", LateBg, LateText, Modifier.weight(1f))
                            KpiStatCard(AttendanceRulesEngine.formatWorkingDurationShort(summary.totalActualMinutes), "Actual Hrs", SoftPink, RosePink, Modifier.weight(1f))
                            KpiStatCard(AttendanceRulesEngine.formatWorkingDurationShort(summary.averageDailyMinutes), "Avg / Day", BabyPink.copy(alpha = 0.55f), DarkCharcoal, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Daily Attendance Log", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "+ Manual Entry",
                                style = MaterialTheme.typography.labelLarge,
                                color = RosePink,
                                modifier = Modifier.clickable {
                                    val today = AttendanceRulesEngine.todayDateString(settings)
                                    showCorrectionForDate = today to empRecords.firstOrNull { it.date == today }
                                }
                            )
                        }
                    }

                    if (monthRecords.isEmpty()) {
                        item {
                            Text("No attendance records recorded for $monthLabel.", style = MaterialTheme.typography.bodyMedium, color = SecondaryGrey)
                        }
                    } else {
                        items(monthRecords, key = { it.date }) { rec ->
                            val effStatus = AttendanceRulesEngine.resolveEffectiveStatus(rec, rec.date, settings, employeeSchedule)
                                ?: AttendanceStatus.PRESENT
                            val calc = AttendanceRulesEngine.resolveRecordHoursBreakdown(rec, employeeSchedule, settings)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = PureWhite,
                                border = BorderStroke(1.dp, SoftPinkBorder)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(AttendanceRulesEngine.formatDisplayDate(rec.date, settings), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        AttendanceStatusPill(status = effStatus)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("In: ${rec.checkInTime.ifBlank { "--" }}", style = MaterialTheme.typography.bodySmall)
                                        Text("Out: ${rec.checkOutTime?.ifBlank { "--" } ?: "--"}", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            AttendanceRulesEngine.formatWorkingDurationShort(calc.actualWorkingMinutes),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = RosePink,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (calc.calculationStatus == "FINALIZED") {
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text("Exp: ${AttendanceRulesEngine.formatWorkingDurationShort(calc.expectedWorkingMinutes)}", style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
                                            if (calc.overtimeMinutes > 0L) {
                                                Text("OT: +${AttendanceRulesEngine.formatWorkingDurationShort(calc.overtimeMinutes)}", style = MaterialTheme.typography.labelSmall, color = MintGreenText, fontWeight = FontWeight.Bold)
                                            }
                                            if (calc.shortMinutes > 0L) {
                                                Text("Short: -${AttendanceRulesEngine.formatWorkingDurationShort(calc.shortMinutes)}", style = MaterialTheme.typography.labelSmall, color = AbsentText, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    if (rec.manualCorrection && !rec.lastCorrectionReason.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("Manual Correction: ${rec.lastCorrectionReason}", style = MaterialTheme.typography.bodySmall, color = IncompleteText)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { showCorrectionForDate = rec.date to rec },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text("Correct Attendance", style = MaterialTheme.typography.labelSmall, color = DarkCharcoal)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            EmployeeProfileTab.SCHEDULE -> {
                EmployeeScheduleEditorTab(
                    employee = employee,
                    initialSchedule = effectiveSchedule,
                    isBusy = isBusy,
                    onSaveSchedule = { updated ->
                        val prevSummary = employeeSchedule?.let {
                            "${it.checkInTime}-${it.checkOutTime}, Break ${it.breakDurationMinutes}m, Expected ${it.expectedWorkingMinutes}m"
                        } ?: "Company Default"
                        onSaveSchedule(updated, prevSummary)
                    }
                )
            }

            EmployeeProfileTab.OVERTIME -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        MonthSwitcherRow(
                            monthLabel = monthLabel,
                            onPrev = { if (selectedMonth == 0) { selectedMonth = 11; selectedYear-- } else selectedMonth-- },
                            onNext = { if (selectedMonth == 11) { selectedMonth = 0; selectedYear++ } else selectedMonth++ }
                        )
                    }
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = SoftPink,
                            border = BorderStroke(1.dp, SoftPinkBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Monthly Overtime & Short Hours", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KpiStatCard(
                                        AttendanceRulesEngine.formatWorkingDurationShort(summary.totalExpectedMinutes),
                                        "Expected Hours",
                                        PureWhite,
                                        DarkCharcoal,
                                        Modifier.weight(1f)
                                    )
                                    KpiStatCard(
                                        AttendanceRulesEngine.formatWorkingDurationShort(summary.totalActualMinutes),
                                        "Actual Hours",
                                        PureWhite,
                                        RosePink,
                                        Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KpiStatCard(
                                        AttendanceRulesEngine.formatWorkingDurationShort(summary.totalOvertimeMinutes),
                                        "Total Overtime",
                                        MintGreen,
                                        MintGreenText,
                                        Modifier.weight(1f)
                                    )
                                    KpiStatCard(
                                        AttendanceRulesEngine.formatWorkingDurationShort(summary.totalShortMinutes),
                                        "Short Hours",
                                        AbsentBg,
                                        AbsentText,
                                        Modifier.weight(1f)
                                    )
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (summary.netDifferenceMinutes >= 0L) MintGreen else AbsentBg
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Net Time Difference", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            AttendanceRulesEngine.formatSignedDurationShort(summary.netDifferenceMinutes),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (summary.netDifferenceMinutes >= 0L) MintGreenText else AbsentText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text("Daily Overtime Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    if (monthRecords.isEmpty()) {
                        item {
                            Text("No finalized days in $monthLabel yet.", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                        }
                    } else {
                        items(monthRecords, key = { "ot_${it.date}" }) { rec ->
                            val calc = AttendanceRulesEngine.resolveRecordHoursBreakdown(rec, employeeSchedule, settings)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = PureWhite,
                                border = BorderStroke(1.dp, SoftPinkBorder)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(AttendanceRulesEngine.formatShortDate(rec.date, settings), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            if (calc.calculationStatus == "FINALIZED") "Finalized" else "Pending Checkout",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (calc.calculationStatus == "FINALIZED") MintGreenText else IncompleteText
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Exp: ${AttendanceRulesEngine.formatWorkingDurationShort(calc.expectedWorkingMinutes)}", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                                        Text("Act: ${AttendanceRulesEngine.formatWorkingDurationShort(calc.actualWorkingMinutes)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text("Break: ${calc.breakDurationMinutes}m", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                                    }
                                    if (calc.calculationStatus == "FINALIZED") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text("OT: ${AttendanceRulesEngine.formatWorkingDurationShort(calc.overtimeMinutes)}", style = MaterialTheme.typography.labelMedium, color = MintGreenText, fontWeight = FontWeight.Bold)
                                            Text("Short: ${AttendanceRulesEngine.formatWorkingDurationShort(calc.shortMinutes)}", style = MaterialTheme.typography.labelMedium, color = if (calc.shortMinutes > 0L) AbsentText else SecondaryGrey, fontWeight = FontWeight.SemiBold)
                                            if (calc.lateMinutes > 0L) Text("Late: ${calc.lateMinutes}m", style = MaterialTheme.typography.labelSmall, color = LateText)
                                            if (calc.earlyDepartureMinutes > 0L) Text("Early: ${calc.earlyDepartureMinutes}m", style = MaterialTheme.typography.labelSmall, color = LateText)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            EmployeeProfileTab.FACE -> {
                val hasLocalEmbedding = faceEnrollment?.hasCompatibleLocalEmbedding == true
                val needsLocalMigration = faceEnrollment?.needsLocalReEnrollment == true
                val faceState = when {
                    faceEnrollment == null -> FaceEnrollmentState.NOT_ENROLLED
                    faceEnrollment.enrollmentStatus == "DISABLED" || faceEnrollment.enrollmentStatus == "REVOKED" -> FaceEnrollmentState.DISABLED
                    faceEnrollment.isReadyForLocalRecognition -> FaceEnrollmentState.ENROLLED_ACTIVE
                    needsLocalMigration -> FaceEnrollmentState.NEEDS_RE_ENROLLMENT
                    else -> FaceEnrollmentState.fromRaw(faceEnrollment.enrollmentStatus, employee.faceEnrolled)
                }
                val isReady = faceState == FaceEnrollmentState.ENROLLED_ACTIVE && hasLocalEmbedding
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = SoftPink,
                            border = BorderStroke(1.dp, SoftPinkBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isReady) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = if (isReady) MintGreenText else if (needsLocalMigration) LateText else AbsentText
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = faceState.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isReady) MintGreenText else if (needsLocalMigration) LateText else AbsentText
                                    )
                                }
                                DetailKeyVal("Employee ID", employee.employeeId)
                                DetailKeyVal(
                                    "Local AI Embedding",
                                    when {
                                        hasLocalEmbedding -> "MobileFaceNet 192-D Active (Zero API Cost)"
                                        needsLocalMigration -> "Legacy Portrait — Re-Enrollment Needed"
                                        else -> "Not Enrolled"
                                    }
                                )
                                DetailKeyVal(
                                    "Enrollment Date",
                                    AttendanceRulesEngine.formatEpochToDateTime(
                                        faceEnrollment?.enrolledAt?.toDate()?.time ?: employee.enrolledAt?.toDate()?.time ?: 0L,
                                        settings
                                    )
                                )
                                DetailKeyVal(
                                    "Last Verification Attempt",
                                    AttendanceRulesEngine.formatEpochToDateTime(
                                        faceEnrollment?.lastVerifiedAt?.toDate()?.time ?: 0L,
                                        settings
                                    )
                                )
                                DetailKeyVal("Last Verification Result", faceEnrollment?.lastVerificationStatus ?: "Never Verified")
                                DetailKeyVal("Last Failure Reason", faceEnrollment?.lastFailureReason ?: "None")
                                Text(
                                    "For employee privacy, raw biometric embeddings are never displayed in the Admin dashboard and never sent to external AI APIs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryGrey
                                )
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = onEnrollFace,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("face_tab_enroll_button")
                        ) {
                            Icon(Icons.Filled.Face, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    needsLocalMigration -> "Re-Enroll for Local AI"
                                    hasLocalEmbedding -> "Re-Enroll Live Face"
                                    else -> "Start Face Enrollment"
                                }
                            )
                        }
                        if (faceEnrollment != null) {
                            Spacer(Modifier.height(10.dp))
                            val currentlyEnabled = faceEnrollment.isStatusActive
                            OutlinedButton(
                                onClick = { onToggleFaceEnrollment(!currentlyEnabled) },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, if (currentlyEnabled) AbsentText else MintGreenText),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text(
                                    text = if (currentlyEnabled) "Disable Face Enrollment" else "Reactivate Face Enrollment",
                                    color = if (currentlyEnabled) AbsentText else MintGreenText,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            EmployeeProfileTab.PHOTOS -> {
                val photoRecords = remember(empRecords) {
                    empRecords.filter { !it.checkInPhotoId.isNullOrBlank() || !it.checkOutPhotoId.isNullOrBlank() }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text("Attendance Evidence Photos (${photoRecords.size} days)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Tap any Entry or Exit button to inspect the timestamped check-in/out photo.", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                    }
                    if (photoRecords.isEmpty()) {
                        item {
                            Text("No attendance evidence photos captured yet.", style = MaterialTheme.typography.bodyMedium, color = SecondaryGrey)
                        }
                    } else {
                        items(photoRecords, key = { "ph_${it.date}" }) { rec ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = PureWhite,
                                border = BorderStroke(1.dp, SoftPinkBorder)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(AttendanceRulesEngine.formatDisplayDate(rec.date, settings), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (!rec.checkInPhotoId.isNullOrBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val photo = onLoadPhoto(rec.checkInPhotoId)
                                                        viewerPhoto = Triple("Entry Evidence Photo", "${rec.date} • ${rec.checkInTime}", photo?.photoBase64)
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Entry (${rec.checkInTime})", style = MaterialTheme.typography.labelSmall, color = RosePink)
                                            }
                                        }
                                        if (!rec.checkOutPhotoId.isNullOrBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val photo = onLoadPhoto(rec.checkOutPhotoId)
                                                        viewerPhoto = Triple("Exit Evidence Photo", "${rec.date} • ${rec.checkOutTime ?: ""}", photo?.photoBase64)
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Exit (${rec.checkOutTime ?: ""})", style = MaterialTheme.typography.labelSmall, color = RosePink)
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
    }

    viewerPhoto?.let { (title, subtitle, base64) ->
        EvidencePhotoDialog(
            title = title,
            subtitle = subtitle,
            photoBase64 = base64,
            onDismiss = { viewerPhoto = null }
        )
    }

    showCorrectionForDate?.let { (dateStr, rec) ->
        ManualCorrectionDialog(
            employee = employee,
            dateStr = dateStr,
            existingRecord = rec,
            settings = settings,
            onDismiss = { showCorrectionForDate = null },
            onSubmit = { inText, inMs, outText, outMs, st, reason ->
                onManualCorrect(employee, dateStr, inText, inMs, outText, outMs, st, reason) {
                    showCorrectionForDate = null
                }
            }
        )
    }
}

@Composable
private fun EmployeeScheduleEditorTab(
    employee: Employee,
    initialSchedule: EmployeeSchedule,
    isBusy: Boolean,
    onSaveSchedule: (EmployeeSchedule) -> Unit
) {
    var defaultCheckIn by remember(initialSchedule) { mutableStateOf(initialSchedule.checkInTime) }
    var defaultCheckOut by remember(initialSchedule) { mutableStateOf(initialSchedule.checkOutTime) }
    var breakMinsStr by remember(initialSchedule) { mutableStateOf(initialSchedule.breakDurationMinutes.toString()) }
    var graceMinsStr by remember(initialSchedule) { mutableStateOf(initialSchedule.gracePeriodMinutes.toString()) }
    var effectiveFrom by remember(initialSchedule) {
        mutableStateOf(initialSchedule.effectiveFrom.ifBlank { AttendanceRulesEngine.todayDateString() })
    }
    var overtimeEnabled by remember(initialSchedule) { mutableStateOf(initialSchedule.overtimeEnabled) }
    var overnightShift by remember(initialSchedule) { mutableStateOf(initialSchedule.overnightShift) }
    var weeklyOffDays by remember(initialSchedule) { mutableStateOf(initialSchedule.weeklyOffDays.toSet()) }

    var weeklyMap by remember(initialSchedule) {
        val base = AttendanceRulesEngine.WEEKDAYS_ORDERED.associateWith { day ->
            initialSchedule.weeklySchedule[day] ?: DaySchedule(
                working = day !in initialSchedule.weeklyOffDays,
                checkInTime = initialSchedule.checkInTime,
                checkOutTime = initialSchedule.checkOutTime,
                breakDurationMinutes = initialSchedule.breakDurationMinutes,
                expectedWorkingMinutes = initialSchedule.expectedWorkingMinutes,
                overnightShift = initialSchedule.overnightShift
            )
        }
        mutableStateOf(base)
    }

    val computedDailyExpected = remember(defaultCheckIn, defaultCheckOut, breakMinsStr, overnightShift) {
        AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(
            defaultCheckIn,
            defaultCheckOut,
            breakMinsStr.toLongOrNull() ?: 60L,
            overnightShift
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Individual Working Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Configure custom shift timings, break duration, weekly off days, and per-weekday hours for ${employee.fullName}.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = SoftPink,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Default Shift Timings (24h HH:mm)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = RosePink)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = defaultCheckIn,
                            onValueChange = { defaultCheckIn = it.take(5) },
                            label = { Text("Expected Check-In") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("schedule_checkin_input")
                        )
                        OutlinedTextField(
                            value = defaultCheckOut,
                            onValueChange = { defaultCheckOut = it.take(5) },
                            label = { Text("Expected Check-Out") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("schedule_checkout_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = breakMinsStr,
                            onValueChange = { breakMinsStr = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("Break (Minutes)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("schedule_break_input")
                        )
                        OutlinedTextField(
                            value = graceMinsStr,
                            onValueChange = { graceMinsStr = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("Grace Period (Min)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = effectiveFrom,
                        onValueChange = { effectiveFrom = it.take(10) },
                        label = { Text("Effective From Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(shape = RoundedCornerShape(12.dp), color = MintGreen) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Expected Net Working Time", style = MaterialTheme.typography.labelMedium, color = DarkCharcoal)
                            Text(
                                AttendanceRulesEngine.formatWorkingDurationFull(computedDailyExpected),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MintGreenText
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Overtime Calculation", style = MaterialTheme.typography.labelLarge)
                            Text("Credit minutes worked beyond expected hours", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                        }
                        Switch(
                            checked = overtimeEnabled,
                            onCheckedChange = { overtimeEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = PureWhite, checkedTrackColor = RosePink)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Overnight Shift Support", style = MaterialTheme.typography.labelLarge)
                            Text("Enable if shift crosses midnight", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                        }
                        Switch(
                            checked = overnightShift,
                            onCheckedChange = { overnightShift = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = PureWhite, checkedTrackColor = RosePink)
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val brk = breakMinsStr.toLongOrNull()?.coerceIn(0L, 480L) ?: 60L
                            val exp = AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(defaultCheckIn, defaultCheckOut, brk, overnightShift)
                            weeklyMap = AttendanceRulesEngine.WEEKDAYS_ORDERED.associateWith { day ->
                                val isOff = day in weeklyOffDays
                                DaySchedule(
                                    working = !isOff,
                                    checkInTime = defaultCheckIn,
                                    checkOutTime = defaultCheckOut,
                                    breakDurationMinutes = brk,
                                    expectedWorkingMinutes = if (isOff) 0L else exp,
                                    overnightShift = overnightShift
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, RosePink),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Apply Default Timing to All Working Days", color = RosePink, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Weekly Off Selector
        item {
            Text("Weekly Off Days", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            WrapChipsLayout(
                horizontalSpacing = 8.dp,
                verticalSpacing = 6.dp
            ) {
                AttendanceRulesEngine.WEEKDAYS_ORDERED.forEach { day ->
                    val isOff = day in weeklyOffDays
                    FilterChip(
                        selected = isOff,
                        onClick = {
                            val nextOff = if (isOff) weeklyOffDays - day else weeklyOffDays + day
                            weeklyOffDays = nextOff
                            val existingDay = weeklyMap[day] ?: DaySchedule()
                            weeklyMap = weeklyMap + (day to existingDay.copy(working = day !in nextOff))
                        },
                        label = { Text(day.take(3).lowercase().replaceFirstChar { it.uppercase() }) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BabyPink)
                    )
                }
            }
        }

        // Per-Weekday Schedule Cards (Monday -> Sunday)
        item {
            Text("Per-Weekday Timings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }

        items(AttendanceRulesEngine.WEEKDAYS_ORDERED, key = { it }) { day ->
            val daySched = weeklyMap[day] ?: DaySchedule()
            val isOff = day in weeklyOffDays || !daySched.working
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (isOff) SoftPink.copy(alpha = 0.55f) else PureWhite,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            day.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isOff) "Weekly Off" else AttendanceRulesEngine.formatWorkingDurationShort(
                                AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(
                                    daySched.checkInTime,
                                    daySched.checkOutTime,
                                    daySched.breakDurationMinutes,
                                    daySched.overnightShift
                                )
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isOff) SecondaryGrey else MintGreenText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!isOff) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = daySched.checkInTime,
                                onValueChange = { v ->
                                    val clean = v.take(5)
                                    val exp = AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(clean, daySched.checkOutTime, daySched.breakDurationMinutes, daySched.overnightShift)
                                    weeklyMap = weeklyMap + (day to daySched.copy(checkInTime = clean, expectedWorkingMinutes = exp))
                                },
                                label = { Text("In (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = daySched.checkOutTime,
                                onValueChange = { v ->
                                    val clean = v.take(5)
                                    val exp = AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(daySched.checkInTime, clean, daySched.breakDurationMinutes, daySched.overnightShift)
                                    weeklyMap = weeklyMap + (day to daySched.copy(checkOutTime = clean, expectedWorkingMinutes = exp))
                                },
                                label = { Text("Out (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    val brk = breakMinsStr.toLongOrNull()?.coerceIn(0L, 480L) ?: 60L
                    val grace = graceMinsStr.toLongOrNull()?.coerceIn(0L, 180L) ?: 15L
                    val finalizedWeek = weeklyMap.mapValues { (d, ds) ->
                        val off = d in weeklyOffDays
                        val exp = if (off) 0L else AttendanceRulesEngine.computeExpectedNetMinutesFromTimes(
                            ds.checkInTime,
                            ds.checkOutTime,
                            brk,
                            overnightShift
                        )
                        ds.copy(
                            working = !off,
                            breakDurationMinutes = brk,
                            expectedWorkingMinutes = exp,
                            overnightShift = overnightShift
                        )
                    }
                    onSaveSchedule(
                        EmployeeSchedule(
                            employeeId = employee.employeeId,
                            employeeEmail = employee.email.lowercase(Locale.US),
                            checkInTime = defaultCheckIn.take(5).ifBlank { "09:30" },
                            checkOutTime = defaultCheckOut.take(5).ifBlank { "18:30" },
                            breakDurationMinutes = brk,
                            gracePeriodMinutes = grace,
                            expectedWorkingMinutes = computedDailyExpected,
                            overtimeEnabled = overtimeEnabled,
                            overnightShift = overnightShift,
                            weeklySchedule = finalizedWeek,
                            weeklyOffDays = weeklyOffDays.toList(),
                            effectiveFrom = effectiveFrom.ifBlank { AttendanceRulesEngine.todayDateString() }
                        )
                    )
                },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("save_employee_schedule_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = PureWhite, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save Schedule")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MonthSwitcherRow(monthLabel: String, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrev) {
            Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month", tint = RosePink)
        }
        Text(monthLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        IconButton(onClick = onNext) {
            Icon(Icons.Filled.ChevronRight, contentDescription = "Next month", tint = RosePink)
        }
    }
}

@Composable
private fun DetailKeyVal(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = DarkCharcoal)
    }
}
