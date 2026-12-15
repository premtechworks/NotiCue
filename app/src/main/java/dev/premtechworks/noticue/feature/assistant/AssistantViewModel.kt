package dev.premtechworks.noticue.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.repository.DeletedRecordUndoToken
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.assistant.AssistantDigestCalculator
import dev.premtechworks.noticue.domain.assistant.AssistantDigestSummary
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationTag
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

sealed interface AssistantDigestState {
    data object Pending : AssistantDigestState
    data object Loading : AssistantDigestState
    data class Error(val errorCode: String) : AssistantDigestState
    data class Loaded(val summary: AssistantDigestSummary) : AssistantDigestState
}

data class AssistantDetailSelection(
    val packageName: String,
    val highlightedRecordId: Long,
)

data class AssistantUiState(
    val assistantEnabled: Boolean = true,
    val autoCopyOtp: Boolean = false,
    val digestState: AssistantDigestState = AssistantDigestState.Pending,
    val selectedTagSheet: NotificationTag? = null,
    val tagSheetRecords: List<NotificationItem> = emptyList(),
    val selectedDetail: AssistantDetailSelection? = null,
    val detailRecords: List<NotificationItem> = emptyList(),
    val appProfiles: Map<String, AppProfileItem> = emptyMap(),
    val swipeResetNonce: Int = 0,
)

private sealed interface AssistantRawData {
    data object Loading : AssistantRawData
    data class Success(
        val records: List<NotificationItem>,
        val profiles: List<AppProfileItem>,
    ) : AssistantRawData
    data class Failure(val errorCode: String) : AssistantRawData
}

/**
 * ViewModel for the local Assistant screen (SPEC.md F-27, F-28, F-29; DESIGN.md D-18, D-07).
 *
 * - Keeps master and auto-copy toggles usable even if the digest query fails (D-18, AC-29.3).
 * - Computes 24-hour tag digest strictly from stored local records (F-29 AC-29.1).
 * - Feeds exact matching records into the shared TagResultsBottomSheet (D-07) and AppHistoryBottomSheet (D-05).
 */
class AssistantViewModel(
    private val repository: NotificationRepository,
    private val settingsRepository: SettingsRepository,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val delayedLoadingElapsedFlow = MutableStateFlow(false)
    private val selectedTagSheetFlow = MutableStateFlow<NotificationTag?>(null)
    private val selectedDetailFlow = MutableStateFlow<AssistantDetailSelection?>(null)
    private val swipeResetNonceFlow = MutableStateFlow(0)

    private val _snackbarEvents = MutableSharedFlow<HistorySnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<HistorySnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    private fun combineRawData(
        recordsState: RepositoryLoadState<List<NotificationItem>>,
        profilesState: RepositoryLoadState<List<AppProfileItem>>,
    ): AssistantRawData = when {
        recordsState is RepositoryLoadState.Failed ||
            profilesState is RepositoryLoadState.Failed -> AssistantRawData.Failure(ERROR_CODE_DIGEST_READ)
        recordsState is RepositoryLoadState.Ready &&
            profilesState is RepositoryLoadState.Ready -> AssistantRawData.Success(
            records = recordsState.data,
            profiles = profilesState.data,
        )
        else -> AssistantRawData.Loading
    }

    private val rawDataFlow = combine(
        repository.allNotificationsState,
        repository.appProfilesState,
        ::combineRawData,
    )

    private data class UiOverlays(
        val selectedTagSheet: NotificationTag?,
        val selectedDetail: AssistantDetailSelection?,
        val swipeResetNonce: Int,
        val loadingElapsed: Boolean,
    )

    private val overlaysFlow = combine(
        selectedTagSheetFlow,
        selectedDetailFlow,
        swipeResetNonceFlow,
        delayedLoadingElapsedFlow,
    ) { tagSheet, detail, resetNonce, loadingElapsed ->
        UiOverlays(
            selectedTagSheet = tagSheet,
            selectedDetail = detail,
            swipeResetNonce = resetNonce,
            loadingElapsed = loadingElapsed,
        )
    }

    private fun buildInitialUiState(): AssistantUiState {
        val raw = combineRawData(
            recordsState = repository.allNotificationsState.value,
            profilesState = repository.appProfilesState.value,
        )
        return when (raw) {
            is AssistantRawData.Success -> AssistantUiState(
                digestState = AssistantDigestState.Loaded(
                    AssistantDigestCalculator.computeDigest(
                        records = raw.records,
                        nowMillis = clock(),
                    ),
                ),
                appProfiles = raw.profiles.associateBy { it.packageName },
            )
            is AssistantRawData.Failure -> AssistantUiState(
                digestState = AssistantDigestState.Error(raw.errorCode),
            )
            AssistantRawData.Loading -> AssistantUiState()
        }
    }

    val uiState: StateFlow<AssistantUiState> = combine(
        settingsRepository.settingsFlow,
        rawDataFlow,
        overlaysFlow,
    ) { settings, rawData, overlays ->
        when (rawData) {
            AssistantRawData.Loading -> AssistantUiState(
                assistantEnabled = settings.assistantEnabled,
                autoCopyOtp = settings.autoCopyOtp,
                digestState = if (overlays.loadingElapsed) {
                    AssistantDigestState.Loading
                } else {
                    AssistantDigestState.Pending
                },
                selectedTagSheet = overlays.selectedTagSheet,
                selectedDetail = overlays.selectedDetail,
                swipeResetNonce = overlays.swipeResetNonce,
            )
            is AssistantRawData.Failure -> AssistantUiState(
                assistantEnabled = settings.assistantEnabled,
                autoCopyOtp = settings.autoCopyOtp,
                digestState = AssistantDigestState.Error(rawData.errorCode),
                selectedTagSheet = overlays.selectedTagSheet,
                selectedDetail = overlays.selectedDetail,
                swipeResetNonce = overlays.swipeResetNonce,
            )
            is AssistantRawData.Success -> {
                val now = clock()
                val summary = AssistantDigestCalculator.computeDigest(
                    records = rawData.records,
                    nowMillis = now,
                )
                val tagSheetRecords = overlays.selectedTagSheet?.let { tag ->
                    AssistantDigestCalculator.filterTagInLast24Hours(
                        records = rawData.records,
                        tag = tag,
                        nowMillis = now,
                    )
                }.orEmpty()
                val detailRecords = overlays.selectedDetail?.let { sel ->
                    rawData.records.filter { it.packageName == sel.packageName }
                }.orEmpty()
                AssistantUiState(
                    assistantEnabled = settings.assistantEnabled,
                    autoCopyOtp = settings.autoCopyOtp,
                    digestState = AssistantDigestState.Loaded(summary),
                    selectedTagSheet = overlays.selectedTagSheet,
                    tagSheetRecords = tagSheetRecords,
                    selectedDetail = overlays.selectedDetail,
                    detailRecords = detailRecords,
                    appProfiles = rawData.profiles.associateBy { it.packageName },
                    swipeResetNonce = overlays.swipeResetNonce,
                )
            }
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    fun setAssistantEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAssistantEnabled(enabled)
        }
    }

    fun setAutoCopyOtp(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoCopyOtp(enabled)
        }
    }

    fun openTagSheet(tag: NotificationTag) {
        selectedTagSheetFlow.value = tag
    }

    fun closeTagSheet() {
        selectedTagSheetFlow.value = null
    }

    fun openDetail(item: NotificationItem) {
        selectedDetailFlow.value = AssistantDetailSelection(
            packageName = item.packageName,
            highlightedRecordId = item.id,
        )
    }

    fun closeDetail() {
        selectedDetailFlow.value = null
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        repository.retrySharedStreams()
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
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
                .onSuccess { swipeResetNonceFlow.value += 1 }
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
                .onSuccess { swipeResetNonceFlow.value += 1 }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun dismissIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.dismissRecords(ids) }
                .onSuccess { count ->
                    if (count > 0) _snackbarEvents.tryEmit(HistorySnackbarEvent.DismissedMany(ids))
                }
                .onFailure { _snackbarEvents.tryEmit(HistorySnackbarEvent.ActionFailed) }
        }
    }

    fun deleteIdsPermanent(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.deleteRecordsPermanent(ids) }
                .onSuccess { count ->
                    if (count > 0) _snackbarEvents.tryEmit(HistorySnackbarEvent.DeletedMany(count))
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
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantViewModel::class.java))
            return AssistantViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
            ) as T
        }
    }

    companion object {
        const val ERROR_CODE_DIGEST_READ = "ERR-ASSISTANT-READ"
    }
}
