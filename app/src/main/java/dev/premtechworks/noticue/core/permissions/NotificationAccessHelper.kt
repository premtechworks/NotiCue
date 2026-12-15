package dev.premtechworks.noticue.core.permissions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * Reads real notification-access state and opens system settings screens
 * without guessing grant state or requesting restricted exemptions.
 *
 * Covers: SPEC.md F-04 (AC-04.1..04.3), F-39 (AC-39.1..39.4), F-42 (AC-42.2).
 */
enum class NotificationAccessState {
    UNKNOWN,
    GRANTED,
    MISSING,
}

object NotificationAccessHelper {

    fun checkAccessState(context: Context): NotificationAccessState {
        return try {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            if (enabledPackages.contains(context.packageName)) {
                NotificationAccessState.GRANTED
            } else {
                NotificationAccessState.MISSING
            }
        } catch (_: SecurityException) {
            NotificationAccessState.MISSING
        }
    }

    fun isAndroid13OrHigher(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * Checks whether the user has exempted NotiCue from battery optimization.
     * Requires zero manifest permissions.
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
    }

    fun openNotificationListenerSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafe(context, intent)
    }

    /**
     * Opens NotiCue's system App Info screen so sideloaded users on Android 13+
     * can choose "Allow restricted settings" from the overflow menu.
     */
    fun openAppDetailsSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafe(context, intent)
    }

    /**
     * Opens system battery optimization list without requesting programmatic exemption (SPEC.md F-39).
     */
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafe(context, intent) || openAppDetailsSettings(context)
    }

    private fun startSafe(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
