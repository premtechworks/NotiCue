package dev.premtechworks.noticue.core.apps

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.service.NotificationIntentCache

enum class NotificationLaunchResult {
    LAUNCHED_DEEP_LINK,
    LAUNCHED_APP_FALLBACK,
    UNAVAILABLE,
}

/**
 * Launches a notification's original [PendingIntent] deep-link when cached and still valid,
 * falling back to opening the source app's launcher activity when the PendingIntent has expired
 * or was cleared across process restarts.
 *
 * Compatible with Android 8 (API 26) through Android 16 (API 36), including Android 14+ BAL opt-in.
 */
object NotificationLauncher {

    fun launch(
        context: Context,
        item: NotificationItem,
        intentCache: NotificationIntentCache,
    ): NotificationLaunchResult {
        val pendingIntent = intentCache.get(item.sbnKey)
        if (pendingIntent != null) {
            if (trySendPendingIntent(context, pendingIntent)) {
                return NotificationLaunchResult.LAUNCHED_DEEP_LINK
            } else {
                // Evict stale or cancelled PendingIntent before falling back.
                intentCache.remove(item.sbnKey)
            }
        }

        val launchIntent = runCatching {
            context.packageManager.getLaunchIntentForPackage(item.packageName)
        }.getOrNull()

        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (launched) {
                return NotificationLaunchResult.LAUNCHED_APP_FALLBACK
            }
        }

        return NotificationLaunchResult.UNAVAILABLE
    }

    private fun trySendPendingIntent(
        context: Context,
        pendingIntent: PendingIntent,
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= 36) {
                    options.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    options.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                }
                pendingIntent.send(
                    context,
                    0,
                    null,
                    null,
                    null,
                    null,
                    options.toBundle(),
                )
            } else {
                pendingIntent.send()
            }
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
