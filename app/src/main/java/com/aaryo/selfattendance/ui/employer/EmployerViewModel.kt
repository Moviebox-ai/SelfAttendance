package com.aaryo.selfattendance.ui.employer

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aaryo.selfattendance.billing.BillingManager
import com.aaryo.selfattendance.billing.BusinessAccess
import com.aaryo.selfattendance.billing.BusinessAccessExpiredException
import com.aaryo.selfattendance.billing.BusinessTrialManager
import com.aaryo.selfattendance.data.local.PreferencesManager
import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAdvance
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.data.model.StaffSalaryPayout
import com.aaryo.selfattendance.data.repository.StaffBackupRepository
import com.aaryo.selfattendance.data.repository.StaffCloudSync
import com.aaryo.selfattendance.data.repository.StaffRepository
import com.aaryo.selfattendance.domain.StaffPayrollCalculator
import com.aaryo.selfattendance.security.RateLimiter
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EmployerViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "EmployerViewModel"
        // Shared across all screen-scoped EmployerViewModel instances so auto-restore/first-backup
        // never races when multiple Business Mode screens instantiate their own ViewModel.
        private val syncMutex = Mutex()
        private const val TRIAL_EXPIRED_MSG =
            "Business trial expire ho chuka hai. Naya data add/update karne ke liye Business Pro plan activate karein."
    }

    private val repository = StaffRepository(application)
    private val backupRepository = StaffBackupRepository(application)
    val trialManager = BusinessTrialManager(application)
    val billingManager = BillingManager.getInstance(application)
    val prefs = PreferencesManager(application)

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    private val _selectedDate = MutableStateFlow(LocalDate.now().format(dateFormatter))
    val selectedDate: StateFlow<String> = _selectedDate

    private val _selectedMonth = MutableStateFlow(LocalDate.now().format(monthFormatter))
    val selectedMonth: StateFlow<String> = _selectedMonth

    private val _businessName = MutableStateFlow(prefs.businessName)
    val businessName: StateFlow<String> = _businessName

    private val _businessOwnerName = MutableStateFlow(prefs.businessOwnerName)
    val businessOwnerName: StateFlow<String> = _businessOwnerName

    private val _businessPhone = MutableStateFlow(prefs.businessPhone)
    val businessPhone: StateFlow<String> = _businessPhone

    private val _businessEmail = MutableStateFlow(prefs.businessEmail)
    val businessEmail: StateFlow<String> = _businessEmail

    private val _businessAddress = MutableStateFlow(prefs.businessAddress)
    val businessAddress: StateFlow<String> = _businessAddress

    private val _businessGstin = MutableStateFlow(prefs.businessGstin)
    val businessGstin: StateFlow<String> = _businessGstin

    private val _businessCurrency = MutableStateFlow(prefs.businessCurrency)
    val businessCurrency: StateFlow<String> = _businessCurrency

    val isBusinessPro: StateFlow<Boolean> = billingManager.isBusinessPro

    val activeEmployees: StateFlow<List<Employee>> = repository.getAllActiveEmployees()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allEmployees: StateFlow<List<Employee>> = repository.getAllEmployees()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dateAttendance: StateFlow<List<StaffAttendance>> = _selectedDate
        .flatMapLatest { date -> repository.getAttendanceForDate(date) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allAdvances: StateFlow<List<StaffAdvance>> = repository.getAllAdvances()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalPendingAdvances: StateFlow<Double> = repository.getTotalPendingAdvances()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val monthPayouts: StateFlow<List<StaffSalaryPayout>> = _selectedMonth
        .flatMapLatest { month -> repository.getPayoutsForMonth(month) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _snackBarMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackBarMessage: SharedFlow<String> = _snackBarMessage

    private val _showUpgradeSheet = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val showUpgradeSheet: SharedFlow<Unit> = _showUpgradeSheet.asSharedFlow()

    private val _isBackingUp = MutableStateFlow(false)
    val isBackingUp: StateFlow<Boolean> = _isBackingUp.asStateFlow()

    private val _lastBackupTime = MutableStateFlow(prefs.lastStaffBackupTime)
    val lastBackupTime: StateFlow<Long> = _lastBackupTime.asStateFlow()

    init {
        autoRestoreOrFirstBackup()
    }

    // ───────────────── Access Control (FIX 1) ─────────────────

    fun isWriteAllowed(): Boolean = BusinessAccess.isAllowed(trialManager, billingManager)

    fun requestUpgradePrompt() {
        _showUpgradeSheet.tryEmit(Unit)
    }

    private suspend fun ensureWriteAccess(): Boolean {
        if (isWriteAllowed()) return true
        _showUpgradeSheet.tryEmit(Unit)
        _snackBarMessage.emit(TRIAL_EXPIRED_MSG)
        return false
    }

    private suspend fun handleWriteException(e: Exception, fallbackPrefix: String) {
        if (e is CancellationException) throw e
        if (e is BusinessAccessExpiredException) {
            _showUpgradeSheet.tryEmit(Unit)
            _snackBarMessage.emit(e.message ?: TRIAL_EXPIRED_MSG)
        } else {
            _snackBarMessage.emit("$fallbackPrefix: ${e.message}")
        }
    }

    // ───────────────── Cloud Backup & Restore (ALWAYS UNLOCKED) ─────────────────

    private fun refreshBusinessProfileFromPrefs() {
        _businessName.value = prefs.businessName
        _businessOwnerName.value = prefs.businessOwnerName
        _businessPhone.value = prefs.businessPhone
        _businessEmail.value = prefs.businessEmail
        _businessAddress.value = prefs.businessAddress
        _businessGstin.value = prefs.businessGstin
        _businessCurrency.value = prefs.businessCurrency
    }

    /**
     * App open hone par ek baar check karta hai:
     * 1. Local staff 0 ho aur cloud backup maujood ho -> automatic restore.
     * 2. Local staff maujood ho par kabhi backup upload na hua ho -> first full backup.
     */
    private fun autoRestoreOrFirstBackup() {
        viewModelScope.launch {
            syncMutex.withLock {
                val uid = try {
                    FirebaseAuth.getInstance().currentUser?.uid
                } catch (e: Exception) {
                    Log.e(TAG, "Auth unavailable during auto sync: ${e.message}")
                    null
                } ?: return@withLock

                if (uid.isBlank() || prefs.staffRestoreCheckedUid == uid) {
                    _lastBackupTime.value = prefs.lastStaffBackupTime
                    return@withLock
                }

                try {
                    val localCount = repository.getEmployeeCount()
                    if (localCount == 0) {
                        val hasCloud = backupRepository.hasBackup(uid)
                        if (hasCloud) {
                            _isBackingUp.value = true
                            val restored = try {
                                backupRepository.restoreAll(uid)
                            } finally {
                                _isBackingUp.value = false
                            }
                            if (restored > 0) {
                                refreshBusinessProfileFromPrefs()
                                _lastBackupTime.value = prefs.lastStaffBackupTime
                                _snackBarMessage.emit("Cloud se $restored staff records automatically restore ho gaye")
                            }
                        }
                        prefs.staffRestoreCheckedUid = uid
                    } else if (prefs.lastStaffBackupTime == 0L) {
                        // Local staff data pehle se hai par cloud backup kabhi nahi hua
                        val uploaded = backupRepository.backupAll(uid)
                        if (uploaded > 0) {
                            _lastBackupTime.value = prefs.lastStaffBackupTime
                        }
                        prefs.staffRestoreCheckedUid = uid
                    } else {
                        _lastBackupTime.value = prefs.lastStaffBackupTime
                        prefs.staffRestoreCheckedUid = uid
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Transient network failure par staffRestoreCheckedUid set mat karo taaki next launch par retry ho
                    Log.e(TAG, "autoRestoreOrFirstBackup failed: ${e.message}", e)
                }
            }
        }
    }

    fun backupNow(onSuccess: () -> Unit = {}) {
        if (_isBackingUp.value) return

        // Pehle sirf check karo — slot consume sirf successful backup par hoga
        val rateCheck = RateLimiter.checkOnly(RateLimiter.Action.EMPLOYER_BACKUP_SYNC)
        if (rateCheck is RateLimiter.Result.Blocked) {
            viewModelScope.launch {
                _snackBarMessage.emit(rateCheck.userMessage)
            }
            return
        }

        viewModelScope.launch {
            _isBackingUp.value = true
            try {
                val uid = FirebaseAuth.getInstance().currentUser?.uid
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Please sign in first to back up staff data")

                val count = withContext(Dispatchers.IO) {
                    backupRepository.backupAll(uid)
                }

                if (count == 0) {
                    _snackBarMessage.emit("Backup ke liye koi staff record nahi mila")
                } else {
                    RateLimiter.recordAttempt(RateLimiter.Action.EMPLOYER_BACKUP_SYNC)
                    _lastBackupTime.value = prefs.lastStaffBackupTime
                    prefs.staffRestoreCheckedUid = uid
                    onSuccess()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Manual staff backup failed", e)
                _snackBarMessage.emit("Backup failed: ${e.localizedMessage ?: e.message ?: "Unknown error"}")
            } finally {
                _isBackingUp.value = false
            }
        }
    }

    fun restoreNow() {
        if (_isBackingUp.value) return

        viewModelScope.launch {
            _isBackingUp.value = true
            try {
                val uid = FirebaseAuth.getInstance().currentUser?.uid
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Please sign in first to restore staff data")

                val restored = withContext(Dispatchers.IO) {
                    backupRepository.restoreAll(uid)
                }

                if (restored == 0) {
                    _snackBarMessage.emit("Cloud me koi staff backup nahi mila")
                } else {
                    refreshBusinessProfileFromPrefs()
                    _lastBackupTime.value = prefs.lastStaffBackupTime
                    prefs.staffRestoreCheckedUid = uid
                    _snackBarMessage.emit("Cloud se $restored staff records restore ho gaye")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Manual staff restore failed", e)
                _snackBarMessage.emit("Restore failed: ${e.localizedMessage ?: e.message ?: "Unknown error"}")
            } finally {
                _isBackingUp.value = false
            }
        }
    }

    // ───────────────── Actions ─────────────────

    fun setDate(date: String) {
        _selectedDate.value = date
    }

    fun setMonth(month: String) {
        _selectedMonth.value = month
    }

    fun updateBusinessName(name: String) {
        if (!isWriteAllowed()) {
            viewModelScope.launch { ensureWriteAccess() }
            return
        }
        prefs.businessName = name
        _businessName.value = name
        StaffCloudSync.syncBusinessProfile(prefs)
    }

    fun updateFullBusinessProfile(
        name: String,
        owner: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        currency: String = "₹"
    ) {
        if (!isWriteAllowed()) {
            viewModelScope.launch { ensureWriteAccess() }
            return
        }
        val trimmedName = name.trim().ifBlank { "My Business" }
        val trimmedOwner = owner.trim()
        val trimmedPhone = phone.trim()
        val trimmedEmail = email.trim()
        val trimmedAddress = address.trim()
        val trimmedGstin = gstin.trim()
        val trimmedCurrency = currency.trim().ifBlank { "₹" }

        prefs.businessName = trimmedName
        prefs.businessOwnerName = trimmedOwner
        prefs.businessPhone = trimmedPhone
        prefs.businessEmail = trimmedEmail
        prefs.businessAddress = trimmedAddress
        prefs.businessGstin = trimmedGstin
        prefs.businessCurrency = trimmedCurrency

        _businessName.value = trimmedName
        _businessOwnerName.value = trimmedOwner
        _businessPhone.value = trimmedPhone
        _businessEmail.value = trimmedEmail
        _businessAddress.value = trimmedAddress
        _businessGstin.value = trimmedGstin
        _businessCurrency.value = trimmedCurrency
        StaffCloudSync.syncBusinessProfile(prefs)

        viewModelScope.launch {
            _snackBarMessage.emit("Business profile updated successfully")
        }
    }

    fun saveEmployee(employee: Employee, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_BULK_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.saveEmployee(employee)
                _snackBarMessage.emit("Employee saved successfully")
                onComplete?.invoke()
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun deleteEmployee(id: Long, onDeleted: (() -> Unit)? = null) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_BULK_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.deleteEmployee(id)
                _snackBarMessage.emit("Employee deleted")
                onDeleted?.invoke()
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun markAttendance(
        employeeId: Long,
        status: String,
        shiftName: String = "Day Shift",
        checkInTime: String? = null,
        checkOutTime: String? = null,
        overtimeHours: Double = 0.0,
        notes: String = ""
    ) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_BULK_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.markAttendance(
                    employeeId = employeeId,
                    date = _selectedDate.value,
                    status = status,
                    shiftName = shiftName,
                    checkInTime = checkInTime,
                    checkOutTime = checkOutTime,
                    overtimeHours = overtimeHours,
                    notes = notes
                )
            } catch (e: Exception) {
                handleWriteException(e, "Failed to mark attendance")
            }
        }
    }

    fun markWeeklyOffForMonth(
        monthYear: String,
        overwriteExisting: Boolean = false
    ) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_BULK_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                val marked = repository.markWeeklyOffForMonth(monthYear, overwriteExisting)
                if (marked > 0) {
                    _snackBarMessage.emit("$monthYear ke $marked weekly off entries mark ho gaye")
                } else {
                    _snackBarMessage.emit("Is mahine ke sabhi weekly offs pehle se marked hain")
                }
            } catch (e: Exception) {
                handleWriteException(e, "Weekly off error")
            }
        }
    }

    fun updateMonthlyAdjustments(
        payout: StaffSalaryPayout,
        allowance: Double,
        bonus: Double,
        otherDeductions: Double,
        onComplete: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_MONEY_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                val employee = repository.getEmployeeById(payout.employeeId)
                val updated = StaffPayrollCalculator.applyAdjustments(
                    payout = payout,
                    employee = employee,
                    allowance = allowance,
                    bonus = bonus,
                    otherDeductions = otherDeductions
                )
                repository.saveSalaryPayout(updated)
                _snackBarMessage.emit("Monthly allowances & deductions updated")
                onComplete?.invoke()
            } catch (e: Exception) {
                handleWriteException(e, "Error updating payroll")
            }
        }
    }

    fun markAllPresent() {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_BULK_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                val empList = activeEmployees.value
                if (empList.isNotEmpty()) {
                    repository.markBulkAttendance(
                        employeeIds = empList.map { it.id },
                        date = _selectedDate.value,
                        status = StaffAttendance.STATUS_PRESENT
                    )
                    _snackBarMessage.emit("All ${empList.size} staff marked Present")
                }
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun addAdvance(employeeId: Long, amount: Double, reason: String, date: String, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_MONEY_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.addAdvance(
                    employeeId = employeeId,
                    amount = amount,
                    reason = reason.ifBlank { "Salary Advance" },
                    date = date
                )
                _snackBarMessage.emit("Advance of ₹${amount.toInt()} recorded")
                onComplete?.invoke()
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun toggleAdvanceStatus(advanceId: Long, isDeducted: Boolean, monthYear: String?) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_MONEY_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.toggleAdvanceDeduction(advanceId, isDeducted, monthYear)
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun deleteAdvance(advance: StaffAdvance) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_MONEY_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                repository.deleteAdvance(advance)
                _snackBarMessage.emit("Advance record removed")
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    suspend fun getCalculatedPayout(employeeId: Long, monthYear: String): StaffSalaryPayout {
        return repository.calculateEmployeeMonthlySalary(employeeId, monthYear)
    }

    suspend fun getEmployeeMonthAttendance(employeeId: Long, monthYear: String): List<StaffAttendance> {
        return repository.getAttendanceForEmployeeMonth(employeeId, monthYear).firstOrNull() ?: emptyList()
    }

    suspend fun getAllMonthAttendance(monthYear: String): List<StaffAttendance> {
        return repository.getAllAttendanceForMonth(monthYear).firstOrNull() ?: emptyList()
    }

    suspend fun getEmployeeAdvances(employeeId: Long): List<StaffAdvance> {
        return repository.getAdvancesForEmployee(employeeId).firstOrNull() ?: emptyList()
    }

    fun recordSalaryPayment(
        payout: StaffSalaryPayout,
        paidAmount: Double,
        paymentMode: String,
        notes: String,
        onComplete: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            if (!ensureWriteAccess()) return@launch
            val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.EMPLOYER_MONEY_WRITE)
            if (rateCheck is RateLimiter.Result.Blocked) {
                _snackBarMessage.emit(rateCheck.userMessage)
                return@launch
            }
            try {
                val roundedPaid = StaffPayrollCalculator.round2(paidAmount.coerceAtLeast(0.0))
                val status = when {
                    roundedPaid >= payout.netPayable && payout.netPayable > 0.0 -> StaffSalaryPayout.STATUS_PAID
                    roundedPaid > 0.0 -> StaffSalaryPayout.STATUS_PARTIAL
                    else -> StaffSalaryPayout.STATUS_PENDING
                }
                val todayStr = LocalDate.now().format(dateFormatter)

                val updatedPayout = payout.copy(
                    paidAmount = roundedPaid,
                    paymentStatus = status,
                    paymentDate = todayStr,
                    paymentMode = paymentMode,
                    notes = notes,
                    updatedAt = System.currentTimeMillis()
                )
                repository.saveSalaryPayout(updatedPayout)
                _snackBarMessage.emit("Salary payment of ₹${roundedPaid.toInt()} saved")
                onComplete?.invoke()
            } catch (e: Exception) {
                handleWriteException(e, "Error")
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            try {
                com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
            } catch (_: Exception) {}
            onLoggedOut()
        }
    }
}
