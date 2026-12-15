package dev.premtechworks.noticue.service

import android.app.PendingIntent
import android.util.LruCache

/**
 * Bounded in-memory cache mapping active/recent StatusBarNotification keys to their live
 * [PendingIntent] content actions so tapping a notification in NotiCue can open the
 * notification's intended deep-link.
 *
 * Privacy (SPEC.md PR-02, PR-09, PR-10): Never persisted to disk and cleared on full reset.
 */
class NotificationIntentCache(
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val cache = LruCache<String, PendingIntent>(maxEntries)

    fun put(sbnKey: String, pendingIntent: PendingIntent) {
        synchronized(this) {
            cache.put(sbnKey, pendingIntent)
        }
    }

    fun get(sbnKey: String): PendingIntent? = synchronized(this) {
        cache.get(sbnKey)
    }

    fun remove(sbnKey: String) {
        synchronized(this) {
            cache.remove(sbnKey)
        }
    }

    fun clear() {
        synchronized(this) {
            cache.evictAll()
        }
    }

    companion object {
        private const val DEFAULT_MAX_ENTRIES = 250
    }
}
