package com.aaryo.selfattendance.data.repository

import android.content.Context
import com.aaryo.selfattendance.billing.BillingManager
import com.aaryo.selfattendance.billing.BusinessAccess
import com.aaryo.selfattendance.billing.BusinessAccessExpiredException
import com.aaryo.selfattendance.billing.BusinessTrialManager
import com.aaryo.selfattendance.data.local.AttendanceDatabase
import com.aaryo.selfattendance.data.local.StaffDao
import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAdvance
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.data.model.StaffSalaryPayout
import com.aaryo.selfattendance.domain.StaffPayrollCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.YearMonth

class StaffRepository(context: Context) {

    private val appContext = context.applicationContext
    private val staffDao: StaffDao = AttendanceDatabase.getDatabase(appContext).staffDao()
    private val trialManager: BusinessTrialManager = BusinessTrialManager(appContext)
    private val billingManager: BillingManager = BillingManager.getInstance(appContext)

    /**
     * Repository-level write guard (FIX 1): prevents bypassing UI gating after Business trial expiry.
     * Read queries and cloud backup/restore remain accessible so user data is never locked away.
     */
    private fun requireWriteAccess() {
        if (!BusinessAccess.isAllowed(trialManager, billingManager)) {
            throw BusinessAccessExpiredException()
        }
    }

    // ───────────────── Staff Management ─────────────────

    fun getAllActiveEmployees(): Flow<List<Employee>> = staffDao.getAllActiveEmployees()

    fun getAllEmployees(): Flow<List<Employee>> = staffDao.getAllEmployees()

    fun observeEmployeeById(id: Long): Flow<Employee?> = staffDao.observeEmployeeById(id)

    suspend fun getEmployeeById(id: Long): Employee? = withContext(Dispatchers.IO) {
        staffDao.getEmployeeById(id)
    }

    suspend fun getEmployeeCount(): Int = withContext(Dispatchers.IO) {
        staffDao.getEmployeeCountOnce()
    }

    suspend fun saveEmployee(employee: Employee): Long = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val savedId = if (employee.id == 0L) {
            staffDao.insertEmployee(employee)
        } else {
            staffDao.updateEmployee(employee)
            employee.id
        }
        StaffCloudSync.syncEmployee(employee.copy(id = savedId))
        savedId
    }

    suspend fun deleteEmployee(id: Long) = withContext(Dispatchers.IO) {
        requireWriteAccess()
        // Local FK cascade se pehle child keys collect karo taaki cloud se bhi delete ho sakein
        val attendanceDates = staffDao.getAttendanceForEmployeeOnce(id).map { it.date }
        val advanceIds = staffDao.getAdvancesForEmployeeOnce(id).map { it.id }
        val payoutMonths = staffDao.getPayoutsForEmployeeOnce(id).map { it.monthYear }

        staffDao.deleteEmployeeById(id)

        StaffCloudSync.deleteEmployeeWithChildren(
            employeeId = id,
            attendanceDates = attendanceDates,
            advanceIds = advanceIds,
            payoutMonths = payoutMonths
        )
    }

    // ───────────────── Staff Attendance ─────────────────

    fun getAttendanceForDate(date: String): Flow<List<StaffAttendance>> =
        staffDao.getAttendanceForDate(date)

    fun getAttendanceForEmployeeMonth(employeeId: Long, monthPrefix: String): Flow<List<StaffAttendance>> =
        staffDao.getAttendanceForEmployeeMonth(employeeId, monthPrefix)

    fun getAllAttendanceForMonth(monthPrefix: String): Flow<List<StaffAttendance>> =
        staffDao.getAllAttendanceForMonth(monthPrefix)

    suspend fun markAttendance(
        employeeId: Long,
        date: String,
        status: String,
        shiftName: String = "Day Shift",
        checkInTime: String? = null,
        checkOutTime: String? = null,
        overtimeHours: Double = 0.0,
        notes: String = ""
    ): Long = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val record = StaffAttendance(
            employeeId = employeeId,
            date = date,
            status = status,
            shiftName = shiftName,
            checkInTime = checkInTime,
            checkOutTime = checkOutTime,
            overtimeHours = overtimeHours,
            notes = notes,
            updatedAt = System.currentTimeMillis()
        )
        val insertedId = staffDao.insertOrUpdateAttendance(record)
        StaffCloudSync.syncAttendance(record.copy(id = insertedId))
        insertedId
    }

    suspend fun markBulkAttendance(
        employeeIds: List<Long>,
        date: String,
        status: String
    ) = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val employees = staffDao.getAllEmployeesOnce()
        val empMap = employees.associateBy { it.id }

        val records = employeeIds.map { empId ->
            val emp = empMap[empId]
            StaffAttendance(
                employeeId = empId,
                date = date,
                status = status,
                shiftName = emp?.shiftName ?: "Day Shift",
                checkInTime = emp?.shiftStartTime,
                checkOutTime = emp?.shiftEndTime,
                updatedAt = System.currentTimeMillis()
            )
        }
        staffDao.insertOrUpdateAttendanceList(records)
        StaffCloudSync.syncAttendanceBatch(records)
    }

    /**
     * Bulk marks each active employee's configured weekly off day (default SUNDAY)
     * across [monthYear] ("YYYY-MM"). By default skips dates that already have a
     * marked attendance entry so worked days are never overwritten.
     *
     * @return Number of WEEKLY_OFF records written.
     */
    suspend fun markWeeklyOffForMonth(
        monthYear: String,
        overwriteExisting: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val ym = runCatching { YearMonth.parse(monthYear) }.getOrDefault(YearMonth.now())
        val activeEmployees = staffDao.getAllEmployeesOnce().filter { it.isActive }
        if (activeEmployees.isEmpty()) return@withContext 0

        val existingKeys = if (overwriteExisting) {
            emptySet()
        } else {
            staffDao.getAllAttendanceForMonthOnce(monthYear)
                .map { "${it.employeeId}_${it.date}" }
                .toHashSet()
        }

        val now = System.currentTimeMillis()
        val newRecords = mutableListOf<StaffAttendance>()

        for (emp in activeEmployees) {
            val targetDow = parseDayOfWeekOrNull(emp.weeklyOffDay) ?: continue
            for (day in 1..ym.lengthOfMonth()) {
                val localDate = ym.atDay(day)
                if (localDate.dayOfWeek == targetDow) {
                    val dateStr = localDate.toString()
                    val key = "${emp.id}_$dateStr"
                    if (!overwriteExisting && key in existingKeys) continue
                    newRecords += StaffAttendance(
                        employeeId = emp.id,
                        date = dateStr,
                        status = StaffAttendance.STATUS_WEEKLY_OFF,
                        shiftName = emp.shiftName,
                        notes = "Weekly Off",
                        updatedAt = now
                    )
                }
            }
        }

        if (newRecords.isNotEmpty()) {
            staffDao.insertOrUpdateAttendanceList(newRecords)
            StaffCloudSync.syncAttendanceBatch(newRecords)
        }
        newRecords.size
    }

    private fun parseDayOfWeekOrNull(dayName: String): DayOfWeek? {
        val cleaned = dayName.trim().uppercase()
        if (cleaned.isBlank() || cleaned == Employee.WEEKLY_OFF_NONE) return null
        return runCatching { DayOfWeek.valueOf(cleaned) }.getOrDefault(DayOfWeek.SUNDAY)
    }

    suspend fun deleteAttendance(employeeId: Long, date: String) = withContext(Dispatchers.IO) {
        requireWriteAccess()
        staffDao.deleteAttendanceRecord(employeeId, date)
        StaffCloudSync.deleteAttendance(employeeId, date)
    }

    // ───────────────── Advance Khata ─────────────────

    fun getAllAdvances(): Flow<List<StaffAdvance>> = staffDao.getAllAdvances()

    fun getAdvancesForEmployee(employeeId: Long): Flow<List<StaffAdvance>> =
        staffDao.getAdvancesForEmployee(employeeId)

    fun getTotalPendingAdvances(): Flow<Double> = staffDao.getTotalPendingAdvances()

    suspend fun addAdvance(
        employeeId: Long,
        amount: Double,
        date: String,
        reason: String
    ): Long = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val advance = StaffAdvance(
            employeeId = employeeId,
            amount = amount,
            date = date,
            reason = reason,
            isDeducted = false,
            createdAt = System.currentTimeMillis()
        )
        val savedId = staffDao.insertAdvance(advance)
        StaffCloudSync.syncAdvance(advance.copy(id = savedId))
        savedId
    }

    suspend fun toggleAdvanceDeduction(advanceId: Long, isDeducted: Boolean, monthYear: String?) =
        withContext(Dispatchers.IO) {
            requireWriteAccess()
            staffDao.updateAdvanceDeductionStatus(advanceId, isDeducted, monthYear)
            staffDao.getAdvanceById(advanceId)?.let { updated ->
                StaffCloudSync.syncAdvance(updated)
            }
        }

    suspend fun deleteAdvance(advance: StaffAdvance) = withContext(Dispatchers.IO) {
        requireWriteAccess()
        staffDao.deleteAdvance(advance)
        StaffCloudSync.deleteAdvance(advance.id)
    }

    // ───────────────── Salary Calculation & Payout ─────────────────

    fun getPayoutsForMonth(monthYear: String): Flow<List<StaffSalaryPayout>> =
        staffDao.getPayoutsForMonth(monthYear)

    fun observePayoutForEmployeeMonth(employeeId: Long, monthYear: String): Flow<StaffSalaryPayout?> =
        staffDao.observePayoutForEmployeeMonth(employeeId, monthYear)

    /**
     * Calculates payroll breakdown for a given employee and month via [StaffPayrollCalculator].
     * Read-only calculation — intentionally NOT write-gated so expired trials can view payroll.
     */
    suspend fun calculateEmployeeMonthlySalary(
        employeeId: Long,
        monthYear: String // YYYY-MM
    ): StaffSalaryPayout = withContext(Dispatchers.IO) {
        val employee = staffDao.getEmployeeById(employeeId)
            ?: throw IllegalArgumentException("Employee not found")

        val attendanceList = staffDao.getAttendanceForEmployeeMonth(employeeId, monthYear).firstOrNull() ?: emptyList()
        val monthEnd = StaffPayrollCalculator.monthEndDate(monthYear)
        val advances = staffDao.getPendingAdvancesForEmployeeUpTo(employeeId, monthEnd)
        val existingPayout = staffDao.getPayoutForEmployeeMonth(employeeId, monthYear)

        StaffPayrollCalculator.calculateMonthlySalary(
            employee = employee,
            monthYear = monthYear,
            attendanceList = attendanceList,
            pendingAdvances = advances,
            existingPayout = existingPayout
        )
    }

    suspend fun saveSalaryPayout(payout: StaffSalaryPayout): Long = withContext(Dispatchers.IO) {
        requireWriteAccess()
        val id = staffDao.insertOrUpdatePayout(payout)
        StaffCloudSync.syncPayout(payout.copy(id = id))

        if (payout.paymentStatus == StaffSalaryPayout.STATUS_PAID && payout.totalAdvancesDeducted > 0.0) {
            // Only settle pending advances up to this payout month's last day (FIX 3c)
            val monthEnd = StaffPayrollCalculator.monthEndDate(payout.monthYear)
            val pending = staffDao.getPendingAdvancesForEmployeeUpTo(payout.employeeId, monthEnd)
            val settled = mutableListOf<StaffAdvance>()
            pending.forEach { adv ->
                staffDao.updateAdvanceDeductionStatus(adv.id, true, payout.monthYear)
                settled += adv.copy(isDeducted = true, deductionMonthYear = payout.monthYear)
            }
            if (settled.isNotEmpty()) {
                StaffCloudSync.syncAdvancesBatch(settled)
            }
        }
        id
    }
}
