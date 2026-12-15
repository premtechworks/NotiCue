package dev.premtechworks.noticue.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.premtechworks.noticue.MainActivity
import dev.premtechworks.noticue.NotiCueApplication
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.reminders.DigestSummarySnapshot
import java.util.concurrent.TimeUnit

/**
 * Local notification poster for Periodic Suppressed Notifications Digest Reminders.
 *
 * - Posts on dedicated channel "digest_reminders" (ignored by NotificationExtractor so NotiCue
 *   never recaptures its own digest summaries).
 * - Enforces Smart Suppression (never posts when totalSuppressedCount == 0).
 * - Tapping opens MainActivity directly to InboxRoute (suppressed/active notifications screen).
 * - Uses a single fixed notification ID so newer summaries replace older ones cleanly.
 */
object DigestNotificationPoster {

    const val CHANNEL_ID = "digest_reminders"
    const val ROUTE_INBOX = "inbox"
    const val DIGEST_NOTIFICATION_ID = 41_000

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.digest_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.digest_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Posts the periodic suppressed notifications summary notification.
     * Returns true if posted, false if suppressed (count == 0) or permission is denied.
     */
    fun postDigestNotification(
        context: Context,
        snapshot: DigestSummarySnapshot,
        customNote: String?,
    ): Boolean {
        if (!DigestReminderLogic.shouldSendDigest(snapshot)) return false
        if (!ReminderNotificationPoster.canPostNotifications(context)) return false
        ensureChannel(context)

        val headline = context.resources.getQuantityString(
            R.plurals.digest_notification_headline,
            snapshot.totalSuppressedCount,
            snapshot.totalSuppressedCount,
        )
        val content = DigestReminderLogic.buildNotificationContent(
            snapshot = snapshot,
            customNote = customNote,
            title = context.getString(R.string.digest_notification_title),
            headline = headline,
            appsPrefix = context.getString(R.string.digest_notification_apps_prefix),
            moreAppsFormatter = { moreCount ->
                context.getString(R.string.digest_notification_more_apps, moreCount)
            },
            notePrefix = context.getString(R.string.reminders_notification_note_prefix),
        )

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderNotificationPoster.EXTRA_OPEN_ROUTE, ROUTE_INBOX)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            DIGEST_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.bigText))
            .setNumber(snapshot.totalSuppressedCount)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(DIGEST_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelDigestNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(DIGEST_NOTIFICATION_ID)
    }
}

/**
 * WorkManager PeriodicWorkRequest scheduler for Summary Digest Reminders.
 * Survives app closure, Doze mode, and device reboots via WorkManager without requiring
 * SCHEDULE_EXACT_ALARM, USE_EXACT_ALARM, or RECEIVE_BOOT_COMPLETED.
 */
object DigestReminderScheduler {

    const val UNIQUE_WORK_NAME = "noticue_digest_summary_reminder"
    const val WORK_TAG = "noticue_digest_summary"

    fun schedule(
        context: Context,
        config: DigestScheduleConfig,
        replaceExisting: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val schedule = DigestReminderLogic.computeWorkSchedule(
            config = config,
            nowMillis = nowMillis,
        )
        val request = PeriodicWorkRequestBuilder<DigestReminderWorker>(
            schedule.repeatIntervalMinutes,
            TimeUnit.MINUTES,
        )
            .setInitialDelay(schedule.initialDelayMillis, TimeUnit.MILLISECONDS)
            .addTag(WORK_TAG)
            .build()

        val policy = if (replaceExisting) {
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            policy,
            request,
        )
    }

    fun cancel(context: Context) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
        workManager.cancelAllWorkByTag(WORK_TAG)
    }
}

/**
 * CoroutineWorker that evaluates Smart Suppression and posts the periodic Digest Summary Reminder.
 * Never logs custom notes, app names, or notification contents (PR-11).
 */
class DigestReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NotiCueApplication ?: return Result.success()
        return try {
            app.container.digestReminderManager.executeScheduledDigest()
            Result.success()
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Digest reminder evaluation failed; retrying")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "DigestReminderWorker"
    }
}
