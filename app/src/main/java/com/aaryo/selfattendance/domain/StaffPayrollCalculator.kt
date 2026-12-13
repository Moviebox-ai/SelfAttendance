package com.aaryo.selfattendance.domain

import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAdvance
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.data.model.StaffSalaryPayout
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.round

/**
 * Pure, deterministic payroll calculation engine for Business (Employer) Mode.
 *
 * Handles:
 *  - MONTHLY, DAILY_WAGE, and HOURLY salary models
 *  - WEEKLY_OFF and HOLIDAY statuses (paid for MONTHLY, unpaid for DAILY_WAGE / HOURLY)
 *  - Overtime rate fallback calculation
 *  - Dynamic employee profile allowances & PF/ESI deductions unless manually overridden
 *  - Month-end date filtering for advances (only advances with date <= last day of month)
 *  - Consistent 2-decimal rounding across all monetary fields
 */
object StaffPayrollCalculator {

    private const val OVERRIDE_EPSILON = 0.009

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    /**
     * Resolves payout status cleanly.
     * Treats whole-rupee settlement of a fractional netPayable (e.g. paying ₹967 for ₹967.74,
     * where paidAmount >= floor(netPayable) and shortfall < ₹1) as PAID so cash/UPI whole-rupee
     * payments never get stuck as PARTIAL due to paise rounding.
     */
    fun resolvePaymentStatus(paidAmount: Double, netPayable: Double): String {
        val paid = round2(paidAmount.coerceAtLeast(0.0))
        val net = round2(netPayable.coerceAtLeast(0.0))
        return when {
            paid <= 0.0 -> StaffSalaryPayout.STATUS_PENDING
            net <= 0.0 -> StaffSalaryPayout.STATUS_PAID
            paid >= net -> StaffSalaryPayout.STATUS_PAID
            paid >= kotlin.math.floor(net) && (net - paid) < 1.0 -> StaffSalaryPayout.STATUS_PAID
            else -> StaffSalaryPayout.STATUS_PARTIAL
        }
    }

    /**
     * Returns the last calendar day of [monthYear] ("YYYY-MM") as "YYYY-MM-DD".
     */
    fun monthEndDate(monthYear: String): String {
        val ym = runCatching { YearMonth.parse(monthYear) }.getOrDefault(YearMonth.now())
        return ym.atEndOfMonth().toString()
    }

    /**
     * Filters advances eligible for deduction in [monthYear]:
     * unsettled (`!isDeducted`) and dated on or before the last day of [monthYear].
     */
    fun filterEligibleAdvances(
        advances: List<StaffAdvance>,
        monthYear: String
    ): List<StaffAdvance> {
        val endDate = monthEndDate(monthYear)
        return advances.filter { !it.isDeducted && it.date.isNotBlank() && it.date <= endDate }
    }

    fun calculateMonthlySalary(
        employee: Employee,
        monthYear: String,
        attendanceList: List<StaffAttendance>,
        pendingAdvances: List<StaffAdvance>,
        existingPayout: StaffSalaryPayout?
    ): StaffSalaryPayout {
        var presentDays = 0.0
        var halfDays = 0.0
        var absentDays = 0.0
        var paidLeaveDays = 0.0
        var weeklyOffDays = 0.0
        var totalOvertimeHours = 0.0

        attendanceList.forEach { record ->
            when (record.status) {
                StaffAttendance.STATUS_PRESENT -> presentDays += 1.0
                StaffAttendance.STATUS_HALF_DAY -> halfDays += 1.0
                StaffAttendance.STATUS_ABSENT -> absentDays += 1.0
                StaffAttendance.STATUS_PAID_LEAVE -> paidLeaveDays += 1.0
                StaffAttendance.STATUS_WEEKLY_OFF,
                StaffAttendance.STATUS_HOLIDAY -> weeklyOffDays += 1.0
                StaffAttendance.STATUS_OVERTIME -> {
                    presentDays += 1.0
                    totalOvertimeHours += record.overtimeHours.coerceAtLeast(0.0)
                }
            }
            if (record.overtimeHours > 0.0 && record.status != StaffAttendance.STATUS_OVERTIME) {
                totalOvertimeHours += record.overtimeHours
            }
        }

        val ym = runCatching { YearMonth.parse(monthYear) }.getOrDefault(YearMonth.now())
        val daysInMonth = ym.lengthOfMonth().toDouble().coerceAtLeast(1.0)
        val shiftHours = if (employee.standardShiftHours > 0.0) employee.standardShiftHours else 8.0
        val effectiveHourlyRate = if (employee.hourlyRate > 0.0) employee.hourlyRate else employee.baseSalary

        // Base earnings:
        // - MONTHLY: WEEKLY_OFF & HOLIDAY are PAID days
        // - DAILY_WAGE / HOURLY: WEEKLY_OFF & HOLIDAY are UNPAID
        val baseEarnedRaw: Double = when (employee.salaryType) {
            Employee.SALARY_TYPE_MONTHLY -> {
                val dailyRate = employee.baseSalary / daysInMonth
                val workedDaysEquivalent = presentDays + (halfDays * 0.5) + paidLeaveDays + weeklyOffDays
                workedDaysEquivalent * dailyRate
            }
            Employee.SALARY_TYPE_DAILY -> {
                val workedDaysEquivalent = presentDays + (halfDays * 0.5) + paidLeaveDays
                workedDaysEquivalent * employee.baseSalary
            }
            Employee.SALARY_TYPE_HOURLY -> {
                (presentDays * shiftHours + halfDays * (shiftHours / 2.0)) * effectiveHourlyRate
            }
            else -> employee.baseSalary
        }

        // Overtime Calculation
        val effectiveOtRate = when {
            employee.overtimeRatePerHour > 0.0 -> employee.overtimeRatePerHour
            employee.salaryType == Employee.SALARY_TYPE_HOURLY && effectiveHourlyRate > 0.0 ->
                effectiveHourlyRate * 1.5
            employee.salaryType == Employee.SALARY_TYPE_DAILY && employee.baseSalary > 0.0 ->
                (employee.baseSalary / shiftHours) * 1.25
            employee.salaryType == Employee.SALARY_TYPE_MONTHLY && employee.baseSalary > 0.0 ->
                (employee.baseSalary / (daysInMonth * shiftHours)) * 1.25
            else -> 0.0
        }
        val baseEarned = round2(baseEarnedRaw.coerceAtLeast(0.0))
        val totalOvertimePay = round2((totalOvertimeHours * effectiveOtRate).coerceAtLeast(0.0))

        // Dynamic profile allowance / statutory deductions unless explicitly overridden in payout
        val isAllowanceOverridden = existingPayout?.isAllowanceOverridden == true
        val isBonusOverridden = existingPayout?.isBonusOverridden == true
        val isOtherDeductionsOverridden = existingPayout?.isOtherDeductionsOverridden == true

        val allowance = round2(
            if (isAllowanceOverridden) existingPayout!!.allowance
            else employee.fixedAllowance
        ).coerceAtLeast(0.0)

        val bonus = round2(
            if (isBonusOverridden) existingPayout!!.bonus
            else (existingPayout?.bonus ?: 0.0)
        ).coerceAtLeast(0.0)

        val defaultStatutoryDeductions = (employee.pfDeduction + employee.esiDeduction).coerceAtLeast(0.0)
        val otherDeductions = round2(
            if (isOtherDeductionsOverridden) existingPayout!!.otherDeductions
            else defaultStatutoryDeductions
        ).coerceAtLeast(0.0)

        // Gross salary = Base Earned + OT Pay + Allowance
        val grossSalary = round2(baseEarned + totalOvertimePay + allowance)

        // Month-filtered advances (preserve settled amount once PAID)
        val totalAdvances = round2(
            if (existingPayout?.paymentStatus == StaffSalaryPayout.STATUS_PAID) {
                existingPayout.totalAdvancesDeducted
            } else {
                filterEligibleAdvances(pendingAdvances, monthYear).sumOf { it.amount }
            }
        ).coerceAtLeast(0.0)

        val paidAmount = round2((existingPayout?.paidAmount ?: 0.0).coerceAtLeast(0.0))
        val netPayable = round2((grossSalary + bonus - totalAdvances - otherDeductions).coerceAtLeast(0.0))

        val paymentStatus = resolvePaymentStatus(paidAmount, netPayable)

        return StaffSalaryPayout(
            id = existingPayout?.id ?: 0L,
            employeeId = employee.id,
            monthYear = monthYear,
            totalPresentDays = presentDays,
            totalHalfDays = halfDays,
            totalAbsentDays = absentDays,
            totalPaidLeaveDays = paidLeaveDays,
            totalWeeklyOffDays = weeklyOffDays,
            totalOvertimeHours = round2(totalOvertimeHours),
            totalOvertimePay = totalOvertimePay,
            allowance = allowance,
            grossSalary = grossSalary,
            totalAdvancesDeducted = totalAdvances,
            bonus = bonus,
            otherDeductions = otherDeductions,
            netPayable = netPayable,
            paidAmount = paidAmount,
            paymentStatus = paymentStatus,
            paymentDate = existingPayout?.paymentDate,
            paymentMode = existingPayout?.paymentMode ?: "CASH",
            notes = existingPayout?.notes ?: "",
            isAllowanceOverridden = isAllowanceOverridden,
            isBonusOverridden = isBonusOverridden,
            isOtherDeductionsOverridden = isOtherDeductionsOverridden,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Cleanly applies manual allowance, bonus, and deduction adjustments without
     * double-counting allowance inside grossSalary and with consistent 2-decimal rounding.
     */
    fun applyAdjustments(
        payout: StaffSalaryPayout,
        employee: Employee?,
        allowance: Double,
        bonus: Double,
        otherDeductions: Double
    ): StaffSalaryPayout {
        val basePlusOt = round2((payout.grossSalary - payout.allowance).coerceAtLeast(0.0))
        val newAllowance = round2(allowance.coerceAtLeast(0.0))
        val newBonus = round2(bonus.coerceAtLeast(0.0))
        val newOtherDed = round2(otherDeductions.coerceAtLeast(0.0))
        val newGross = round2(basePlusOt + newAllowance)
        val newNet = round2((newGross + newBonus - payout.totalAdvancesDeducted - newOtherDed).coerceAtLeast(0.0))

        val defaultAllowance = round2((employee?.fixedAllowance ?: 0.0).coerceAtLeast(0.0))
        val defaultStatutory = round2(((employee?.pfDeduction ?: 0.0) + (employee?.esiDeduction ?: 0.0)).coerceAtLeast(0.0))

        val allowanceOverridden = if (employee != null) {
            abs(newAllowance - defaultAllowance) > OVERRIDE_EPSILON
        } else {
            true
        }
        val otherDedOverridden = if (employee != null) {
            abs(newOtherDed - defaultStatutory) > OVERRIDE_EPSILON
        } else {
            true
        }
        val bonusOverridden = newBonus > OVERRIDE_EPSILON

        val status = resolvePaymentStatus(payout.paidAmount, newNet)

        return payout.copy(
            allowance = newAllowance,
            bonus = newBonus,
            otherDeductions = newOtherDed,
            grossSalary = newGross,
            netPayable = newNet,
            paymentStatus = status,
            isAllowanceOverridden = allowanceOverridden,
            isBonusOverridden = bonusOverridden,
            isOtherDeductionsOverridden = otherDedOverridden,
            updatedAt = System.currentTimeMillis()
        )
    }
}
