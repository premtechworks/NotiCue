package dev.premtechworks.noticue.core.di

import android.content.Context
import dev.premtechworks.noticue.core.apps.InstalledAppsProvider
import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.core.crypto.AndroidKeystoreKeyProvider
import dev.premtechworks.noticue.core.crypto.EnvelopeFieldCipher
import dev.premtechworks.noticue.core.crypto.FieldCipher
import dev.premtechworks.noticue.core.crypto.FileWrappedDekStorage
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.domain.rules.RuleEngine
import dev.premtechworks.noticue.domain.rules.RuleKeywordCatalog
import dev.premtechworks.noticue.service.CapturePipeline
import dev.premtechworks.noticue.service.NotificationExtractor
import dev.premtechworks.noticue.service.NotificationIntentCache
import dev.premtechworks.noticue.worker.RetentionScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight manual dependency container (owner decision: constructor injection, no Hilt for v1).
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
    }

    val keystoreKeyProvider: AndroidKeystoreKeyProvider by lazy {
        AndroidKeystoreKeyProvider()
    }

    val fieldCipher: FieldCipher by lazy {
        EnvelopeFieldCipher(
            kekProvider = { keystoreKeyProvider.getOrCreateSecretKey() },
            wrappedDekStorage = FileWrappedDekStorage(appContext.noBackupFilesDir),
            onResetKek = { keystoreKeyProvider.deleteKey() },
        )
    }

    val databaseManager: ResettableDatabaseManager by lazy {
        ResettableDatabaseManager(appContext)
    }

    val notificationRepository: NotificationRepository by lazy {
        NotificationRepository(
            databaseManager = databaseManager,
            fieldCipher = fieldCipher,
            onNotificationsDeleted = { reminderRepository.cancelOrphanedPendingReminders() },
        )
    }

    val groupRepository: dev.premtechworks.noticue.data.repository.GroupRepository by lazy {
        dev.premtechworks.noticue.data.repository.GroupRepository(
            databaseManager = databaseManager,
            onNotificationsDeleted = { reminderRepository.cancelOrphanedPendingReminders() },
        )
    }

    val reminderRepository: dev.premtechworks.noticue.data.repository.ReminderRepository by lazy {
        dev.premtechworks.noticue.data.repository.ReminderRepository(
            context = appContext,
            databaseManager = databaseManager,
            fieldCipher = fieldCipher,
        )
    }

    val digestReminderManager: dev.premtechworks.noticue.data.repository.DigestReminderManager by lazy {
        dev.premtechworks.noticue.data.repository.DigestReminderManager(
            context = appContext,
            settingsRepository = settingsRepository,
            databaseManager = databaseManager,
            fieldCipher = fieldCipher,
        )
    }

    val exportRepository: dev.premtechworks.noticue.data.repository.ExportRepository by lazy {
        dev.premtechworks.noticue.data.repository.ExportRepository(
            context = appContext,
            databaseManager = databaseManager,
            settingsRepository = settingsRepository,
            fieldCipher = fieldCipher,
            notificationRepository = notificationRepository,
            reminderRepository = reminderRepository,
            digestReminderManager = digestReminderManager,
        )
    }

    val notificationExtractor: NotificationExtractor by lazy {
        NotificationExtractor(appContext)
    }

    val installedAppsProvider: InstalledAppsProvider by lazy {
        InstalledAppsProvider(appContext)
    }

    val notificationIntentCache: NotificationIntentCache by lazy {
        NotificationIntentCache()
    }

    val ruleEngine: RuleEngine by lazy {
        RuleEngine(RuleKeywordCatalog.fromResources(appContext))
    }

    val capturePipeline: CapturePipeline by lazy {
        CapturePipeline(
            repository = notificationRepository,
            settingsRepository = settingsRepository,
            extractor = notificationExtractor,
            ruleEngine = ruleEngine,
            otpClipboardWriter = OtpClipboardHelper.createBackgroundWriter(appContext),
        )
    }

    fun onOnboardingCompleted() {
        notificationRepository.ensureDatabaseOpen()
        RetentionScheduler.scheduleDailySweep(appContext)
    }

    /**
     * Permanently removes the local database files, Android Keystore AES-256-GCM key, wrapped DEK,
     * DataStore settings, in-memory caches, and scheduled background work, returning NotiCue to
     * first-run state (SPEC.md F-10 AC-10.1..AC-10.4, PR-03, PR-07).
     */
    suspend fun wipeAllDataAndReset(): Boolean = withContext(Dispatchers.IO) {
        RetentionScheduler.cancelDailySweep(appContext)
        reminderRepository.cancelAllWorkAndNotifications()
        digestReminderManager.cancelAllWorkAndNotifications()
        val dbDeleted = databaseManager.closeAndDeleteFiles()
        notificationRepository.clearInMemoryCaches()
        installedAppsProvider.clearCache()
        runCatching { fieldCipher.resetKey() }
            .onFailure { NotiCueLog.w(TAG, "Keystore entry cleanup reported an error") }
        settingsRepository.clearAll()
        notificationIntentCache.clear()
        capturePipeline.resetDiagnostics()
        NotiCueLog.d(TAG, "Full reset completed; dbFileRemoved=$dbDeleted")
        dbDeleted
    }

    companion object {
        private const val TAG = "AppContainer"
    }
}
