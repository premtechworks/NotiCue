package dev.premtechworks.noticue.data.repository

import androidx.room.withTransaction
import dev.premtechworks.noticue.core.crypto.FieldCipher
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.db.AppProfileEntity
import dev.premtechworks.noticue.data.db.NotiCueDatabase
import dev.premtechworks.noticue.data.db.NotificationRecordEntity
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.domain.apps.AppDirectoryEntry
import dev.premtechworks.noticue.domain.insights.InsightsAppAggregate
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.EngineCounts
import dev.premtechworks.noticue.domain.model.HideReason
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.model.NotificationTag
import dev.premtechworks.noticue.domain.retention.RetentionPolicy
import dev.premtechworks.noticue.domain.retention.RetentionSweepResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared snapshot state for hot repository streams so ViewModels receive cached data
 * synchronously on page switches while preserving cold-load and error states (SPEC.md F-18).
 */
sealed interface RepositoryLoadState<out T> {
    data object Loading : RepositoryLoadState<Nothing>
    data class Ready<T>(val data: T) : RepositoryLoadState<T>
    data class Failed(val error: Throwable) : RepositoryLoadState<Nothing>
}

/**
 * Thread-safe incremental in-memory cache mapping Room [NotificationRecordEntity] rows to
 * decrypted [NotificationItem] instances. Unchanged rows hit in O(1) with zero cipher calls,
 * while deleted rows are evicted immediately.
 */
internal class DecryptedRecordCache(
    private val decryptEntity: (NotificationRecordEntity) -> NotificationItem,
) {
    private val lock = Any()
    private var generation: Long = 0L
    private var entriesById: Map<Long, Pair<NotificationRecordEntity, NotificationItem>> = emptyMap()

    fun mapEntities(entities: List<NotificationRecordEntity>): List<NotificationItem> {
        val (startGen, snapshot) = synchronized(lock) { generation to entriesById }
        val nextMap = HashMap<Long, Pair<NotificationRecordEntity, NotificationItem>>(entities.size)
        val result = ArrayList<NotificationItem>(entities.size)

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

        synchronized(lock) {
            if (generation == startGen) {
                entriesById = nextMap
            }
        }
        return result
    }

    fun clear() {
        synchronized(lock) {
            generation += 1L
            entriesById = emptyMap()
        }
    }
}

/**
 * Snapshot of allowlisted fields extracted from a StatusBarNotification (SPEC.md PR-09, PR-10).
 * Carries zero bitmaps, avatars, contacts, or Person objects.
 */
data class CapturedNotificationDraft(
    val sbnKey: String,
    val packageName: String,
    val appLabel: String,
    val derivedCategory: String,
    val isContentCategory: Boolean,
    val postedAt: Long,
    val title: String?,
    val body: String?,
    val stackCount: Int?,
    val isGroupSummary: Boolean,
    val groupKey: String?,
    val platformCategory: String?,
    val isClearable: Boolean,
    val isPersistent: Boolean = !isClearable,
    val hiddenFromShade: Boolean = false,
    val hideReason: HideReason? = null,
    val otpCode: String? = null,
    val tags: Set<NotificationTag> = emptySet(),
    val matchedRuleIds: List<String> = emptyList(),
)

/**
 * Single data-access boundary for encrypted notifications and app profiles.
 * Encrypts sensitive fields (title, body, otpCode) before every Room write and decrypts on read.
 *
 * Uses hot shared [StateFlow] streams backed by an incremental decrypted-record cache so switching
 * destinations or updating one notification never re-decrypts the full history table.
 *
 * Covers: SPEC.md F-01, F-06, F-07, F-08, F-09, F-10, PR-02, PR-07, PR-09, PR-10, PR-11.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationRepository(
    private val databaseManager: ResettableDatabaseManager,
    private val fieldCipher: FieldCipher,
    private val onNotificationsDeleted: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob() + cryptoDispatcher),
) {
    private val streamRetryFlow = MutableStateFlow(0)
    private val decryptedCache = DecryptedRecordCache(::decryptToDomain)
    private val legacyMigrationRunning = AtomicBoolean(false)

    /**
     * Hot shared stream of all decrypted notifications. Warmed once per process and replayed
     * synchronously to every destination (Inbox, Search, Feeds, Assistant, Groups, Retention).
     */
    val allNotificationsState: StateFlow<RepositoryLoadState<List<NotificationItem>>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    decryptedCache.clear()
                    flowOf<RepositoryLoadState<List<NotificationItem>>>(
                        RepositoryLoadState.Ready(emptyList()),
                    )
                } else {
                    db.notificationDao().observeAll()
                        .map<List<NotificationRecordEntity>, RepositoryLoadState<List<NotificationItem>>> { entities ->
                            val items = decryptedCache.mapEntities(entities)
                            scheduleLegacyCiphertextMigrationIfNeeded(db, entities, items)
                            RepositoryLoadState.Ready(items)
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

    /**
     * Hot shared stream of persisted app profiles.
     */
    val appProfilesState: StateFlow<RepositoryLoadState<List<AppProfileItem>>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    flowOf<RepositoryLoadState<List<AppProfileItem>>>(
                        RepositoryLoadState.Ready(emptyList()),
                    )
                } else {
                    db.appProfileDao().observeAll()
                        .map<List<AppProfileEntity>, RepositoryLoadState<List<AppProfileItem>>> { list ->
                            val mapped = list.map {
                                AppProfileItem(
                                    packageName = it.packageName,
                                    label = it.label,
                                    derivedCategory = it.derivedCategory,
                                    isSuppressed = it.isSuppressed,
                                    isContent = it.isContent,
                                    firstSeenAt = it.firstSeenAt,
                                    lastSeenAt = it.lastSeenAt,
                                    hasGroupOverride = it.hasGroupOverride,
                                )
                            }
                            RepositoryLoadState.Ready(mapped)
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

    /**
     * Hot shared stream of lightweight row counts for Access/Diagnostics screens.
     */
    val engineCountsState: StateFlow<EngineCounts> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    flowOf(EngineCounts())
                } else {
                    val dao = db.notificationDao()
                    combine(
                        dao.observeTotalCount(),
                        dao.observeCountByStatus(NotificationStatus.ACTIVE.name),
                        dao.observeCountByStatus(NotificationStatus.DISMISSED.name),
                    ) { total, active, dismissed ->
                        EngineCounts(total = total, active = active, dismissed = dismissed)
                    }.catch { emit(EngineCounts()) }
                }
            }
            .stateIn(
                scope = repositoryScope,
                started = SharingStarted.Eagerly,
                initialValue = EngineCounts(),
            )

    fun retrySharedStreams() {
        streamRetryFlow.value += 1
    }

    fun clearInMemoryCaches() {
        decryptedCache.clear()
    }

    fun ensureDatabaseOpen() {
        databaseManager.ensureOpen()
    }

    fun observeEngineCounts(): Flow<EngineCounts> = engineCountsState

    fun observeRecentNotifications(limit: Int = 20): Flow<List<NotificationItem>> =
        observeAllNotifications().map { items ->
            if (items.size <= limit) items else items.take(limit)
        }

    fun observeAllNotifications(): Flow<List<NotificationItem>> =
        allNotificationsState.mapNotNull { state ->
            when (state) {
                RepositoryLoadState.Loading -> null
                is RepositoryLoadState.Ready -> state.data
                is RepositoryLoadState.Failed -> throw state.error
            }
        }

    fun observeByStatus(status: NotificationStatus): Flow<List<NotificationItem>> =
        observeAllNotifications().map { items ->
            items.filter { it.status == status }
        }

    fun observeAppProfiles(): Flow<List<AppProfileItem>> =
        appProfilesState.mapNotNull { state ->
            when (state) {
                RepositoryLoadState.Loading -> null
                is RepositoryLoadState.Ready -> state.data
                is RepositoryLoadState.Failed -> throw state.error
            }
        }

    /**
     * Reactive database-level GROUP BY aggregation for Insights (SPEC.md F-32, PR-10).
     * Runs strictly in SQLite over the indexed posted_at column without touching encrypted content.
     */
    fun observeInsightsAggregates(sinceMillis: Long): Flow<List<InsightsAppAggregate>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    flowOf(emptyList())
                } else {
                    db.notificationDao()
                        .observeInsightsAggregates(sinceMillis)
                        .map { rows ->
                            rows.map { row ->
                                InsightsAppAggregate(
                                    packageName = row.packageName,
                                    appLabel = row.appLabel,
                                    totalCount = row.totalCount,
                                    suppressedCount = row.suppressedCount,
                                )
                            }
                        }
                        .flowOn(ioDispatcher)
                }
            }

    /**
     * Reactive count-only SQLite directory of apps with at least one stored notification
     * (SPEC.md F-34, PR-10, PR-13; DESIGN.md D-17). Never touches encrypted content or PackageManager.
     */
    fun observeAppDirectoryEntries(): Flow<List<AppDirectoryEntry>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    flowOf(emptyList())
                } else {
                    db.notificationDao()
                        .observeAppDirectoryRows()
                        .map { rows ->
                            rows.map { row ->
                                AppDirectoryEntry(
                                    packageName = row.packageName,
                                    appLabel = row.appLabel,
                                    notificationCount = row.notificationCount,
                                )
                            }
                        }
                        .flowOn(ioDispatcher)
                }
            }

    /**
     * Persists a newly posted or updated notification.
     * - Deduplicates active notifications by (sbnKey, status = ACTIVE) updating in place (F-01 AC-01.2).
     * - Never resurrects DISMISSED records; a repost creates a new ACTIVE row (F-06 AC-06.5).
     * - Truncates body text to 4096 chars (DESIGN.md §6) and encrypts sensitive fields with AES-256-GCM.
     * - Enforces the configured history size limit when enabled (F-08 AC-08.2).
     */
    suspend fun recordPosted(
        draft: CapturedNotificationDraft,
        nowMillis: Long = System.currentTimeMillis(),
        historyLimit: Int? = RetentionPolicy.DEFAULT_HISTORY_LIMIT,
    ): Long = withContext(ioDispatcher) {
        val db = databaseManager.ensureOpen()
        val notificationDao = db.notificationDao()
        val appProfileDao = db.appProfileDao()

        upsertAppProfile(
            appProfileDao = appProfileDao,
            appGroupDao = db.appGroupDao(),
            packageName = draft.packageName,
            label = draft.appLabel,
            derivedCategory = draft.derivedCategory,
            isContent = draft.isContentCategory,
            nowMillis = nowMillis,
        )

        val cleanTitle = draft.title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS)
        val cleanBody = draft.body?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_BODY_CHARS)
        val encryptedTitle = fieldCipher.encrypt(cleanTitle)
        val encryptedBody = fieldCipher.encrypt(cleanBody)
        val encryptedOtp = fieldCipher.encrypt(draft.otpCode)
        val tagsCsv = draft.tags.joinToString(",") { it.name }
        val rulesCsv = draft.matchedRuleIds.joinToString(",")

        val existingActive = notificationDao.findActiveBySbnKey(draft.sbnKey)
        val recordId = if (existingActive != null) {
            val isIdenticalReSnooze = draft.isPersistent && existingActive.postedAt == draft.postedAt
            val nextSuppressedCount = when {
                !draft.hiddenFromShade -> existingActive.suppressedCount
                isIdenticalReSnooze -> existingActive.suppressedCount.coerceAtLeast(1)
                else -> existingActive.suppressedCount + 1
            }
            val updated = existingActive.copy(
                appLabel = draft.appLabel,
                postedAt = draft.postedAt,
                updatedAt = if (isIdenticalReSnooze) existingActive.updatedAt else nowMillis,
                encryptedTitle = encryptedTitle,
                encryptedBody = encryptedBody,
                stackCount = draft.stackCount,
                isGroupSummary = draft.isGroupSummary,
                groupKey = draft.groupKey,
                platformCategory = draft.platformCategory,
                hiddenFromShade = existingActive.hiddenFromShade || draft.hiddenFromShade,
                hideReason = draft.hideReason?.name ?: existingActive.hideReason,
                suppressedCount = nextSuppressedCount,
                isClearable = draft.isClearable,
                encryptedOtpCode = encryptedOtp,
                tagsCsv = tagsCsv,
                matchedRuleIdsCsv = rulesCsv,
            )
            notificationDao.update(updated)
            existingActive.id
        } else {
            val existingReSnooze = if (draft.isPersistent) {
                notificationDao.findBySbnKeyAndPostedAt(
                    sbnKey = draft.sbnKey,
                    postedAt = draft.postedAt,
                )
            } else {
                null
            }
            if (existingReSnooze != null) {
                // Re-snooze or reconnect scan of an already-captured (e.g. locally dismissed) persistent alert:
                // skip inserting a duplicate row so Inbox counts and badges never inflate.
                existingReSnooze.id
            } else {
                val entity = NotificationRecordEntity(
                    sbnKey = draft.sbnKey,
                    packageName = draft.packageName,
                    appLabel = draft.appLabel,
                    postedAt = draft.postedAt,
                    capturedAt = nowMillis,
                    updatedAt = nowMillis,
                    encryptedTitle = encryptedTitle,
                    encryptedBody = encryptedBody,
                    stackCount = draft.stackCount,
                    isGroupSummary = draft.isGroupSummary,
                    groupKey = draft.groupKey,
                    platformCategory = draft.platformCategory,
                    status = NotificationStatus.ACTIVE.name,
                    hiddenFromShade = draft.hiddenFromShade,
                    hideReason = draft.hideReason?.name,
                    suppressedCount = if (draft.hiddenFromShade) 1 else 0,
                    isClearable = draft.isClearable,
                    encryptedOtpCode = encryptedOtp,
                    tagsCsv = tagsCsv,
                    matchedRuleIdsCsv = rulesCsv,
                )
                notificationDao.insert(entity)
            }
        }

        if (historyLimit != null && historyLimit > 0) {
            if (notificationDao.trimToLimit(historyLimit) > 0) {
                onNotificationsDeleted()
            }
        }
        recordId
    }

    /**
     * Records that a persistent notification could not be snoozed (threw an exception or remained
     * in activeNotifications), so the UI displays the ongoing indicator accurately.
     */
    suspend fun markOngoingCannotHide(
        recordId: Long,
        fallbackRuleIds: List<String>,
    ): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        dao.markOngoingCannotHide(
            id = recordId,
            matchedRuleIdsCsv = fallbackRuleIds.joinToString(","),
        )
    }

    /**
     * Marks an active notification as DISMISSED when removed externally (user swipe, posting app, or system).
     * Covers: SPEC.md F-06 (AC-06.1, AC-06.3).
     */
    suspend fun recordExternalRemoval(
        sbnKey: String,
        removedReason: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        dao.markActiveDismissedBySbnKey(
            sbnKey = sbnKey,
            dismissedAt = nowMillis,
            removedReason = removedReason,
        )
    }

    fun observeByPackage(packageName: String): Flow<List<NotificationItem>> =
        observeAllNotifications().map { items ->
            items.filter { it.packageName == packageName }
        }

    /**
     * Local-only dismissal in Room (F-15, F-16). Does not cancel the system shade notification.
     */
    suspend fun dismissRecord(
        id: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext false
        dao.markDismissedById(id = id, dismissedAt = nowMillis) > 0
    }

    suspend fun dismissRecords(
        ids: List<Long>,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        if (ids.isEmpty()) return@withContext 0
        var total = 0
        ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            total += dao.markDismissedByIds(ids = chunk, dismissedAt = nowMillis)
        }
        total
    }

    suspend fun restoreDismissedRecords(ids: List<Long>): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        if (ids.isEmpty()) return@withContext 0
        var total = 0
        ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            total += dao.restoreActiveByIds(ids = chunk)
        }
        total
    }

    /**
     * Deletes a single record and returns an opaque undo token containing its exact encrypted entity
     * so Undo (F-16 AC-16.2) restores identical fields without exposing Room entities to UI layers.
     */
    suspend fun deleteRecordForUndo(id: Long): DeletedRecordUndoToken? = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext null
        val snapshot = dao.findById(id) ?: return@withContext null
        val deleted = dao.deleteById(id)
        if (deleted > 0) {
            onNotificationsDeleted()
            DeletedRecordUndoToken(snapshot)
        } else {
            null
        }
    }

    /**
     * Deletes multiple records (e.g. a consolidated per-app inbox entry) and returns undo tokens
     * so Undo restores every deleted row cleanly (F-16 AC-16.2).
     */
    suspend fun deleteRecordsForUndo(ids: List<Long>): List<DeletedRecordUndoToken> = withContext(ioDispatcher) {
        if (ids.isEmpty()) return@withContext emptyList()
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext emptyList()
        val snapshots = buildList {
            ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
                addAll(dao.findByIds(chunk))
            }
        }
        if (snapshots.isEmpty()) return@withContext emptyList()
        var deletedTotal = 0
        snapshots.map { it.id }.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            deletedTotal += dao.deleteByIds(chunk)
        }
        if (deletedTotal > 0) {
            onNotificationsDeleted()
            snapshots.map { DeletedRecordUndoToken(it) }
        } else {
            emptyList()
        }
    }

    suspend fun restoreDeletedRecord(token: DeletedRecordUndoToken) = withContext(ioDispatcher) {
        val dao = databaseManager.ensureOpen().notificationDao()
        dao.insertReplace(token.entity)
    }

    suspend fun restoreDeletedRecords(tokens: List<DeletedRecordUndoToken>) = withContext(ioDispatcher) {
        if (tokens.isEmpty()) return@withContext
        val dao = databaseManager.ensureOpen().notificationDao()
        tokens.map { it.entity }.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            dao.insertReplaceAll(chunk)
        }
    }

    /**
     * Dismisses all active records for one package (F-17) and returns their IDs for Undo.
     */
    suspend fun dismissAllForPackage(
        packageName: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<Long> = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext emptyList()
        val activeIds = dao.findActiveIdsByPackage(packageName)
        if (activeIds.isNotEmpty()) {
            activeIds.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
                dao.markDismissedByIds(ids = chunk, dismissedAt = nowMillis)
            }
        }
        activeIds
    }

    /**
     * Permanently deletes all records for one package (F-17 AC-17.3).
     */
    suspend fun deleteAllForPackage(packageName: String): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val deleted = dao.deleteByPackage(packageName)
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    /**
     * Permanently deletes a confirmed set of record IDs (e.g. scoped tag-sheet bulk delete, D-07).
     */
    suspend fun deleteRecordsPermanent(ids: List<Long>): Int = withContext(ioDispatcher) {
        if (ids.isEmpty()) return@withContext 0
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        var total = 0
        ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            total += dao.deleteByIds(chunk)
        }
        if (total > 0) onNotificationsDeleted()
        total
    }

    suspend fun getAppProfile(packageName: String): AppProfileEntity? = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.appProfileDao() ?: return@withContext null
        dao.findByPackage(packageName)
    }

    /**
     * Toggles whether notifications from [packageName] are suppressed from the system shade (F-21).
     * Applies only to notifications posted after the change (AC-21.5).
     */
    suspend fun setAppSuppressed(packageName: String, suppressed: Boolean) = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.appProfileDao() ?: return@withContext
        dao.setSuppressed(packageName = packageName, suppressed = suppressed)
    }

    /**
     * Upserts a per-app suppression rule so installed apps with no prior notification history can
     * be suppressed or re-allowed cleanly from App Rules (SPEC.md F-21).
     */
    suspend fun upsertAppSuppressed(
        app: AppProfileItem,
        suppressed: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        val dao = databaseManager.ensureOpen().appProfileDao()
        val existing = dao.findByPackage(app.packageName)
        if (existing != null) {
            dao.upsert(
                existing.copy(
                    label = if (existing.label == existing.packageName && app.label.isNotBlank()) {
                        app.label
                    } else {
                        existing.label
                    },
                    isSuppressed = suppressed,
                ),
            )
        } else {
            dao.upsert(
                AppProfileEntity(
                    packageName = app.packageName,
                    label = app.label,
                    derivedCategory = app.derivedCategory,
                    isSuppressed = suppressed,
                    isContent = app.isContent,
                    firstSeenAt = if (app.firstSeenAt > 0L) app.firstSeenAt else nowMillis,
                    lastSeenAt = if (app.lastSeenAt > 0L) app.lastSeenAt else nowMillis,
                ),
            )
        }
    }

    /**
     * Atomically updates suppression state for a batch of apps in a single Room transaction
     * (used by App Rules "Suppress all" / "Allow all" and bulk Undo; SPEC.md F-21).
     */
    suspend fun upsertAppsSuppressed(
        apps: List<AppProfileItem>,
        suppressed: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        if (apps.isEmpty()) return@withContext
        val db = databaseManager.ensureOpen()
        val dao = db.appProfileDao()
        db.withTransaction {
            val existingByPkg = dao.findAllOnce().associateBy { it.packageName }
            val entities = apps.distinctBy { it.packageName }.map { app ->
                val existing = existingByPkg[app.packageName]
                if (existing != null) {
                    existing.copy(
                        label = if (existing.label == existing.packageName && app.label.isNotBlank()) {
                            app.label
                        } else {
                            existing.label
                        },
                        isSuppressed = suppressed,
                    )
                } else {
                    AppProfileEntity(
                        packageName = app.packageName,
                        label = app.label,
                        derivedCategory = app.derivedCategory,
                        isSuppressed = suppressed,
                        isContent = app.isContent,
                        firstSeenAt = if (app.firstSeenAt > 0L) app.firstSeenAt else nowMillis,
                        lastSeenAt = if (app.lastSeenAt > 0L) app.lastSeenAt else nowMillis,
                    )
                }
            }
            entities.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
                dao.upsertAll(chunk)
            }
        }
    }

    /**
     * Runs the retention sweep (SPEC.md F-08 AC-08.1..AC-08.4; PR-07 single automatic deletion path).
     */
    suspend fun runRetentionSweep(
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis(),
    ): RetentionSweepResult = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao()
            ?: return@withContext RetentionSweepResult()

        val autoDismissed = if (settings.autoDismissEnabled) {
            val dismissCutoff = RetentionPolicy.cutoffMillis(nowMillis, settings.autoDismissDays)
            dao.autoDismissOlderThan(cutoffMillis = dismissCutoff, dismissedAt = nowMillis)
        } else {
            0
        }

        val deletedByAge = if (settings.autoDeleteEnabled) {
            val deleteCutoff = RetentionPolicy.cutoffMillis(nowMillis, settings.retentionDays)
            dao.deleteOlderThan(cutoffMillis = deleteCutoff)
        } else {
            0
        }

        val trimmedByLimit = if (settings.historyLimitEnabled && settings.historyLimit > 0) {
            dao.trimToLimit(settings.historyLimit)
        } else {
            0
        }

        if (deletedByAge > 0 || trimmedByLimit > 0) {
            onNotificationsDeleted()
        }

        RetentionSweepResult(
            autoDismissedCount = autoDismissed,
            deletedByAgeCount = deletedByAge,
            trimmedByLimitCount = trimmedByLimit,
        )
    }

    suspend fun deleteAllRecords(): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val deleted = dao.deleteAll()
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    suspend fun deleteRecordsOlderThan(
        days: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val cutoff = RetentionPolicy.cutoffMillis(nowMillis, days)
        val deleted = dao.deleteOlderThan(cutoff)
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    suspend fun deleteDismissedRecords(): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val deleted = dao.deleteAllDismissed()
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    suspend fun deleteHiddenRecords(): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val deleted = dao.deleteAllHidden()
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    suspend fun deleteSystemRecords(): Int = withContext(ioDispatcher) {
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        val deleted = dao.deleteByPackages(RetentionPolicy.SYSTEM_PACKAGES.toList())
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    suspend fun deleteRecordsByDerivedCategories(categories: Set<String>): Int = withContext(ioDispatcher) {
        if (categories.isEmpty()) return@withContext 0
        val db = databaseManager.currentOrNull() ?: return@withContext 0
        val packages = db.appProfileDao().findPackagesByCategories(categories.toList())
        if (packages.isEmpty()) return@withContext 0
        val dao = db.notificationDao()
        var total = 0
        packages.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            total += dao.deleteByPackages(chunk)
        }
        if (total > 0) onNotificationsDeleted()
        total
    }

    suspend fun measureDatabaseBytes(): Long = withContext(ioDispatcher) {
        databaseManager.measureDatabaseBytes()
    }

    /**
     * One-time background upgrade for pre-existing direct-Keystore `"v1:"` rows to `"v2:"`
     * envelope encryption so future cold starts decrypt the full history in milliseconds.
     * Uses an atomic `WHERE id = :id AND updated_at = :expectedUpdatedAt` update so concurrent
     * notification writes are never overwritten, and skips any row whose fields failed to decrypt.
     */
    private fun scheduleLegacyCiphertextMigrationIfNeeded(
        db: NotiCueDatabase,
        entities: List<NotificationRecordEntity>,
        items: List<NotificationItem>,
    ) {
        if (entities.size != items.size) return
        val candidates = ArrayList<Pair<NotificationRecordEntity, NotificationItem>>()
        for (i in entities.indices) {
            val entity = entities[i]
            val item = items[i]
            val needsTitle = fieldCipher.needsMigration(entity.encryptedTitle)
            val needsBody = fieldCipher.needsMigration(entity.encryptedBody)
            val needsOtp = fieldCipher.needsMigration(entity.encryptedOtpCode)
            if (!needsTitle && !needsBody && !needsOtp) continue

            // Guard against overwriting rows whose fields could not be decrypted cleanly.
            val titleSafe = entity.encryptedTitle == null || item.title != null
            val bodySafe = entity.encryptedBody == null || item.body != null
            val otpSafe = entity.encryptedOtpCode == null || item.otpCode != null
            if (titleSafe && bodySafe && otpSafe) {
                candidates.add(entity to item)
            }
        }
        if (candidates.isEmpty()) return
        if (!legacyMigrationRunning.compareAndSet(false, true)) return

        repositoryScope.launch(ioDispatcher) {
            try {
                if (databaseManager.currentOrNull() !== db) return@launch
                val reencrypted = candidates.mapNotNull { (entity, item) ->
                    runCatching {
                        MigratedRow(
                            id = entity.id,
                            expectedUpdatedAt = entity.updatedAt,
                            encryptedTitle = if (fieldCipher.needsMigration(entity.encryptedTitle)) {
                                fieldCipher.encrypt(item.title)
                            } else {
                                entity.encryptedTitle
                            },
                            encryptedBody = if (fieldCipher.needsMigration(entity.encryptedBody)) {
                                fieldCipher.encrypt(item.body)
                            } else {
                                entity.encryptedBody
                            },
                            encryptedOtpCode = if (fieldCipher.needsMigration(entity.encryptedOtpCode)) {
                                fieldCipher.encrypt(item.otpCode)
                            } else {
                                entity.encryptedOtpCode
                            },
                        )
                    }.getOrNull()
                }
                if (reencrypted.isNotEmpty() && databaseManager.currentOrNull() === db) {
                    val dao = db.notificationDao()
                    db.withTransaction {
                        for (row in reencrypted) {
                            dao.updateEncryptedFieldsIfUnchanged(
                                id = row.id,
                                expectedUpdatedAt = row.expectedUpdatedAt,
                                encryptedTitle = row.encryptedTitle,
                                encryptedBody = row.encryptedBody,
                                encryptedOtpCode = row.encryptedOtpCode,
                            )
                        }
                    }
                    NotiCueLog.d(TAG, "Upgraded ${reencrypted.size} legacy encrypted rows to v2 envelope")
                }
            } catch (_: Exception) {
                NotiCueLog.w(TAG, "Deferred legacy ciphertext upgrade skipped")
            } finally {
                legacyMigrationRunning.set(false)
            }
        }
    }

    private data class MigratedRow(
        val id: Long,
        val expectedUpdatedAt: Long,
        val encryptedTitle: String?,
        val encryptedBody: String?,
        val encryptedOtpCode: String?,
    )

    private suspend fun upsertAppProfile(
        appProfileDao: dev.premtechworks.noticue.data.db.AppProfileDao,
        appGroupDao: dev.premtechworks.noticue.data.db.AppGroupDao,
        packageName: String,
        label: String,
        derivedCategory: String,
        isContent: Boolean,
        nowMillis: Long,
    ) {
        val existing = appProfileDao.findByPackage(packageName)
        if (existing == null) {
            appProfileDao.upsert(
                AppProfileEntity(
                    packageName = packageName,
                    label = label,
                    derivedCategory = derivedCategory,
                    isSuppressed = false,
                    isContent = isContent,
                    firstSeenAt = nowMillis,
                    lastSeenAt = nowMillis,
                    hasGroupOverride = false,
                ),
            )
            GroupRepository.seedDerivedMembershipInTx(
                groupDao = appGroupDao,
                packageName = packageName,
                derivedCategory = derivedCategory,
                isContentCategory = isContent,
                nowMillis = nowMillis,
            )
        } else {
            appProfileDao.upsert(
                existing.copy(
                    label = label,
                    lastSeenAt = nowMillis,
                ),
            )
            if (!existing.hasGroupOverride && appGroupDao.countMembershipsForPackage(packageName) == 0) {
                GroupRepository.seedDerivedMembershipInTx(
                    groupDao = appGroupDao,
                    packageName = packageName,
                    derivedCategory = existing.derivedCategory,
                    isContentCategory = existing.isContent,
                    nowMillis = nowMillis,
                )
            }
        }
    }

    private fun decryptToDomain(entity: NotificationRecordEntity): NotificationItem {
        val decryptedTitle = safeDecrypt(entity.encryptedTitle)
        val decryptedBody = safeDecrypt(entity.encryptedBody)
        val decryptedOtp = safeDecrypt(entity.encryptedOtpCode)
        val status = runCatching { NotificationStatus.valueOf(entity.status) }
            .getOrDefault(NotificationStatus.ACTIVE)
        val hideReason = entity.hideReason?.let {
            runCatching { HideReason.valueOf(it) }.getOrNull()
        }
        val tags = if (entity.tagsCsv.isEmpty()) {
            emptySet()
        } else {
            entity.tagsCsv
                .split(",")
                .mapNotNull { token ->
                    token.takeIf { it.isNotBlank() }?.let {
                        runCatching { NotificationTag.valueOf(it) }.getOrNull()
                    }
                }
                .toSet()
        }
        val ruleIds = if (entity.matchedRuleIdsCsv.isEmpty()) {
            emptyList()
        } else {
            entity.matchedRuleIdsCsv
                .split(",")
                .filter { it.isNotBlank() }
        }

        return NotificationItem(
            id = entity.id,
            sbnKey = entity.sbnKey,
            packageName = entity.packageName,
            appLabel = entity.appLabel,
            postedAt = entity.postedAt,
            capturedAt = entity.capturedAt,
            updatedAt = entity.updatedAt,
            title = decryptedTitle,
            body = decryptedBody,
            stackCount = entity.stackCount,
            isGroupSummary = entity.isGroupSummary,
            groupKey = entity.groupKey,
            platformCategory = entity.platformCategory,
            status = status,
            dismissedAt = entity.dismissedAt,
            removedReason = entity.removedReason,
            hiddenFromShade = entity.hiddenFromShade,
            hideReason = hideReason,
            suppressedCount = entity.suppressedCount,
            isClearable = entity.isClearable,
            otpCode = decryptedOtp,
            tags = tags,
            matchedRuleIds = ruleIds,
        )
    }

    private fun safeDecrypt(ciphertext: String?): String? {
        if (ciphertext == null) return null
        return try {
            fieldCipher.decrypt(ciphertext)
        } catch (_: Exception) {
            // PR-11: Never log ciphertext or plaintext content.
            NotiCueLog.w(TAG, "Decryption failed for a stored field")
            null
        }
    }

    companion object {
        private const val TAG = "NotificationRepo"
        const val MAX_TITLE_CHARS = 512
        const val MAX_BODY_CHARS = 4096
        private const val SQLITE_BIND_CHUNK = 500
    }
}

/**
 * Opaque handle for restoring a single deleted notification record via Undo (F-16 AC-16.2).
 * Keeps Room entity internals private to the data layer (DESIGN.md §4).
 */
class DeletedRecordUndoToken internal constructor(
    internal val entity: NotificationRecordEntity,
)
