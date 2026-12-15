package dev.premtechworks.noticue.feature.debug

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.R
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug-only helper that posts synthetic notifications from NotiCue on a dedicated channel
 * so the NotificationListenerService + Room + AES-GCM pipeline can be tested in an emulator.
 *
 * Strictly inert in release builds ([BuildConfig.DEBUG] guard).
 */
object DebugNotificationPoster {

    const val DEBUG_CHANNEL_ID = "noticue_debug_test_channel"
    private const val UPDATEABLE_NOTIFICATION_ID = 90_001
    private const val ONGOING_NOTIFICATION_ID = 90_002
    private val nextNotificationId = AtomicInteger(90_100)
    private val updateCounter = AtomicInteger(0)

    fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannel(context: Context) {
        if (!BuildConfig.DEBUG) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            DEBUG_CHANNEL_ID,
            context.getString(R.string.debug_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.debug_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun postStandard(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("Calendar reminder #$id")
                .setContentText("Project architecture review starts in 15 minutes in Room B.")
                .setCategory(NotificationCompat.CATEGORY_EVENT),
        )
    }

    fun postOrUpdateSameKey(context: Context): Boolean {
        val revision = updateCounter.incrementAndGet()
        return post(
            context = context,
            id = UPDATEABLE_NOTIFICATION_ID,
            builder = baseBuilder(context)
                .setContentTitle("Order tracking update (rev $revision)")
                .setContentText("Package status changed to checkpoint #$revision. Same key updates in place.")
                .setCategory(NotificationCompat.CATEGORY_STATUS),
        )
    }

    fun postStacked(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("Inbox digest")
                .setContentText("You have 5 unread messages waiting from your workspace.")
                .setNumber(5)
                .setCategory(NotificationCompat.CATEGORY_EMAIL),
        )
    }

    fun postPromotional(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("Weekend Flash Sale — 40% Off")
                .setContentText("Limited time offer: use promo code SAVE40 before midnight for free shipping.")
                .setCategory(NotificationCompat.CATEGORY_PROMO),
        )
    }

    fun postGroupChat(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        val me = Person.Builder().setName("You").build()
        val alice = Person.Builder().setName("Asha").build()
        val bob = Person.Builder().setName("Devon").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Weekend Hiking Group")
            .setGroupConversation(true)
            .addMessage("Are we still meeting at 7 AM?", System.currentTimeMillis() - 60_000, alice)
            .addMessage("Yes, trailhead parking lot B!", System.currentTimeMillis(), bob)

        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE),
        )
    }

    fun postOtp(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("Security verification")
                .setContentText("Your one-time verification code is 482913. Valid for 5 minutes.")
                .setCategory(NotificationCompat.CATEGORY_MESSAGE),
        )
    }

    fun postPayment(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("Card debit alert")
                .setContentText("$42.50 spent at Metro Coffee using card ending 1042.")
                .setCategory(NotificationCompat.CATEGORY_STATUS),
        )
    }

    fun postOngoing(context: Context): Boolean {
        return post(
            context = context,
            id = ONGOING_NOTIFICATION_ID,
            builder = baseBuilder(context)
                .setContentTitle("Podcast playback")
                .setContentText("Playing Episode 42 — Ongoing alerts from suppressed apps are snoozed for 24h.")
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT),
        )
    }

    fun postEmptyText(context: Context): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle("")
                .setContentText(""),
        )
    }

    fun postCustom(context: Context, title: String, body: String): Boolean {
        val id = nextNotificationId.incrementAndGet()
        return post(
            context = context,
            id = id,
            builder = baseBuilder(context)
                .setContentTitle(title.ifBlank { null })
                .setContentText(body.ifBlank { null }),
        )
    }

    fun cancelAllDebugNotifications(context: Context) {
        if (!BuildConfig.DEBUG) return
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun baseBuilder(context: Context): NotificationCompat.Builder {
        ensureChannel(context)
        return NotificationCompat.Builder(context, DEBUG_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setDefaults(Notification.DEFAULT_ALL)
    }

    private fun post(
        context: Context,
        id: Int,
        builder: NotificationCompat.Builder,
    ): Boolean {
        if (!BuildConfig.DEBUG) return false
        if (!hasPostNotificationPermission(context)) return false
        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
