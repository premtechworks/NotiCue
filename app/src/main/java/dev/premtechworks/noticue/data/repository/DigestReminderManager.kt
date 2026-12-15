package dev.premtechworks.noticue.data.repository

import android.content.Context
import dev.premtechworks.noticue.core.crypto.FieldCipher
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.data.db.SuppressedAppCountRow
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.domain.reminders.DigestAppCount
import dev.premtechworks.noticue.domain.reminders.DigestCustomValidation
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.reminders.DigestSummarySnapshot
import dev.premtechworks.noticue.worker.DigestNotificationPoster
import dev.premtechworks.noticue.worker.DigestReminderScheduler
import dev.premtechworks.noticue.worker.ReminderNotificationPoster
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

sealed interface DigestTestOutcome {
    data class Sent(val suppressedCount: Int) : DigestTestOutcome
    data object SkippedEmpty : DigestTestOutcome
    data object PermissionDenied : DigestTestOutcome
}

/**
 * Single coordinator for Periodic Suppressed Notifications Digest Reminders:
 * - Persists schedule settings in DataStore and encrypts the optional custom note via FieldCipher.
 * - Schedules / cancels WorkManager PeriodicWorkRequest cleanly.
 * - Queries count-only active suppressed activity in SQLite (zero notification-body decryption).
 * - Enforces Smart Suppression (never fires when suppressed count == 0).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DigestReminderManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val databaseManager: ResettableDatabaseManager,
    private val fieldCipher: FieldCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val managerScope: CoroutineScope = CoroutineScope(SupervisorJob() + cryptoDispatcher),
) {
    private val appContext = context.applicationContext

    val digestConfigState: StateFlow<DigestScheduleConfig> = settingsRepository.settingsFlow
        .map { settings -> toConfig(settings) }
        .flowOn(cryptoDispatcher)
        .catch { emit(DigestScheduleConfig()) }
        .stateIn(
            scope = managerScope,
            started = SharingStarted.Eagerly,
            initialValue = DigestScheduleConfig(),
        )

    val activeSuppressedSummaryState: StateFlow<DigestSummarySnapshot> = databaseManager.databaseFlow
        .flatMapLatest { db ->
            if (db == null) {
                flowOf(DigestSummarySnapshot(totalSuppressedCount = 0, topApps = emptyList()))
            } else {
                db.notificationDao().observeActiveSuppressedSummary()
                    .map { rows -> rows.toSnapshot() }
                    .catch { emit(DigestSummarySnapshot(totalSuppressedCount = 0, topApps = emptyList())) }
            }
        }
        .stateIn(
            scope = managerScope,
            started = SharingStarted.Eagerly,
            initialValue = DigestSummarySnapshot(totalSuppressedCount = 0, topApps = emptyList()),
        )

    suspend fun setEnabled(enabled: Boolean): DigestScheduleConfig = withContext(ioDispatcher) {
        settingsRepository.setDigestReminderEnabled(enabled)
        val config = currentConfig()
        if (enabled) {
            DigestReminderScheduler.schedule(
                context = appContext,
                config = config,
                replaceExisting = true,
            )
        } else {
            DigestReminderScheduler.cancel(appContext)
            DigestNotificationPoster.cancelDigestNotification(appContext)
        }
        config
    }

    suspend fun setIntervalType(intervalType: DigestIntervalType): DigestScheduleConfig =
        withContext(ioDispatcher) {
            settingsRepository.setDigestIntervalType(intervalType)
            val config = currentConfig()
            if (config.enabled) {
                DigestReminderScheduler.schedule(
                    context = appContext,
                    config = config,
                    replaceExisting = true,
                )
            }
            config
        }

    suspend fun setTimeOfDay(hour: Int, minute: Int): DigestScheduleConfig =
        withContext(ioDispatcher) {
            settingsRepository.setDigestTimeOfDay(hour, minute)
            val config = currentConfig()
            if (config.enabled) {
                DigestReminderScheduler.schedule(
                    context = appContext,
                    config = config,
                    replaceExisting = true,
                )
            }
            config
        }

    suspend fun setWeeklyDay(dayOfWeekIso: Int): DigestScheduleConfig =
        withContext(ioDispatcher) {
            settingsRepository.setDigestWeeklyDay(dayOfWeekIso)
            val config = currentConfig()
            if (config.enabled) {
                DigestReminderScheduler.schedule(
                    context = appContext,
                    config = config,
                    replaceExisting = true,
                )
            }
            config
        }

    suspend fun applyCustomSchedule(
        days: Int,
        hours: Int,
        minutes: Int,
        startAtMillis: Long?,
    ): DigestCustomValidation = withContext(ioDispatcher) {
        val validation = DigestReminderLogic.validateCustomInterval(days, hours, minutes)
        if (validation !is DigestCustomValidation.Valid) {
            return@withContext validation
        }
        settingsRepository.setDigestCustomSchedule(
            intervalMinutes = validation.totalMinutes,
            startAtMillis = startAtMillis,
        )
        val config = currentConfig()
        if (config.enabled) {
            DigestReminderScheduler.schedule(
                context = appContext,
                config = config,
                replaceExisting = true,
            )
        }
        validation
    }

    suspend fun saveCustomNote(note: String) = withContext(ioDispatcher) {
        val trimmed = note.trim().take(DigestReminderLogic.MAX_CUSTOM_NOTE_CHARS)
        val encrypted = if (trimmed.isEmpty()) {
            null
        } else {
            fieldCipher.encrypt(trimmed)
        }
        settingsRepository.setDigestCustomNoteEncrypted(encrypted)
    }

    /**
     * Atomically validates (when Custom), encrypts the optional summary message, persists all
     * Periodic Summary configuration fields, and updates the WorkManager periodic schedule.
     */
    suspend fun saveSchedule(
        intervalType: DigestIntervalType,
        dailyHour: Int,
        dailyMinute: Int,
        weeklyDayOfWeek: Int,
        customDays: Int,
        customHours: Int,
        customMinutes: Int,
        startAtMillis: Long?,
        summaryMessage: String,
    ): DigestCustomValidation = withContext(ioDispatcher) {
        val resolvedCustomMinutes = if (intervalType == DigestIntervalType.CUSTOM) {
            val validation = DigestReminderLogic.validateCustomInterval(
                days = customDays,
                hours = customHours,
                minutes = customMinutes,
            )
            if (validation !is DigestCustomValidation.Valid) {
                return@withContext validation
            }
            validation.totalMinutes
        } else {
            currentConfig().customIntervalMinutes
        }

        val trimmedNote = summaryMessage.trim().take(DigestReminderLogic.MAX_CUSTOM_NOTE_CHARS)
        val encryptedNote = if (trimmedNote.isEmpty()) {
            null
        } else {
            fieldCipher.encrypt(trimmedNote)
        }

        settingsRepository.saveDigestSchedule(
            intervalType = intervalType,
            dailyHour = dailyHour,
            dailyMinute = dailyMinute,
            weeklyDayOfWeek = weeklyDayOfWeek,
            customIntervalMinutes = resolvedCustomMinutes,
            startAtMillis = startAtMillis,
            encryptedNote = encryptedNote,
        )

        val config = currentConfig()
        if (config.enabled) {
            DigestReminderScheduler.schedule(
                context = appContext,
                config = config,
                replaceExisting = true,
            )
        }
        DigestCustomValidation.Valid(resolvedCustomMinutes)
    }

    /**
     * Ensures the periodic WorkManager job stays registered after app startup/resume without
     * resetting an already-scheduled timer.
     */
    suspend fun ensureScheduledIfEnabled() = withContext(ioDispatcher) {
        val config = currentConfig()
        if (config.enabled) {
            DigestReminderScheduler.schedule(
                context = appContext,
                config = config,
                replaceExisting = false,
            )
        } else {
            DigestReminderScheduler.cancel(appContext)
        }
    }

    /**
     * Invoked by [dev.premtechworks.noticue.worker.DigestReminderWorker] on each periodic tick.
     * Applies Smart Suppression: never posts when active suppressed count is 0.
     */
    suspend fun executeScheduledDigest(
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = withContext(ioDispatcher) {
        val config = currentConfig()
        if (!config.enabled) return@withContext false

        val snapshot = queryActiveSuppressedSnapshot()
        if (!DigestReminderLogic.shouldSendDigest(snapshot)) {
            return@withContext false
        }

        val posted = DigestNotificationPoster.postDigestNotification(
            context = appContext,
            snapshot = snapshot,
            customNote = config.customNote,
        )
        if (posted) {
            settingsRepository.setDigestLastFiredAt(nowMillis)
        }
        posted
    }

    /**
     * Triggered explicitly by the user from Reminder Settings to test digest delivery &
     * Smart Suppression immediately.
     */
    suspend fun sendTestDigestNow(
        nowMillis: Long = System.currentTimeMillis(),
    ): DigestTestOutcome = withContext(ioDispatcher) {
        if (!ReminderNotificationPoster.canPostNotifications(appContext)) {
            return@withContext DigestTestOutcome.PermissionDenied
        }
        val snapshot = queryActiveSuppressedSnapshot()
        if (!DigestReminderLogic.shouldSendDigest(snapshot)) {
            return@withContext DigestTestOutcome.SkippedEmpty
        }
        val config = currentConfig()
        val posted = DigestNotificationPoster.postDigestNotification(
            context = appContext,
            snapshot = snapshot,
            customNote = config.customNote,
        )
        if (posted) {
            settingsRepository.setDigestLastFiredAt(nowMillis)
            DigestTestOutcome.Sent(snapshot.totalSuppressedCount)
        } else {
            DigestTestOutcome.PermissionDenied
        }
    }

    fun cancelAllWorkAndNotifications() {
        DigestReminderScheduler.cancel(appContext)
        DigestNotificationPoster.cancelDigestNotification(appContext)
    }

    private suspend fun queryActiveSuppressedSnapshot(): DigestSummarySnapshot {
        val db = databaseManager.currentOrNull() ?: return DigestSummarySnapshot(0, emptyList())
        return runCatching {
            db.notificationDao().findActiveSuppressedSummary().toSnapshot()
        }.getOrElse {
            NotiCueLog.w(TAG, "Failed to query active suppressed summary")
            DigestSummarySnapshot(0, emptyList())
        }
    }

    private suspend fun currentConfig(): DigestScheduleConfig {
        return toConfig(settingsRepository.settingsFlow.first())
    }

    private fun toConfig(settings: UserSettings): DigestScheduleConfig {
        val note = settings.digestCustomNoteEncrypted?.let { cipher ->
            runCatching { fieldCipher.decrypt(cipher) }.getOrNull()
        }.orEmpty()
        return DigestScheduleConfig(
            enabled = settings.digestReminderEnabled,
            intervalType = settings.digestIntervalType,
            dailyHour = settings.digestHour,
            dailyMinute = settings.digestMinute,
            weeklyDayOfWeek = settings.digestWeeklyDayOfWeek,
            customIntervalMinutes = settings.digestCustomIntervalMinutes,
            customStartAtMillis = settings.digestCustomStartAtMillis,
            customNote = note,
            lastFiredAtMillis = settings.digestLastFiredAtMillis,
        )
    }

    private fun List<SuppressedAppCountRow>.toSnapshot(): DigestSummarySnapshot {
        val apps = map { row ->
            DigestAppCount(
                packageName = row.packageName,
                appLabel = row.appLabel,
                count = row.activeSuppressedCount,
            )
        }
        val total = apps.sumOf { it.count }
        return DigestSummarySnapshot(
            totalSuppressedCount = total,
            topApps = apps,
        )
    }

    companion object {
        private const val TAG = "DigestReminderMgr"
    }
}
