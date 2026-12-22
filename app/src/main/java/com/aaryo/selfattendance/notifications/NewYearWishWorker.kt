package com.aaryo.selfattendance.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aaryo.selfattendance.data.local.PreferencesManager
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * One-shot annual worker that delivers the "Happy New Year" morning notification
 * strictly on 1 January at 9:00 AM local time, then reschedules for next year.
 */
class NewYearWishWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val today = LocalDate.now()
            val prefs = PreferencesManager(applicationContext)

            if (today.monthValue == 1 && today.dayOfMonth == 1 &&
                prefs.lastNewYearNotifShownYear != today.year
            ) {
                prefs.lastNewYearNotifShownYear = today.year
                AppNotificationManager.showNewYearWishNotification(
                    context = applicationContext,
                    year = today.year
                )
            }

            // Always schedule for the upcoming 1 January 9:00 AM
            schedule(applicationContext, policy = ExistingWorkPolicy.REPLACE)
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "NewYearWishWorker failed: ${e.message}", e)
            Result.success()
        }
    }

    companion object {
        private const val TAG = "NewYearWishWorker"
        private const val WORK_NAME = "annual_new_year_wish_work"
        private val TARGET_TIME: LocalTime = LocalTime.of(9, 0)

        fun computeDelayMillis(now: LocalDateTime = LocalDateTime.now()): Long {
            val currentYearJan1 = LocalDateTime.of(now.year, 1, 1, TARGET_TIME.hour, TARGET_TIME.minute)
            val target = if (now.isBefore(currentYearJan1)) {
                currentYearJan1
            } else {
                LocalDateTime.of(now.year + 1, 1, 1, TARGET_TIME.hour, TARGET_TIME.minute)
            }
            return Duration.between(now, target).toMillis().coerceAtLeast(60_000L)
        }

        fun schedule(
            context: Context,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
        ) {
            val delayMs = computeDelayMillis()
            val request = OneTimeWorkRequestBuilder<NewYearWishWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                policy,
                request
            )
            Log.d(TAG, "Scheduled NewYearWishWorker in ${delayMs / 3_600_000L}h")
        }
    }
}
