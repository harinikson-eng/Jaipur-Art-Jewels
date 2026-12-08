package com.example.domain

import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.DailyHoursCalculation
import com.example.data.model.DaySchedule
import com.example.data.model.EffectiveDaySchedule
import com.example.data.model.EmployeeSchedule
import com.example.data.model.MonthlySummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

object AttendanceRulesEngine {

    const val IST_ZONE_ID = "Asia/Kolkata"

    val WEEKDAYS_ORDERED = listOf(
        "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"
    )

    fun istTimeZone(settings: CompanySettings = CompanySettings()): TimeZone =
        TimeZone.getTimeZone(settings.timezone.ifBlank { IST_ZONE_ID })

    fun todayDateString(settings: CompanySettings = CompanySettings()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = istTimeZone(settings)
        return fmt.format(Date())
    }

    fun formatDisplayDate(dateStr: String, settings: CompanySettings = CompanySettings()): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = istTimeZone(settings)
            }
            val out = SimpleDateFormat("EEE, dd MMM yyyy", Locale.US).apply {
                timeZone = istTimeZone(settings)
            }
            val parsed = parser.parse(dateStr)
            if (parsed != null) out.format(parsed) else dateStr
        } catch (_: Exception) {
            dateStr
        }
    }

    fun formatShortDate(dateStr: String, settings: CompanySettings = CompanySettings()): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = istTimeZone(settings)
            }
            val out = SimpleDateFormat("dd MMM yyyy", Locale.US).apply {
                timeZone = istTimeZone(settings)
            }
            val parsed = parser.parse(dateStr)
            if (parsed != null) out.format(parsed) else dateStr
        } catch (_: Exception) {
            dateStr
        }
    }

    fun formatCurrentClock(settings: CompanySettings = CompanySettings()): String {
        val fmt = SimpleDateFormat("hh:mm a", Locale.US)
        fmt.timeZone = istTimeZone(settings)
        return fmt.format(Date())
    }

    fun formatEpochToClock(epochMillis: Long, settings: CompanySettings = CompanySettings()): String {
        if (epochMillis <= 0L) return "--:--"
        val fmt = SimpleDateFormat("hh:mm a", Locale.US)
        fmt.timeZone = istTimeZone(settings)
        return fmt.format(Date(epochMillis))
    }

    fun formatEpochToDateTime(epochMillis: Long, settings: CompanySettings = CompanySettings()): String {
        if (epochMillis <= 0L) return "Never"
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        fmt.timeZone = istTimeZone(settings)
        return fmt.format(Date(epochMillis))
    }

    fun formatClock24To12(clockHHmm: String): String {
        val mins = parseClockToMinutesOfDay(clockHHmm, -1)
        if (mins < 0) return clockHHmm
        val h24 = mins / 60
        val m = mins % 60
        val amPm = if (h24 < 12) "AM" else "PM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format(Locale.US, "%02d:%02d %s", h12, m, amPm)
    }

    fun formatWorkingDurationShort(minutes: Long): String {
        if (minutes <= 0L) return "0h 0m"
        val h = minutes / 60
        val m = minutes % 60
        return "${h}h ${m}m"
    }

    fun formatSignedDurationShort(minutes: Long): String {
        if (minutes == 0L) return "0h 0m"
        val sign = if (minutes > 0L) "+" else "-"
        val absMins = abs(minutes)
        val h = absMins / 60
        val m = absMins % 60
        return "$sign${h}h ${m}m"
    }

    fun formatWorkingDurationFull(minutes: Long): String {
        if (minutes <= 0L) return "0 Minutes"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "$h ${if (h == 1L) "Hour" else "Hours"} $m ${if (m == 1L) "Minute" else "Minutes"}"
            h > 0 -> "$h ${if (h == 1L) "Hour" else "Hours"}"
            else -> "$m ${if (m == 1L) "Minute" else "Minutes"}"
        }
    }

    fun parseClockToMinutesOfDay(clockHHmm: String, defaultMinutes: Int): Int {
        val parts = clockHHmm.trim().split(":")
        if (parts.size != 2) return defaultMinutes
        val h = parts[0].toIntOrNull() ?: return defaultMinutes
        val m = parts[1].toIntOrNull() ?: return defaultMinutes
        return (h.coerceIn(0, 23) * 60) + m.coerceIn(0, 59)
    }

    fun computeExpectedNetMinutesFromTimes(
        checkInHHmm: String,
        checkOutHHmm: String,
        breakMinutes: Long,
        overnightShift: Boolean = false
    ): Long {
        val inMins = parseClockToMinutesOfDay(checkInHHmm, 9 * 60 + 30)
        val outMins = parseClockToMinutesOfDay(checkOutHHmm, 18 * 60 + 30)
        val gross = when {
            outMins > inMins -> (outMins - inMins).toLong()
            overnightShift || outMins < inMins -> ((1440 - inMins) + outMins).toLong()
            else -> 0L
        }
        return (gross - breakMinutes.coerceAtLeast(0L)).coerceIn(60L, 1440L)
    }

    fun dayOfWeekName(dateStr: String, settings: CompanySettings = CompanySettings()): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = istTimeZone(settings)
            }
            val parsed = parser.parse(dateStr) ?: return "MONDAY"
            val cal = Calendar.getInstance(istTimeZone(settings)).apply { time = parsed }
            when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> "SUNDAY"
                Calendar.MONDAY -> "MONDAY"
                Calendar.TUESDAY -> "TUESDAY"
                Calendar.WEDNESDAY -> "WEDNESDAY"
                Calendar.THURSDAY -> "THURSDAY"
                Calendar.FRIDAY -> "FRIDAY"
                Calendar.SATURDAY -> "SATURDAY"
                else -> "MONDAY"
            }
        } catch (_: Exception) {
            "MONDAY"
        }
    }

    /**
     * Resolves the applicable schedule for a specific employee and date.
     * Falls back cleanly to company defaults if the employee has no custom schedule
     * or if the date precedes the schedule's effectiveFrom date.
     */
    fun resolveEffectiveScheduleForDate(
        dateStr: String,
        employeeSchedule: EmployeeSchedule?,
        companySettings: CompanySettings = CompanySettings()
    ): EffectiveDaySchedule {
        val dayName = dayOfWeekName(dateStr, companySettings)

        val scheduleApplies = employeeSchedule != null &&
            (employeeSchedule.effectiveFrom.isBlank() || dateStr >= employeeSchedule.effectiveFrom) &&
            (employeeSchedule.effectiveTo.isNullOrBlank() || dateStr <= employeeSchedule.effectiveTo)

        if (!scheduleApplies || employeeSchedule == null) {
            val isOff = companySettings.weeklyHolidays.any { it.equals(dayName, ignoreCase = true) }
            val defaultBreak = companySettings.defaultBreakMinutes.coerceAtLeast(0L)
            val expected = if (companySettings.expectedWorkingMinutes > 0L) {
                companySettings.expectedWorkingMinutes
            } else {
                computeExpectedNetMinutesFromTimes(
                    companySettings.expectedCheckIn,
                    companySettings.expectedCheckOut,
                    defaultBreak
                )
            }
            return EffectiveDaySchedule(
                dayOfWeek = dayName,
                isWeeklyOff = isOff,
                checkInTime = companySettings.expectedCheckIn,
                checkOutTime = companySettings.expectedCheckOut,
                breakDurationMinutes = defaultBreak,
                gracePeriodMinutes = companySettings.gracePeriodMinutes,
                expectedWorkingMinutes = if (isOff) 0L else expected,
                overtimeEnabled = true,
                overnightShift = false
            )
        }

        val dayConfig: DaySchedule? = employeeSchedule.weeklySchedule[dayName]
        val isOff = employeeSchedule.weeklyOffDays.any { it.equals(dayName, ignoreCase = true) } ||
            (dayConfig != null && !dayConfig.working)

        val checkIn = dayConfig?.checkInTime?.ifBlank { employeeSchedule.checkInTime } ?: employeeSchedule.checkInTime
        val checkOut = dayConfig?.checkOutTime?.ifBlank { employeeSchedule.checkOutTime } ?: employeeSchedule.checkOutTime
        val breakMins = dayConfig?.breakDurationMinutes ?: employeeSchedule.breakDurationMinutes
        val overnight = dayConfig?.overnightShift ?: employeeSchedule.overnightShift
        val expected = when {
            isOff -> 0L
            dayConfig != null && dayConfig.expectedWorkingMinutes > 0L -> dayConfig.expectedWorkingMinutes
            employeeSchedule.expectedWorkingMinutes > 0L -> employeeSchedule.expectedWorkingMinutes
            else -> computeExpectedNetMinutesFromTimes(checkIn, checkOut, breakMins, overnight)
        }

        return EffectiveDaySchedule(
            dayOfWeek = dayName,
            isWeeklyOff = isOff,
            checkInTime = checkIn,
            checkOutTime = checkOut,
            breakDurationMinutes = breakMins.coerceAtLeast(0L),
            gracePeriodMinutes = employeeSchedule.gracePeriodMinutes.coerceAtLeast(0L),
            expectedWorkingMinutes = expected,
            overtimeEnabled = employeeSchedule.overtimeEnabled,
            overnightShift = overnight
        )
    }

    fun currentMinutesOfDay(
        epochMillis: Long = System.currentTimeMillis(),
        settings: CompanySettings = CompanySettings()
    ): Int {
        val cal = Calendar.getInstance(istTimeZone(settings))
        cal.timeInMillis = epochMillis
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun computeLateMinutes(
        checkInEpochMillis: Long,
        settings: CompanySettings,
        daySchedule: EffectiveDaySchedule? = null
    ): Long {
        if (checkInEpochMillis <= 0L) return 0L
        val expectedCheckIn = daySchedule?.checkInTime ?: settings.expectedCheckIn
        val grace = (daySchedule?.gracePeriodMinutes ?: settings.gracePeriodMinutes).toInt()
        val actualMinutes = currentMinutesOfDay(checkInEpochMillis, settings)
        val expectedMinutes = parseClockToMinutesOfDay(expectedCheckIn, 9 * 60 + 30)
        val allowedMinutes = expectedMinutes + grace
        return (actualMinutes - allowedMinutes).coerceAtLeast(0).toLong()
    }

    fun computeEarlyDepartureMinutes(
        checkOutEpochMillis: Long,
        settings: CompanySettings,
        daySchedule: EffectiveDaySchedule? = null
    ): Long {
        if (checkOutEpochMillis <= 0L) return 0L
        val expectedCheckOut = daySchedule?.checkOutTime ?: settings.expectedCheckOut
        val expectedIn = daySchedule?.checkInTime ?: settings.expectedCheckIn
        val overnight = daySchedule?.overnightShift == true
        val actualMinutes = currentMinutesOfDay(checkOutEpochMillis, settings)
        val expectedOutMinutes = parseClockToMinutesOfDay(expectedCheckOut, 18 * 60 + 30)
        val expectedInMinutes = parseClockToMinutesOfDay(expectedIn, 9 * 60 + 30)

        return if (overnight && expectedOutMinutes < expectedInMinutes) {
            // For overnight shifts (e.g. 22:00 to 06:00), treat times >= expectedIn as same-night pre-midnight
            val adjustedActual = if (actualMinutes < expectedInMinutes) actualMinutes + 1440 else actualMinutes
            val adjustedExpected = expectedOutMinutes + 1440
            (adjustedExpected - adjustedActual).coerceAtLeast(0).toLong()
        } else {
            (expectedOutMinutes - actualMinutes).coerceAtLeast(0).toLong()
        }
    }

    fun computeGrossElapsedMinutes(checkInMillis: Long, checkOutMillis: Long): Long {
        if (checkInMillis <= 0L || checkOutMillis <= checkInMillis) return 0L
        return ((checkOutMillis - checkInMillis) / 60_000L).coerceIn(0L, 1440L)
    }

    /**
     * Master Working Hours, Overtime & Short-Hours Engine.
     * - Operates strictly in integer minutes to eliminate rounding drift.
     * - Deducts scheduled break duration from gross elapsed shift time.
     * - Compares net actual working minutes directly against expected net working minutes
     *   (never double-counting late arrival and early departure).
     * - Never finalizes overtime or short hours on incomplete records (missing check-out).
     */
    fun calculateDailyHours(
        checkInMillis: Long,
        checkOutMillis: Long,
        dateStr: String,
        employeeSchedule: EmployeeSchedule?,
        companySettings: CompanySettings = CompanySettings()
    ): DailyHoursCalculation {
        val schedule = resolveEffectiveScheduleForDate(dateStr, employeeSchedule, companySettings)
        val lateMins = if (checkInMillis > 0L && !schedule.isWeeklyOff) {
            computeLateMinutes(checkInMillis, companySettings, schedule)
        } else {
            0L
        }

        // Do NOT finalize overtime or short hours if shift is incomplete (no check-out yet)
        if (checkInMillis <= 0L || checkOutMillis <= checkInMillis) {
            return DailyHoursCalculation(
                expectedWorkingMinutes = schedule.expectedWorkingMinutes,
                grossElapsedMinutes = 0L,
                breakDurationMinutes = schedule.breakDurationMinutes,
                actualWorkingMinutes = 0L,
                overtimeMinutes = 0L,
                shortMinutes = 0L,
                lateMinutes = lateMins,
                earlyDepartureMinutes = 0L,
                calculationStatus = "PENDING"
            )
        }

        val grossElapsed = computeGrossElapsedMinutes(checkInMillis, checkOutMillis)
        val appliedBreak = if (grossElapsed > schedule.breakDurationMinutes) {
            schedule.breakDurationMinutes
        } else {
            0L
        }
        val actualNetMinutes = (grossElapsed - appliedBreak).coerceIn(0L, 1440L)
        val earlyMins = if (!schedule.isWeeklyOff) {
            computeEarlyDepartureMinutes(checkOutMillis, companySettings, schedule)
        } else {
            0L
        }

        val expectedNet = schedule.expectedWorkingMinutes
        val overtime = if (schedule.overtimeEnabled) {
            (actualNetMinutes - expectedNet).coerceAtLeast(0L)
        } else {
            0L
        }
        val shortHours = if (schedule.isWeeklyOff) {
            0L
        } else {
            (expectedNet - actualNetMinutes).coerceAtLeast(0L)
        }

        return DailyHoursCalculation(
            expectedWorkingMinutes = expectedNet,
            grossElapsedMinutes = grossElapsed,
            breakDurationMinutes = appliedBreak,
            actualWorkingMinutes = actualNetMinutes,
            overtimeMinutes = overtime,
            shortMinutes = shortHours,
            lateMinutes = lateMins,
            earlyDepartureMinutes = earlyMins,
            calculationStatus = "FINALIZED"
        )
    }

    fun computeWorkingMinutes(checkInMillis: Long, checkOutMillis: Long): Long =
        computeGrossElapsedMinutes(checkInMillis, checkOutMillis)

    fun hasAttendanceDayClosed(
        dateStr: String,
        settings: CompanySettings,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val today = todayDateString(settings)
        if (dateStr < today) return true
        if (dateStr > today) return false
        val closingMins = parseClockToMinutesOfDay(settings.dayClosingTime, 23 * 60)
        return currentMinutesOfDay(nowMillis, settings) >= closingMins
    }

    fun isWeeklyHoliday(
        dateStr: String,
        settings: CompanySettings,
        employeeSchedule: EmployeeSchedule? = null
    ): Boolean {
        return resolveEffectiveScheduleForDate(dateStr, employeeSchedule, settings).isWeeklyOff
    }

    fun resolveEffectiveStatus(
        record: AttendanceRecord?,
        dateStr: String,
        settings: CompanySettings,
        employeeSchedule: EmployeeSchedule? = null
    ): AttendanceStatus? {
        if (isWeeklyHoliday(dateStr, settings, employeeSchedule) && record == null) {
            return AttendanceStatus.HOLIDAY
        }
        if (record == null) {
            return if (hasAttendanceDayClosed(dateStr, settings)) AttendanceStatus.ABSENT else null
        }
        val raw = AttendanceStatus.fromRaw(record.status)
        if ((raw == AttendanceStatus.WORKING || raw == AttendanceStatus.LATE) &&
            record.checkOutMillis == 0L &&
            hasAttendanceDayClosed(dateStr, settings)
        ) {
            return AttendanceStatus.INCOMPLETE
        }
        return raw
    }

    fun greetingForCurrentHour(settings: CompanySettings = CompanySettings()): String {
        val cal = Calendar.getInstance(istTimeZone(settings))
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return when {
            hour < 12 -> "Good Morning"
            hour < 17 -> "Good Afternoon"
            else -> "Good Evening"
        }
    }

    /**
     * Resolves finalized or live overtime/short metrics for an existing record,
     * falling back to recomputation when reading legacy records created before this upgrade.
     */
    fun resolveRecordHoursBreakdown(
        record: AttendanceRecord,
        employeeSchedule: EmployeeSchedule?,
        settings: CompanySettings
    ): DailyHoursCalculation {
        if (record.calculationStatus == "FINALIZED" && record.checkOutMillis > 0L) {
            return DailyHoursCalculation(
                expectedWorkingMinutes = record.expectedWorkingMinutes,
                grossElapsedMinutes = computeGrossElapsedMinutes(record.checkInMillis, record.checkOutMillis),
                breakDurationMinutes = record.breakDurationMinutes,
                actualWorkingMinutes = record.effectiveActualMinutes,
                overtimeMinutes = record.overtimeMinutes,
                shortMinutes = record.shortMinutes,
                lateMinutes = record.lateMinutes,
                earlyDepartureMinutes = record.earlyDepartureMinutes,
                calculationStatus = "FINALIZED"
            )
        }
        return calculateDailyHours(
            checkInMillis = record.checkInMillis,
            checkOutMillis = record.checkOutMillis,
            dateStr = record.date,
            employeeSchedule = employeeSchedule,
            companySettings = settings
        )
    }

    fun calculateMonthlySummary(
        year: Int,
        monthZeroBased: Int,
        records: List<AttendanceRecord>,
        settings: CompanySettings,
        joiningDate: String? = null,
        employeeSchedule: EmployeeSchedule? = null
    ): MonthlySummary {
        val cal = Calendar.getInstance(istTimeZone(settings))
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, monthZeroBased)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val today = todayDateString(settings)
        val recordByDate = records.associateBy { it.date }

        var workingDays = 0
        var presentDays = 0
        var absentDays = 0
        var incompleteDays = 0
        var holidayDays = 0
        var lateArrivals = 0
        var earlyDepartures = 0
        var totalExpectedMinutes = 0L
        var totalActualMinutes = 0L
        var totalOvertimeMinutes = 0L
        var totalShortMinutes = 0L

        for (day in 1..daysInMonth) {
            val dateStr = String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, day)
            if (joiningDate != null && joiningDate.length == 10 && dateStr < joiningDate) {
                continue
            }
            val daySchedule = resolveEffectiveScheduleForDate(dateStr, employeeSchedule, settings)
            if (dateStr > today) {
                if (daySchedule.isWeeklyOff) holidayDays++
                else workingDays++
                continue
            }

            val rec = recordByDate[dateStr]
            if (daySchedule.isWeeklyOff) {
                holidayDays++
                if (rec != null && rec.checkOutMillis > 0L) {
                    presentDays++
                    val calc = resolveRecordHoursBreakdown(rec, employeeSchedule, settings)
                    totalActualMinutes += calc.actualWorkingMinutes
                    totalOvertimeMinutes += calc.overtimeMinutes
                }
                continue
            }

            workingDays++
            val effective = resolveEffectiveStatus(rec, dateStr, settings, employeeSchedule)
            when (effective) {
                AttendanceStatus.PRESENT,
                AttendanceStatus.WORKING,
                AttendanceStatus.LATE -> {
                    presentDays++
                    if (rec != null) {
                        val calc = resolveRecordHoursBreakdown(rec, employeeSchedule, settings)
                        if (calc.calculationStatus == "FINALIZED") {
                            totalExpectedMinutes += calc.expectedWorkingMinutes
                            totalActualMinutes += calc.actualWorkingMinutes
                            totalOvertimeMinutes += calc.overtimeMinutes
                            totalShortMinutes += calc.shortMinutes
                        }
                        if (rec.lateMinutes > 0L) lateArrivals++
                        if (rec.earlyDepartureMinutes > 0L) earlyDepartures++
                    }
                }
                AttendanceStatus.INCOMPLETE -> {
                    incompleteDays++
                    // Incomplete records are intentionally NOT finalized into overtime/short totals
                    if (rec != null && rec.lateMinutes > 0L) lateArrivals++
                }
                AttendanceStatus.ABSENT -> {
                    absentDays++
                }
                AttendanceStatus.HOLIDAY, null -> Unit
            }
        }

        val finalizedPresentCount = records.count { it.checkOutMillis > 0L }.coerceAtLeast(1)
        val avgMinutes = if (totalActualMinutes > 0L) totalActualMinutes / finalizedPresentCount else 0L

        return MonthlySummary(
            totalWorkingDays = workingDays,
            presentDays = presentDays,
            absentDays = absentDays,
            incompleteDays = incompleteDays,
            holidayDays = holidayDays,
            lateArrivals = lateArrivals,
            earlyDepartures = earlyDepartures,
            totalWorkingMinutes = totalActualMinutes,
            averageDailyMinutes = avgMinutes,
            totalExpectedMinutes = totalExpectedMinutes,
            totalActualMinutes = totalActualMinutes,
            totalOvertimeMinutes = totalOvertimeMinutes,
            totalShortMinutes = totalShortMinutes,
            netDifferenceMinutes = totalActualMinutes - totalExpectedMinutes
        )
    }

    fun defaultEmployeeSchedule(
        employeeId: String,
        employeeEmail: String,
        settings: CompanySettings
    ): EmployeeSchedule {
        val breakMins = settings.defaultBreakMinutes.coerceAtLeast(0L)
        val expected = computeExpectedNetMinutesFromTimes(
            settings.expectedCheckIn,
            settings.expectedCheckOut,
            breakMins
        )
        val weekMap = WEEKDAYS_ORDERED.associateWith { day ->
            val isOff = settings.weeklyHolidays.any { it.equals(day, ignoreCase = true) }
            DaySchedule(
                working = !isOff,
                checkInTime = settings.expectedCheckIn,
                checkOutTime = settings.expectedCheckOut,
                breakDurationMinutes = breakMins,
                expectedWorkingMinutes = if (isOff) 0L else expected,
                overnightShift = false
            )
        }
        return EmployeeSchedule(
            employeeId = employeeId,
            employeeEmail = employeeEmail.trim().lowercase(Locale.US),
            checkInTime = settings.expectedCheckIn,
            checkOutTime = settings.expectedCheckOut,
            breakDurationMinutes = breakMins,
            gracePeriodMinutes = settings.gracePeriodMinutes,
            expectedWorkingMinutes = expected,
            overtimeEnabled = true,
            overnightShift = false,
            weeklySchedule = weekMap,
            weeklyOffDays = settings.weeklyHolidays,
            effectiveFrom = todayDateString(settings)
        )
    }

    fun dateRangeList(startDate: String, endDate: String, settings: CompanySettings): List<String> {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = istTimeZone(settings)
        }
        val start = parser.parse(startDate) ?: return listOf(startDate)
        val end = parser.parse(endDate) ?: return listOf(startDate)
        val cal = Calendar.getInstance(istTimeZone(settings)).apply { time = start }
        val result = mutableListOf<String>()
        var guard = 0
        while (!cal.time.after(end) && guard < 366) {
            result.add(parser.format(cal.time))
            cal.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return result
    }

    fun daysAgoDateString(daysAgo: Int, settings: CompanySettings = CompanySettings()): String {
        val cal = Calendar.getInstance(istTimeZone(settings))
        cal.add(Calendar.DAY_OF_MONTH, -daysAgo)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = istTimeZone(settings)
        }
        return fmt.format(cal.time)
    }

    fun monthBounds(year: Int, monthZeroBased: Int): Pair<String, String> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(IST_ZONE_ID)).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val start = String.format(Locale.US, "%04d-%02d-01", year, monthZeroBased + 1)
        val end = String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, maxDay)
        return start to end
    }
}
