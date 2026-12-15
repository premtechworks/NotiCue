package dev.premtechworks.noticue.data.preferences

import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.retention.RetentionPolicy

/**
 * Typed local settings model (DESIGN.md §8, SPEC.md F-03, F-08, F-35, F-36, F-42).
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppPalette {
    DEFAULT,
    SLATE,
    MOSS,
    CLAY,
}

data class UserSettings(
    val captureEnabled: Boolean = true,
    val autoDismissEnabled: Boolean = true,
    val autoDismissDays: Int = RetentionPolicy.DEFAULT_AUTO_DISMISS_DAYS,
    val autoDeleteEnabled: Boolean = true,
    val retentionDays: Int = RetentionPolicy.DEFAULT_RETENTION_DAYS,
    val historyLimitEnabled: Boolean = true,
    val historyLimit: Int = RetentionPolicy.DEFAULT_HISTORY_LIMIT,
    val hideGroupChats: Boolean = false,
    val hidePromotions: Boolean = false,
    val hideContent: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val palette: AppPalette = AppPalette.DEFAULT,
    val isAmoledMode: Boolean = false,
    val appLockEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = RetentionPolicy.DEFAULT_LOCK_TIMEOUT_SECONDS,
    val onboardingCompleted: Boolean = false,
    val assistantEnabled: Boolean = true,
    val autoCopyOtp: Boolean = false,
    val digestReminderEnabled: Boolean = false,
    val digestIntervalType: DigestIntervalType = DigestIntervalType.DAILY,
    val digestHour: Int = DigestScheduleConfig.DEFAULT_HOUR,
    val digestMinute: Int = DigestScheduleConfig.DEFAULT_MINUTE,
    val digestWeeklyDayOfWeek: Int = 7,
    val digestCustomIntervalMinutes: Int = DigestScheduleConfig.DEFAULT_CUSTOM_INTERVAL_MINUTES,
    val digestCustomStartAtMillis: Long? = null,
    val digestCustomNoteEncrypted: String? = null,
    val digestLastFiredAtMillis: Long? = null,
    val lastExportAtMillis: Long? = null,
    val lastExportBytes: Long? = null,
)
