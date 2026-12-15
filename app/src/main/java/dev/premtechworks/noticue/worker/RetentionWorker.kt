package dev.premtechworks.noticue.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.premtechworks.noticue.NotiCueApplication
import dev.premtechworks.noticue.core.logging.NotiCueLog
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Daily background retention sweep (SPEC.md F-08 AC-08.1..AC-08.5; DESIGN.md §7.1; PR-07).
 * Runs at most once per 24 hours without blocking the UI. Persists across device reboots via
 * WorkManager's own scheduler without requiring a custom boot broadcast receiver.
 */
class RetentionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NotiCueApplication ?: return Result.success()
        val container = app.container
        return try {
            val settings = container.settingsRepository.settingsFlow.first()
            if (!settings.onboardingCompleted) {
                return Result.success()
            }
            val sweepResult = container.notificationRepository.runRetentionSweep(settings)
            NotiCueLog.d(
                TAG,
                "Daily retention sweep done: dismissed=${sweepResult.autoDismissedCount}, " +
                    "deletedAge=${sweepResult.deletedByAgeCount}, trimmed=${sweepResult.trimmedByLimitCount}",
            )
            Result.success()
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Retention sweep failed; will retry")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "RetentionWorker"
    }
}

/**
 * Schedules or cancels NotiCue's unique 24-hour retention sweep work (SPEC.md F-08, F-10).
 */
object RetentionScheduler {
    const val UNIQUE_WORK_NAME = "noticue_daily_retention_sweep"

    fun scheduleDailySweep(context: Context) {
        val request = PeriodicWorkRequestBuilder<RetentionWorker>(
            repeatInterval = 24L,
            repeatIntervalTimeUnit = TimeUnit.HOURS,
        ).build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelDailySweep(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
