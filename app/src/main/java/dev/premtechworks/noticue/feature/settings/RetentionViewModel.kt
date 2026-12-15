package dev.premtechworks.noticue.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.core.di.AppContainer
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.data.repository.GroupRepository
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.domain.groups.GroupResolver
import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.retention.RetentionPolicy
import dev.premtechworks.noticue.domain.retention.RetentionSweepResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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

data class GroupDeletionItem(
    val categoryName: String,
    val recordCount: Int,
)

enum class BulkDeleteScope {
    ALL,
    OLDER_THAN_RETENTION,
    DISMISSED,
    HIDDEN,
    SYSTEM,
    SELECTED_GROUPS,
}

data class RetentionUiState(
    val isLoading: Boolean = true,
    val isWorking: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val totalCount: Int = 0,
    val olderThanRetentionCount: Int = 0,
    val dismissedCount: Int = 0,
    val hiddenCount: Int = 0,
    val systemCount: Int = 0,
    val groupItems: List<GroupDeletionItem> = emptyList(),
    val selectedGroups: Set<String> = emptySet(),
    val selectedGroupsUnionCount: Int = 0,
    val databaseBytes: Long = 0L,
    val errorCode: String? = null,
) {
    val selectedGroupsRecordCount: Int
        get() = selectedGroupsUnionCount
}

sealed interface RetentionEvent {
    data class Deleted(val count: Int) : RetentionEvent
    data class SweepCompleted(val result: RetentionSweepResult) : RetentionEvent
    data object FullResetCompleted : RetentionEvent
    data object OperationFailed : RetentionEvent
}

private data class RetentionSnapshot(
    val settings: UserSettings,
    val records: List<NotificationItem>,
    val profiles: List<AppProfileItem>,
    val groups: List<AppGroup>,
)

/**
 * ViewModel for Storage & retention (D-12, SPEC.md F-08, F-09, F-22) and Delete everything & reset (D-12a, F-10).
 */
class RetentionViewModel(
    private val settingsRepository: SettingsRepository,
    private val notificationRepository: NotificationRepository,
    private val groupRepository: GroupRepository,
    private val onPerformFullReset: suspend () -> Boolean,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val selectedGroupsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val isWorkingFlow = MutableStateFlow(false)
    private val databaseBytesFlow = MutableStateFlow(0L)
    private val errorCodeFlow = MutableStateFlow<String?>(null)

    @Volatile
    private var latestGroupMemberships: Map<String, Set<String>> = emptyMap()

    private val _events = MutableSharedFlow<RetentionEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<RetentionEvent> = _events.asSharedFlow()

    private val dataFlow = combine(
        settingsRepository.settingsFlow,
        notificationRepository.observeAllNotifications(),
        notificationRepository.observeAppProfiles(),
        groupRepository.observeGroups(),
    ) { settings, records, profiles, groups ->
        RetentionSnapshot(
            settings = settings,
            records = records,
            profiles = profiles,
            groups = groups,
        )
    }

    val uiState: StateFlow<RetentionUiState> = combine(
        dataFlow,
        selectedGroupsFlow,
        isWorkingFlow,
        databaseBytesFlow,
        errorCodeFlow,
    ) { snapshot, selectedGroups, isWorking, dbBytes, errorCode ->
        val settings = snapshot.settings
        val records = snapshot.records
        val now = System.currentTimeMillis()
        val retentionCutoff = RetentionPolicy.cutoffMillis(now, settings.retentionDays)

        var olderCount = 0
        var dismissedCount = 0
        var hiddenCount = 0
        var systemCount = 0

        records.forEach { record ->
            if (record.updatedAt < retentionCutoff) olderCount += 1
            if (record.status == NotificationStatus.DISMISSED) dismissedCount += 1
            if (record.hiddenFromShade) hiddenCount += 1
            if (record.packageName in RetentionPolicy.SYSTEM_PACKAGES) systemCount += 1
        }

        val groupMemberships = GroupResolver.resolveGroupMemberships(
            groups = snapshot.groups,
            profiles = snapshot.profiles,
        )
        latestGroupMemberships = groupMemberships

        val groupItems = groupMemberships.entries
            .map { (groupName, packages) ->
                val count = records.count { it.packageName in packages }
                GroupDeletionItem(categoryName = groupName, recordCount = count)
            }
            .filter { it.recordCount > 0 }
            .sortedWith(compareByDescending<GroupDeletionItem> { it.recordCount }.thenBy { it.categoryName })

        val validSelected = selectedGroups.intersect(groupItems.map { it.categoryName }.toSet())
        val unionCount = GroupResolver.countUnionRecordsForGroups(
            records = records,
            selectedGroupNames = validSelected,
            membershipsByGroupName = groupMemberships,
        )

        RetentionUiState(
            isLoading = false,
            isWorking = isWorking,
            settings = settings,
            totalCount = records.size,
            olderThanRetentionCount = olderCount,
            dismissedCount = dismissedCount,
            hiddenCount = hiddenCount,
            systemCount = systemCount,
            groupItems = groupItems,
            selectedGroups = validSelected,
            selectedGroupsUnionCount = unionCount,
            databaseBytes = dbBytes,
            errorCode = errorCode,
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RetentionUiState(isLoading = true),
        )

    init {
        refreshDatabaseBytes()
    }

    fun refreshDatabaseBytes() {
        viewModelScope.launch {
            databaseBytesFlow.value = runCatching {
                notificationRepository.measureDatabaseBytes()
            }.getOrDefault(0L)
        }
    }

    fun setAutoDismissEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoDismissEnabled(enabled) }
    }

    fun setAutoDismissDays(days: Int) {
        viewModelScope.launch { settingsRepository.setAutoDismissDays(days) }
    }

    fun setAutoDeleteEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoDeleteEnabled(enabled) }
    }

    fun setRetentionDays(days: Int) {
        viewModelScope.launch { settingsRepository.setRetentionDays(days) }
    }

    fun setHistoryLimitEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHistoryLimitEnabled(enabled) }
    }

    fun toggleGroupSelection(categoryName: String) {
        val current = selectedGroupsFlow.value
        selectedGroupsFlow.value = if (categoryName in current) {
            current - categoryName
        } else {
            current + categoryName
        }
    }

    fun runSweepNow() {
        if (isWorkingFlow.value) return
        viewModelScope.launch {
            isWorkingFlow.value = true
            errorCodeFlow.value = null
            try {
                val result = notificationRepository.runRetentionSweep(uiState.value.settings)
                databaseBytesFlow.value = notificationRepository.measureDatabaseBytes()
                _events.emit(RetentionEvent.SweepCompleted(result))
            } catch (_: Exception) {
                errorCodeFlow.value = "E-DB-WRITE"
                _events.emit(RetentionEvent.OperationFailed)
            } finally {
                isWorkingFlow.value = false
            }
        }
    }

    fun executeBulkDelete(scope: BulkDeleteScope) {
        if (isWorkingFlow.value) return
        val snapshot = uiState.value
        viewModelScope.launch {
            isWorkingFlow.value = true
            errorCodeFlow.value = null
            try {
                val deletedCount = when (scope) {
                    BulkDeleteScope.ALL -> notificationRepository.deleteAllRecords()
                    BulkDeleteScope.OLDER_THAN_RETENTION ->
                        notificationRepository.deleteRecordsOlderThan(snapshot.settings.retentionDays)
                    BulkDeleteScope.DISMISSED -> notificationRepository.deleteDismissedRecords()
                    BulkDeleteScope.HIDDEN -> notificationRepository.deleteHiddenRecords()
                    BulkDeleteScope.SYSTEM -> notificationRepository.deleteSystemRecords()
                    BulkDeleteScope.SELECTED_GROUPS -> {
                        val selected = snapshot.selectedGroups
                        val packages = selected.flatMap { name ->
                            latestGroupMemberships[name].orEmpty()
                        }.toSet()
                        val removed = groupRepository.deleteNotificationsForPackages(packages)
                        selectedGroupsFlow.value = emptySet()
                        removed
                    }
                }
                databaseBytesFlow.value = notificationRepository.measureDatabaseBytes()
                _events.emit(RetentionEvent.Deleted(deletedCount))
            } catch (_: Exception) {
                errorCodeFlow.value = "E-DB-WRITE"
                _events.emit(RetentionEvent.OperationFailed)
            } finally {
                isWorkingFlow.value = false
            }
        }
    }

    fun executeFullReset() {
        if (isWorkingFlow.value) return
        viewModelScope.launch {
            isWorkingFlow.value = true
            errorCodeFlow.value = null
            try {
                onPerformFullReset()
                selectedGroupsFlow.value = emptySet()
                databaseBytesFlow.value = 0L
                _events.emit(RetentionEvent.FullResetCompleted)
            } catch (_: Exception) {
                errorCodeFlow.value = "E-DB-WRITE"
                _events.emit(RetentionEvent.OperationFailed)
            } finally {
                isWorkingFlow.value = false
            }
        }
    }

    class Factory(
        private val appContainer: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(RetentionViewModel::class.java))
            return RetentionViewModel(
                settingsRepository = appContainer.settingsRepository,
                notificationRepository = appContainer.notificationRepository,
                groupRepository = appContainer.groupRepository,
                onPerformFullReset = { appContainer.wipeAllDataAndReset() },
            ) as T
        }
    }
}
