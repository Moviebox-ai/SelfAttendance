package com.aaryo.selfattendance.domain

import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAdvance
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.data.model.StaffSalaryPayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffPayrollCalculatorTest {

    private fun att(
        employeeId: Long = 1L,
        date: String,
        status: String,
        overtimeHours: Double = 0.0
    ) = StaffAttendance(
        employeeId = employeeId,
        date = date,
        status = status,
        overtimeHours = overtimeHours
    )

    @Test
    fun monthlySalary_countsWeeklyOffAndHolidayAsPaidDays_andComputesOvertime() {
        // April 2026 has 30 days -> dailyRate = 30000 / 30 = 1000.0
        val employee = Employee(
            id = 1L,
            name = "Aarav Sharma",
            salaryType = Employee.SALARY_TYPE_MONTHLY,
            baseSalary = 30000.0,
            overtimeRatePerHour = 200.0,
            fixedAllowance = 1500.0,
            pfDeduction = 1200.0,
            esiDeduction = 300.0
        )

        val attendance = listOf(
            att(date = "2026-04-01", status = StaffAttendance.STATUS_PRESENT),
            att(date = "2026-04-02", status = StaffAttendance.STATUS_PRESENT, overtimeHours = 2.0),
            att(date = "2026-04-03", status = StaffAttendance.STATUS_HALF_DAY),
            att(date = "2026-04-04", status = StaffAttendance.STATUS_ABSENT),
            att(date = "2026-04-05", status = StaffAttendance.STATUS_WEEKLY_OFF),
            att(date = "2026-04-06", status = StaffAttendance.STATUS_HOLIDAY),
            att(date = "2026-04-07", status = StaffAttendance.STATUS_PAID_LEAVE),
            att(date = "2026-04-08", status = StaffAttendance.STATUS_OVERTIME, overtimeHours = 3.0)
        )

        val payout = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )

        // Present = 3 (2 PRESENT + 1 OVERTIME), Half = 1 (0.5), PaidLeave = 1, WeeklyOff/Hol = 2
        // Paid days equivalent = 3 + 0.5 + 1 + 2 = 6.5 -> base = 6500.0
        // OT = 5 hours * 200 = 1000.0
        // Allowance = 1500.0 -> Gross = 6500 + 1000 + 1500 = 9000.0
        // Statutory = 1200 + 300 = 1500.0 -> Net = 9000 - 1500 = 7500.0
        assertEquals(3.0, payout.totalPresentDays, 0.001)
        assertEquals(1.0, payout.totalHalfDays, 0.001)
        assertEquals(1.0, payout.totalAbsentDays, 0.001)
        assertEquals(1.0, payout.totalPaidLeaveDays, 0.001)
        assertEquals(2.0, payout.totalWeeklyOffDays, 0.001)
        assertEquals(5.0, payout.totalOvertimeHours, 0.001)
        assertEquals(1000.0, payout.totalOvertimePay, 0.001)
        assertEquals(1500.0, payout.allowance, 0.001)
        assertEquals(9000.0, payout.grossSalary, 0.001)
        assertEquals(1500.0, payout.otherDeductions, 0.001)
        assertEquals(7500.0, payout.netPayable, 0.001)
        assertFalse(payout.isAllowanceOverridden)
        assertFalse(payout.isOtherDeductionsOverridden)
    }

    @Test
    fun dailyWage_treatsWeeklyOffAndHolidayAsUnpaid() {
        val employee = Employee(
            id = 2L,
            name = "Ramesh Kumar",
            salaryType = Employee.SALARY_TYPE_DAILY,
            baseSalary = 600.0,
            standardShiftHours = 8.0,
            overtimeRatePerHour = 0.0 // fallback: (600 / 8) * 1.25 = 93.75/hr
        )

        val attendance = listOf(
            att(employeeId = 2L, date = "2026-04-01", status = StaffAttendance.STATUS_PRESENT),
            att(employeeId = 2L, date = "2026-04-02", status = StaffAttendance.STATUS_HALF_DAY),
            att(employeeId = 2L, date = "2026-04-03", status = StaffAttendance.STATUS_PAID_LEAVE),
            att(employeeId = 2L, date = "2026-04-04", status = StaffAttendance.STATUS_WEEKLY_OFF),
            att(employeeId = 2L, date = "2026-04-05", status = StaffAttendance.STATUS_HOLIDAY),
            att(employeeId = 2L, date = "2026-04-06", status = StaffAttendance.STATUS_OVERTIME, overtimeHours = 2.0)
        )

        val payout = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )

        // Paid days = 2 present (day 1 + day 6 OT) + 0.5 half + 1 paid leave = 3.5 -> 2100.0
        // WEEKLY_OFF & HOLIDAY = 2 days tracked, but NOT paid for DAILY_WAGE
        // OT = 2 * 93.75 = 187.50
        assertEquals(2.0, payout.totalWeeklyOffDays, 0.001)
        assertEquals(187.50, payout.totalOvertimePay, 0.001)
        assertEquals(2287.50, payout.grossSalary, 0.001)
        assertEquals(2287.50, payout.netPayable, 0.001)
    }

    @Test
    fun hourlySalary_usesHourlyRateAndFallsBackToBaseSalary_andUnpaidWeeklyOff() {
        val hourlyWithExplicitRate = Employee(
            id = 3L,
            name = "Neha Verma",
            salaryType = Employee.SALARY_TYPE_HOURLY,
            baseSalary = 0.0,
            hourlyRate = 100.0,
            standardShiftHours = 8.0,
            overtimeRatePerHour = 0.0 // fallback: 100 * 1.5 = 150/hr
        )

        val attendance = listOf(
            att(employeeId = 3L, date = "2026-04-01", status = StaffAttendance.STATUS_PRESENT),
            att(employeeId = 3L, date = "2026-04-02", status = StaffAttendance.STATUS_HALF_DAY),
            att(employeeId = 3L, date = "2026-04-03", status = StaffAttendance.STATUS_WEEKLY_OFF),
            att(employeeId = 3L, date = "2026-04-04", status = StaffAttendance.STATUS_OVERTIME, overtimeHours = 2.0)
        )

        val payout1 = StaffPayrollCalculator.calculateMonthlySalary(
            employee = hourlyWithExplicitRate,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )
        // Base hours: 2 present * 8 + 1 half * 4 = 20 hrs * 100 = 2000.0
        // OT: 2 * 150 = 300.0 -> Gross = 2300.0
        assertEquals(2300.0, payout1.grossSalary, 0.001)

        // Legacy employee where hourlyRate == 0 and rate was stored in baseSalary
        val hourlyFallback = hourlyWithExplicitRate.copy(hourlyRate = 0.0, baseSalary = 120.0)
        val payout2 = StaffPayrollCalculator.calculateMonthlySalary(
            employee = hourlyFallback,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )
        // Base = 20 * 120 = 2400.0, OT = 2 * (120 * 1.5) = 360.0 -> Gross = 2760.0
        assertEquals(2760.0, payout2.grossSalary, 0.001)
    }

    @Test
    fun advances_deductsOnlyPendingAdvancesOnOrBeforeMonthEnd() {
        val employee = Employee(
            id = 4L,
            name = "Vikram Singh",
            salaryType = Employee.SALARY_TYPE_MONTHLY,
            baseSalary = 30000.0
        )

        // 10 days present in April 2026 -> 10000.0 gross
        val attendance = (1..10).map { day ->
            att(employeeId = 4L, date = "2026-04-%02d".format(day), status = StaffAttendance.STATUS_PRESENT)
        }

        val advances = listOf(
            // Previous month pending advance -> MUST be included
            StaffAdvance(id = 1, employeeId = 4L, amount = 500.0, date = "2026-03-28", isDeducted = false),
            // Current month advance on last day of April -> MUST be included
            StaffAdvance(id = 2, employeeId = 4L, amount = 1000.0, date = "2026-04-30", isDeducted = false),
            // Already deducted advance -> MUST be excluded
            StaffAdvance(id = 3, employeeId = 4L, amount = 700.0, date = "2026-04-10", isDeducted = true),
            // Next month advance (May 1) -> MUST be excluded from April payroll
            StaffAdvance(id = 4, employeeId = 4L, amount = 2500.0, date = "2026-05-01", isDeducted = false)
        )

        val eligible = StaffPayrollCalculator.filterEligibleAdvances(advances, "2026-04")
        assertEquals(listOf(1L, 2L), eligible.map { it.id })

        val payout = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = advances,
            existingPayout = null
        )

        assertEquals(1500.0, payout.totalAdvancesDeducted, 0.001)
        assertEquals(8500.0, payout.netPayable, 0.001)
    }

    @Test
    fun unoverriddenPayout_picksUpUpdatedEmployeeAllowanceAndStatutoryDeductions() {
        val originalEmployee = Employee(
            id = 5L,
            name = "Priya Nair",
            salaryType = Employee.SALARY_TYPE_MONTHLY,
            baseSalary = 30000.0,
            fixedAllowance = 1000.0,
            pfDeduction = 500.0,
            esiDeduction = 200.0
        )

        val attendance = (1..15).map { day ->
            att(employeeId = 5L, date = "2026-04-%02d".format(day), status = StaffAttendance.STATUS_PRESENT)
        }

        val initialPayout = StaffPayrollCalculator.calculateMonthlySalary(
            employee = originalEmployee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )
        // Base = 15000, Allowance = 1000, Gross = 16000, Deductions = 700, Net = 15300
        assertEquals(15300.0, initialPayout.netPayable, 0.001)

        // Employer later edits employee profile: allowance 1000 -> 2500, PF 500 -> 1000
        val updatedEmployee = originalEmployee.copy(
            fixedAllowance = 2500.0,
            pfDeduction = 1000.0
        )

        val recalculated = StaffPayrollCalculator.calculateMonthlySalary(
            employee = updatedEmployee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = initialPayout
        )

        // Must reflect updated profile values because no manual override was recorded!
        // Base = 15000, Allowance = 2500, Gross = 17500, Deductions = 1200, Net = 16300
        assertEquals(2500.0, recalculated.allowance, 0.001)
        assertEquals(17500.0, recalculated.grossSalary, 0.001)
        assertEquals(1200.0, recalculated.otherDeductions, 0.001)
        assertEquals(16300.0, recalculated.netPayable, 0.001)
    }

    @Test
    fun applyAdjustments_doesNotDoubleCountAllowance_andPreservesManualOverrides() {
        val employee = Employee(
            id = 6L,
            name = "Suresh Patel",
            salaryType = Employee.SALARY_TYPE_MONTHLY,
            baseSalary = 30000.0,
            fixedAllowance = 1000.0,
            pfDeduction = 500.0,
            esiDeduction = 0.0
        )

        val attendance = (1..10).map { day ->
            att(employeeId = 6L, date = "2026-04-%02d".format(day), status = StaffAttendance.STATUS_PRESENT)
        }

        // Base = 10000, Allowance = 1000 -> Gross = 11000, Ded = 500 -> Net = 10500
        val basePayout = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = null
        )

        // User manually edits allowance to 2000, bonus to 500, otherDeductions to 800
        val adjusted = StaffPayrollCalculator.applyAdjustments(
            payout = basePayout,
            employee = employee,
            allowance = 2000.0,
            bonus = 500.0,
            otherDeductions = 800.0
        )

        // Base+OT = 10000 (NOT 11000!), New Gross = 10000 + 2000 = 12000
        // New Net = 12000 + 500 - 0 - 800 = 11700 (no double-counting!)
        assertEquals(2000.0, adjusted.allowance, 0.001)
        assertEquals(12000.0, adjusted.grossSalary, 0.001)
        assertEquals(500.0, adjusted.bonus, 0.001)
        assertEquals(800.0, adjusted.otherDeductions, 0.001)
        assertEquals(11700.0, adjusted.netPayable, 0.001)
        assertTrue(adjusted.isAllowanceOverridden)
        assertTrue(adjusted.isBonusOverridden)
        assertTrue(adjusted.isOtherDeductionsOverridden)

        // Even if employee profile changes later, manual overrides remain locked for this month
        val editedEmployee = employee.copy(fixedAllowance = 4000.0, pfDeduction = 100.0)
        val afterRecalc = StaffPayrollCalculator.calculateMonthlySalary(
            employee = editedEmployee,
            monthYear = "2026-04",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = adjusted
        )

        assertEquals(2000.0, afterRecalc.allowance, 0.001)
        assertEquals(500.0, afterRecalc.bonus, 0.001)
        assertEquals(800.0, afterRecalc.otherDeductions, 0.001)
        assertEquals(11700.0, afterRecalc.netPayable, 0.001)
    }

    @Test
    fun roundingAndZeroFloor_andPaidPayoutAdvancePreservation() {
        // 31-day month (May 2026): 10000 / 31 = 322.580645... -> 3 days = 967.74
        val employee = Employee(
            id = 7L,
            name = "Kiran Joshi",
            salaryType = Employee.SALARY_TYPE_MONTHLY,
            baseSalary = 10000.0
        )

        val attendance = (1..3).map { day ->
            att(employeeId = 7L, date = "2026-05-%02d".format(day), status = StaffAttendance.STATUS_PRESENT)
        }

        // Advance exceeds gross -> netPayable floors at 0.0
        val hugeAdvance = listOf(
            StaffAdvance(id = 9, employeeId = 7L, amount = 5000.0, date = "2026-05-02", isDeducted = false)
        )

        val zeroFloored = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-05",
            attendanceList = attendance,
            pendingAdvances = hugeAdvance,
            existingPayout = null
        )

        assertEquals(967.74, zeroFloored.grossSalary, 0.001)
        assertEquals(0.0, zeroFloored.netPayable, 0.001)

        // Already PAID payout must preserve its settled totalAdvancesDeducted
        val paidExisting = StaffSalaryPayout(
            id = 10L,
            employeeId = 7L,
            monthYear = "2026-05",
            totalAdvancesDeducted = 200.0,
            paidAmount = 767.74,
            paymentStatus = StaffSalaryPayout.STATUS_PAID
        )
        val paidRecalc = StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = "2026-05",
            attendanceList = attendance,
            pendingAdvances = emptyList(),
            existingPayout = paidExisting
        )

        assertEquals(200.0, paidRecalc.totalAdvancesDeducted, 0.001)
        assertEquals(767.74, paidRecalc.netPayable, 0.001)
        assertEquals(StaffSalaryPayout.STATUS_PAID, paidRecalc.paymentStatus)
    }

    @Test
    fun resolvePaymentStatus_handlesWholeRupeeSettlementAndTruePartials() {
        // Exact decimal match -> PAID
        assertEquals(
            StaffSalaryPayout.STATUS_PAID,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 967.74, netPayable = 967.74)
        )
        // Whole-rupee payment of fractional salary (e.g. ₹967 paid for ₹967.74) -> PAID
        assertEquals(
            StaffSalaryPayout.STATUS_PAID,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 967.0, netPayable = 967.74)
        )
        // Rounded up whole-rupee payment -> PAID
        assertEquals(
            StaffSalaryPayout.STATUS_PAID,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 968.0, netPayable = 967.74)
        )
        // True partial (short by >= ₹1 on whole or fractional net) -> PARTIAL
        assertEquals(
            StaffSalaryPayout.STATUS_PARTIAL,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 966.0, netPayable = 967.74)
        )
        assertEquals(
            StaffSalaryPayout.STATUS_PARTIAL,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 999.0, netPayable = 1000.0)
        )
        // Zero paid -> PENDING
        assertEquals(
            StaffSalaryPayout.STATUS_PENDING,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 0.0, netPayable = 967.74)
        )
        assertEquals(
            StaffSalaryPayout.STATUS_PENDING,
            StaffPayrollCalculator.resolvePaymentStatus(paidAmount = 0.0, netPayable = 0.50)
        )
    }
}
