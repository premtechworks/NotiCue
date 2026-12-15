package dev.premtechworks.noticue.data.repository

import android.content.Context
import dev.premtechworks.noticue.core.crypto.FieldCipher
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.db.ReminderEntity
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.reminders.ReminderItem
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import dev.premtechworks.noticue.domain.reminders.ReminderState
import dev.premtechworks.noticue.domain.reminders.ReminderValidationResult
import dev.premtechworks.noticue.worker.ReminderNotificationPoster
import dev.premtechworks.noticue.worker.ReminderScheduler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

sealed interface ReminderSaveOutcome {
    data class Saved(val reminderId: Long, val dueAtMillis: Long) : ReminderSaveOutcome
    data class Invalid(val reason: ReminderValidationResult) : ReminderSaveOutcome
    data object Failed : ReminderSaveOutcome
}

/**
 * Single data-access boundary for encrypted local reminders and their WorkManager schedules
 * (SPEC.md F-30, F-31, PR-02, PR-04, PR-07; DESIGN.md §6, §7.6, D-11).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderRepository(
    context: Context,
    private val databaseManager: ResettableDatabaseManager,
    private val fieldCipher: FieldCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob() + cryptoDispatcher),
) {
    private val appContext = context.applicationContext
    private val streamRetryFlow = MutableStateFlow(0)
    private val cacheLock = Any()
    private var cacheGeneration: Long = 0L
    private var decryptedById: Map<Long, Pair<ReminderEntity, ReminderItem>> = emptyMap()

    /**
     * Hot shared stream of decrypted local reminders so RemindersScreen renders immediately
     * without cold-load blanks on destination switches.
     */
    val remindersState: StateFlow<RepositoryLoadState<List<ReminderItem>>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    clearInMemoryCaches()
                    flowOf<RepositoryLoadState<List<ReminderItem>>>(
                        RepositoryLoadState.Ready(emptyList()),
                    )
                } else {
                    db.reminderDao().observeAll()
                        .map<List<ReminderEntity>, RepositoryLoadState<List<ReminderItem>>> { entities ->
                            RepositoryLoadState.Ready(mapEntitiesCached(entities))
                        }
                        .flowOn(cryptoDispatcher)
                        .catch { error -> emit(RepositoryLoadState.Failed(error)) }
                }
            }
            .stateIn(
                scope = repositoryScope,
                started = SharingStarted.Eagerly,
                initialValue = if (databaseManager.currentOrNull() == null) {
                    RepositoryLoadState.Ready(emptyList())
                } else {
                    RepositoryLoadState.Loading
                },
            )

    fun retryStream() {
        streamRetryFlow.value += 1
    }

    fun clearInMemoryCaches() {
        synchronized(cacheLock) {
            cacheGeneration += 1L
            decryptedById = emptyMap()
        }
    }

    /**
     * Creates a new re-alert reminder linked to [sourceNotification], encrypts its text fields,
     * persists it in Room, and schedules one-shot WorkManager delivery (F-30 AC-30.1, AC-30.6).
     */
    suspend fun createReminder(
        title: String,
        note: String?,
        dueAtMillis: Long,
        sourceNotification: NotificationItem?,
        nowMillis: Long = System.currentTimeMillis(),
    ): ReminderSaveOutcome = withContext(ioDispatcher) {
        val validation = ReminderLogic.validateDraft(
            title = title,
            sourceRecordId = sourceNotification?.id,
            dueAtMillis = dueAtMillis,
            nowMillis = nowMillis,
        )
        if (validation != ReminderValidationResult.Valid) {
            return@withContext ReminderSaveOutcome.Invalid(validation)
        }
        val source = sourceNotification ?: return@withContext ReminderSaveOutcome.Invalid(
            ReminderValidationResult.MissingSourceNotification,
        )

        try {
            val db = databaseManager.ensureOpen()
            // Verify linked record still exists before inserting FK reference
            if (db.notificationDao().findById(source.id) == null) {
                return@withContext ReminderSaveOutcome.Invalid(
                    ReminderValidationResult.MissingSourceNotification,
                )
            }

            val cleanTitle = title.trim().take(MAX_TITLE_CHARS)
            val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NOTE_CHARS)
            val cleanSourceTitle = source.title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS)
            val cleanSourceBody = source.body?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_BODY_CHARS)

            val encryptedTitle = fieldCipher.encrypt(cleanTitle)
                ?: return@withContext ReminderSaveOutcome.Failed
            val entity = ReminderEntity(
                encryptedTitle = encryptedTitle,
                encryptedNote = fieldCipher.encrypt(cleanNote),
                dueAt = dueAtMillis,
                state = ReminderState.PENDING.name,
                createdAt = nowMillis,
                firedAt = null,
                sourceRecordId = source.id,
                sourcePackageName = source.packageName,
                sourceAppLabel = source.appLabel,
                encryptedSourceTitle = fieldCipher.encrypt(cleanSourceTitle),
                encryptedSourceBody = fieldCipher.encrypt(cleanSourceBody),
            )
            val newId = db.reminderDao().insert(entity)
            ReminderScheduler.scheduleReminder(
                context = appContext,
                reminderId = newId,
                dueAtMillis = dueAtMillis,
                nowMillis = nowMillis,
            )
            ReminderSaveOutcome.Saved(reminderId = newId, dueAtMillis = dueAtMillis)
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Failed to save reminder")
            ReminderSaveOutcome.Failed
        }
    }

    /**
     * Updates an existing reminder, resets it to PENDING for the new future time, replaces its
     * WorkManager schedule, and clears any previously posted notification for the same reminder
     * (F-30 AC-30.3, F-31 AC-31.5).
     */
    suspend fun updateReminder(
        reminderId: Long,
        title: String,
        note: String?,
        dueAtMillis: Long,
        sourceNotification: NotificationItem?,
        nowMillis: Long = System.currentTimeMillis(),
    ): ReminderSaveOutcome = withContext(ioDispatcher) {
        val validation = ReminderLogic.validateDraft(
            title = title,
            sourceRecordId = sourceNotification?.id,
            dueAtMillis = dueAtMillis,
            nowMillis = nowMillis,
        )
        if (validation != ReminderValidationResult.Valid) {
            return@withContext ReminderSaveOutcome.Invalid(validation)
        }
        val source = sourceNotification ?: return@withContext ReminderSaveOutcome.Invalid(
            ReminderValidationResult.MissingSourceNotification,
        )

        try {
            val db = databaseManager.ensureOpen()
            val existing = db.reminderDao().findById(reminderId)
                ?: return@withContext ReminderSaveOutcome.Failed
            if (db.notificationDao().findById(source.id) == null) {
                return@withContext ReminderSaveOutcome.Invalid(
                    ReminderValidationResult.MissingSourceNotification,
                )
            }

            val cleanTitle = title.trim().take(MAX_TITLE_CHARS)
            val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NOTE_CHARS)
            val cleanSourceTitle = source.title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS)
            val cleanSourceBody = source.body?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_BODY_CHARS)
            val encryptedTitle = fieldCipher.encrypt(cleanTitle)
                ?: return@withContext ReminderSaveOutcome.Failed

            val updated = existing.copy(
                encryptedTitle = encryptedTitle,
                encryptedNote = fieldCipher.encrypt(cleanNote),
                dueAt = dueAtMillis,
                state = ReminderState.PENDING.name,
                firedAt = null,
                sourceRecordId = source.id,
                sourcePackageName = source.packageName,
                sourceAppLabel = source.appLabel,
                encryptedSourceTitle = fieldCipher.encrypt(cleanSourceTitle),
                encryptedSourceBody = fieldCipher.encrypt(cleanSourceBody),
            )
            db.reminderDao().update(updated)
            ReminderNotificationPoster.cancelReminderNotification(appContext, reminderId)
            ReminderScheduler.scheduleReminder(
                context = appContext,
                reminderId = reminderId,
                dueAtMillis = dueAtMillis,
                nowMillis = nowMillis,
            )
            ReminderSaveOutcome.Saved(reminderId = reminderId, dueAtMillis = dueAtMillis)
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Failed to update reminder")
            ReminderSaveOutcome.Failed
        }
    }

    /**
     * Permanently deletes a reminder, cancels its WorkManager work, and clears any active
     * notification posted for it (F-30 AC-30.3).
     */
    suspend fun deleteReminder(reminderId: Long): Boolean = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.reminderDao() ?: return@withContext false
        val deleted = dao.deleteById(reminderId) > 0
        ReminderScheduler.cancelReminder(appContext, reminderId)
        ReminderNotificationPoster.cancelReminderNotification(appContext, reminderId)
        deleted
    }

    /**
     * Cancels any PENDING reminder whose linked notification record was deleted (F-30 AC-30.7).
     * Relies on the SQLite ForeignKey ON DELETE SET NULL so every deletion path (swipe delete,
     * bulk delete, group delete, retention sweep) is covered uniformly.
     */
    suspend fun cancelOrphanedPendingReminders(): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.reminderDao() ?: return@withContext 0
        val orphanedIds = dao.findOrphanedPendingIds()
        if (orphanedIds.isEmpty()) return@withContext 0
        orphanedIds.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            dao.markCancelledByIds(chunk)
        }
        orphanedIds.forEach { id ->
            ReminderScheduler.cancelReminder(appContext, id)
        }
        NotiCueLog.d(TAG, "Cancelled ${orphanedIds.size} orphaned pending reminder(s)")
        orphanedIds.size
    }

    /**
     * Re-evaluates all PENDING reminders on app resume / time-zone change (F-30 AC-30.5):
     * cancels orphans, fires or marks missed any overdue pending reminders, and refreshes
     * WorkManager delays for future pending reminders.
     */
    suspend fun reconcilePendingReminders(
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        val db = databaseManager.currentOrNull() ?: return@withContext
        cancelOrphanedPendingReminders()
        val pending = db.reminderDao().findAllPending()
        for (entity in pending) {
            if (entity.dueAt <= nowMillis) {
                executeScheduledReminder(entity.id, nowMillis = nowMillis)
            } else {
                ReminderScheduler.scheduleReminder(
                    context = appContext,
                    reminderId = entity.id,
                    dueAtMillis = entity.dueAt,
                    nowMillis = nowMillis,
                )
            }
        }
    }

    /**
     * Executes delivery for one due reminder (invoked by [dev.premtechworks.noticue.worker.ReminderWorker]
     * or overdue reconciliation).
     * - Cancels cleanly if the source notification was deleted (AC-30.7).
     * - Marks MISSED if POST_NOTIFICATIONS permission is missing (AC-31.3).
     * - Posts the re-alert notification and marks FIRED otherwise (AC-31.2, AC-31.5).
     */
    suspend fun executeScheduledReminder(
        reminderId: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        val db = databaseManager.ensureOpen()
        val reminderDao = db.reminderDao()
        val entity = reminderDao.findById(reminderId) ?: return@withContext
        if (entity.state != ReminderState.PENDING.name) return@withContext

        val sourceId = entity.sourceRecordId
        if (sourceId == null || db.notificationDao().findById(sourceId) == null) {
            reminderDao.markCancelled(reminderId)
            return@withContext
        }

        if (!ReminderNotificationPoster.canPostNotifications(appContext)) {
            reminderDao.markMissed(reminderId)
            return@withContext
        }

        val item = decryptEntity(entity)
        val posted = ReminderNotificationPoster.postReminderNotification(appContext, item)
        if (posted) {
            reminderDao.markFired(id = reminderId, firedAt = nowMillis)
        } else {
            reminderDao.markMissed(reminderId)
        }
    }

    /**
     * Cancels all scheduled WorkManager jobs and active reminder notifications during a full
     * reset (SPEC.md F-10).
     */
    suspend fun cancelAllWorkAndNotifications() = withContext(ioDispatcher) {
        val ids = databaseManager.currentOrNull()?.reminderDao()?.findAllPending()?.map { it.id }
            .orEmpty()
        ReminderScheduler.cancelAllReminders(appContext)
        ReminderNotificationPoster.cancelAllReminderNotifications(appContext, ids)
        clearInMemoryCaches()
    }

    private fun mapEntitiesCached(entities: List<ReminderEntity>): List<ReminderItem> {
        val (startGen, snapshot) = synchronized(cacheLock) { cacheGeneration to decryptedById }
        val nextMap = HashMap<Long, Pair<ReminderEntity, ReminderItem>>(entities.size)
        val result = ArrayList<ReminderItem>(entities.size)

        for (entity in entities) {
            val cached = snapshot[entity.id]
            val item = if (cached != null && cached.first == entity) {
                cached.second
            } else {
                decryptEntity(entity)
            }
            nextMap[entity.id] = entity to item
            result.add(item)
        }

        synchronized(cacheLock) {
            if (cacheGeneration == startGen) {
                decryptedById = nextMap
            }
        }
        return result
    }

    private fun decryptEntity(entity: ReminderEntity): ReminderItem {
        val title = safeDecrypt(entity.encryptedTitle).orEmpty()
        val note = safeDecrypt(entity.encryptedNote)
        val sourceTitle = safeDecrypt(entity.encryptedSourceTitle)
        val sourceBody = safeDecrypt(entity.encryptedSourceBody)
        val state = runCatching { ReminderState.valueOf(entity.state) }
            .getOrDefault(ReminderState.PENDING)

        return ReminderItem(
            id = entity.id,
            title = title,
            note = note,
            dueAt = entity.dueAt,
            state = state,
            createdAt = entity.createdAt,
            firedAt = entity.firedAt,
            sourceRecordId = entity.sourceRecordId,
            sourcePackageName = entity.sourcePackageName,
            sourceAppLabel = entity.sourceAppLabel,
            sourceTitle = sourceTitle,
            sourceBody = sourceBody,
        )
    }

    private fun safeDecrypt(ciphertext: String?): String? {
        if (ciphertext == null) return null
        return try {
            fieldCipher.decrypt(ciphertext)
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Decryption failed for a reminder field")
            null
        }
    }

    companion object {
        private const val TAG = "ReminderRepo"
        private const val MAX_TITLE_CHARS = 256
        private const val MAX_NOTE_CHARS = 1024
        private const val MAX_BODY_CHARS = 4096
        private const val SQLITE_BIND_CHUNK = 500
    }
}
