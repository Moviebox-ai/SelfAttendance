package com.aaryo.selfattendance.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aaryo.selfattendance.data.repository.AttendanceRepository
import com.aaryo.selfattendance.data.repository.AuthRepository
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CancellationException
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * WeeklySummaryWorker — fires every Monday morning at 9 AM.
 * Uses CoroutineWorker (non-blocking suspend doWork) and java.time LocalDate
 * to compute last week's attendance summary safely.
 */
class WeeklySummaryWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val WORK_NAME = "weeklySummaryWork"

        fun schedule(context: Context) {
            val delay = calculateDelayToNextMonday()
            val request = PeriodicWorkRequestBuilder<WeeklySummaryWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .addTag(WORK_NAME)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }

        private fun calculateDelayToNextMonday(): Long {
            val now = LocalDateTime.now()
            var target = now
                .with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
                .withHour(9)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
            if (!target.isAfter(now)) {
                target = target.plusWeeks(1)
            }
            return Duration.between(now, target).toMillis().coerceAtLeast(0L)
        }
    }

    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    applicationContext, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) return Result.success()
        }

        try {
            val uid = AuthRepository().currentUser()?.uid ?: return Result.success()
            val allRecords = AttendanceRepository().getAllAttendance(uid)

            // Last week's Monday..Sunday range (ISO week, thread-safe java.time)
            val today = LocalDate.now()
            val thisWeekMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val lastWeekStart = thisWeekMonday.minusWeeks(1)
            val lastWeekEnd = thisWeekMonday.minusDays(1)

            val lastWeekRecords = allRecords.filter { record ->
                val d = runCatching { LocalDate.parse(record.date) }.getOrNull() ?: return@filter false
                !d.isBefore(lastWeekStart) && !d.isAfter(lastWeekEnd)
            }

            if (lastWeekRecords.isEmpty()) return Result.success()

            val present = lastWeekRecords.count { it.status == "PRESENT" }
            val half    = lastWeekRecords.count { it.status == "HALF" || it.status == "HALF_DAY" }
            val absent  = lastWeekRecords.count { it.status == "ABSENT" }
            val total   = lastWeekRecords.size

            val emoji = when {
                present == total -> "🏆"
                absent == 0      -> "✅"
                absent <= 1      -> "👍"
                else             -> "📊"
            }

            val attendanceRate = if (total > 0) ((present + half * 0.5) / total * 100).toInt() else 0
            val title = "$emoji Last Week's Attendance Summary"
            val body  = "Present: $present | Half Day: $half | Absent: $absent\n" +
                        "Attendance Rate: $attendanceRate%"

            AppNotificationManager.showAttendanceReminderWithMessage(
                applicationContext, title, body
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseCrashlytics.getInstance().recordException(e)
        }

        return Result.success()
    }
}
