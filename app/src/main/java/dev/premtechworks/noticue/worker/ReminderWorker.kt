package dev.premtechworks.noticue.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.premtechworks.noticue.MainActivity
import dev.premtechworks.noticue.NotiCueApplication
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.domain.reminders.ReminderItem
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import java.util.concurrent.TimeUnit

/**
 * Local notification poster for NotiCue re-alert reminders (SPEC.md F-31, PR-02, PR-04; DESIGN.md §7.6).
 *
 * - Uses dedicated channel "reminders" (importance default), automatically ignored by
 *   NotificationExtractor so reminder posts never trigger capture loops.
 * - Re-posts the linked notification's title and body under NotiCue's own identity.
 * - Tapping opens MainActivity directly to RemindersRoute (AC-31.2).
 * - Uses deterministic per-reminder notification ID so re-firing replaces any prior alert (AC-31.5).
 */
object ReminderNotificationPoster {

    const val CHANNEL_ID = "reminders"
    const val EXTRA_OPEN_ROUTE = "dev.premtechworks.noticue.extra.OPEN_ROUTE"
    const val ROUTE_REMINDERS = "reminders"

    fun canPostNotifications(context: Context): Boolean {
        val managerCompat = NotificationManagerCompat.from(context)
        if (!managerCompat.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminders_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.reminders_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Posts the re-alert notification for [reminder]. Returns true if posted, false if permission
     * is missing or posting was blocked by the OS.
     */
    fun postReminderNotification(
        context: Context,
        reminder: ReminderItem,
    ): Boolean {
        if (!canPostNotifications(context)) return false
        ensureChannel(context)

        val content = ReminderLogic.buildNotificationContent(
            reminder = reminder,
            fallbackTitle = context.getString(R.string.reminders_title),
            fallbackBody = context.getString(R.string.reminders_notification_fallback_body),
            notePrefix = context.getString(R.string.reminders_notification_note_prefix),
        )
        val notificationId = ReminderLogic.reminderNotificationId(reminder.id)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, ROUTE_REMINDERS)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.bigText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        if (!content.subText.isNullOrBlank()) {
            builder.setSubText(content.subText)
        }

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelReminderNotification(context: Context, reminderId: Long) {
        NotificationManagerCompat.from(context)
            .cancel(ReminderLogic.reminderNotificationId(reminderId))
    }

    fun cancelAllReminderNotifications(context: Context, reminderIds: List<Long>) {
        val manager = NotificationManagerCompat.from(context)
        reminderIds.forEach { id ->
            manager.cancel(ReminderLogic.reminderNotificationId(id))
        }
    }
}

/**
 * Inexact WorkManager scheduler for local reminders (SPEC.md F-31 AC-31.1, AC-31.4; DESIGN.md §7.6).
 * Survives device reboots via WorkManager persistence without declaring RECEIVE_BOOT_COMPLETED or
 * SCHEDULE_EXACT_ALARM (SPEC.md §5.2).
 */
object ReminderScheduler {

    const val REMINDER_WORK_TAG = "noticue_reminder_delivery"
    const val KEY_REMINDER_ID = "reminder_id"

    fun uniqueWorkName(reminderId: Long): String = "noticue_reminder_$reminderId"

    fun scheduleReminder(
        context: Context,
        reminderId: Long,
        dueAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val delayMillis = ReminderLogic.computeInitialDelayMillis(
            dueAtMillis = dueAtMillis,
            nowMillis = nowMillis,
        )
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_REMINDER_ID to reminderId))
            .addTag(REMINDER_WORK_TAG)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(reminderId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelReminder(context: Context, reminderId: Long) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(reminderId))
    }

    fun cancelAllReminders(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelAllWorkByTag(REMINDER_WORK_TAG)
    }
}

/**
 * CoroutineWorker that delivers one scheduled re-alert reminder (SPEC.md F-31; DESIGN.md §7.6).
 * Never logs reminder titles, notes, or linked notification content (PR-11).
 */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val reminderId = inputData.getLong(ReminderScheduler.KEY_REMINDER_ID, -1L)
        if (reminderId <= 0L) return Result.success()

        val app = applicationContext as? NotiCueApplication ?: return Result.success()
        return try {
            app.container.reminderRepository.executeScheduledReminder(reminderId)
            Result.success()
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Reminder delivery failed; retrying")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ReminderWorker"
    }
}
