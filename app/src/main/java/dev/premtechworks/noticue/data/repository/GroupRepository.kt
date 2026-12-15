package dev.premtechworks.noticue.data.repository

import androidx.room.withTransaction
import dev.premtechworks.noticue.data.db.AppGroupDao
import dev.premtechworks.noticue.data.db.AppGroupEntity
import dev.premtechworks.noticue.data.db.AppGroupMembershipEntity
import dev.premtechworks.noticue.data.db.AppProfileEntity
import dev.premtechworks.noticue.data.db.NotiCueDatabase
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.domain.groups.GroupResolver
import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.GroupNameValidation
import dev.premtechworks.noticue.domain.model.GroupSaveResult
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
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * Local-only repository managing user-defined and platform-derived App Groups
 * (SPEC.md F-22, F-23, F-24, F-09, F-14, PR-13; DESIGN.md D-16, §6, §7.4).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupRepository(
    private val databaseManager: ResettableDatabaseManager,
    private val onNotificationsDeleted: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob() + computeDispatcher),
) {
    private val streamRetryFlow = MutableStateFlow(0)

    /**
     * Hot shared stream of all app groups and memberships replayed synchronously on page switches.
     */
    val groupsState: StateFlow<RepositoryLoadState<List<AppGroup>>> =
        combine(databaseManager.databaseFlow, streamRetryFlow) { db, _ -> db }
            .flatMapLatest { db ->
                if (db == null) {
                    flowOf<RepositoryLoadState<List<AppGroup>>>(
                        RepositoryLoadState.Ready(emptyList()),
                    )
                } else {
                    val dao = db.appGroupDao()
                    combine(
                        dao.observeAllGroups(),
                        dao.observeAllMemberships(),
                    ) { groups, memberships ->
                        val membersByGroup = memberships.groupBy(
                            keySelector = { it.groupId },
                            valueTransform = { it.packageName },
                        )
                        val mapped = groups.map { entity ->
                            AppGroup(
                                id = entity.id,
                                name = entity.name,
                                isDefault = entity.isDefault,
                                isContentFeed = entity.isContentFeed,
                                createdAt = entity.createdAt,
                                memberPackages = membersByGroup[entity.id]?.toSet() ?: emptySet(),
                            )
                        }
                        RepositoryLoadState.Ready(mapped) as RepositoryLoadState<List<AppGroup>>
                    }
                        .flowOn(computeDispatcher)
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

    fun retrySharedStreams() {
        streamRetryFlow.value += 1
    }

    fun observeGroups(): Flow<List<AppGroup>> =
        groupsState.mapNotNull { state ->
            when (state) {
                RepositoryLoadState.Loading -> null
                is RepositoryLoadState.Ready -> state.data
                is RepositoryLoadState.Failed -> throw state.error
            }
        }

    /**
     * Ensures derived category groups exist for any captured [AppProfileEntity] whose membership
     * has not been manually overridden by the user (SPEC.md F-23 AC-23.1..AC-23.3).
     * Exits immediately with a single read query when all profiles are already synced.
     */
    suspend fun syncDerivedGroupsFromProfiles(
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        val db = databaseManager.currentOrNull() ?: return@withContext
        if (db.appGroupDao().countUnsyncedProfiles() == 0) return@withContext
        db.withTransaction {
            val profileDao = db.appProfileDao()
            val groupDao = db.appGroupDao()
            val profiles = profileDao.findAllOnce()
            for (profile in profiles) {
                if (profile.hasGroupOverride) continue
                if (groupDao.countMembershipsForPackage(profile.packageName) > 0) continue
                seedDerivedMembershipInTx(
                    groupDao = groupDao,
                    packageName = profile.packageName,
                    derivedCategory = profile.derivedCategory,
                    isContentCategory = profile.isContent,
                    nowMillis = nowMillis,
                )
            }
        }
    }

    /**
     * Creates a new user-defined app group with duplicate/reserved-name validation (F-22 AC-22.1, AC-22.6).
     */
    suspend fun createGroup(
        rawName: String,
        isContentFeed: Boolean,
        memberPackages: Set<String>,
        appMetadataByPackage: Map<String, AppProfileItem>,
        nowMillis: Long = System.currentTimeMillis(),
    ): GroupSaveResult = withContext(ioDispatcher) {
        val db = databaseManager.ensureOpen()
        val existingGroups = loadGroupsSnapshot(db)
        val validation = GroupResolver.validateGroupName(
            rawName = rawName,
            existingGroups = existingGroups,
            editingGroupId = null,
        )
        val validName = when (validation) {
            is GroupNameValidation.Valid -> validation.normalizedName
            else -> return@withContext GroupSaveResult.InvalidName(validation)
        }

        try {
            val newId = db.withTransaction {
                val groupDao = db.appGroupDao()
                val profileDao = db.appProfileDao()

                if (groupDao.findGroupByNameIgnoreCase(validName) != null) {
                    return@withTransaction -1L
                }

                val groupId = groupDao.insertGroup(
                    AppGroupEntity(
                        name = validName,
                        isDefault = false,
                        isContentFeed = isContentFeed,
                        createdAt = nowMillis,
                    ),
                )

                if (memberPackages.isNotEmpty()) {
                    ensureProfilesExistInTx(
                        db = db,
                        packages = memberPackages,
                        appMetadataByPackage = appMetadataByPackage,
                        nowMillis = nowMillis,
                    )
                    groupDao.insertMemberships(
                        memberPackages.map { pkg ->
                            AppGroupMembershipEntity(groupId = groupId, packageName = pkg)
                        },
                    )
                    memberPackages.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
                        profileDao.markGroupOverride(chunk)
                    }
                }
                groupId
            }

            if (newId < 0L) {
                GroupSaveResult.InvalidName(GroupNameValidation.Duplicate)
            } else {
                GroupSaveResult.Success(newId)
            }
        } catch (_: Exception) {
            GroupSaveResult.Failed
        }
    }

    /**
     * Updates an existing group's name, Feeds inclusion toggle, and member apps (F-22 AC-22.1, AC-22.3, AC-22.5).
     * Marks added or removed apps with [AppProfileEntity.hasGroupOverride] = true so future captures
     * preserve the user's explicit organisation (F-23 AC-23.3).
     */
    suspend fun updateGroup(
        groupId: Long,
        rawName: String,
        isContentFeed: Boolean,
        memberPackages: Set<String>,
        appMetadataByPackage: Map<String, AppProfileItem>,
        nowMillis: Long = System.currentTimeMillis(),
    ): GroupSaveResult = withContext(ioDispatcher) {
        val db = databaseManager.ensureOpen()
        val existingGroups = loadGroupsSnapshot(db)
        val validation = GroupResolver.validateGroupName(
            rawName = rawName,
            existingGroups = existingGroups,
            editingGroupId = groupId,
        )
        val validName = when (validation) {
            is GroupNameValidation.Valid -> validation.normalizedName
            else -> return@withContext GroupSaveResult.InvalidName(validation)
        }

        try {
            val saved = db.withTransaction {
                val groupDao = db.appGroupDao()
                val profileDao = db.appProfileDao()
                val existing = groupDao.findGroupById(groupId) ?: return@withTransaction false
                val conflicting = groupDao.findGroupByNameIgnoreCase(validName)
                if (conflicting != null && conflicting.id != groupId) {
                    return@withTransaction false
                }

                val previousPackages = groupDao.findPackagesForGroup(groupId).toSet()
                val changedPackages = (previousPackages - memberPackages) + (memberPackages - previousPackages)

                groupDao.updateGroup(
                    existing.copy(
                        name = validName,
                        isContentFeed = isContentFeed,
                    ),
                )
                groupDao.deleteMembershipsForGroup(groupId)

                if (memberPackages.isNotEmpty()) {
                    ensureProfilesExistInTx(
                        db = db,
                        packages = memberPackages,
                        appMetadataByPackage = appMetadataByPackage,
                        nowMillis = nowMillis,
                    )
                    groupDao.insertMemberships(
                        memberPackages.map { pkg ->
                            AppGroupMembershipEntity(groupId = groupId, packageName = pkg)
                        },
                    )
                }

                if (changedPackages.isNotEmpty()) {
                    changedPackages.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
                        profileDao.markGroupOverride(chunk)
                    }
                }
                true
            }
            if (saved) GroupSaveResult.Success(groupId) else GroupSaveResult.InvalidName(GroupNameValidation.Duplicate)
        } catch (_: Exception) {
            GroupSaveResult.Failed
        }
    }

    /**
     * Deletes a group only — member apps and stored notification records remain untouched (F-22 AC-22.2).
     */
    suspend fun deleteGroup(groupId: Long): Boolean = withContext(ioDispatcher) {
        val db = databaseManager.currentOrNull() ?: return@withContext false
        db.appGroupDao().deleteGroupById(groupId) > 0
    }

    /**
     * Deletes all notification records belonging to member apps of [groupId], leaving the group
     * itself and its memberships intact (F-22 AC-22.4).
     */
    suspend fun deleteNotificationsInGroup(groupId: Long): Int = withContext(ioDispatcher) {
        val db = databaseManager.currentOrNull() ?: return@withContext 0
        val packages = db.appGroupDao().findPackagesForGroup(groupId)
        if (packages.isEmpty()) return@withContext 0
        val notificationDao = db.notificationDao()
        var deleted = 0
        packages.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            deleted += notificationDao.deleteByPackages(chunk)
        }
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    /**
     * Deletes the union of notification records across [packageNames] (used by Retention delete-by-group, F-09 #6).
     */
    suspend fun deleteNotificationsForPackages(packageNames: Set<String>): Int = withContext(ioDispatcher) {
        if (packageNames.isEmpty()) return@withContext 0
        val dao = databaseManager.currentOrNull()?.notificationDao() ?: return@withContext 0
        var deleted = 0
        packageNames.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            deleted += dao.deleteByPackages(chunk)
        }
        if (deleted > 0) onNotificationsDeleted()
        deleted
    }

    private suspend fun loadGroupsSnapshot(db: NotiCueDatabase): List<AppGroup> {
        val groups = db.appGroupDao().getAllGroupsOnce()
        return groups.map { entity ->
            AppGroup(
                id = entity.id,
                name = entity.name,
                isDefault = entity.isDefault,
                isContentFeed = entity.isContentFeed,
                createdAt = entity.createdAt,
                memberPackages = emptySet(),
            )
        }
    }

    private suspend fun ensureProfilesExistInTx(
        db: NotiCueDatabase,
        packages: Set<String>,
        appMetadataByPackage: Map<String, AppProfileItem>,
        nowMillis: Long,
    ) {
        val profileDao = db.appProfileDao()
        for (pkg in packages) {
            if (profileDao.findByPackage(pkg) != null) continue
            val meta = appMetadataByPackage[pkg]
            profileDao.upsert(
                AppProfileEntity(
                    packageName = pkg,
                    label = meta?.label ?: pkg,
                    derivedCategory = meta?.derivedCategory ?: GroupResolver.FALLBACK_CATEGORY,
                    isSuppressed = false,
                    isContent = meta?.isContent ?: false,
                    firstSeenAt = nowMillis,
                    lastSeenAt = nowMillis,
                    hasGroupOverride = true,
                ),
            )
        }
    }

    companion object {
        private const val SQLITE_BIND_CHUNK = 500

        /**
         * Shared helper called both by [NotificationRepository.recordPosted] on first sight of an app
         * and by [syncDerivedGroupsFromProfiles] so newly seen apps land in their derived group
         * without clobbering user overrides (SPEC.md F-23 AC-23.1..AC-23.3).
         */
        internal suspend fun seedDerivedMembershipInTx(
            groupDao: AppGroupDao,
            packageName: String,
            derivedCategory: String,
            isContentCategory: Boolean,
            nowMillis: Long,
        ) {
            val groupName = derivedCategory.ifBlank { GroupResolver.FALLBACK_CATEGORY }
            val existingGroup = groupDao.findGroupByNameIgnoreCase(groupName)
            val groupId = if (existingGroup != null) {
                existingGroup.id
            } else {
                val insertedId = groupDao.insertGroupIgnore(
                    AppGroupEntity(
                        name = groupName,
                        isDefault = true,
                        isContentFeed = isContentCategory || GroupResolver.isContentCategory(groupName),
                        createdAt = nowMillis,
                    ),
                )
                if (insertedId > 0L) {
                    insertedId
                } else {
                    groupDao.findGroupByNameIgnoreCase(groupName)?.id ?: return
                }
            }
            groupDao.insertMembership(
                AppGroupMembershipEntity(
                    groupId = groupId,
                    packageName = packageName,
                ),
            )
        }
    }
}
