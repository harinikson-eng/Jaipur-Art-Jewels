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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.UiState
import com.example.domain.AttendanceRulesEngine
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.BrandLogoImage
import com.example.ui.components.ConnectivitySyncBanner
import com.example.ui.components.EmployeeAvatar
import com.example.ui.components.KpiStatCard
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class DailyAttendanceRowUi(
    val employee: Employee,
    val record: AttendanceRecord?,
    val effectiveStatus: AttendanceStatus?
)

@Composable
fun AdminDashboardTab(
    employeesState: UiState<List<Employee>>,
    attendanceState: UiState<List<AttendanceRecord>>,
    settings: CompanySettings,
    isOnline: Boolean,
    pendingSyncCount: Int,
    onSyncNow: () -> Unit,
    onOpenKiosk: () -> Unit,
    onOpenEmployee: (String) -> Unit,
    onManualCorrect: (Employee, String, String, Long, String?, Long, AttendanceStatus, String, () -> Unit) -> Unit,
    onSignOut: () -> Unit
) {
    val todayStr = remember(settings) { AttendanceRulesEngine.todayDateString(settings) }
    var selectedDate by remember { mutableStateOf(todayStr) }
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<AttendanceStatus?>(null) }
    var sortAscending by remember { mutableStateOf(true) }
    var correctionTarget by remember { mutableStateOf<DailyAttendanceRowUi?>(null) }

    val employees = (employeesState as? UiState.Success)?.data ?: emptyList()
    val activeEmployees = remember(employees) { employees.filter { it.active } }
    val allRecords = (attendanceState as? UiState.Success)?.data ?: emptyList()

    val dateRecords = remember(allRecords, selectedDate) {
        allRecords.filter { it.date == selectedDate }
    }
    val recordByEmpId = remember(dateRecords) { dateRecords.associateBy { it.employeeId } }

    // Dashboard overview KPI metrics for the selected date
    val presentCount = remember(activeEmployees, recordByEmpId, selectedDate, settings) {
        activeEmployees.count { emp ->
            val st = AttendanceRulesEngine.resolveEffectiveStatus(recordByEmpId[emp.employeeId], selectedDate, settings)
            st == AttendanceStatus.PRESENT || st == AttendanceStatus.WORKING || st == AttendanceStatus.LATE
        }
    }
    val currentlyWorkingCount = remember(dateRecords) {
        dateRecords.count { it.checkOutMillis == 0L && (it.status == AttendanceStatus.WORKING.name || it.status == AttendanceStatus.LATE.name) }
    }
    val lateCount = remember(dateRecords) { dateRecords.count { it.lateMinutes > 0L } }
    val absentCount = remember(activeEmployees, recordByEmpId, selectedDate, settings) {
        activeEmployees.count { emp ->
            AttendanceRulesEngine.resolveEffectiveStatus(recordByEmpId[emp.employeeId], selectedDate, settings) == AttendanceStatus.ABSENT
        }
    }
    val totalMinutesToday = remember(dateRecords) {
        dateRecords.sumOf { rec ->
            if (rec.workingMinutes > 0L) rec.workingMinutes
            else if (rec.checkInMillis > 0L && rec.checkOutMillis == 0L && rec.date == todayStr) {
                AttendanceRulesEngine.computeWorkingMinutes(rec.checkInMillis, System.currentTimeMillis())
            } else 0L
        }
    }

    val rows = remember(activeEmployees, recordByEmpId, selectedDate, settings, searchQuery, statusFilter, sortAscending) {
        activeEmployees.map { emp ->
            val rec = recordByEmpId[emp.employeeId]
            val eff = AttendanceRulesEngine.resolveEffectiveStatus(rec, selectedDate, settings)
            DailyAttendanceRowUi(emp, rec, eff)
        }.filter { row ->
            val matchesQuery = searchQuery.isBlank() ||
                row.employee.fullName.contains(searchQuery, ignoreCase = true) ||
                row.employee.employeeId.contains(searchQuery, ignoreCase = true) ||
                row.employee.designation.contains(searchQuery, ignoreCase = true)
            val matchesStatus = statusFilter == null || row.effectiveStatus == statusFilter
            matchesQuery && matchesStatus
        }.let { list ->
            if (sortAscending) {
                list.sortedBy { it.record?.checkInMillis?.takeIf { m -> m > 0L } ?: Long.MAX_VALUE }
            } else {
                list.sortedByDescending { it.record?.checkInMillis ?: 0L }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            // Top Brand Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    BrandLogoImage(height = 36.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${AttendanceRulesEngine.greetingForCurrentHour(settings)}, Admin",
                        style = MaterialTheme.typography.titleMedium,
                        color = DarkCharcoal,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = AttendanceRulesEngine.formatDisplayDate(todayStr, settings),
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryGrey
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = onOpenKiosk,
                        shape = RoundedCornerShape(14.dp),
                        color = BabyPink,
                        modifier = Modifier.testTag("admin_open_kiosk_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.FaceRetouchingNatural,
                                contentDescription = "Open Kiosk",
                                tint = RosePink,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Kiosk",
                                style = MaterialTheme.typography.labelMedium,
                                color = RosePink,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("admin_sign_out_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign Out",
                            tint = SecondaryGrey
                        )
                    }
                }
            }
        }

        item {
            ConnectivitySyncBanner(
                isOnline = isOnline,
                pendingCount = pendingSyncCount,
                onSyncNow = onSyncNow
            )
        }

        if (employeesState is UiState.Loading || attendanceState is UiState.Loading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RosePink)
                }
            }
        } else if (employeesState is UiState.Error) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = AbsentBg
                ) {
                    Text(
                        text = employeesState.message,
                        color = AbsentText,
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        // 6 Overview Statistic Cards (2 columns x 3 rows)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiStatCard(
                        value = activeEmployees.size.toString(),
                        label = "Total Employees",
                        containerColor = SoftPink,
                        valueColor = RosePink,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        value = presentCount.toString(),
                        label = "Present Today",
                        containerColor = MintGreen,
                        valueColor = MintGreenText,
                        modifier = Modifier.weight(1f),
                        onClick = { statusFilter = AttendanceStatus.PRESENT }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiStatCard(
                        value = absentCount.toString(),
                        label = "Absent Today",
                        containerColor = AbsentBg,
                        valueColor = AbsentText,
                        modifier = Modifier.weight(1f),
                        onClick = { statusFilter = AttendanceStatus.ABSENT }
                    )
                    KpiStatCard(
                        value = currentlyWorkingCount.toString(),
                        label = "Currently Working",
                        containerColor = MintGreen.copy(alpha = 0.72f),
                        valueColor = MintGreenText,
                        modifier = Modifier.weight(1f),
                        onClick = { statusFilter = AttendanceStatus.WORKING }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiStatCard(
                        value = lateCount.toString(),
                        label = "Late Arrivals",
                        containerColor = LateBg,
                        valueColor = LateText,
                        modifier = Modifier.weight(1f),
                        onClick = { statusFilter = AttendanceStatus.LATE }
                    )
                    KpiStatCard(
                        value = AttendanceRulesEngine.formatWorkingDurationShort(totalMinutesToday),
                        label = "Total Working Hours",
                        containerColor = BabyPink.copy(alpha = 0.55f),
                        valueColor = DarkCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Today's Attendance Header + Date Selector + Search + Filters
        item {
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (selectedDate == todayStr) "Today's Attendance" else "Daily Attendance",
                        style = MaterialTheme.typography.titleLarge,
                        color = DarkCharcoal,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { selectedDate = shiftDate(selectedDate, -1, settings) },
                            modifier = Modifier.testTag("prev_date_button")
                        ) {
                            Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous day", tint = RosePink)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SoftPink,
                            border = BorderStroke(1.dp, SoftPinkBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.CalendarToday,
                                    contentDescription = null,
                                    tint = RosePink,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = AttendanceRulesEngine.formatShortDate(selectedDate, settings),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DarkCharcoal
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val next = shiftDate(selectedDate, 1, settings)
                                if (next <= todayStr) selectedDate = next
                            },
                            enabled = selectedDate < todayStr,
                            modifier = Modifier.testTag("next_date_button")
                        ) {
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = "Next day",
                                tint = if (selectedDate < todayStr) RosePink else SecondaryGrey.copy(alpha = 0.4f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search employee or ID…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = SecondaryGrey) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("attendance_search_input")
                    )
                    Surface(
                        onClick = { sortAscending = !sortAscending },
                        shape = RoundedCornerShape(14.dp),
                        color = SoftPink,
                        border = BorderStroke(1.dp, SoftPinkBorder),
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("sort_checkin_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Sort,
                                contentDescription = "Sort by check-in time",
                                tint = RosePink
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                val filterOptions = listOf(
                    null to "All",
                    AttendanceStatus.PRESENT to "Present",
                    AttendanceStatus.WORKING to "Working",
                    AttendanceStatus.LATE to "Late",
                    AttendanceStatus.INCOMPLETE to "Incomplete",
                    AttendanceStatus.ABSENT to "Absent"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filterOptions) { (status, label) ->
                        FilterChip(
                            selected = statusFilter == status,
                            onClick = { statusFilter = status },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BabyPink,
                                selectedLabelColor = DarkCharcoal
                            )
                        )
                    }
                }
            }
        }

        // Table Header Bar
        item {
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                color = SoftPink,
                border = BorderStroke(1.dp, SoftPinkBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Employee",
                        style = MaterialTheme.typography.labelMedium,
                        color = SecondaryGrey,
                        modifier = Modifier.weight(1.4f)
                    )
                    Text(
                        "In / Out",
                        style = MaterialTheme.typography.labelMedium,
                        color = SecondaryGrey,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Hours",
                        style = MaterialTheme.typography.labelMedium,
                        color = SecondaryGrey,
                        modifier = Modifier.weight(0.7f)
                    )
                    Text(
                        "Status",
                        style = MaterialTheme.typography.labelMedium,
                        color = SecondaryGrey,
                        modifier = Modifier.weight(0.85f)
                    )
                }
            }
        }

        if (rows.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (activeEmployees.isEmpty()) "No employees added yet" else "No matching attendance records",
                            style = MaterialTheme.typography.titleSmall,
                            color = DarkCharcoal
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (activeEmployees.isEmpty()) {
                                "Go to the Employees tab to register staff and enroll their faces."
                            } else {
                                "Attendance updates automatically as staff scan in at the Office Kiosk."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey
                        )
                    }
                }
            }
        } else {
            items(rows, key = { it.employee.employeeId }) { row ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable { onOpenEmployee(row.employee.employeeId) },
                    color = PureWhite,
                    border = BorderStroke(0.5.dp, SoftPinkBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1.4f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EmployeeAvatar(
                                photoBase64 = row.employee.profilePhotoBase64,
                                name = row.employee.fullName,
                                size = 36.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = row.employee.fullName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = DarkCharcoal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = row.employee.employeeId,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryGrey
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "In: ${row.record?.checkInTime?.ifBlank { "--" } ?: "--"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DarkCharcoal,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Out: ${row.record?.checkOutTime?.ifBlank { "--" } ?: "--"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryGrey
                            )
                        }

                        Text(
                            text = AttendanceRulesEngine.formatWorkingDurationShort(row.record?.workingMinutes ?: 0L),
                            style = MaterialTheme.typography.labelMedium,
                            color = DarkCharcoal,
                            modifier = Modifier.weight(0.7f)
                        )

                        Column(
                            modifier = Modifier.weight(0.85f),
                            horizontalAlignment = Alignment.End
                        ) {
                            if (row.effectiveStatus != null) {
                                AttendanceStatusPill(status = row.effectiveStatus)
                            } else {
                                Text("Pending", style = MaterialTheme.typography.labelSmall, color = SecondaryGrey)
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { correctionTarget = row }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = "Manual correction",
                                    tint = RosePink,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text("Edit", style = MaterialTheme.typography.labelSmall, color = RosePink)
                            }
                        }
                    }
                }
            }
        }
    }

    correctionTarget?.let { target ->
        ManualCorrectionDialog(
            employee = target.employee,
            dateStr = selectedDate,
            existingRecord = target.record,
            settings = settings,
            onDismiss = { correctionTarget = null },
            onSubmit = { checkInText, checkInMs, checkOutText, checkOutMs, status, reason ->
                onManualCorrect(
                    target.employee,
                    selectedDate,
                    checkInText,
                    checkInMs,
                    checkOutText,
                    checkOutMs,
                    status,
                    reason
                ) {
                    correctionTarget = null
                }
            }
        )
    }
}

@Composable
fun ManualCorrectionDialog(
    employee: Employee,
    dateStr: String,
    existingRecord: AttendanceRecord?,
    settings: CompanySettings,
    onDismiss: () -> Unit,
    onSubmit: (String, Long, String?, Long, AttendanceStatus, String) -> Unit
) {
    var checkInHHmm by remember {
        mutableStateOf(
            if (existingRecord != null && existingRecord.checkInMillis > 0L) {
                epochToHHmm(existingRecord.checkInMillis, settings)
            } else settings.expectedCheckIn
        )
    }
    var checkOutHHmm by remember {
        mutableStateOf(
            if (existingRecord != null && existingRecord.checkOutMillis > 0L) {
                epochToHHmm(existingRecord.checkOutMillis, settings)
            } else settings.expectedCheckOut
        )
    }
    var selectedStatus by remember {
        mutableStateOf(
            existingRecord?.let { AttendanceStatus.fromRaw(it.status) } ?: AttendanceStatus.PRESENT
        )
    }
    var reason by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        title = {
            Column {
                Text("Manual Attendance Correction", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${employee.fullName} (${employee.employeeId}) • $dateStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryGrey
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Changes are permanently logged in the Admin Audit Trail.",
                    style = MaterialTheme.typography.bodySmall,
                    color = RosePink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = checkInHHmm,
                        onValueChange = { checkInHHmm = it },
                        label = { Text("In (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = checkOutHHmm,
                        onValueChange = { checkOutHHmm = it },
                        label = { Text("Out (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        AttendanceStatus.PRESENT,
                        AttendanceStatus.LATE,
                        AttendanceStatus.INCOMPLETE,
                        AttendanceStatus.ABSENT
                    ).forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        localError = null
                    },
                    label = { Text("Mandatory Reason *") },
                    placeholder = { Text("e.g., Forgot to scan out / Face scan lighting issue") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_correction_reason_input")
                )
                localError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = AbsentText)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reason.trim().length < 3) {
                        localError = "Please enter a clear reason (at least 3 characters)."
                        return@Button
                    }
                    val inMs = if (selectedStatus == AttendanceStatus.ABSENT) 0L
                    else dateAndClockToEpoch(dateStr, checkInHHmm, settings)
                    val outMs = if (selectedStatus == AttendanceStatus.ABSENT ||
                        selectedStatus == AttendanceStatus.INCOMPLETE ||
                        checkOutHHmm.isBlank()
                    ) 0L else dateAndClockToEpoch(dateStr, checkOutHHmm, settings)

                    if (outMs > 0L && inMs > 0L && outMs <= inMs) {
                        localError = "Check-Out time must be after Check-In time."
                        return@Button
                    }
                    val formattedIn = if (inMs > 0L) AttendanceRulesEngine.formatEpochToClock(inMs, settings) else "--"
                    val formattedOut = if (outMs > 0L) AttendanceRulesEngine.formatEpochToClock(outMs, settings) else null
                    onSubmit(formattedIn, inMs, formattedOut, outMs, selectedStatus, reason.trim())
                },
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                modifier = Modifier.testTag("save_manual_correction_button")
            ) {
                Text("Save Correction")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SecondaryGrey) }
        }
    )
}

private fun shiftDate(dateStr: String, deltaDays: Int, settings: CompanySettings): String {
    return try {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = AttendanceRulesEngine.istTimeZone(settings)
        }
        val d = fmt.parse(dateStr) ?: return dateStr
        val cal = Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings)).apply {
            time = d
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        fmt.format(cal.time)
    } catch (_: Exception) {
        dateStr
    }
}

private fun epochToHHmm(epochMillis: Long, settings: CompanySettings): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.US).apply {
        timeZone = AttendanceRulesEngine.istTimeZone(settings)
    }
    return fmt.format(java.util.Date(epochMillis))
}

private fun dateAndClockToEpoch(dateStr: String, clockHHmm: String, settings: CompanySettings): Long {
    return try {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = AttendanceRulesEngine.istTimeZone(settings)
        }
        fmt.parse("$dateStr ${clockHHmm.trim()}")?.time ?: System.currentTimeMillis()
    } catch (_: Exception) {
        System.currentTimeMillis()
    }
}
