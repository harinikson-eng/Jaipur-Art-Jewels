package com.example

import com.example.core.KioskPasswordHasher
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.DaySchedule
import com.example.data.model.EmployeeSchedule
import com.example.domain.AttendanceRulesEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class AttendanceEnhancementsUnitTest {

    private val istZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istMillis(dateTime: String): Long {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = istZone
        }
        return requireNotNull(fmt.parse(dateTime)).time
    }

    private fun defaultCompany(): CompanySettings = CompanySettings(
        companyName = "Jaipur Art Jewels",
        expectedCheckIn = "09:30",
        expectedCheckOut = "18:30",
        expectedWorkingMinutes = 480L, // 8h net (9h gross - 1h break)
        defaultBreakMinutes = 60L,
        gracePeriodMinutes = 15L,
        weeklyHolidays = listOf("SUNDAY"),
        dayClosingTime = "23:00",
        timezone = "Asia/Kolkata"
    )

    @Test
    fun overtimeCalculation_addsExactExtraMinutesWithoutRoundingDrift() {
        val settings = defaultCompany()
        // Tuesday 2026-12-08: 09:30 to 19:45 = 10h 15m elapsed - 60m break = 9h 15m (555m) actual vs 8h (480m) expected -> 75m OT
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 09:30"),
            checkOutMillis = istMillis("2026-12-08 19:45"),
            dateStr = "2026-12-08",
            employeeSchedule = null,
            companySettings = settings
        )
        assertEquals("FINALIZED", calc.calculationStatus)
        assertEquals(480L, calc.expectedWorkingMinutes)
        assertEquals(615L, calc.grossElapsedMinutes)
        assertEquals(60L, calc.breakDurationMinutes)
        assertEquals(555L, calc.actualWorkingMinutes)
        assertEquals(75L, calc.overtimeMinutes)
        assertEquals(0L, calc.shortMinutes)
    }

    @Test
    fun shortHoursCalculation_doesNotDoubleCountLateArrivalAndEarlyDeparture() {
        val settings = defaultCompany()
        // Arrived 30m late (10:00) and left 30m early (18:00): elapsed = 8h (480m) - 60m break = 420m actual vs 480m expected -> 60m short (NOT 120m!)
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 10:00"),
            checkOutMillis = istMillis("2026-12-08 18:00"),
            dateStr = "2026-12-08",
            employeeSchedule = null,
            companySettings = settings
        )
        assertEquals("FINALIZED", calc.calculationStatus)
        assertEquals(420L, calc.actualWorkingMinutes)
        assertEquals(0L, calc.overtimeMinutes)
        assertEquals(60L, calc.shortMinutes)
        assertEquals(15L, calc.lateMinutes) // 30m after 09:30 minus 15m grace
        assertEquals(30L, calc.earlyDepartureMinutes)
    }

    @Test
    fun normalShift_zeroOvertimeAndZeroShortHours() {
        val settings = defaultCompany()
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 09:30"),
            checkOutMillis = istMillis("2026-12-08 18:30"),
            dateStr = "2026-12-08",
            employeeSchedule = null,
            companySettings = settings
        )
        assertEquals("FINALIZED", calc.calculationStatus)
        assertEquals(480L, calc.actualWorkingMinutes)
        assertEquals(0L, calc.overtimeMinutes)
        assertEquals(0L, calc.shortMinutes)
    }

    @Test
    fun incompleteAttendance_neverFinalizesOvertimeOrShortHours() {
        val settings = defaultCompany()
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 09:30"),
            checkOutMillis = 0L,
            dateStr = "2026-12-08",
            employeeSchedule = null,
            companySettings = settings
        )
        assertEquals("PENDING", calc.calculationStatus)
        assertEquals(0L, calc.actualWorkingMinutes)
        assertEquals(0L, calc.overtimeMinutes)
        assertEquals(0L, calc.shortMinutes)
    }

    @Test
    fun overtimeDisabledSchedule_suppressesOvertimeAccrual() {
        val settings = defaultCompany()
        val schedule = EmployeeSchedule(
            employeeId = "EMP001",
            employeeEmail = "ramesh@gmail.com",
            checkInTime = "09:30",
            checkOutTime = "18:30",
            breakDurationMinutes = 60L,
            gracePeriodMinutes = 15L,
            expectedWorkingMinutes = 480L,
            overtimeEnabled = false,
            overnightShift = false,
            weeklyOffDays = listOf("SUNDAY"),
            effectiveFrom = "2026-01-01"
        )
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 09:30"),
            checkOutMillis = istMillis("2026-12-08 20:30"),
            dateStr = "2026-12-08",
            employeeSchedule = schedule,
            companySettings = settings
        )
        assertEquals("FINALIZED", calc.calculationStatus)
        assertEquals(600L, calc.actualWorkingMinutes)
        assertEquals(0L, calc.overtimeMinutes)
        assertEquals(0L, calc.shortMinutes)
    }

    @Test
    fun overnightShift_crossMidnightComputesExactExpectedAndOvertime() {
        val settings = defaultCompany()
        val nightSchedule = EmployeeSchedule(
            employeeId = "EMP009",
            employeeEmail = "guard@gmail.com",
            checkInTime = "22:00",
            checkOutTime = "06:00",
            breakDurationMinutes = 30L,
            gracePeriodMinutes = 10L,
            expectedWorkingMinutes = 450L, // 8h gross - 30m break = 7h 30m net
            overtimeEnabled = true,
            overnightShift = true,
            weeklyOffDays = listOf("WEDNESDAY"),
            effectiveFrom = "2026-01-01"
        )
        // Worked 22:00 on Dec 08 until 07:00 on Dec 09 = 9h gross (540m) - 30m break = 510m actual -> 60m overtime
        val calc = AttendanceRulesEngine.calculateDailyHours(
            checkInMillis = istMillis("2026-12-08 22:00"),
            checkOutMillis = istMillis("2026-12-09 07:00"),
            dateStr = "2026-12-08",
            employeeSchedule = nightSchedule,
            companySettings = settings
        )
        assertEquals("FINALIZED", calc.calculationStatus)
        assertEquals(450L, calc.expectedWorkingMinutes)
        assertEquals(510L, calc.actualWorkingMinutes)
        assertEquals(60L, calc.overtimeMinutes)
        assertEquals(0L, calc.shortMinutes)
        assertEquals(0L, calc.earlyDepartureMinutes)
    }

    @Test
    fun individualEmployeePerWeekdaySchedule_resolvesDifferentSaturdayAndWeeklyOff() {
        val settings = defaultCompany()
        val customSchedule = EmployeeSchedule(
            employeeId = "EMP002",
            employeeEmail = "artisan@gmail.com",
            checkInTime = "10:00",
            checkOutTime = "19:00",
            breakDurationMinutes = 60L,
            gracePeriodMinutes = 10L,
            expectedWorkingMinutes = 480L,
            overtimeEnabled = true,
            overnightShift = false,
            weeklySchedule = mapOf(
                "SATURDAY" to DaySchedule(
                    working = true,
                    checkInTime = "10:00",
                    checkOutTime = "15:00",
                    breakDurationMinutes = 30L,
                    expectedWorkingMinutes = 270L,
                    overnightShift = false
                ),
                "TUESDAY" to DaySchedule(working = false)
            ),
            weeklyOffDays = listOf("TUESDAY"),
            effectiveFrom = "2026-12-01"
        )

        // 2026-12-05 is Saturday -> 10:00 to 15:00, 270m expected
        val sat = AttendanceRulesEngine.resolveEffectiveScheduleForDate("2026-12-05", customSchedule, settings)
        assertFalse(sat.isWeeklyOff)
        assertEquals("10:00", sat.checkInTime)
        assertEquals("15:00", sat.checkOutTime)
        assertEquals(270L, sat.expectedWorkingMinutes)

        // 2026-12-08 is Tuesday -> Weekly off for this employee
        val tue = AttendanceRulesEngine.resolveEffectiveScheduleForDate("2026-12-08", customSchedule, settings)
        assertTrue(tue.isWeeklyOff)
        assertEquals(0L, tue.expectedWorkingMinutes)

        // 2026-12-06 is Sunday -> Working day for this employee since their off day is Tuesday!
        val sun = AttendanceRulesEngine.resolveEffectiveScheduleForDate("2026-12-06", customSchedule, settings)
        assertFalse(sun.isWeeklyOff)
        assertEquals(480L, sun.expectedWorkingMinutes)
    }

    @Test
    fun monthlySummary_aggregatesExpectedActualOvertimeShortAndNetDifference() {
        val settings = defaultCompany()
        val records = listOf(
            AttendanceRecord(
                employeeId = "EMP001",
                date = "2026-11-02",
                checkInTime = "09:30 AM",
                checkInMillis = istMillis("2026-11-02 09:30"),
                checkOutTime = "07:30 PM",
                checkOutMillis = istMillis("2026-11-02 19:30"),
                workingMinutes = 540L,
                expectedWorkingMinutes = 480L,
                actualWorkingMinutes = 540L,
                overtimeMinutes = 60L,
                shortMinutes = 0L,
                breakDurationMinutes = 60L,
                calculationStatus = "FINALIZED",
                status = AttendanceStatus.PRESENT.name
            ),
            AttendanceRecord(
                employeeId = "EMP001",
                date = "2026-11-03",
                checkInTime = "09:30 AM",
                checkInMillis = istMillis("2026-11-03 09:30"),
                checkOutTime = "05:30 PM",
                checkOutMillis = istMillis("2026-11-03 17:30"),
                workingMinutes = 420L,
                expectedWorkingMinutes = 480L,
                actualWorkingMinutes = 420L,
                overtimeMinutes = 0L,
                shortMinutes = 60L,
                breakDurationMinutes = 60L,
                calculationStatus = "FINALIZED",
                status = AttendanceStatus.PRESENT.name
            ),
            AttendanceRecord(
                employeeId = "EMP001",
                date = "2026-11-04",
                checkInTime = "09:30 AM",
                checkInMillis = istMillis("2026-11-04 09:30"),
                checkOutTime = "08:00 PM",
                checkOutMillis = istMillis("2026-11-04 20:00"),
                workingMinutes = 570L,
                expectedWorkingMinutes = 480L,
                actualWorkingMinutes = 570L,
                overtimeMinutes = 90L,
                shortMinutes = 0L,
                breakDurationMinutes = 60L,
                calculationStatus = "FINALIZED",
                status = AttendanceStatus.PRESENT.name
            )
        )

        val summary = AttendanceRulesEngine.calculateMonthlySummary(
            year = 2026,
            monthZeroBased = 10, // November
            records = records,
            settings = settings,
            joiningDate = "2026-11-01",
            employeeSchedule = null
        )

        assertEquals(3, summary.presentDays)
        assertEquals(1530L, summary.totalActualMinutes)
        assertEquals(150L, summary.totalOvertimeMinutes)
        assertEquals(60L, summary.totalShortMinutes)
        assertEquals(90L, summary.netDifferenceMinutes) // +150m - 60m = +90m
    }

    @Test
    fun kioskPasswordHasher_pbkdf2VerificationStrengthAndRotation() {
        assertFalse(KioskPasswordHasher.evaluateStrength("1234").valid)
        assertFalse(KioskPasswordHasher.evaluateStrength("abcdef").valid)
        assertTrue(KioskPasswordHasher.evaluateStrength("Jaipur2026").valid)
        assertEquals("Strong", KioskPasswordHasher.evaluateStrength("Jaipur@2026!").label)

        val initial = KioskPasswordHasher.hashPassword("Showroom2026")
        assertTrue(
            KioskPasswordHasher.verifyPassword(
                "Showroom2026",
                initial.hashBase64,
                initial.saltBase64,
                initial.iterations
            )
        )
        assertFalse(
            KioskPasswordHasher.verifyPassword(
                "WrongPass123",
                initial.hashBase64,
                initial.saltBase64,
                initial.iterations
            )
        )

        // Password change immediately invalidates previous password
        val rotated = KioskPasswordHasher.hashPassword("NewVault#99")
        assertFalse(
            KioskPasswordHasher.verifyPassword(
                "Showroom2026",
                rotated.hashBase64,
                rotated.saltBase64,
                rotated.iterations
            )
        )
        assertTrue(
            KioskPasswordHasher.verifyPassword(
                "NewVault#99",
                rotated.hashBase64,
                rotated.saltBase64,
                rotated.iterations
            )
        )
    }
}
