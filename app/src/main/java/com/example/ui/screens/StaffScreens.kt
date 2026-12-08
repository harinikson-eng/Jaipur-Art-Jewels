package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.UiState
import com.example.domain.AttendanceRulesEngine
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.BrandLogoImage
import com.example.ui.components.EmployeeAvatar
import com.example.ui.components.EvidencePhotoDialog
import com.example.ui.components.KpiStatCard
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.HolidayBg
import com.example.ui.theme.HolidayText
import com.example.ui.theme.IncompleteBg
import com.example.ui.theme.IncompleteText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder
import com.example.ui.viewmodel.StaffViewModel
import kotlinx.coroutines.launch
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

private enum class StaffTab(val label: String) {
    HOME("Home"),
    ATTENDANCE("Attendance"),
    PROFILE("Profile")
}

@Composable
fun StaffRootScreen(
    viewModel: StaffViewModel,
    useNavRail: Boolean,
    onSignOut: () -> Unit
) {
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val attendanceState by viewModel.attendanceState.collectAsStateWithLifecycle()
    val employeeSchedule by viewModel.scheduleState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(StaffTab.HOME) }
    var showReportModal by remember { mutableStateOf(false) }

    val employee = (profileState as? UiState.Success)?.data
    val records = (attendanceState as? UiState.Success)?.data ?: emptyList()

    val content: @Composable (Modifier) -> Unit = { mod ->
        Box(modifier = mod.fillMaxSize().background(PureWhite)) {
            if (profileState is UiState.Loading || attendanceState is UiState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = RosePink
                )
            } else if (employee == null) {
                Text(
                    text = "Unable to load your employee profile.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = SecondaryGrey
                )
            } else {
                when (currentTab) {
                    StaffTab.HOME -> StaffHomeTab(
                        employee = employee,
                        employeeSchedule = employeeSchedule,
                        records = records,
                        settings = settings,
                        onOpenAttendance = { currentTab = StaffTab.ATTENDANCE },
                        onOpenMonthlyReport = { showReportModal = true; currentTab = StaffTab.ATTENDANCE },
                        onOpenProfile = { currentTab = StaffTab.PROFILE },
                        onSignOut = onSignOut
                    )
                    StaffTab.ATTENDANCE -> StaffAttendanceTab(
                        employee = employee,
                        employeeSchedule = employeeSchedule,
                        records = records,
                        settings = settings,
                        initialShowReportSummary = showReportModal,
                        onLoadPhoto = { viewModel.loadOwnEvidencePhoto(it) }
                    )
                    StaffTab.PROFILE -> StaffProfileTab(
                        employee = employee,
                        employeeSchedule = employeeSchedule,
                        settings = settings,
                        onSignOut = onSignOut
                    )
                }
            }
        }
    }

    if (useNavRail) {
        Row(modifier = Modifier.fillMaxSize().background(PureWhite)) {
            NavigationRail(containerColor = SoftPink) {
                Spacer(Modifier.height(16.dp))
                StaffTab.entries.forEach { tab ->
                    NavigationRailItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = when (tab) {
                                    StaffTab.HOME -> Icons.Filled.Home
                                    StaffTab.ATTENDANCE -> Icons.Filled.CalendarMonth
                                    StaffTab.PROFILE -> Icons.Filled.Person
                                },
                                contentDescription = tab.label
                            )
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
            content(Modifier.weight(1f))
        }
    } else {
        Scaffold(
            containerColor = PureWhite,
            bottomBar = {
                NavigationBar(containerColor = PureWhite, tonalElevation = 4.dp) {
                    StaffTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    imageVector = when (tab) {
                                        StaffTab.HOME -> Icons.Filled.Home
                                        StaffTab.ATTENDANCE -> Icons.Filled.CalendarMonth
                                        StaffTab.PROFILE -> Icons.Filled.Person
                                    },
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = RosePink,
                                selectedTextColor = RosePink,
                                indicatorColor = BabyPink
                            ),
                            modifier = Modifier.testTag("staff_nav_${tab.name.lowercase()}")
                        )
                    }
                }
            }
        ) { innerPadding ->
            content(Modifier.padding(innerPadding))
        }
    }
}

@Composable
private fun StaffHomeTab(
    employee: Employee,
    employeeSchedule: EmployeeSchedule?,
    records: List<AttendanceRecord>,
    settings: CompanySettings,
    onOpenAttendance: () -> Unit,
    onOpenMonthlyReport: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignOut: () -> Unit
) {
    val todayStr = remember(settings) { AttendanceRulesEngine.todayDateString(settings) }
    val todayRecord = remember(records, todayStr) { records.firstOrNull { it.date == todayStr } }
    val todayStatus = remember(todayRecord, todayStr, settings, employeeSchedule) {
        AttendanceRulesEngine.resolveEffectiveStatus(todayRecord, todayStr, settings, employeeSchedule)
    }
    val todaySchedule = remember(todayStr, employeeSchedule, settings) {
        AttendanceRulesEngine.resolveEffectiveScheduleForDate(todayStr, employeeSchedule, settings)
    }
    val todayCalc = remember(todayRecord, employeeSchedule, settings) {
        todayRecord?.let { AttendanceRulesEngine.resolveRecordHoursBreakdown(it, employeeSchedule, settings) }
    }

    val nowCal = remember(settings) { Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings)) }
    val curYear = nowCal.get(Calendar.YEAR)
    val curMonth = nowCal.get(Calendar.MONTH)
    val curMonthPrefix = remember(curYear, curMonth) { String.format(Locale.US, "%04d-%02d", curYear, curMonth + 1) }
    val monthRecords = remember(records, curMonthPrefix) { records.filter { it.date.startsWith(curMonthPrefix) } }
    val monthlySummary = remember(curYear, curMonth, monthRecords, settings, employee.joiningDate, employeeSchedule) {
        AttendanceRulesEngine.calculateMonthlySummary(
            year = curYear,
            monthZeroBased = curMonth,
            records = monthRecords,
            settings = settings,
            joiningDate = employee.joiningDate,
            employeeSchedule = employeeSchedule
        )
    }
    val weeklyOffs = employeeSchedule?.weeklyOffDays ?: settings.weeklyHolidays

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BrandLogoImage(height = 36.dp)
            IconButton(onClick = onSignOut) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = SecondaryGrey)
            }
        }

        // Welcome Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            EmployeeAvatar(employee.profilePhotoBase64, employee.fullName, size = 56.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = "${AttendanceRulesEngine.greetingForCurrentHour(settings)},",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SecondaryGrey
                )
                Text(
                    text = employee.fullName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = DarkCharcoal
                )
                Text(
                    text = "${employee.employeeId} • ${employee.designation}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RosePink
                )
            }
        }

        // Today's Attendance Highlight Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = SoftPink,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Today's Attendance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        AttendanceRulesEngine.formatShortDate(todayStr, settings),
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryGrey
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (todayStatus != null) {
                    AttendanceStatusPill(todayStatus)
                } else {
                    Surface(shape = RoundedCornerShape(50), color = BabyPink) {
                        Text(
                            "Not Checked In Yet",
                            style = MaterialTheme.typography.labelMedium,
                            color = RosePink,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = PureWhite) {
                        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Check In", style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                todayRecord?.checkInTime?.ifBlank { "--:--" } ?: "--:--",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = DarkCharcoal
                            )
                        }
                    }
                    Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = PureWhite) {
                        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Check Out", style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                todayRecord?.checkOutTime?.ifBlank { "--:--" } ?: "--:--",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = DarkCharcoal
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MintGreen) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Schedule, contentDescription = null, tint = MintGreenText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Working Hours: ${AttendanceRulesEngine.formatWorkingDurationShort(todayCalc?.actualWorkingMinutes ?: 0L)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MintGreenText
                        )
                    }
                }
            }
        }

        // My Working Schedule Card (Read-Only)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("staff_my_schedule_card"),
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AccessTime, contentDescription = null, tint = RosePink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("My Working Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (todaySchedule.isWeeklyOff) HolidayBg else SoftPink
                    ) {
                        Text(
                            text = if (todaySchedule.isWeeklyOff) "Weekly Off Today" else todaySchedule.dayOfWeek.take(3),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (todaySchedule.isWeeklyOff) HolidayText else RosePink,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                ProfileInfoRow(
                    "Expected Check-In",
                    if (todaySchedule.isWeeklyOff) "Weekly Off" else AttendanceRulesEngine.formatClock24To12(todaySchedule.checkInTime)
                )
                ProfileInfoRow(
                    "Expected Check-Out",
                    if (todaySchedule.isWeeklyOff) "Weekly Off" else AttendanceRulesEngine.formatClock24To12(todaySchedule.checkOutTime)
                )
                ProfileInfoRow(
                    "Expected Working Hours",
                    AttendanceRulesEngine.formatWorkingDurationShort(todaySchedule.expectedWorkingMinutes)
                )
                ProfileInfoRow(
                    "Break & Grace",
                    "${todaySchedule.breakDurationMinutes}m break • ${todaySchedule.gracePeriodMinutes}m grace"
                )
                ProfileInfoRow(
                    "Weekly Off",
                    if (weeklyOffs.isEmpty()) "None"
                    else weeklyOffs.joinToString(", ") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }
                )
            }
        }

        // My Overtime & Short Hours Card (Today & Monthly, Read-Only)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("staff_overtime_short_card"),
            shape = RoundedCornerShape(18.dp),
            color = SoftPink,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("My Overtime & Short Hours", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                // Today's breakdown
                val todayOtText = when {
                    todayCalc == null -> "--"
                    todayCalc.calculationStatus != "FINALIZED" -> "Pending Check-Out"
                    else -> AttendanceRulesEngine.formatWorkingDurationShort(todayCalc.overtimeMinutes)
                }
                val todayShortText = when {
                    todayCalc == null -> "--"
                    todayCalc.calculationStatus != "FINALIZED" -> "Pending Check-Out"
                    else -> AttendanceRulesEngine.formatWorkingDurationShort(todayCalc.shortMinutes)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KpiStatCard(
                        value = AttendanceRulesEngine.formatWorkingDurationShort(todaySchedule.expectedWorkingMinutes),
                        label = "Today Expected",
                        containerColor = PureWhite,
                        valueColor = DarkCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        value = todayOtText,
                        label = "Today OT",
                        containerColor = MintGreen,
                        valueColor = MintGreenText,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        value = todayShortText,
                        label = "Today Short",
                        containerColor = AbsentBg,
                        valueColor = AbsentText,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Monthly totals
                val monthName = DateFormatSymbols().months[curMonth]
                Text(
                    "$monthName $curYear Totals",
                    style = MaterialTheme.typography.labelLarge,
                    color = SecondaryGrey,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KpiStatCard(
                        value = AttendanceRulesEngine.formatWorkingDurationShort(monthlySummary.totalOvertimeMinutes),
                        label = "Month OT",
                        containerColor = MintGreen,
                        valueColor = MintGreenText,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        value = AttendanceRulesEngine.formatWorkingDurationShort(monthlySummary.totalShortMinutes),
                        label = "Month Short",
                        containerColor = AbsentBg,
                        valueColor = AbsentText,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        value = AttendanceRulesEngine.formatSignedDurationShort(monthlySummary.netDifferenceMinutes),
                        label = "Net Diff",
                        containerColor = if (monthlySummary.netDifferenceMinutes >= 0L) MintGreen else IncompleteBg,
                        valueColor = if (monthlySummary.netDifferenceMinutes >= 0L) MintGreenText else IncompleteText,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Quick Action Tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StaffQuickTile("My Attendance", Icons.Filled.CalendarMonth, Modifier.weight(1f), onOpenAttendance)
            StaffQuickTile("Monthly Report", Icons.Filled.Assessment, Modifier.weight(1f), onOpenMonthlyReport)
            StaffQuickTile("My Profile", Icons.Filled.Person, Modifier.weight(1f), onOpenProfile)
        }
    }
}

@Composable
private fun StaffQuickTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(92.dp),
        shape = RoundedCornerShape(18.dp),
        color = SoftPink,
        border = BorderStroke(1.dp, SoftPinkBorder)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = title, tint = RosePink, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.labelSmall, color = DarkCharcoal, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun StaffAttendanceTab(
    employee: Employee,
    employeeSchedule: EmployeeSchedule?,
    records: List<AttendanceRecord>,
    settings: CompanySettings,
    initialShowReportSummary: Boolean,
    onLoadPhoto: suspend (String) -> AttendancePhoto?
) {
    val scope = rememberCoroutineScope()
    val calNow = remember { Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings)) }
    var year by remember { mutableIntStateOf(calNow.get(Calendar.YEAR)) }
    var month by remember { mutableIntStateOf(calNow.get(Calendar.MONTH)) }
    var selectedDate by remember { mutableStateOf(AttendanceRulesEngine.todayDateString(settings)) }
    var viewerPhoto by remember { mutableStateOf<Triple<String, String, String?>?>(null) }

    val monthPrefix = remember(year, month) { String.format(Locale.US, "%04d-%02d", year, month + 1) }
    val monthRecords = remember(records, monthPrefix) { records.filter { it.date.startsWith(monthPrefix) } }
    val recordByDate = remember(monthRecords) { monthRecords.associateBy { it.date } }
    val summary = remember(year, month, monthRecords, settings, employee.joiningDate, employeeSchedule) {
        AttendanceRulesEngine.calculateMonthlySummary(
            year = year,
            monthZeroBased = month,
            records = monthRecords,
            settings = settings,
            joiningDate = employee.joiningDate,
            employeeSchedule = employeeSchedule
        )
    }

    val firstDayCal = remember(year, month) {
        Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings)).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
    }
    val daysInMonth = firstDayCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val startWeekdayOffset = firstDayCal.get(Calendar.DAY_OF_WEEK) - 1
    val monthTitle = "${DateFormatSymbols().months[month]} $year"

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(PureWhite),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("My Attendance & Monthly Report", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (month == 0) { month = 11; year-- } else month-- }) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month", tint = RosePink)
                }
                Text(monthTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = { if (month == 11) { month = 0; year++ } else month++ }) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next month", tint = RosePink)
                }
            }
        }

        // Color-Coded Monthly Calendar
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEach { d ->
                            Text(
                                d,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = SecondaryGrey
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    val totalCells = startWeekdayOffset + daysInMonth
                    val numRows = (totalCells + 6) / 7
                    for (r in 0 until numRows) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            for (c in 0..6) {
                                val cellIdx = r * 7 + c
                                val dayNum = cellIdx - startWeekdayOffset + 1
                                if (dayNum in 1..daysInMonth) {
                                    val dateStr = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayNum)
                                    val rec = recordByDate[dateStr]
                                    val st = AttendanceRulesEngine.resolveEffectiveStatus(rec, dateStr, settings, employeeSchedule)
                                    val (bg, fg) = when (st) {
                                        AttendanceStatus.PRESENT, AttendanceStatus.WORKING, AttendanceStatus.LATE -> MintGreen to MintGreenText
                                        AttendanceStatus.ABSENT -> AbsentBg to AbsentText
                                        AttendanceStatus.INCOMPLETE -> BabyPink to RosePink
                                        AttendanceStatus.HOLIDAY -> HolidayBg to HolidayText
                                        null -> Color.Transparent to DarkCharcoal
                                    }
                                    val isSelected = selectedDate == dateStr
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .padding(2.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) RosePink else bg)
                                            .clickable { selectedDate = dateStr },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isSelected) PureWhite else fg,
                                            fontWeight = if (isSelected || st != null) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CalendarLegendDot(MintGreen, "Present")
                        CalendarLegendDot(AbsentBg, "Absent")
                        CalendarLegendDot(BabyPink, "Incomplete")
                        CalendarLegendDot(HolidayBg, "Holiday")
                    }
                }
            }
        }

        // Selected Date Detail Card
        item {
            val selRec = recordByDate[selectedDate]
            val selStatus = AttendanceRulesEngine.resolveEffectiveStatus(selRec, selectedDate, settings, employeeSchedule)
            val selCalc = selRec?.let { AttendanceRulesEngine.resolveRecordHoursBreakdown(it, employeeSchedule, settings) }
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
                        Text(
                            AttendanceRulesEngine.formatDisplayDate(selectedDate, settings),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (selStatus != null) AttendanceStatusPill(selStatus)
                    }
                    if (selRec == null) {
                        Text(
                            text = if (selStatus == AttendanceStatus.HOLIDAY) "Weekly Holiday"
                            else if (selStatus == AttendanceStatus.ABSENT) "No check-in recorded for this day."
                            else "No attendance recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey
                        )
                    } else {
                        Text("Check-In: ${selRec.checkInTime}", style = MaterialTheme.typography.bodyMedium)
                        Text("Check-Out: ${selRec.checkOutTime ?: "--"}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Actual Working Hours: ${AttendanceRulesEngine.formatWorkingDurationFull(selCalc?.actualWorkingMinutes ?: 0L)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = RosePink,
                            fontWeight = FontWeight.Bold
                        )
                        if (selCalc != null && selCalc.calculationStatus == "FINALIZED") {
                            Text(
                                "Expected: ${AttendanceRulesEngine.formatWorkingDurationShort(selCalc.expectedWorkingMinutes)}  •  Overtime: ${AttendanceRulesEngine.formatWorkingDurationShort(selCalc.overtimeMinutes)}  •  Short: ${AttendanceRulesEngine.formatWorkingDurationShort(selCalc.shortMinutes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DarkCharcoal
                            )
                        } else {
                            Text(
                                "Overtime / Short Hours pending Check-Out",
                                style = MaterialTheme.typography.bodySmall,
                                color = IncompleteText
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!selRec.checkInPhotoId.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val photo = onLoadPhoto(selRec.checkInPhotoId)
                                            viewerPhoto = Triple("My Entry Photo", "${selRec.date} • ${selRec.checkInTime}", photo?.photoBase64)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("View Entry Photo", color = RosePink)
                                }
                            }
                            if (!selRec.checkOutPhotoId.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val photo = onLoadPhoto(selRec.checkOutPhotoId)
                                            viewerPhoto = Triple("My Exit Photo", "${selRec.date} • ${selRec.checkOutTime ?: ""}", photo?.photoBase64)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("View Exit Photo", color = RosePink)
                                }
                            }
                        }
                    }
                }
            }
        }

        // My Monthly Report Summary (including Overtime & Short Hours)
        item {
            Text("My Monthly Report ($monthTitle)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(summary.totalWorkingDays.toString(), "Working Days", SoftPink, DarkCharcoal, Modifier.weight(1f))
                KpiStatCard(summary.presentDays.toString(), "Present", MintGreen, MintGreenText, Modifier.weight(1f))
                KpiStatCard(summary.absentDays.toString(), "Absent", AbsentBg, AbsentText, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(
                    AttendanceRulesEngine.formatWorkingDurationShort(summary.totalExpectedMinutes),
                    "Expected Hrs",
                    SoftPink,
                    DarkCharcoal,
                    Modifier.weight(1f)
                )
                KpiStatCard(
                    AttendanceRulesEngine.formatWorkingDurationShort(summary.totalWorkingMinutes),
                    "Actual Hrs",
                    BabyPink.copy(alpha = 0.6f),
                    RosePink,
                    Modifier.weight(1f)
                )
                KpiStatCard(
                    summary.incompleteDays.toString(),
                    "Incomplete",
                    IncompleteBg,
                    IncompleteText,
                    Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(
                    AttendanceRulesEngine.formatWorkingDurationShort(summary.totalOvertimeMinutes),
                    "Overtime",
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
                KpiStatCard(
                    AttendanceRulesEngine.formatSignedDurationShort(summary.netDifferenceMinutes),
                    "Net Diff",
                    if (summary.netDifferenceMinutes >= 0L) MintGreen else IncompleteBg,
                    if (summary.netDifferenceMinutes >= 0L) MintGreenText else IncompleteText,
                    Modifier.weight(1f)
                )
            }
        }

        // Attendance History List
        item {
            Text("Recent Attendance History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (monthRecords.isEmpty()) {
            item {
                Text("No history entries in $monthTitle yet.", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
            }
        } else {
            items(monthRecords, key = { it.date }) { rec ->
                val eff = AttendanceRulesEngine.resolveEffectiveStatus(rec, rec.date, settings, employeeSchedule)
                    ?: AttendanceStatus.PRESENT
                val calc = AttendanceRulesEngine.resolveRecordHoursBreakdown(rec, employeeSchedule, settings)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedDate = rec.date },
                    shape = RoundedCornerShape(14.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(AttendanceRulesEngine.formatShortDate(rec.date, settings), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "In: ${rec.checkInTime}  •  Out: ${rec.checkOutTime ?: "--"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryGrey
                            )
                            if (calc.calculationStatus == "FINALIZED" && (calc.overtimeMinutes > 0L || calc.shortMinutes > 0L)) {
                                Text(
                                    text = if (calc.overtimeMinutes > 0L)
                                        "Overtime: +${AttendanceRulesEngine.formatWorkingDurationShort(calc.overtimeMinutes)}"
                                    else
                                        "Short Hours: -${AttendanceRulesEngine.formatWorkingDurationShort(calc.shortMinutes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (calc.overtimeMinutes > 0L) MintGreenText else AbsentText,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            AttendanceStatusPill(eff)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                AttendanceRulesEngine.formatWorkingDurationShort(calc.actualWorkingMinutes),
                                style = MaterialTheme.typography.labelSmall,
                                color = RosePink
                            )
                        }
                    }
                }
            }
        }
    }

    viewerPhoto?.let { (title, sub, b64) ->
        EvidencePhotoDialog(title, sub, b64) { viewerPhoto = null }
    }
}

@Composable
private fun CalendarLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
    }
}

@Composable
private fun StaffProfileTab(
    employee: Employee,
    employeeSchedule: EmployeeSchedule?,
    settings: CompanySettings,
    onSignOut: () -> Unit
) {
    val activeSchedule = remember(employeeSchedule, employee, settings) {
        employeeSchedule ?: AttendanceRulesEngine.defaultEmployeeSchedule(employee.employeeId, employee.email, settings)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BrandLogoImage(height = 40.dp)
        EmployeeAvatar(employee.profilePhotoBase64, employee.fullName, size = 86.dp)
        Text(employee.fullName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("${employee.employeeId} • ${employee.designation}", style = MaterialTheme.typography.bodyMedium, color = RosePink)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = SoftPink,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileInfoRow("Company", settings.companyName)
                ProfileInfoRow("Mobile Number", employee.phone)
                ProfileInfoRow("Google Email", employee.email)
                ProfileInfoRow("Joining Date", employee.joiningDate)
                ProfileInfoRow(
                    "Default Shift",
                    "${AttendanceRulesEngine.formatClock24To12(activeSchedule.checkInTime)} – ${AttendanceRulesEngine.formatClock24To12(activeSchedule.checkOutTime)} IST"
                )
                ProfileInfoRow("Break / Grace", "${activeSchedule.breakDurationMinutes} min / ${activeSchedule.gracePeriodMinutes} min")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = if (employee.faceEnrolled) MintGreenText else IncompleteText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (employee.faceEnrolled) "Face Biometric Enrolled" else "Face Enrollment Pending (Ask Admin)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (employee.faceEnrolled) MintGreenText else IncompleteText
                    )
                }
            }
        }

        // Read-Only Weekly Working Schedule
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("My Weekly Working Schedule", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                AttendanceRulesEngine.WEEKDAYS_ORDERED.forEach { day ->
                    val override = activeSchedule.weeklySchedule[day]
                    val isOff = (override?.working == false) || (override == null && day in activeSchedule.weeklyOffDays)
                    val timingStr = if (isOff) {
                        "Weekly Off"
                    } else {
                        val inT = override?.checkInTime ?: activeSchedule.checkInTime
                        val outT = override?.checkOutTime ?: activeSchedule.checkOutTime
                        "${AttendanceRulesEngine.formatClock24To12(inT)} – ${AttendanceRulesEngine.formatClock24To12(outT)}"
                    }
                    ProfileInfoRow(day.lowercase().replaceFirstChar { it.uppercase() }, timingStr)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("staff_sign_out_button"),
            colors = ButtonDefaults.buttonColors(containerColor = RosePink),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Sign Out")
        }
    }
}

@Composable
private fun ProfileInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = DarkCharcoal)
    }
}
