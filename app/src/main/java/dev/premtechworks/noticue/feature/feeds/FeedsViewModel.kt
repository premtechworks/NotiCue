package dev.premtechworks.noticue.feature.feeds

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
import dev.premtechworks.noticue.domain.model.FeedChipOption
import dev.premtechworks.noticue.domain.model.FeedPresentationMode
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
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

sealed interface FeedsContentState {
    data object Pending : FeedsContentState
    data object Loading : FeedsContentState
    data class Error(val errorCode: String) : FeedsContentState
    data class Loaded(
        val items: List<NotificationItem>,
        val chips: List<FeedChipOption>,
        val activeCount: Int,
        val dismissedCount: Int,
        val hasAnyContentRecords: Boolean,
    ) : FeedsContentState
}

data class FeedsUiState(
    val selectedTab: NotificationStatus = NotificationStatus.ACTIVE,
    val selectedChipKey: String? = null,
    val presentationMode: FeedPresentationMode = FeedPresentationMode.LIST,
    val selectedPackageForDetail: String? = null,
    val swipeResetNonce: Int = 0,
    val contentState: FeedsContentState = FeedsContentState.Pending,
    val allRecordsForDetail: List<NotificationItem> = emptyList(),
    val appProfiles: Map<String, AppProfileItem> = emptyMap(),
)

private sealed interface FeedsRawSnapshot {
    data object Loading : FeedsRawSnapshot
    data class Success(
        val records: List<NotificationItem>,
        val profiles: List<AppProfileItem>,
        val groups: List<AppGroup>,
    ) : FeedsRawSnapshot
    data class Failure(val errorCode: String) : FeedsRawSnapshot
}

/**
 * ViewModel for the Feeds reading destination (SPEC.md F-24, F-18; DESIGN.md D-08).
 *
 * - Surfaces content-type apps (News, Audio, Video, Images) plus manual overrides via Groups.
 * - Preserves selected chip and List/Grid presentation across Active/Dismissed tab switches (AC-24.4).
 */
class FeedsViewModel(
    private val notificationRepository: NotificationRepository,
    private val groupRepository: GroupRepository,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val selectedTabFlow = MutableStateFlow(NotificationStatus.ACTIVE)
    private val selectedChipKeyFlow = MutableStateFlow<String?>(null)
    private val presentationModeFlow = MutableStateFlow(FeedPresentationMode.LIST)
    private val selectedDetailPackageFlow = MutableStateFlow<String?>(null)
    private val swipeResetNonceFlow = MutableStateFlow(0)
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)

    private val _snackbarEvents = MutableSharedFlow<HistorySnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<HistorySnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
        viewModelScope.launch {
            runCatching { groupRepository.syncDerivedGroupsFromProfiles() }
        }
    }

    private fun combineSnapshots(
        recordsState: RepositoryLoadState<List<NotificationItem>>,
        profilesState: RepositoryLoadState<List<AppProfileItem>>,
        groupsState: RepositoryLoadState<List<AppGroup>>,
    ): FeedsRawSnapshot = when {
        recordsState is RepositoryLoadState.Failed ||
            profilesState is RepositoryLoadState.Failed ||
            groupsState is RepositoryLoadState.Failed -> FeedsRawSnapshot.Failure(ERROR_CODE_FEEDS_READ)
        recordsState is RepositoryLoadState.Ready &&
            profilesState is RepositoryLoadState.Ready &&
            groupsState is RepositoryLoadState.Ready -> FeedsRawSnapshot.Success(
            records = recordsState.data,
            profiles = profilesState.data,
            groups = groupsState.data,
        )
        else -> FeedsRawSnapshot.Loading
    }

    private val rawDataFlow = combine(
        notificationRepository.allNotificationsState,
        notificationRepository.appProfilesState,
        groupRepository.groupsState,
        ::combineSnapshots,
    )

    private data class FeedsControls(
        val tab: NotificationStatus = NotificationStatus.ACTIVE,
        val chipKey: String? = null,
        val presentation: FeedPresentationMode = FeedPresentationMode.LIST,
        val detailPackage: String? = null,
        val swipeResetNonce: Int = 0,
    )

    private val controlsFlow = combine(
        selectedTabFlow,
        selectedChipKeyFlow,
        presentationModeFlow,
        selectedDetailPackageFlow,
        swipeResetNonceFlow,
    ) { tab, chip, presentation, detailPkg, nonce ->
        FeedsControls(
            tab = tab,
            chipKey = chip,
            presentation = presentation,
            detailPackage = detailPkg,
            swipeResetNonce = nonce,
        )
    }

    private fun buildInitialUiState(): FeedsUiState {
        val snapshot = combineSnapshots(
            recordsState = notificationRepository.allNotificationsState.value,
            profilesState = notificationRepository.appProfilesState.value,
            groupsState = groupRepository.groupsState.value,
        )
        return when (snapshot) {
            is FeedsRawSnapshot.Success -> buildLoadedState(snapshot, FeedsControls())
            is FeedsRawSnapshot.Failure -> FeedsUiState(
                contentState = FeedsContentState.Error(snapshot.errorCode),
            )
            FeedsRawSnapshot.Loading -> FeedsUiState()
        }
    }

    val uiState: StateFlow<FeedsUiState> = combine(
        rawDataFlow,
        controlsFlow,
        delayedLoadingElapsedFlow,
    ) { snapshot, controls, loadingElapsed ->
        when (snapshot) {
            FeedsRawSnapshot.Loading -> FeedsUiState(
                selectedTab = controls.tab,
                selectedChipKey = controls.chipKey,
                presentationMode = controls.presentation,
                selectedPackageForDetail = controls.detailPackage,
                swipeResetNonce = controls.swipeResetNonce,
                contentState = if (loadingElapsed) {
                    FeedsContentState.Loading
                } else {
                    FeedsContentState.Pending
                },
            )
            is FeedsRawSnapshot.Failure -> FeedsUiState(
                selectedTab = controls.tab,
                selectedChipKey = controls.chipKey,
                presentationMode = controls.presentation,
                selectedPackageForDetail = controls.detailPackage,
                swipeResetNonce = controls.swipeResetNonce,
                contentState = FeedsContentState.Error(snapshot.errorCode),
            )
            is FeedsRawSnapshot.Success -> buildLoadedState(snapshot, controls)
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    private fun buildLoadedState(
        snapshot: FeedsRawSnapshot.Success,
        controls: FeedsControls,
    ): FeedsUiState {
        val profileMap = snapshot.profiles.associateBy { it.packageName }
        val chips = GroupResolver.buildFeedChips(
            allRecords = snapshot.records,
            groups = snapshot.groups,
            profiles = profileMap,
            statusTab = controls.tab,
        )

        // If a custom content group was deleted or toggled off Feeds, gracefully reset to "All"
        val effectiveChipKey = controls.chipKey?.takeIf { key ->
            chips.any { it.key == key }
        }

        val activeItems = GroupResolver.filterFeedRecords(
            records = snapshot.records,
            groups = snapshot.groups,
            profiles = profileMap,
            selectedChipKey = effectiveChipKey,
            statusTab = NotificationStatus.ACTIVE,
        )
        val dismissedItems = GroupResolver.filterFeedRecords(
            records = snapshot.records,
            groups = snapshot.groups,
            profiles = profileMap,
            selectedChipKey = effectiveChipKey,
            statusTab = NotificationStatus.DISMISSED,
        )

        val allContentPackages = GroupResolver.resolveContentFeedPackages(snapshot.groups, profileMap)
        val hasAnyContentRecords = snapshot.records.any { it.packageName in allContentPackages }

        val visibleItems = if (controls.tab == NotificationStatus.ACTIVE) activeItems else dismissedItems
        val detailRecords = controls.detailPackage?.let { pkg ->
            snapshot.records.filter { it.packageName == pkg }
        } ?: emptyList()

        return FeedsUiState(
            selectedTab = controls.tab,
            selectedChipKey = effectiveChipKey,
            presentationMode = controls.presentation,
            selectedPackageForDetail = controls.detailPackage,
            swipeResetNonce = controls.swipeResetNonce,
            contentState = FeedsContentState.Loaded(
                items = visibleItems,
                chips = chips,
                activeCount = activeItems.size,
                dismissedCount = dismissedItems.size,
                hasAnyContentRecords = hasAnyContentRecords,
            ),
            allRecordsForDetail = detailRecords,
            appProfiles = profileMap,
        )
    }

    fun selectTab(tab: NotificationStatus) {
        selectedTabFlow.value = tab
    }

    fun selectChip(chipKey: String?) {
        selectedChipKeyFlow.value = chipKey
    }

    fun selectPresentationMode(mode: FeedPresentationMode) {
        presentationModeFlow.value = mode
    }

    fun openAppHistory(packageName: String) {
        selectedDetailPackageFlow.value = packageName
    }

    fun closeAppHistory() {
        selectedDetailPackageFlow.value = null
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        notificationRepository.retrySharedStreams()
        groupRepository.retrySharedStreams()
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    fun dismissRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching { notificationRepository.dismissRecord(item.id) }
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
            runCatching { notificationRepository.restoreDismissedRecords(recordIds) }
                .onSuccess { swipeResetNonceFlow.value += 1 }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun deleteRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching { notificationRepository.deleteRecordForUndo(item.id) }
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
            runCatching { notificationRepository.restoreDeletedRecord(token) }
                .onSuccess { swipeResetNonceFlow.value += 1 }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun undoDeleteMany(tokens: List<DeletedRecordUndoToken>) {
        viewModelScope.launch {
            runCatching { notificationRepository.restoreDeletedRecords(tokens) }
                .onSuccess { swipeResetNonceFlow.value += 1 }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun dismissAllForPackage(packageName: String) {
        viewModelScope.launch {
            runCatching { notificationRepository.dismissAllForPackage(packageName) }
                .onSuccess { ids ->
                    if (ids.isNotEmpty()) _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedMany(ids))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun deleteAllForPackage(packageName: String) {
        viewModelScope.launch {
            runCatching { notificationRepository.deleteAllForPackage(packageName) }
                .onSuccess { count ->
                    if (count > 0) _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedMany(count))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    class Factory(
        private val notificationRepository: NotificationRepository,
        private val groupRepository: GroupRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(FeedsViewModel::class.java))
            return FeedsViewModel(
                notificationRepository = notificationRepository,
                groupRepository = groupRepository,
            ) as T
        }
    }

    companion object {
        const val ERROR_CODE_FEEDS_READ = "ERR-FEEDS-READ"
    }
}
