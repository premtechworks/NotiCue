package dev.premtechworks.noticue.feature.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.core.apps.InstalledAppsProvider
import dev.premtechworks.noticue.data.repository.GroupRepository
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.GroupNameValidation
import dev.premtechworks.noticue.domain.model.GroupSaveResult
import dev.premtechworks.noticue.domain.model.NotificationItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GroupCardUiModel(
    val group: AppGroup,
    val memberCount: Int,
    val notificationCount: Int,
)

data class PickerAppItem(
    val profile: AppProfileItem,
    val hasHistory: Boolean,
)

data class GroupEditorState(
    val editingGroupId: Long?,
    val initialName: String,
    val name: String,
    val initialIsContentFeed: Boolean,
    val isContentFeed: Boolean,
    val initialMembers: Set<String>,
    val selectedMembers: Set<String>,
    val pickerQuery: String = "",
    val nameError: GroupNameValidation? = null,
    val isSaving: Boolean = false,
) {
    val isEditingExisting: Boolean get() = editingGroupId != null
    val hasUnsavedChanges: Boolean
        get() = name.trim() != initialName.trim() ||
            isContentFeed != initialIsContentFeed ||
            selectedMembers != initialMembers
}

sealed interface GroupsContentState {
    data object Pending : GroupsContentState
    data object Loading : GroupsContentState
    data class Error(val errorCode: String) : GroupsContentState
    data class Loaded(
        val allAppsCount: Int,
        val allNotificationsCount: Int,
        val groups: List<GroupCardUiModel>,
        val historyApps: List<PickerAppItem>,
        val installedOnlyApps: List<PickerAppItem>,
    ) : GroupsContentState
}

data class GroupsUiState(
    val contentState: GroupsContentState = GroupsContentState.Pending,
    val editor: GroupEditorState? = null,
    val isWorking: Boolean = false,
)

sealed interface GroupsSnackbarEvent {
    data class Created(val name: String) : GroupsSnackbarEvent
    data class Updated(val name: String) : GroupsSnackbarEvent
    data class DeletedGroup(val name: String) : GroupsSnackbarEvent
    data class DeletedNotifications(val count: Int) : GroupsSnackbarEvent
    data object SaveFailed : GroupsSnackbarEvent
}

private sealed interface GroupsRawSnapshot {
    data object Loading : GroupsRawSnapshot
    data class Success(
        val groups: List<AppGroup>,
        val records: List<NotificationItem>,
        val profiles: List<AppProfileItem>,
        val launchableApps: List<AppProfileItem>,
    ) : GroupsRawSnapshot
    data class Failure(val errorCode: String) : GroupsRawSnapshot
}

/**
 * ViewModel for App Groups management (SPEC.md F-22, F-23, F-24; DESIGN.md D-16).
 */
class GroupsViewModel(
    private val groupRepository: GroupRepository,
    private val notificationRepository: NotificationRepository,
    private val installedAppsProvider: InstalledAppsProvider,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val launchableAppsFlow = MutableStateFlow<List<AppProfileItem>>(
        installedAppsProvider.getCachedLaunchableApps().orEmpty(),
    )
    private val editorFlow = MutableStateFlow<GroupEditorState?>(null)
    private val isWorkingFlow = MutableStateFlow(false)
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)

    private val _snackbarEvents = MutableSharedFlow<GroupsSnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<GroupsSnackbarEvent> = _snackbarEvents.asSharedFlow()

    @Volatile
    private var latestMetadataMap: Map<String, AppProfileItem> = emptyMap()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
        viewModelScope.launch {
            runCatching { groupRepository.syncDerivedGroupsFromProfiles() }
        }
        loadLaunchableApps(forceRefresh = false)
    }

    private fun loadLaunchableApps(forceRefresh: Boolean) {
        viewModelScope.launch {
            launchableAppsFlow.value = runCatching {
                installedAppsProvider.loadLaunchableApps(forceRefresh = forceRefresh)
            }.getOrDefault(launchableAppsFlow.value)
        }
    }

    private fun combineSnapshots(
        groupsState: RepositoryLoadState<List<AppGroup>>,
        recordsState: RepositoryLoadState<List<NotificationItem>>,
        profilesState: RepositoryLoadState<List<AppProfileItem>>,
        launchable: List<AppProfileItem>,
    ): GroupsRawSnapshot = when {
        groupsState is RepositoryLoadState.Failed ||
            recordsState is RepositoryLoadState.Failed ||
            profilesState is RepositoryLoadState.Failed -> GroupsRawSnapshot.Failure(ERROR_CODE_GROUPS_READ)
        groupsState is RepositoryLoadState.Ready &&
            recordsState is RepositoryLoadState.Ready &&
            profilesState is RepositoryLoadState.Ready -> GroupsRawSnapshot.Success(
            groups = groupsState.data,
            records = recordsState.data,
            profiles = profilesState.data,
            launchableApps = launchable,
        )
        else -> GroupsRawSnapshot.Loading
    }

    private val rawSnapshotFlow = combine(
        groupRepository.groupsState,
        notificationRepository.allNotificationsState,
        notificationRepository.appProfilesState,
        launchableAppsFlow,
        ::combineSnapshots,
    )

    private fun buildLoadedState(
        snapshot: GroupsRawSnapshot.Success,
        editor: GroupEditorState?,
        isWorking: Boolean,
    ): GroupsUiState {
        val mergedMetadata = linkedMapOf<String, AppProfileItem>()
        snapshot.launchableApps.forEach { mergedMetadata[it.packageName] = it }
        snapshot.profiles.forEach { profile ->
            val existing = mergedMetadata[profile.packageName]
            mergedMetadata[profile.packageName] = if (existing != null && profile.label == profile.packageName) {
                profile.copy(label = existing.label)
            } else {
                profile
            }
        }
        latestMetadataMap = mergedMetadata

        val historyPackages = snapshot.records.map { it.packageName }.toSet() +
            snapshot.profiles.filter { it.firstSeenAt > 0L }.map { it.packageName }.toSet()

        val countsByPackage = snapshot.records.groupingBy { it.packageName }.eachCount()

        val groupCards = snapshot.groups
            .sortedWith(compareBy<AppGroup> { it.isDefault }.thenBy { it.name.lowercase() })
            .map { group ->
                val notifCount = group.memberPackages.sumOf { pkg -> countsByPackage[pkg] ?: 0 }
                GroupCardUiModel(
                    group = group,
                    memberCount = group.memberPackages.size,
                    notificationCount = notifCount,
                )
            }

        val historyPickerItems = mergedMetadata.values
            .filter { it.packageName in historyPackages }
            .sortedBy { it.label.lowercase() }
            .map { PickerAppItem(profile = it, hasHistory = true) }

        val installedOnlyPickerItems = mergedMetadata.values
            .filter { it.packageName !in historyPackages }
            .sortedBy { it.label.lowercase() }
            .map { PickerAppItem(profile = it, hasHistory = false) }

        return GroupsUiState(
            contentState = GroupsContentState.Loaded(
                allAppsCount = mergedMetadata.size,
                allNotificationsCount = snapshot.records.size,
                groups = groupCards,
                historyApps = historyPickerItems,
                installedOnlyApps = installedOnlyPickerItems,
            ),
            editor = editor,
            isWorking = isWorking,
        )
    }

    private fun buildInitialUiState(): GroupsUiState {
        val snapshot = combineSnapshots(
            groupsState = groupRepository.groupsState.value,
            recordsState = notificationRepository.allNotificationsState.value,
            profilesState = notificationRepository.appProfilesState.value,
            launchable = launchableAppsFlow.value,
        )
        return when (snapshot) {
            is GroupsRawSnapshot.Success -> buildLoadedState(snapshot, editor = null, isWorking = false)
            is GroupsRawSnapshot.Failure -> GroupsUiState(
                contentState = GroupsContentState.Error(snapshot.errorCode),
            )
            GroupsRawSnapshot.Loading -> GroupsUiState()
        }
    }

    val uiState: StateFlow<GroupsUiState> = combine(
        rawSnapshotFlow,
        editorFlow,
        isWorkingFlow,
        delayedLoadingElapsedFlow,
    ) { snapshot, editor, isWorking, loadingElapsed ->
        when (snapshot) {
            GroupsRawSnapshot.Loading -> GroupsUiState(
                contentState = if (loadingElapsed) GroupsContentState.Loading else GroupsContentState.Pending,
                editor = editor,
                isWorking = isWorking,
            )
            is GroupsRawSnapshot.Failure -> GroupsUiState(
                contentState = GroupsContentState.Error(snapshot.errorCode),
                editor = editor,
                isWorking = false,
            )
            is GroupsRawSnapshot.Success -> buildLoadedState(snapshot, editor, isWorking)
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        groupRepository.retrySharedStreams()
        notificationRepository.retrySharedStreams()
        loadLaunchableApps(forceRefresh = true)
        viewModelScope.launch {
            runCatching { groupRepository.syncDerivedGroupsFromProfiles() }
        }
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    fun openCreateEditor() {
        editorFlow.value = GroupEditorState(
            editingGroupId = null,
            initialName = "",
            name = "",
            initialIsContentFeed = false,
            isContentFeed = false,
            initialMembers = emptySet(),
            selectedMembers = emptySet(),
        )
    }

    fun openEditEditor(group: AppGroup) {
        editorFlow.value = GroupEditorState(
            editingGroupId = group.id,
            initialName = group.name,
            name = group.name,
            initialIsContentFeed = group.isContentFeed,
            isContentFeed = group.isContentFeed,
            initialMembers = group.memberPackages,
            selectedMembers = group.memberPackages,
        )
    }

    fun closeEditor() {
        editorFlow.value = null
    }

    fun updateEditorName(newName: String) {
        val current = editorFlow.value ?: return
        editorFlow.value = current.copy(name = newName, nameError = null)
    }

    fun updateEditorContentFeed(enabled: Boolean) {
        val current = editorFlow.value ?: return
        editorFlow.value = current.copy(isContentFeed = enabled)
    }

    fun updatePickerQuery(query: String) {
        val current = editorFlow.value ?: return
        editorFlow.value = current.copy(pickerQuery = query)
    }

    fun toggleMemberPackage(packageName: String) {
        val current = editorFlow.value ?: return
        val updated = if (packageName in current.selectedMembers) {
            current.selectedMembers - packageName
        } else {
            current.selectedMembers + packageName
        }
        editorFlow.value = current.copy(selectedMembers = updated)
    }

    fun saveEditor() {
        val editor = editorFlow.value ?: return
        if (editor.isSaving) return
        editorFlow.value = editor.copy(isSaving = true, nameError = null)

        viewModelScope.launch {
            val result = if (editor.editingGroupId == null) {
                groupRepository.createGroup(
                    rawName = editor.name,
                    isContentFeed = editor.isContentFeed,
                    memberPackages = editor.selectedMembers,
                    appMetadataByPackage = latestMetadataMap,
                )
            } else {
                groupRepository.updateGroup(
                    groupId = editor.editingGroupId,
                    rawName = editor.name,
                    isContentFeed = editor.isContentFeed,
                    memberPackages = editor.selectedMembers,
                    appMetadataByPackage = latestMetadataMap,
                )
            }

            when (result) {
                is GroupSaveResult.Success -> {
                    val cleanName = editor.name.trim()
                    editorFlow.value = null
                    _snackbarEvents.tryEmit(
                        if (editor.editingGroupId == null) {
                            GroupsSnackbarEvent.Created(cleanName)
                        } else {
                            GroupsSnackbarEvent.Updated(cleanName)
                        },
                    )
                }
                is GroupSaveResult.InvalidName -> {
                    editorFlow.value = editorFlow.value?.copy(
                        isSaving = false,
                        nameError = result.validation,
                    )
                }
                GroupSaveResult.Failed -> {
                    editorFlow.value = editorFlow.value?.copy(isSaving = false)
                    _snackbarEvents.tryEmit(GroupsSnackbarEvent.SaveFailed)
                }
            }
        }
    }

    fun deleteGroup(group: AppGroup) {
        if (isWorkingFlow.value) return
        viewModelScope.launch {
            isWorkingFlow.value = true
            runCatching { groupRepository.deleteGroup(group.id) }
                .onSuccess { removed ->
                    if (removed) {
                        _snackbarEvents.tryEmit(GroupsSnackbarEvent.DeletedGroup(group.name))
                    }
                }
                .onFailure {
                    _snackbarEvents.tryEmit(GroupsSnackbarEvent.SaveFailed)
                }
            isWorkingFlow.value = false
        }
    }

    fun deleteNotificationsInGroup(group: AppGroup) {
        if (isWorkingFlow.value) return
        viewModelScope.launch {
            isWorkingFlow.value = true
            runCatching { groupRepository.deleteNotificationsInGroup(group.id) }
                .onSuccess { deleted ->
                    _snackbarEvents.tryEmit(GroupsSnackbarEvent.DeletedNotifications(deleted))
                }
                .onFailure {
                    _snackbarEvents.tryEmit(GroupsSnackbarEvent.SaveFailed)
                }
            isWorkingFlow.value = false
        }
    }

    class Factory(
        private val groupRepository: GroupRepository,
        private val notificationRepository: NotificationRepository,
        private val installedAppsProvider: InstalledAppsProvider,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(GroupsViewModel::class.java))
            return GroupsViewModel(
                groupRepository = groupRepository,
                notificationRepository = notificationRepository,
                installedAppsProvider = installedAppsProvider,
            ) as T
        }
    }

    companion object {
        const val ERROR_CODE_GROUPS_READ = "ERR-GROUPS-READ"
    }
}
