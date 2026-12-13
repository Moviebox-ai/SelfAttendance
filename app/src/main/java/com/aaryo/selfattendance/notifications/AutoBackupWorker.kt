package com.aaryo.selfattendance.notifications

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.*
import com.aaryo.selfattendance.data.local.PreferencesManager
import com.aaryo.selfattendance.data.repository.AttendanceRepository
import com.aaryo.selfattendance.data.repository.BackupRepository
import com.aaryo.selfattendance.data.repository.StaffBackupRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * AutoBackupWorker — silently backs up both personal attendance and Business Mode staff data
 * to Firestore every day when network is available.
 */
class AutoBackupWorker(
    context: android.content.Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val WORK_NAME = "autoBackupWork"

        private const val TAG = "AutoBackupWorker"

        /**
         * Schedule daily auto backup.
         * Uses UPDATE policy so any existing schedule is updated to daily interval.
         */
        fun schedule(context: android.content.Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(1, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .addTag(WORK_NAME)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )

            Log.d(TAG, "Automated daily backup scheduled — runs every 24 hours when network is available")
        }

        fun cancel(context: android.content.Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            Log.d(TAG, "Auto backup cancelled")
        }
    }

    override suspend fun doWork(): Result {

        val prefs = PreferencesManager(applicationContext)

        // Skip if user has disabled auto-backup
        if (!prefs.isAutoBackupEnabled) {
            Log.d(TAG, "Auto backup disabled in preferences — skipping")
            return Result.success()
        }

        // Skip if notification permission is missing (Android 13+)
        val hasNotifPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                applicationContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        // Get current Firebase user — worker runs in background, Auth session persists.
        val uid = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            Log.e(TAG, "FirebaseAuth unavailable in worker: ${e.message}")
            null
        }

        if (uid.isNullOrBlank()) {
            Log.d(TAG, "No logged-in user — skipping auto backup")
            return Result.success()
        }

        var personalError: Exception? = null
        var staffError: Exception? = null

        // 1. Personal attendance cloud backup (empty hone par staff backup skip nahi hoga)
        try {
            val attendanceRepo = AttendanceRepository()
            val backupRepo = BackupRepository()

            val attendanceList = attendanceRepo.getAllAttendance(uid)
            if (attendanceList.isNotEmpty()) {
                backupRepo.backupAttendance(uid, attendanceList)
                Log.d(TAG, "Personal auto backup success — ${attendanceList.size} records saved")
            } else {
                Log.d(TAG, "No personal attendance records to backup")
            }
            prefs.lastAutoBackupTime = System.currentTimeMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            personalError = e
            Log.e(TAG, "Personal auto backup failed: ${e.message}", e)
        }

        // 2. Business (Employer) Mode staff cloud backup — hamesha chalao
        try {
            val staffBackupRepo = StaffBackupRepository(applicationContext)
            val staffCount = staffBackupRepo.backupAll(uid)
            Log.d(TAG, "Staff auto backup finished — $staffCount records synced")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            staffError = e
            Log.e(TAG, "Staff auto backup failed: ${e.message}", e)
        }

        return if (personalError != null || staffError != null) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } else {
            Result.success()
        }
    }
}
