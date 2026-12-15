package dev.premtechworks.noticue.service

import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.premtechworks.noticue.NotiCueApplication
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android NotificationListenerService for NotiCue (SPEC.md F-01, F-02, F-05, F-06, F-20).
 *
 * Lifecycle rules:
 * - Capture begins strictly after [onListenerConnected] and halts on [onListenerDisconnected].
 * - Callbacks execute on the main thread and return immediately after enqueueing snapshots.
 * - Uses [cancelNotification] for clearable notifications and [snoozeNotification] (24h, API 26+)
 *   for persistent/ongoing notifications matching suppression rules, including scanning active
 *   persistent notifications on service connect/reconnect.
 * - Never logs notification titles, bodies, or OTP values (PR-11).
 */
class NotiCueListenerService : NotificationListenerService() {

    private val isConnected = AtomicBoolean(false)

    private val pipeline: CapturePipeline
        get() = (application as NotiCueApplication).container.capturePipeline

    private val extractor: NotificationExtractor
        get() = (application as NotiCueApplication).container.notificationExtractor

    private val intentCache: NotificationIntentCache
        get() = (application as NotiCueApplication).container.notificationIntentCache

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected.set(true)

        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                if (!isConnected.get()) return false
                return try {
                    cancelNotification(sbnKey)
                    true
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                if (!isConnected.get() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    return false
                }
                return try {
                    snoozeNotification(sbnKey, durationMillis)
                    true
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
            }

            override fun isStillActive(sbnKey: String): Boolean? {
                if (!isConnected.get()) return null
                return runCatching {
                    activeNotifications?.any { it.key == sbnKey } ?: false
                }.getOrNull()
            }

            override fun activeSnapshots(): List<RawNotificationSnapshot> {
                if (!isConnected.get()) return emptyList()
                return runCatching {
                    activeNotifications?.mapNotNull { activeSbn ->
                        extractor.extractSnapshot(activeSbn)
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }

            override fun snoozedSnapshots(): List<RawNotificationSnapshot> {
                if (!isConnected.get() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    return emptyList()
                }
                return runCatching {
                    snoozedNotifications?.mapNotNull { snoozedSbn ->
                        extractor.extractSnapshot(snoozedSbn)
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }

            override fun isSnoozed(sbnKey: String): Boolean? {
                if (!isConnected.get() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    return null
                }
                return runCatching {
                    snoozedNotifications?.any { it.key == sbnKey } ?: false
                }.getOrNull()
            }
        }
        pipeline.onListenerConnected(suppressor)

        // Warm PendingIntent cache, release any OS-snoozed notifications for apps that are now
        // allowed (or blank-text custom-view widgets), then scan active notifications for
        // currently suppressed apps.
        runCatching {
            activeNotifications?.forEach { activeSbn ->
                val key = activeSbn.key
                val contentIntent = activeSbn.notification?.contentIntent
                if (key != null && contentIntent != null) {
                    intentCache.put(key, contentIntent)
                }
            }
        }
        pipeline.enqueueReleaseSnoozed(targetPackages = null)
        pipeline.enqueueActiveShadeScan(targetPackages = null)
    }

    override fun onListenerDisconnected() {
        isConnected.set(false)
        pipeline.onListenerDisconnected()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!isConnected.get() || sbn == null) return
        val snapshot = extractor.extractSnapshot(sbn) ?: return
        sbn.notification?.contentIntent?.let { contentIntent ->
            intentCache.put(snapshot.sbnKey, contentIntent)
        }
        pipeline.enqueuePosted(snapshot)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?,
        rankingMap: RankingMap?,
        reason: Int,
    ) {
        if (!isConnected.get() || sbn == null) return
        val key = sbn.key ?: return
        pipeline.enqueueRemoved(sbnKey = key, reason = reason)
    }
}
