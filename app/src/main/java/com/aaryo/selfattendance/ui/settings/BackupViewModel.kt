package com.aaryo.selfattendance.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aaryo.selfattendance.data.local.PreferencesManager
import com.aaryo.selfattendance.data.repository.AttendanceRepository
import com.aaryo.selfattendance.data.repository.AuthRepository
import com.aaryo.selfattendance.data.repository.BackupRepository
import com.aaryo.selfattendance.security.RateLimiter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs          = PreferencesManager(application.applicationContext)
    private val backupRepo     = BackupRepository()
    private val attendanceRepo = AttendanceRepository()
    private val authRepo       = AuthRepository()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _isError = MutableStateFlow(false)
    val isError: StateFlow<Boolean> = _isError.asStateFlow()

    private val _restoreCompleted = MutableStateFlow(false)
    val restoreCompleted: StateFlow<Boolean> = _restoreCompleted.asStateFlow()

    // Persisted 30-minute cooldown across restarts via RateLimiter so rapid-fire
    // cloud backup/restore requests are blocked and auto-unlocked when elapsed.
    private val _isBackupLocked = MutableStateFlow(false)
    val isBackupLocked: StateFlow<Boolean> = _isBackupLocked.asStateFlow()

    init {
        RateLimiter.init(application.applicationContext)
        refreshLockState()
    }

    private fun refreshLockState() {
        _isBackupLocked.value =
            RateLimiter.remainingCooldownMs(RateLimiter.Action.CLOUD_BACKUP_RESTORE) > 0L
    }

    fun backup() {
        // Refresh and check persistent rate limit before running cloud writes
        val check = RateLimiter.checkOnly(RateLimiter.Action.CLOUD_BACKUP_RESTORE)
        if (check is RateLimiter.Result.Blocked) {
            _isBackupLocked.value = true
            _isError.value = false
            val waitText = RateLimiter.formatWaitTime(check.retryAfterMs)
            _message.value = "Please wait $waitText before backing up again."
            return
        }
        _isBackupLocked.value = false

        viewModelScope.launch {
            _loading.value = true
            _message.value = null

            try {
                val uid = authRepo.currentUser()?.uid
                    ?: throw Exception("User not logged in")

                val attendanceList = attendanceRepo.getAllAttendance(uid)

                if (attendanceList.isEmpty()) {
                    _isError.value = false
                    _message.value = "No attendance data found to backup"
                    return@launch
                }

                backupRepo.backupAttendance(uid, attendanceList)

                // Start persistent 30-minute cooldown after a confirmed successful backup
                RateLimiter.recordAttempt(RateLimiter.Action.CLOUD_BACKUP_RESTORE)
                _isBackupLocked.value = true

                _isError.value = false
                _message.value = "✓ Backup successful! ${attendanceList.size} records saved."

            } catch (e: Exception) {
                _isError.value = true
                _message.value = "Backup failed: ${e.message}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun restore() {
        // Refresh and check persistent rate limit before running cloud reads/writes
        val check = RateLimiter.checkOnly(RateLimiter.Action.CLOUD_BACKUP_RESTORE)
        if (check is RateLimiter.Result.Blocked) {
            _isBackupLocked.value = true
            _isError.value = false
            val waitText = RateLimiter.formatWaitTime(check.retryAfterMs)
            _message.value = "Please wait $waitText before restoring again."
            return
        }
        _isBackupLocked.value = false

        viewModelScope.launch {
            _loading.value = true
            _message.value = null
            _restoreCompleted.value = false

            try {
                val uid = authRepo.currentUser()?.uid
                    ?: throw Exception("User not logged in")

                val restoredList = backupRepo.restoreAttendance(uid)

                if (restoredList.isEmpty()) {
                    _isError.value = false
                    _message.value = "No backup data found to restore"
                    return@launch
                }

                // Start persistent 30-minute cooldown after a confirmed successful restore
                RateLimiter.recordAttempt(RateLimiter.Action.CLOUD_BACKUP_RESTORE)
                _isBackupLocked.value = true

                _isError.value = false
                _message.value = "✓ Restore successful! ${restoredList.size} records restored."
                _restoreCompleted.value = true

            } catch (e: Exception) {
                _isError.value = true
                _message.value = "Restore failed: ${e.message}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun resetAttendance() {
        val rateCheck = RateLimiter.checkAndConsume(RateLimiter.Action.RESET_ATTENDANCE)
        if (rateCheck is RateLimiter.Result.Blocked) {
            _isError.value = true
            _message.value = rateCheck.userMessage
            return
        }

        viewModelScope.launch {
            _loading.value = true
            _message.value = null

            try {
                val uid = authRepo.currentUser()?.uid
                    ?: throw Exception("User not logged in")

                attendanceRepo.deleteAllAttendance(uid)

                _isError.value = false
                _message.value = "✓ Attendance data reset ho gaya."

            } catch (e: Exception) {
                _isError.value = true
                _message.value = "Reset failed: ${e.message}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun clearMessage() {
        _message.value = null
        _isError.value = false
    }

    fun clearRestoreFlag() {
        _restoreCompleted.value = false
    }

    /**
     * Refresh the backup/restore lock state from the persisted RateLimiter.
     * Call this from the UI whenever the Settings screen is resumed or shown.
     */
    fun checkAndClearCooldown() {
        refreshLockState()
    }
}
