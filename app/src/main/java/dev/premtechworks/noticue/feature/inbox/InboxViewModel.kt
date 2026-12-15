package dev.premtechworks.noticue.feature.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.repository.DeletedRecordUndoToken
import dev.premtechworks.noticue.data.repository.GroupRepository
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.groups.GroupResolver
import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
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

data class GroupFilterOption(
    val name: String?, // null represents "All"
    val count: Int,
)

sealed interface InboxListContentState {
    /** Initial <300 ms quiet phase to prevent empty-state or skeleton flash (F-18 AC-18.2, AC-18.4). */
    data object Pending : InboxListContentState

    /** Shown only when initial read exceeds 300 ms (F-18 AC-18.2). */
    data object Loading : InboxListContentState

    /** Read failure with stable code and retry action (F-18 AC-18.3). */
    data class Error(val errorCode: String) : InboxListContentState

    /** Loaded successfully; [entries] are consolidated per app for the current tab/filter. */
    data class Loaded(
        val entries: List<ConsolidatedInboxEntry>,
        val allVisibleActiveIds: List<Long>,
        val activeCount: Int,
        val dismissedCount: Int,
        val groupOptions: List<GroupFilterOption>,
    ) : InboxListContentState
}

data class InboxUiState(
    val selectedTab: NotificationStatus = NotificationStatus.ACTIVE,
    val selectedGroup: String? = null,
    val hiddenOnly: Boolean = false,
    val isRefreshing: Boolean = false,
    val capturePausedBannerDismissed: Boolean = false,
    val selectedPackageForDetail: String? = null,
    val swipeResetNonce: Int = 0,
    val contentState: InboxListContentState = InboxListContentState.Pending,
    val allRecordsForDetail: List<NotificationItem> = emptyList(),
    val appProfiles: Map<String, AppProfileItem> = emptyMap(),
)

sealed interface HistorySnackbarEvent {
    data class DismissedOne(val recordId: Long) : HistorySnackbarEvent
    data class DismissedMany(val recordIds: List<Long>) : HistorySnackbarEvent
    data class DeletedOne(val undoToken: DeletedRecordUndoToken) : HistorySnackbarEvent
    data class DeletedManyForUndo(val undoTokens: List<DeletedRecordUndoToken>) : HistorySnackbarEvent
    data class DeletedMany(val count: Int) : HistorySnackbarEvent
    data object ActionFailed : HistorySnackbarEvent
}

private sealed interface RawRepoSnapshot {
    data object Loading : RawRepoSnapshot
    data class Success(
        val records: List<NotificationItem>,
        val profiles: List<AppProfileItem>,
        val groups: List<AppGroup>,
    ) : RawRepoSnapshot
    data class Failure(val errorCode: String) : RawRepoSnapshot
}

/**
 * ViewModel for Inbox, Filter Sheet, and Per-App History Detail (SPEC.md F-11..F-18, F-22; DESIGN.md D-02..D-05).
 */
class InboxViewModel(
    private val repository: NotificationRepository,
    private val groupRepository: GroupRepository,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val selectedTabFlow = MutableStateFlow(NotificationStatus.ACTIVE)
    private val selectedGroupFlow = MutableStateFlow<String?>(null)
    private val hiddenOnlyFlow = MutableStateFlow(false)
    private val isRefreshingFlow = MutableStateFlow(false)
    private val captureBannerDismissedFlow = MutableStateFlow(false)
    private val selectedDetailPackageFlow = MutableStateFlow<String?>(null)
    private val swipeResetNonceFlow = MutableStateFlow(0)
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)

    private val _snackbarEvents = MutableSharedFlow<HistorySnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<HistorySnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        // F-18 AC-18.2: Only surface skeleton loading if the first read takes longer than 300 ms.
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    private fun combineSnapshots(
        recordsState: RepositoryLoadState<List<NotificationItem>>,
        profilesState: RepositoryLoadState<List<AppProfileItem>>,
        groupsState: RepositoryLoadState<List<AppGroup>>,
    ): RawRepoSnapshot = when {
        recordsState is RepositoryLoadState.Failed ||
            profilesState is RepositoryLoadState.Failed ||
            groupsState is RepositoryLoadState.Failed -> RawRepoSnapshot.Failure(ERROR_CODE_DB_READ)
        recordsState is RepositoryLoadState.Ready &&
            profilesState is RepositoryLoadState.Ready &&
            groupsState is RepositoryLoadState.Ready -> RawRepoSnapshot.Success(
            records = recordsState.data,
            profiles = profilesState.data,
            groups = groupsState.data,
        )
        else -> RawRepoSnapshot.Loading
    }

    private val rawDataFlow = combine(
        repository.allNotificationsState,
        repository.appProfilesState,
        groupRepository.groupsState,
        ::combineSnapshots,
    )

    private data class FilterSelection(
        val tab: NotificationStatus = NotificationStatus.ACTIVE,
        val group: String? = null,
        val hiddenOnly: Boolean = false,
        val isRefreshing: Boolean = false,
        val bannerDismissed: Boolean = false,
        val detailPackage: String? = null,
        val swipeResetNonce: Int = 0,
    )

    private val filterFlow = combine(
        selectedTabFlow,
        selectedGroupFlow,
        hiddenOnlyFlow,
        isRefreshingFlow,
        captureBannerDismissedFlow,
    ) { tab, group, hiddenOnly, refreshing, bannerDismissed ->
        FilterSelection(
            tab = tab,
            group = group,
            hiddenOnly = hiddenOnly,
            isRefreshing = refreshing,
            bannerDismissed = bannerDismissed,
            detailPackage = null,
            swipeResetNonce = 0,
        )
    }.combine(selectedDetailPackageFlow) { selection, detailPkg ->
        selection.copy(detailPackage = detailPkg)
    }.combine(swipeResetNonceFlow) { selection, nonce ->
        selection.copy(swipeResetNonce = nonce)
    }

    private fun buildInitialUiState(): InboxUiState {
        val snapshot = combineSnapshots(
            recordsState = repository.allNotificationsState.value,
            profilesState = repository.appProfilesState.value,
            groupsState = groupRepository.groupsState.value,
        )
        return when (snapshot) {
            is RawRepoSnapshot.Success -> buildLoadedState(snapshot, FilterSelection())
            is RawRepoSnapshot.Failure -> InboxUiState(
                contentState = InboxListContentState.Error(snapshot.errorCode),
            )
            RawRepoSnapshot.Loading -> InboxUiState()
        }
    }

    val uiState: StateFlow<InboxUiState> = combine(
        rawDataFlow,
        filterFlow,
        delayedLoadingElapsedFlow,
    ) { snapshot, filter, loadingElapsed ->
        when (snapshot) {
            RawRepoSnapshot.Loading -> InboxUiState(
                selectedTab = filter.tab,
                selectedGroup = filter.group,
                hiddenOnly = filter.hiddenOnly,
                isRefreshing = filter.isRefreshing,
                capturePausedBannerDismissed = filter.bannerDismissed,
                selectedPackageForDetail = filter.detailPackage,
                swipeResetNonce = filter.swipeResetNonce,
                contentState = if (loadingElapsed) {
                    InboxListContentState.Loading
                } else {
                    InboxListContentState.Pending
                },
            )
            is RawRepoSnapshot.Failure -> InboxUiState(
                selectedTab = filter.tab,
                selectedGroup = filter.group,
                hiddenOnly = filter.hiddenOnly,
                isRefreshing = false,
                capturePausedBannerDismissed = filter.bannerDismissed,
                selectedPackageForDetail = filter.detailPackage,
                swipeResetNonce = filter.swipeResetNonce,
                contentState = InboxListContentState.Error(snapshot.errorCode),
            )
            is RawRepoSnapshot.Success -> buildLoadedState(snapshot, filter)
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    private fun buildLoadedState(
        snapshot: RawRepoSnapshot.Success,
        filter: FilterSelection,
    ): InboxUiState {
        val profileMap = snapshot.profiles.associateBy { it.packageName }

        // Apply hidden-only filter first so group counts reflect the active hidden filter
        val hiddenScoped = if (filter.hiddenOnly) {
            snapshot.records.filter { it.hiddenFromShade }
        } else {
            snapshot.records
        }

        // Build group filter options from persisted custom + seeded groups (F-14, F-22, F-23)
        val groupMemberships = GroupResolver.resolveGroupMemberships(
            groups = snapshot.groups,
            profiles = snapshot.profiles,
        )

        val groupOptions = buildList {
            add(GroupFilterOption(name = null, count = hiddenScoped.size))
            groupMemberships.forEach { (groupName, packages) ->
                val count = hiddenScoped.count { it.packageName in packages }
                add(GroupFilterOption(name = groupName, count = count))
            }
        }

        // If the selected group was deleted, gracefully fall back to "All"
        val effectiveGroup = filter.group?.takeIf { it in groupMemberships }

        val groupFiltered = if (effectiveGroup == null) {
            hiddenScoped
        } else {
            val allowedPackages = groupMemberships[effectiveGroup].orEmpty()
            hiddenScoped.filter { item -> item.packageName in allowedPackages }
        }

        val activeItems = groupFiltered.filter { it.status == NotificationStatus.ACTIVE }
        val dismissedItems = groupFiltered.filter { it.status == NotificationStatus.DISMISSED }
        val visibleItems = if (filter.tab == NotificationStatus.ACTIVE) activeItems else dismissedItems

        // Consolidate notifications per application package in the main Inbox feed (F-11, F-12)
        val consolidatedEntries = InboxConsolidator.consolidate(
            visibleItems = visibleItems,
            allRecords = snapshot.records,
        )

        val detailRecords = filter.detailPackage?.let { pkg ->
            snapshot.records.filter { it.packageName == pkg }
        } ?: emptyList()

        return InboxUiState(
            selectedTab = filter.tab,
            selectedGroup = effectiveGroup,
            hiddenOnly = filter.hiddenOnly,
            isRefreshing = filter.isRefreshing,
            capturePausedBannerDismissed = filter.bannerDismissed,
            selectedPackageForDetail = filter.detailPackage,
            swipeResetNonce = filter.swipeResetNonce,
            contentState = InboxListContentState.Loaded(
                entries = consolidatedEntries,
                allVisibleActiveIds = activeItems.map { it.id },
                activeCount = activeItems.size,
                dismissedCount = dismissedItems.size,
                groupOptions = groupOptions,
            ),
            allRecordsForDetail = detailRecords,
            appProfiles = profileMap,
        )
    }

    fun selectTab(tab: NotificationStatus) {
        selectedTabFlow.value = tab
    }

    fun selectGroup(group: String?) {
        selectedGroupFlow.value = group
    }

    fun toggleHiddenOnly() {
        hiddenOnlyFlow.value = !hiddenOnlyFlow.value
    }

    fun clearFilters() {
        selectedGroupFlow.value = null
        hiddenOnlyFlow.value = false
    }

    fun dismissCapturePausedBanner() {
        captureBannerDismissedFlow.value = true
    }

    fun openAppHistory(packageName: String) {
        selectedDetailPackageFlow.value = packageName
    }

    fun closeAppHistory() {
        selectedDetailPackageFlow.value = null
    }

    fun refresh() {
        viewModelScope.launch {
            isRefreshingFlow.value = true
            repository.retrySharedStreams()
            groupRepository.retrySharedStreams()
            delay(200L)
            isRefreshingFlow.value = false
        }
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        repository.retrySharedStreams()
        groupRepository.retrySharedStreams()
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    fun dismissConsolidatedEntry(entry: ConsolidatedInboxEntry) {
        val ids = entry.recordIds
        if (ids.isEmpty()) return
        if (ids.size == 1) {
            dismissRecord(entry.representative)
            return
        }
        viewModelScope.launch {
            runCatching { repository.dismissRecords(ids) }
                .onSuccess { count ->
                    if (count > 0) {
                        _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedMany(ids))
                    } else {
                        swipeResetNonceFlow.value += 1
                    }
                }
                .onFailure {
                    swipeResetNonceFlow.value += 1
                    _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed)
                }
        }
    }

    fun deleteConsolidatedEntry(entry: ConsolidatedInboxEntry) {
        val ids = entry.recordIds
        if (ids.isEmpty()) return
        if (ids.size == 1) {
            deleteRecord(entry.representative)
            return
        }
        viewModelScope.launch {
            runCatching { repository.deleteRecordsForUndo(ids) }
                .onSuccess { tokens ->
                    if (tokens.size == 1) {
                        _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedOne(tokens.first()))
                    } else if (tokens.isNotEmpty()) {
                        _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedManyForUndo(tokens))
                    } else {
                        swipeResetNonceFlow.value += 1
                    }
                }
                .onFailure {
                    swipeResetNonceFlow.value += 1
                    _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed)
                }
        }
    }

    fun dismissRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching { repository.dismissRecord(item.id) }
                .onSuccess { changed ->
                    if (changed) {
                        _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedOne(item.id))
                    } else {
                        swipeResetNonceFlow.value += 1
                    }
                }
                .onFailure {
                    swipeResetNonceFlow.value += 1
                    _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed)
                }
        }
    }

    fun undoDismiss(recordIds: List<Long>) {
        viewModelScope.launch {
            runCatching { repository.restoreDismissedRecords(recordIds) }
                .onSuccess {
                    swipeResetNonceFlow.value += 1
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun deleteRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching { repository.deleteRecordForUndo(item.id) }
                .onSuccess { token ->
                    if (token != null) {
                        _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedOne(token))
                    } else {
                        swipeResetNonceFlow.value += 1
                    }
                }
                .onFailure {
                    swipeResetNonceFlow.value += 1
                    _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed)
                }
        }
    }

    fun undoDelete(token: DeletedRecordUndoToken) {
        viewModelScope.launch {
            runCatching { repository.restoreDeletedRecord(token) }
                .onSuccess {
                    swipeResetNonceFlow.value += 1
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun undoDeleteMany(tokens: List<DeletedRecordUndoToken>) {
        viewModelScope.launch {
            runCatching { repository.restoreDeletedRecords(tokens) }
                .onSuccess {
                    swipeResetNonceFlow.value += 1
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun dismissAllVisibleActive() {
        val loaded = uiState.value.contentState as? InboxListContentState.Loaded ?: return
        if (uiState.value.selectedTab != NotificationStatus.ACTIVE) return
        val ids = loaded.allVisibleActiveIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.dismissRecords(ids) }
                .onSuccess { count ->
                    if (count > 0) _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedMany(ids))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun dismissAllForPackage(packageName: String) {
        viewModelScope.launch {
            runCatching { repository.dismissAllForPackage(packageName) }
                .onSuccess { ids ->
                    if (ids.isNotEmpty()) _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedMany(ids))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun deleteAllForPackage(packageName: String) {
        viewModelScope.launch {
            runCatching { repository.deleteAllForPackage(packageName) }
                .onSuccess { count ->
                    if (count > 0) _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedMany(count))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    class Factory(
        private val repository: NotificationRepository,
        private val groupRepository: GroupRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(InboxViewModel::class.java))
            return InboxViewModel(repository, groupRepository) as T
        }
    }

    companion object {
        const val ERROR_CODE_DB_READ = "ERR-DB-READ"
    }
}
