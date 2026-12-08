package com.example.domain

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.data.model.AttendanceRecord
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val ext: String, val mimeType: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    EXCEL("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel"),
    CSV("csv", "text/csv", "CSV")
}

data class ReportRow(
    val employeeId: String,
    val employeeName: String,
    val designation: String,
    val date: String,
    val checkIn: String,
    val checkOut: String,
    val expectedHours: String,
    val expectedMinutes: Long,
    val workingHours: String,
    val workingMinutes: Long,
    val overtimeHours: String,
    val overtimeMinutes: Long,
    val shortHours: String,
    val shortMinutes: Long,
    val lateMinutes: Long,
    val earlyMinutes: Long,
    val status: String
)

object ReportExportEngine {

    fun buildReportRows(
        employees: List<Employee>,
        records: List<AttendanceRecord>,
        dates: List<String>,
        settings: CompanySettings,
        schedulesByEmployeeId: Map<String, EmployeeSchedule> = emptyMap()
    ): List<ReportRow> {
        val recMap = records.associateBy { "${it.employeeId}_${it.date}" }
        val rows = mutableListOf<ReportRow>()
        for (date in dates.sortedDescending()) {
            for (emp in employees.sortedBy { it.employeeId }) {
                val empSchedule = schedulesByEmployeeId[emp.employeeId]
                val rec = recMap["${emp.employeeId}_$date"]
                val effective = AttendanceRulesEngine.resolveEffectiveStatus(rec, date, settings, empSchedule)
                val statusLabel = effective?.name ?: "PENDING"
                val daySched = AttendanceRulesEngine.resolveEffectiveScheduleForDate(date, empSchedule, settings)
                val calc = if (rec != null) {
                    AttendanceRulesEngine.resolveRecordHoursBreakdown(rec, empSchedule, settings)
                } else {
                    null
                }
                val expMins = calc?.expectedWorkingMinutes ?: daySched.expectedWorkingMinutes
                val actMins = calc?.actualWorkingMinutes ?: 0L
                val otMins = calc?.overtimeMinutes ?: 0L
                val shMins = calc?.shortMinutes ?: 0L

                rows.add(
                    ReportRow(
                        employeeId = emp.employeeId,
                        employeeName = emp.fullName,
                        designation = emp.designation,
                        date = date,
                        checkIn = rec?.checkInTime?.ifBlank { "--" } ?: "--",
                        checkOut = rec?.checkOutTime?.ifBlank { "--" } ?: "--",
                        expectedHours = AttendanceRulesEngine.formatWorkingDurationShort(expMins),
                        expectedMinutes = expMins,
                        workingHours = AttendanceRulesEngine.formatWorkingDurationShort(actMins),
                        workingMinutes = actMins,
                        overtimeHours = AttendanceRulesEngine.formatWorkingDurationShort(otMins),
                        overtimeMinutes = otMins,
                        shortHours = AttendanceRulesEngine.formatWorkingDurationShort(shMins),
                        shortMinutes = shMins,
                        lateMinutes = rec?.lateMinutes ?: 0L,
                        earlyMinutes = rec?.earlyDepartureMinutes ?: 0L,
                        status = statusLabel
                    )
                )
            }
        }
        return rows
    }

    fun exportAndShare(
        context: Context,
        title: String,
        periodLabel: String,
        rows: List<ReportRow>,
        format: ExportFormat,
        companyName: String
    ): Result<File> {
        return try {
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            val safeName = title.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(40)
            val file = File(dir, "JAJ_${safeName}_${System.currentTimeMillis()}.${format.ext}")

            val normalizedCompany = com.example.core.RoleConfig.normalizeCompanyName(companyName)
            when (format) {
                ExportFormat.CSV -> writeCsv(file, normalizedCompany, title, periodLabel, rows)
                ExportFormat.EXCEL -> writeXlsx(file, normalizedCompany, title, periodLabel, rows)
                ExportFormat.PDF -> writePdf(file, normalizedCompany, title, periodLabel, rows)
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_SUBJECT, "$normalizedCompany - $title ($periodLabel)")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Export ${format.label} Report").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeCsv(
        file: File,
        companyName: String,
        title: String,
        periodLabel: String,
        rows: List<ReportRow>
    ) {
        val sb = StringBuilder()
        sb.appendLine("\"$companyName — $title\",\"Period: $periodLabel\"")
        sb.appendLine("Employee ID,Employee Name,Designation,Date,Check In,Check Out,Expected Hours,Actual Hours,Overtime,Short Hours,Late (min),Early Exit (min),Status")
        for (r in rows) {
            sb.appendLine(
                listOf(
                    r.employeeId,
                    r.employeeName,
                    r.designation,
                    r.date,
                    r.checkIn,
                    r.checkOut,
                    r.expectedHours,
                    r.workingHours,
                    r.overtimeHours,
                    r.shortHours,
                    r.lateMinutes.toString(),
                    r.earlyMinutes.toString(),
                    r.status
                ).joinToString(",") { csvEscape(it) }
            )
        }
        val totalActual = rows.sumOf { it.workingMinutes }
        val totalOt = rows.sumOf { it.overtimeMinutes }
        val totalShort = rows.sumOf { it.shortMinutes }
        sb.appendLine()
        sb.appendLine(
            "Summary,Total Records: ${rows.size},Actual: ${AttendanceRulesEngine.formatWorkingDurationShort(totalActual)},Overtime: ${AttendanceRulesEngine.formatWorkingDurationShort(totalOt)},Short: ${AttendanceRulesEngine.formatWorkingDurationShort(totalShort)}"
        )
        file.writeText(sb.toString(), Charsets.UTF_8)
    }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun writePdf(
        file: File,
        companyName: String,
        title: String,
        periodLabel: String,
        rows: List<ReportRow>
    ) {
        val pdf = PdfDocument()
        try {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 24f

        val headerBgPaint = Paint().apply { color = Color.parseColor("#FFF7FA") }
        val rosePaint = Paint().apply {
            color = Color.parseColor("#C65B85")
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#555555")
            textSize = 9.5f
            isAntiAlias = true
        }
        val tableHeaderBg = Paint().apply { color = Color.parseColor("#F5D6E2") }
        val tableHeaderText = Paint().apply {
            color = Color.parseColor("#252525")
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val cellPaint = Paint().apply {
            color = Color.parseColor("#252525")
            textSize = 7.6f
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#EEDCE4")
            strokeWidth = 0.8f
        }

        val totalPresent = rows.count { it.status == "PRESENT" || it.status == "WORKING" || it.status == "LATE" }
        val totalAbsent = rows.count { it.status == "ABSENT" }
        val totalHoursStr = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.workingMinutes })
        val totalOtStr = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.overtimeMinutes })
        val totalShortStr = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.shortMinutes })

        val rowsPerPage = 28
        val chunks = if (rows.isEmpty()) listOf(emptyList()) else rows.chunked(rowsPerPage)

        chunks.forEachIndexed { pageIndex, pageRows ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas

            canvas.drawRect(margin, margin, pageWidth - margin, margin + 64f, headerBgPaint)
            canvas.drawText(companyName, margin + 10f, margin + 22f, rosePaint)
            canvas.drawText("$title  •  $periodLabel", margin + 10f, margin + 38f, subtitlePaint)
            canvas.drawText(
                "Present: $totalPresent  |  Absent: $totalAbsent  |  Actual: $totalHoursStr  |  OT: $totalOtStr  |  Short: $totalShortStr",
                margin + 10f,
                margin + 54f,
                subtitlePaint
            )

            var y = margin + 78f
            canvas.drawRect(margin, y, pageWidth - margin, y + 22f, tableHeaderBg)
            val cols = floatArrayOf(
                margin + 4f,   // ID
                margin + 48f,  // Employee
                margin + 146f, // Date
                margin + 206f, // In
                margin + 258f, // Out
                margin + 310f, // Actual
                margin + 358f, // OT
                margin + 406f, // Short
                margin + 454f, // Late
                margin + 492f  // Status
            )
            val headers = listOf("ID", "Employee", "Date", "In", "Out", "Actual", "OT", "Short", "Late", "Status")
            headers.forEachIndexed { idx, h ->
                canvas.drawText(h, cols[idx], y + 14f, tableHeaderText)
            }
            y += 22f

            if (pageRows.isEmpty()) {
                canvas.drawText("No attendance records for this period.", margin + 10f, y + 22f, cellPaint)
            } else {
                for (row in pageRows) {
                    y += 20f
                    canvas.drawText(row.employeeId.take(7), cols[0], y - 5f, cellPaint)
                    canvas.drawText(row.employeeName.take(16), cols[1], y - 5f, cellPaint)
                    canvas.drawText(row.date, cols[2], y - 5f, cellPaint)
                    canvas.drawText(row.checkIn.take(9), cols[3], y - 5f, cellPaint)
                    canvas.drawText(row.checkOut.take(9), cols[4], y - 5f, cellPaint)
                    canvas.drawText(row.workingHours, cols[5], y - 5f, cellPaint)
                    canvas.drawText(if (row.overtimeMinutes > 0) row.overtimeHours else "-", cols[6], y - 5f, cellPaint)
                    canvas.drawText(if (row.shortMinutes > 0) row.shortHours else "-", cols[7], y - 5f, cellPaint)
                    canvas.drawText(if (row.lateMinutes > 0) "${row.lateMinutes}m" else "-", cols[8], y - 5f, cellPaint)
                    canvas.drawText(row.status.take(9), cols[9], y - 5f, cellPaint)
                    canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                }
            }

            canvas.drawText(
                "Generated by Jaipur Art Jewels Attendance System  •  Page ${pageIndex + 1} of ${chunks.size}",
                margin,
                pageHeight - 20f,
                subtitlePaint
            )
            pdf.finishPage(page)
        }

        FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
    }

    private fun writeXlsx(
        file: File,
        companyName: String,
        title: String,
        periodLabel: String,
        rows: List<ReportRow>
    ) {
        val sheetXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
            var rowIdx = 1
            append(xlsxRow(rowIdx++, listOf("$companyName - $title", "Period: $periodLabel")))
            append(
                xlsxRow(
                    rowIdx++,
                    listOf(
                        "Employee ID", "Employee Name", "Designation", "Date",
                        "Check In", "Check Out", "Expected Hours", "Actual Hours",
                        "Overtime", "Short Hours", "Late (min)", "Early Exit (min)", "Status"
                    )
                )
            )
            for (r in rows) {
                append(
                    xlsxRow(
                        rowIdx++,
                        listOf(
                            r.employeeId,
                            r.employeeName,
                            r.designation,
                            r.date,
                            r.checkIn,
                            r.checkOut,
                            r.expectedHours,
                            r.workingHours,
                            r.overtimeHours,
                            r.shortHours,
                            r.lateMinutes.toString(),
                            r.earlyMinutes.toString(),
                            r.status
                        )
                    )
                )
            }
            val totalExp = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.expectedMinutes })
            val totalAct = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.workingMinutes })
            val totalOt = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.overtimeMinutes })
            val totalShort = AttendanceRulesEngine.formatWorkingDurationShort(rows.sumOf { it.shortMinutes })
            append(xlsxRow(rowIdx, listOf("TOTAL", "${rows.size} entries", "", "", "", "", totalExp, totalAct, totalOt, totalShort)))
            append("</sheetData></worksheet>")
        }

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putTextEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
            )
            zip.putTextEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            zip.putTextEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="Attendance Report" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
            )
            zip.putTextEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
            )
            zip.putTextEntry("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun xlsxRow(rowIndex: Int, values: List<String>): String {
        val sb = StringBuilder("<row r=\"$rowIndex\">")
        values.forEachIndexed { colIndex, raw ->
            val colLetter = ('A'.code + colIndex).toChar()
            val escaped = raw
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
            sb.append("""<c r="$colLetter$rowIndex" t="inlineStr"><is><t>$escaped</t></is></c>""")
        }
        sb.append("</row>")
        return sb.toString()
    }

    private fun ZipOutputStream.putTextEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
