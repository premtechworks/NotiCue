package dev.premtechworks.noticue.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.retention.RetentionPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "noticue_settings"
)

/**
 * Single source of truth for local user preferences (DESIGN.md §8, SPEC.md F-03, F-08, F-10, F-35, F-36, F-42).
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val CAPTURE_ENABLED = booleanPreferencesKey("capture_enabled")
        val AUTO_DISMISS_ENABLED = booleanPreferencesKey("auto_dismiss_enabled")
        val AUTO_DISMISS_DAYS = intPreferencesKey("auto_dismiss_days")
        val AUTO_DELETE_ENABLED = booleanPreferencesKey("auto_delete_enabled")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val HISTORY_LIMIT_ENABLED = booleanPreferencesKey("history_limit_enabled")
        val HISTORY_LIMIT = intPreferencesKey("history_limit")
        val HIDE_GROUP_CHATS = booleanPreferencesKey("hide_group_chats")
        val HIDE_PROMOTIONS = booleanPreferencesKey("hide_promotions")
        val HIDE_CONTENT = booleanPreferencesKey("hide_content")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val PALETTE = stringPreferencesKey("palette")
        val IS_AMOLED_MODE = booleanPreferencesKey("is_amoled_mode")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val LOCK_TIMEOUT_SECONDS = intPreferencesKey("lock_timeout_seconds")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ASSISTANT_ENABLED = booleanPreferencesKey("assistant_enabled")
        val AUTO_COPY_OTP = booleanPreferencesKey("auto_copy_otp")
        val DIGEST_REMINDER_ENABLED = booleanPreferencesKey("digest_reminder_enabled")
        val DIGEST_INTERVAL_TYPE = stringPreferencesKey("digest_interval_type")
        val DIGEST_HOUR = intPreferencesKey("digest_hour")
        val DIGEST_MINUTE = intPreferencesKey("digest_minute")
        val DIGEST_WEEKLY_DAY = intPreferencesKey("digest_weekly_day")
        val DIGEST_CUSTOM_MINUTES = intPreferencesKey("digest_custom_minutes")
        val DIGEST_CUSTOM_START_AT = longPreferencesKey("digest_custom_start_at")
        val DIGEST_CUSTOM_NOTE_ENC = stringPreferencesKey("digest_custom_note_enc")
        val DIGEST_LAST_FIRED_AT = longPreferencesKey("digest_last_fired_at")
        val LAST_EXPORT_AT = longPreferencesKey("last_export_at")
        val LAST_EXPORT_BYTES = longPreferencesKey("last_export_bytes")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            UserSettings(
                captureEnabled = prefs[Keys.CAPTURE_ENABLED] ?: true,
                autoDismissEnabled = prefs[Keys.AUTO_DISMISS_ENABLED] ?: true,
                autoDismissDays = (prefs[Keys.AUTO_DISMISS_DAYS] ?: RetentionPolicy.DEFAULT_AUTO_DISMISS_DAYS)
                    .coerceAtLeast(1),
                autoDeleteEnabled = prefs[Keys.AUTO_DELETE_ENABLED] ?: true,
                retentionDays = (prefs[Keys.RETENTION_DAYS] ?: RetentionPolicy.DEFAULT_RETENTION_DAYS)
                    .coerceAtLeast(1),
                historyLimitEnabled = prefs[Keys.HISTORY_LIMIT_ENABLED] ?: true,
                historyLimit = (prefs[Keys.HISTORY_LIMIT] ?: RetentionPolicy.DEFAULT_HISTORY_LIMIT)
                    .coerceAtLeast(100),
                hideGroupChats = prefs[Keys.HIDE_GROUP_CHATS] ?: false,
                hidePromotions = prefs[Keys.HIDE_PROMOTIONS] ?: false,
                hideContent = prefs[Keys.HIDE_CONTENT] ?: false,
                themeMode = prefs[Keys.THEME_MODE]
                    ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
                palette = prefs[Keys.PALETTE]
                    ?.let { runCatching { AppPalette.valueOf(it) }.getOrNull() }
                    ?: AppPalette.DEFAULT,
                isAmoledMode = prefs[Keys.IS_AMOLED_MODE] ?: false,
                appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
                lockTimeoutSeconds = (prefs[Keys.LOCK_TIMEOUT_SECONDS] ?: RetentionPolicy.DEFAULT_LOCK_TIMEOUT_SECONDS)
                    .coerceAtLeast(10),
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                assistantEnabled = prefs[Keys.ASSISTANT_ENABLED] ?: true,
                autoCopyOtp = prefs[Keys.AUTO_COPY_OTP] ?: false,
                digestReminderEnabled = prefs[Keys.DIGEST_REMINDER_ENABLED] ?: false,
                digestIntervalType = prefs[Keys.DIGEST_INTERVAL_TYPE]
                    ?.let { runCatching { DigestIntervalType.valueOf(it) }.getOrNull() }
                    ?: DigestIntervalType.DAILY,
                digestHour = (prefs[Keys.DIGEST_HOUR] ?: DigestScheduleConfig.DEFAULT_HOUR)
                    .coerceIn(0, 23),
                digestMinute = (prefs[Keys.DIGEST_MINUTE] ?: DigestScheduleConfig.DEFAULT_MINUTE)
                    .coerceIn(0, 59),
                digestWeeklyDayOfWeek = (prefs[Keys.DIGEST_WEEKLY_DAY] ?: 7).coerceIn(1, 7),
                digestCustomIntervalMinutes = (prefs[Keys.DIGEST_CUSTOM_MINUTES]
                    ?: DigestScheduleConfig.DEFAULT_CUSTOM_INTERVAL_MINUTES)
                    .coerceIn(
                        DigestReminderLogic.MIN_CUSTOM_INTERVAL_MINUTES,
                        DigestReminderLogic.MAX_CUSTOM_INTERVAL_MINUTES,
                    ),
                digestCustomStartAtMillis = prefs[Keys.DIGEST_CUSTOM_START_AT],
                digestCustomNoteEncrypted = prefs[Keys.DIGEST_CUSTOM_NOTE_ENC],
                digestLastFiredAtMillis = prefs[Keys.DIGEST_LAST_FIRED_AT],
                lastExportAtMillis = prefs[Keys.LAST_EXPORT_AT],
                lastExportBytes = prefs[Keys.LAST_EXPORT_BYTES],
            )
        }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setCaptureEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.CAPTURE_ENABLED] = enabled }
    }

    suspend fun setAutoDismissEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_DISMISS_ENABLED] = enabled }
    }

    suspend fun setAutoDismissDays(days: Int) {
        context.settingsDataStore.edit { it[Keys.AUTO_DISMISS_DAYS] = days.coerceAtLeast(1) }
    }

    suspend fun setAutoDeleteEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_DELETE_ENABLED] = enabled }
    }

    suspend fun setRetentionDays(days: Int) {
        context.settingsDataStore.edit { it[Keys.RETENTION_DAYS] = days.coerceAtLeast(1) }
    }

    suspend fun setHistoryLimitEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HISTORY_LIMIT_ENABLED] = enabled }
    }

    suspend fun setHistoryLimit(limit: Int) {
        context.settingsDataStore.edit { it[Keys.HISTORY_LIMIT] = limit.coerceAtLeast(100) }
    }

    suspend fun setHideGroupChats(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_GROUP_CHATS] = enabled }
    }

    suspend fun setHidePromotions(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_PROMOTIONS] = enabled }
    }

    suspend fun setHideContent(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_CONTENT] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setPalette(palette: AppPalette) {
        context.settingsDataStore.edit { it[Keys.PALETTE] = palette.name }
    }

    suspend fun setAmoledMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.IS_AMOLED_MODE] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setAssistantEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ASSISTANT_ENABLED] = enabled }
    }

    suspend fun setAutoCopyOtp(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_COPY_OTP] = enabled }
    }

    suspend fun setDigestReminderEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DIGEST_REMINDER_ENABLED] = enabled }
    }

    suspend fun setDigestIntervalType(type: DigestIntervalType) {
        context.settingsDataStore.edit { it[Keys.DIGEST_INTERVAL_TYPE] = type.name }
    }

    suspend fun setDigestTimeOfDay(hour: Int, minute: Int) {
        context.settingsDataStore.edit {
            it[Keys.DIGEST_HOUR] = hour.coerceIn(0, 23)
            it[Keys.DIGEST_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setDigestWeeklyDay(dayOfWeekIso: Int) {
        context.settingsDataStore.edit {
            it[Keys.DIGEST_WEEKLY_DAY] = dayOfWeekIso.coerceIn(1, 7)
        }
    }

    suspend fun setDigestCustomSchedule(intervalMinutes: Int, startAtMillis: Long?) {
        val clamped = intervalMinutes.coerceIn(
            DigestReminderLogic.MIN_CUSTOM_INTERVAL_MINUTES,
            DigestReminderLogic.MAX_CUSTOM_INTERVAL_MINUTES,
        )
        context.settingsDataStore.edit {
            it[Keys.DIGEST_INTERVAL_TYPE] = DigestIntervalType.CUSTOM.name
            it[Keys.DIGEST_CUSTOM_MINUTES] = clamped
            if (startAtMillis != null) {
                it[Keys.DIGEST_CUSTOM_START_AT] = startAtMillis
            } else {
                it.remove(Keys.DIGEST_CUSTOM_START_AT)
            }
        }
    }

    suspend fun setDigestCustomNoteEncrypted(encryptedNote: String?) {
        context.settingsDataStore.edit {
            if (encryptedNote.isNullOrBlank()) {
                it.remove(Keys.DIGEST_CUSTOM_NOTE_ENC)
            } else {
                it[Keys.DIGEST_CUSTOM_NOTE_ENC] = encryptedNote
            }
        }
    }

    /**
     * Atomically persists all Periodic Summary schedule settings from the configuration screen.
     */
    suspend fun saveDigestSchedule(
        intervalType: DigestIntervalType,
        dailyHour: Int,
        dailyMinute: Int,
        weeklyDayOfWeek: Int,
        customIntervalMinutes: Int,
        startAtMillis: Long?,
        encryptedNote: String?,
    ) {
        val clampedCustom = customIntervalMinutes.coerceIn(
            DigestReminderLogic.MIN_CUSTOM_INTERVAL_MINUTES,
            DigestReminderLogic.MAX_CUSTOM_INTERVAL_MINUTES,
        )
        context.settingsDataStore.edit {
            it[Keys.DIGEST_INTERVAL_TYPE] = intervalType.name
            it[Keys.DIGEST_HOUR] = dailyHour.coerceIn(0, 23)
            it[Keys.DIGEST_MINUTE] = dailyMinute.coerceIn(0, 59)
            it[Keys.DIGEST_WEEKLY_DAY] = weeklyDayOfWeek.coerceIn(1, 7)
            it[Keys.DIGEST_CUSTOM_MINUTES] = clampedCustom
            if (startAtMillis != null) {
                it[Keys.DIGEST_CUSTOM_START_AT] = startAtMillis
            } else {
                it.remove(Keys.DIGEST_CUSTOM_START_AT)
            }
            if (encryptedNote.isNullOrBlank()) {
                it.remove(Keys.DIGEST_CUSTOM_NOTE_ENC)
            } else {
                it[Keys.DIGEST_CUSTOM_NOTE_ENC] = encryptedNote
            }
        }
    }

    suspend fun setDigestLastFiredAt(firedAtMillis: Long) {
        context.settingsDataStore.edit { it[Keys.DIGEST_LAST_FIRED_AT] = firedAtMillis }
    }

    suspend fun setLastExportMetadata(exportedAtMillis: Long, bytes: Long) {
        context.settingsDataStore.edit {
            it[Keys.LAST_EXPORT_AT] = exportedAtMillis
            it[Keys.LAST_EXPORT_BYTES] = bytes.coerceAtLeast(0L)
        }
    }

    /**
     * Atomically applies portable settings restored from an encrypted backup (SPEC.md F-37).
     * Intentionally preserves local-device onboardingCompleted, appLockEnabled, and export readouts.
     */
    suspend fun applyRestoredSettings(
        captureEnabled: Boolean,
        autoDismissEnabled: Boolean,
        autoDismissDays: Int,
        autoDeleteEnabled: Boolean,
        retentionDays: Int,
        historyLimitEnabled: Boolean,
        historyLimit: Int,
        hideGroupChats: Boolean,
        hidePromotions: Boolean,
        hideContent: Boolean,
        themeMode: ThemeMode,
        dynamicColor: Boolean,
        palette: AppPalette,
        isAmoledMode: Boolean = false,
        assistantEnabled: Boolean,
        autoCopyOtp: Boolean,
        digestReminderEnabled: Boolean,
        digestIntervalType: DigestIntervalType,
        digestHour: Int,
        digestMinute: Int,
        digestWeeklyDayOfWeek: Int,
        digestCustomIntervalMinutes: Int,
        digestCustomStartAtMillis: Long?,
        digestCustomNoteEncrypted: String?,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.CAPTURE_ENABLED] = captureEnabled
            prefs[Keys.AUTO_DISMISS_ENABLED] = autoDismissEnabled
            prefs[Keys.AUTO_DISMISS_DAYS] = autoDismissDays.coerceAtLeast(1)
            prefs[Keys.AUTO_DELETE_ENABLED] = autoDeleteEnabled
            prefs[Keys.RETENTION_DAYS] = retentionDays.coerceAtLeast(1)
            prefs[Keys.HISTORY_LIMIT_ENABLED] = historyLimitEnabled
            prefs[Keys.HISTORY_LIMIT] = historyLimit.coerceAtLeast(100)
            prefs[Keys.HIDE_GROUP_CHATS] = hideGroupChats
            prefs[Keys.HIDE_PROMOTIONS] = hidePromotions
            prefs[Keys.HIDE_CONTENT] = hideContent
            prefs[Keys.THEME_MODE] = themeMode.name
            prefs[Keys.DYNAMIC_COLOR] = dynamicColor
            prefs[Keys.PALETTE] = palette.name
            prefs[Keys.IS_AMOLED_MODE] = isAmoledMode
            prefs[Keys.ASSISTANT_ENABLED] = assistantEnabled
            prefs[Keys.AUTO_COPY_OTP] = autoCopyOtp
            prefs[Keys.DIGEST_REMINDER_ENABLED] = digestReminderEnabled
            prefs[Keys.DIGEST_INTERVAL_TYPE] = digestIntervalType.name
            prefs[Keys.DIGEST_HOUR] = digestHour.coerceIn(0, 23)
            prefs[Keys.DIGEST_MINUTE] = digestMinute.coerceIn(0, 59)
            prefs[Keys.DIGEST_WEEKLY_DAY] = digestWeeklyDayOfWeek.coerceIn(1, 7)
            prefs[Keys.DIGEST_CUSTOM_MINUTES] = digestCustomIntervalMinutes.coerceIn(
                DigestReminderLogic.MIN_CUSTOM_INTERVAL_MINUTES,
                DigestReminderLogic.MAX_CUSTOM_INTERVAL_MINUTES,
            )
            if (digestCustomStartAtMillis != null) {
                prefs[Keys.DIGEST_CUSTOM_START_AT] = digestCustomStartAtMillis
            } else {
                prefs.remove(Keys.DIGEST_CUSTOM_START_AT)
            }
            if (digestCustomNoteEncrypted.isNullOrBlank()) {
                prefs.remove(Keys.DIGEST_CUSTOM_NOTE_ENC)
            } else {
                prefs[Keys.DIGEST_CUSTOM_NOTE_ENC] = digestCustomNoteEncrypted
            }
        }
    }

    /**
     * Clears every persisted preference back to first-run defaults (SPEC.md F-10).
     */
    suspend fun clearAll() {
        context.settingsDataStore.edit { it.clear() }
    }
}
