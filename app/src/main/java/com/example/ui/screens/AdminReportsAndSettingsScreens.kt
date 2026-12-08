package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.UiState
import com.example.domain.AttendanceRulesEngine
import com.example.domain.ExportFormat
import com.example.domain.ReportExportEngine
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.KpiStatCard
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
import java.util.Calendar

enum class ReportType(val label: String) {
    DAILY("Daily Report"),
    WEEKLY("Weekly Report"),
    MONTHLY("Monthly Report"),
    OVERTIME("Overtime & Short Hours"),
    EMPLOYEE_WISE("Employee-wise Report"),
    CUSTOM("Custom Date Range")
}

@Composable
fun AdminReportsTab(
    employeesState: UiState<List<Employee>>,
    attendanceState: UiState<List<AttendanceRecord>>,
    schedulesByEmployeeId: Map<String, EmployeeSchedule>,
    settings: CompanySettings,
    onExportMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val employees = (employeesState as? UiState.Success)?.data?.filter { it.active } ?: emptyList()
    val allRecords = (attendanceState as? UiState.Success)?.data ?: emptyList()

    val today = remember(settings) { AttendanceRulesEngine.todayDateString(settings) }
    var selectedType by remember { mutableStateOf(ReportType.DAILY) }
    var customStart by remember { mutableStateOf(AttendanceRulesEngine.daysAgoDateString(6, settings)) }
    var customEnd by remember { mutableStateOf(today) }
    var selectedEmployeeId by remember { mutableStateOf<String?>(null) }

    val (startDate, endDate, periodLabel) = remember(selectedType, customStart, customEnd, today, settings) {
        val cal = Calendar.getInstance(AttendanceRulesEngine.istTimeZone(settings))
        when (selectedType) {
            ReportType.DAILY -> Triple(today, today, AttendanceRulesEngine.formatShortDate(today, settings))
            ReportType.WEEKLY -> {
                val s = AttendanceRulesEngine.daysAgoDateString(6, settings)
                Triple(s, today, "$s to $today")
            }
            ReportType.MONTHLY, ReportType.OVERTIME, ReportType.EMPLOYEE_WISE -> {
                val (mStart, mEnd) = AttendanceRulesEngine.monthBounds(
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH)
                )
                val boundedEnd = if (mEnd > today) today else mEnd
                Triple(mStart, boundedEnd, "$mStart to $boundedEnd")
            }
            ReportType.CUSTOM -> {
                val s = customStart.ifBlank { today }
                val e = customEnd.ifBlank { today }
                Triple(if (s <= e) s else e, if (e >= s) e else s, "$s to $e")
            }
        }
    }

    val targetEmployees = remember(selectedType, selectedEmployeeId, employees) {
        if ((selectedType == ReportType.EMPLOYEE_WISE || selectedType == ReportType.OVERTIME) && selectedEmployeeId != null) {
            employees.filter { it.employeeId == selectedEmployeeId }
        } else {
            employees
        }
    }

    val dates = remember(startDate, endDate, settings) {
        AttendanceRulesEngine.dateRangeList(startDate, endDate, settings)
    }

    val rows = remember(targetEmployees, allRecords, dates, settings, schedulesByEmployeeId) {
        ReportExportEngine.buildReportRows(
            employees = targetEmployees,
            records = allRecords,
            dates = dates,
            settings = settings,
            schedulesByEmployeeId = schedulesByEmployeeId
        )
    }

    val presentCount = remember(rows) { rows.count { it.status == "PRESENT" || it.status == "WORKING" || it.status == "LATE" } }
    val absentCount = remember(rows) { rows.count { it.status == "ABSENT" } }
    val incompleteCount = remember(rows) { rows.count { it.status == "INCOMPLETE" } }
    val totalExpectedMins = remember(rows) { rows.filter { it.status != "HOLIDAY" && it.status != "PENDING" }.sumOf { it.expectedMinutes } }
    val totalActualMins = remember(rows) { rows.sumOf { it.workingMinutes } }
    val totalOvertimeMins = remember(rows) { rows.sumOf { it.overtimeMinutes } }
    val totalShortMins = remember(rows) { rows.sumOf { it.shortMinutes } }
    val netDiffMins = totalOvertimeMins - totalShortMins

    val displayedRows = remember(rows, selectedType) {
        if (selectedType == ReportType.OVERTIME) {
            rows.filter { it.overtimeMinutes > 0L || it.shortMinutes > 0L || it.workingMinutes > 0L }
        } else {
            rows
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Attendance Reports", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Accurate IST attendance, overtime & short-hours metrics",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryGrey
            )
        }

        // Report Type Selector Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReportType.entries) { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BabyPink,
                            selectedLabelColor = DarkCharcoal
                        ),
                        modifier = Modifier.testTag("report_type_${type.name.lowercase()}")
                    )
                }
            }
        }

        if (selectedType == ReportType.CUSTOM) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customStart,
                        onValueChange = { customStart = it },
                        label = { Text("Start (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customEnd,
                        onValueChange = { customEnd = it },
                        label = { Text("End (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if ((selectedType == ReportType.EMPLOYEE_WISE || selectedType == ReportType.OVERTIME) && employees.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedEmployeeId == null,
                            onClick = { selectedEmployeeId = null },
                            label = { Text("All Staff") }
                        )
                    }
                    items(employees, key = { it.employeeId }) { emp ->
                        FilterChip(
                            selected = selectedEmployeeId == emp.employeeId,
                            onClick = { selectedEmployeeId = emp.employeeId },
                            label = { Text("${emp.fullName} (${emp.employeeId})") }
                        )
                    }
                }
            }
        }

        // Export Format Cards (PDF, Excel, CSV)
        item {
            Text("Export Report ($periodLabel)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExportCardButton(
                    label = "PDF",
                    icon = Icons.Filled.PictureAsPdf,
                    bgColor = AbsentBg,
                    tint = AbsentText,
                    modifier = Modifier.weight(1f).testTag("export_pdf_button")
                ) {
                    val res = ReportExportEngine.exportAndShare(
                        context = context,
                        title = selectedType.label,
                        periodLabel = periodLabel,
                        rows = displayedRows.ifEmpty { rows },
                        format = ExportFormat.PDF,
                        companyName = settings.companyName
                    )
                    onExportMessage(res.fold({ "PDF report ready to share." }, { "Export failed: ${it.message}" }))
                }
                ExportCardButton(
                    label = "Excel (.xlsx)",
                    icon = Icons.Filled.TableChart,
                    bgColor = MintGreen,
                    tint = MintGreenText,
                    modifier = Modifier.weight(1f).testTag("export_excel_button")
                ) {
                    val res = ReportExportEngine.exportAndShare(
                        context = context,
                        title = selectedType.label,
                        periodLabel = periodLabel,
                        rows = displayedRows.ifEmpty { rows },
                        format = ExportFormat.EXCEL,
                        companyName = settings.companyName
                    )
                    onExportMessage(res.fold({ "Excel (.xlsx) report ready to share." }, { "Export failed: ${it.message}" }))
                }
                ExportCardButton(
                    label = "CSV",
                    icon = Icons.Filled.Description,
                    bgColor = LateBg,
                    tint = LateText,
                    modifier = Modifier.weight(1f).testTag("export_csv_button")
                ) {
                    val res = ReportExportEngine.exportAndShare(
                        context = context,
                        title = selectedType.label,
                        periodLabel = periodLabel,
                        rows = displayedRows.ifEmpty { rows },
                        format = ExportFormat.CSV,
                        companyName = settings.companyName
                    )
                    onExportMessage(res.fold({ "CSV report ready to share." }, { "Export failed: ${it.message}" }))
                }
            }
        }

        // Report Summary KPIs
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(presentCount.toString(), "Present", MintGreen, MintGreenText, Modifier.weight(1f))
                KpiStatCard(absentCount.toString(), "Absent", AbsentBg, AbsentText, Modifier.weight(1f))
                KpiStatCard(incompleteCount.toString(), "Incomplete", IncompleteBg, IncompleteText, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(
                    value = AttendanceRulesEngine.formatWorkingDurationShort(totalExpectedMins),
                    label = "Expected Hours",
                    containerColor = SoftPink,
                    valueColor = DarkCharcoal,
                    modifier = Modifier.weight(1f)
                )
                KpiStatCard(
                    value = AttendanceRulesEngine.formatWorkingDurationShort(totalActualMins),
                    label = "Actual Hours",
                    containerColor = SoftPink,
                    valueColor = RosePink,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiStatCard(
                    value = AttendanceRulesEngine.formatWorkingDurationShort(totalOvertimeMins),
                    label = "Total Overtime",
                    containerColor = MintGreen,
                    valueColor = MintGreenText,
                    modifier = Modifier.weight(1f)
                )
                KpiStatCard(
                    value = AttendanceRulesEngine.formatWorkingDurationShort(totalShortMins),
                    label = "Total Short Hours",
                    containerColor = AbsentBg,
                    valueColor = AbsentText,
                    modifier = Modifier.weight(1f)
                )
                KpiStatCard(
                    value = AttendanceRulesEngine.formatSignedDurationShort(netDiffMins),
                    label = "Net Diff",
                    containerColor = if (netDiffMins >= 0L) MintGreen else IncompleteBg,
                    valueColor = if (netDiffMins >= 0L) MintGreenText else IncompleteText,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Employee-wise Monthly Overtime & Short Hours Summary when OVERTIME report is selected
        if (selectedType == ReportType.OVERTIME && targetEmployees.isNotEmpty()) {
            item {
                Text(
                    "Employee Overtime & Short-Hours Summary",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(targetEmployees, key = { "ot_${it.employeeId}" }) { emp ->
                val empRows = rows.filter { it.employeeId == emp.employeeId }
                val empExp = empRows.filter { it.status != "HOLIDAY" && it.status != "PENDING" }.sumOf { it.expectedMinutes }
                val empAct = empRows.sumOf { it.workingMinutes }
                val empOt = empRows.sumOf { it.overtimeMinutes }
                val empSh = empRows.sumOf { it.shortMinutes }
                val empNet = empOt - empSh
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = SoftPink,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${emp.fullName} (${emp.employeeId})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text(
                                "Net: ${AttendanceRulesEngine.formatSignedDurationShort(empNet)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (empNet >= 0L) MintGreenText else AbsentText
                            )
                        }
                        Text(
                            "Expected: ${AttendanceRulesEngine.formatWorkingDurationShort(empExp)}  •  Actual: ${AttendanceRulesEngine.formatWorkingDurationShort(empAct)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "Overtime: ${AttendanceRulesEngine.formatWorkingDurationShort(empOt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MintGreenText,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Short: ${AttendanceRulesEngine.formatWorkingDurationShort(empSh)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AbsentText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        item {
            Text("Detailed Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (displayedRows.isEmpty()) {
            item {
                Text(
                    "No attendance data available for this period yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SecondaryGrey
                )
            }
        } else {
            items(displayedRows.take(120)) { row ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, SoftPinkBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1.3f)) {
                                Text(row.employeeName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Text("${row.employeeId} • ${row.date}", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("In: ${row.checkIn}", style = MaterialTheme.typography.bodySmall)
                                Text("Out: ${row.checkOut}", style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                AttendanceStatusPill(AttendanceStatus.fromRaw(row.status))
                                Spacer(Modifier.height(3.dp))
                                Text("${row.workingHours} / ${row.expectedHours}", style = MaterialTheme.typography.labelSmall, color = RosePink)
                            }
                        }
                        if (row.overtimeMinutes > 0L || row.shortMinutes > 0L) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (row.overtimeMinutes > 0L) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = MintGreen) {
                                        Text(
                                            text = "OT +${row.overtimeHours}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MintGreenText,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (row.shortMinutes > 0L) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = AbsentBg) {
                                        Text(
                                            text = "Short -${row.shortHours}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AbsentText,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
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
private fun ExportCardButton(
    label: String,
    icon: ImageVector,
    bgColor: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(84.dp),
        shape = RoundedCornerShape(16.dp),
        color = bgColor
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = "Export $label", tint = tint, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = DarkCharcoal, fontWeight = FontWeight.SemiBold)
        }
    }
}
