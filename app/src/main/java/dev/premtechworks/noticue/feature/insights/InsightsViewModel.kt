package dev.premtechworks.noticue.feature.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.repository.DeletedRecordUndoToken
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.insights.InsightsCalculator
import dev.premtechworks.noticue.domain.insights.InsightsRange
import dev.premtechworks.noticue.domain.insights.InsightsSummary
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

sealed interface InsightsContentState {
    data object Pending : InsightsContentState
    data object Loading : InsightsContentState
    data class Error(val errorCode: String) : InsightsContentState
    data class Loaded(val summary: InsightsSummary) : InsightsContentState
}

data class InsightsDetailSelection(
    val packageName: String,
    val appLabel: String,
)

data class InsightsUiState(
    val selectedRange: InsightsRange = InsightsRange.SEVEN_DAYS,
    val contentState: InsightsContentState = InsightsContentState.Pending,
    val otherExpanded: Boolean = false,
    val selectedDetail: InsightsDetailSelection? = null,
    val detailRecords: List<NotificationItem> = emptyList(),
    val swipeResetNonce: Int = 0,
)

private sealed interface AggregateLoadResult {
    data object Pending : AggregateLoadResult
    data class Ready(val summary: InsightsSummary) : AggregateLoadResult
    data class Failed(val errorCode: String) : AggregateLoadResult
}

/**
 * ViewModel for the local Insights screen (SPEC.md F-32, F-33, PR-10; DESIGN.md D-14, §7.5).
 *
 * - Runs per-app notification & suppression aggregation strictly via SQLite GROUP BY queries
 *   using local-zone day boundaries (AC-32.1, AC-32.2, AC-32.3).
 * - Preserves the selected range selector during loading and error states (D-14).
 * - Switches ranges smoothly without emitting a full-screen loading flash (D-14).
 * - Feeds range-scoped records for a tapped app into the shared AppHistoryBottomSheet (D-05).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModel(
    private val repository: NotificationRepository,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
) : ViewModel() {

    private val selectedRangeFlow = MutableStateFlow(InsightsRange.SEVEN_DAYS)
    private val retryNonceFlow = MutableStateFlow(0)
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)
    private val otherExpandedFlow = MutableStateFlow(false)
    private val selectedDetailFlow = MutableStateFlow<InsightsDetailSelection?>(null)
    private val swipeResetNonceFlow = MutableStateFlow(0)

    private val _snackbarEvents = MutableSharedFlow<HistorySnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<HistorySnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    private val aggregateStream = combine(
        selectedRangeFlow,
        retryNonceFlow,
    ) { range, _ -> range }
        .flatMapLatest { range ->
            val rangeStartMillis = InsightsCalculator.computeRangeStartMillis(
                range = range,
                nowMillis = clock(),
                zoneId = zoneIdProvider(),
            )
            repository.observeInsightsAggregates(sinceMillis = rangeStartMillis)
                .map<_, AggregateLoadResult> { rows ->
                    AggregateLoadResult.Ready(
                        InsightsCalculator.buildSummary(
                            range = range,
                            rangeStartMillis = rangeStartMillis,
                            aggregates = rows,
                        ),
                    )
                }
                .flowOn(computeDispatcher)
                .catch { emit(AggregateLoadResult.Failed(ERROR_CODE_INSIGHTS_READ)) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AggregateLoadResult.Pending,
        )

    private data class UiOverlays(
        val selectedRange: InsightsRange,
        val otherExpanded: Boolean,
        val selectedDetail: InsightsDetailSelection?,
        val swipeResetNonce: Int,
        val loadingElapsed: Boolean,
    )

    private val overlaysFlow = combine(
        selectedRangeFlow,
        otherExpandedFlow,
        selectedDetailFlow,
        swipeResetNonceFlow,
        delayedLoadingElapsedFlow,
    ) { range, otherExpanded, detail, resetNonce, loadingElapsed ->
        UiOverlays(
            selectedRange = range,
            otherExpanded = otherExpanded,
            selectedDetail = detail,
            swipeResetNonce = resetNonce,
            loadingElapsed = loadingElapsed,
        )
    }

    val uiState: StateFlow<InsightsUiState> = combine(
        aggregateStream,
        repository.allNotificationsState,
        overlaysFlow,
    ) { aggregateResult, recordsState, overlays ->
        val contentState = when (aggregateResult) {
            AggregateLoadResult.Pending -> if (overlays.loadingElapsed) {
                InsightsContentState.Loading
            } else {
                InsightsContentState.Pending
            }
            is AggregateLoadResult.Failed -> InsightsContentState.Error(aggregateResult.errorCode)
            is AggregateLoadResult.Ready -> InsightsContentState.Loaded(aggregateResult.summary)
        }

        val activeSummary = (aggregateResult as? AggregateLoadResult.Ready)?.summary
        val detail = overlays.selectedDetail
        val detailRecords = if (detail != null && activeSummary != null && recordsState is RepositoryLoadState.Ready) {
            recordsState.data.filter { item ->
                item.packageName == detail.packageName && item.postedAt >= activeSummary.rangeStartMillis
            }
        } else {
            emptyList()
        }

        InsightsUiState(
            selectedRange = overlays.selectedRange,
            contentState = contentState,
            otherExpanded = overlays.otherExpanded,
            selectedDetail = detail,
            detailRecords = detailRecords,
            swipeResetNonce = overlays.swipeResetNonce,
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = InsightsUiState(),
        )

    fun selectRange(range: InsightsRange) {
        if (selectedRangeFlow.value == range) return
        otherExpandedFlow.value = false
        selectedRangeFlow.value = range
    }

    fun toggleOtherExpanded() {
        otherExpandedFlow.value = !otherExpandedFlow.value
    }

    fun openAppHistory(packageName: String, appLabel: String) {
        selectedDetailFlow.value = InsightsDetailSelection(
            packageName = packageName,
            appLabel = appLabel,
        )
    }

    fun closeAppHistory() {
        selectedDetailFlow.value = null
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        retryNonceFlow.value += 1
        repository.retrySharedStreams()
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    fun dismissRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching {
                val changed = repository.dismissRecord(item.id)
                if (changed) {
                    _snackbarEvents.emit(HistorySnackbarEvent.DismissedOne(item.id))
                }
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun deleteRecord(item: NotificationItem) {
        viewModelScope.launch {
            runCatching {
                val token = repository.deleteRecordForUndo(item.id)
                if (token != null) {
                    _snackbarEvents.emit(HistorySnackbarEvent.DeletedOne(token))
                }
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun dismissAllScopedForSelectedApp() {
        val activeIds = uiState.value.detailRecords
            .filter { it.status == NotificationStatus.ACTIVE }
            .map { it.id }
        if (activeIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val changed = repository.dismissRecords(activeIds)
                if (changed > 0) {
                    _snackbarEvents.emit(HistorySnackbarEvent.DismissedMany(activeIds))
                }
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun deleteAllScopedForSelectedApp() {
        val scopedIds = uiState.value.detailRecords.map { it.id }
        if (scopedIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val deleted = repository.deleteRecordsPermanent(scopedIds)
                if (deleted > 0) {
                    _snackbarEvents.emit(HistorySnackbarEvent.DeletedMany(deleted))
                }
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun undoDismiss(ids: List<Long>) {
        viewModelScope.launch {
            runCatching {
                repository.restoreDismissedRecords(ids)
                swipeResetNonceFlow.value += 1
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun undoDelete(token: DeletedRecordUndoToken) {
        viewModelScope.launch {
            runCatching {
                repository.restoreDeletedRecord(token)
                swipeResetNonceFlow.value += 1
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    fun undoDeleteMany(tokens: List<DeletedRecordUndoToken>) {
        viewModelScope.launch {
            runCatching {
                repository.restoreDeletedRecords(tokens)
                swipeResetNonceFlow.value += 1
            }.onFailure {
                _snackbarEvents.emit(HistorySnackbarEvent.ActionFailed)
            }
        }
    }

    class Factory(
        private val repository: NotificationRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return InsightsViewModel(repository = repository) as T
        }
    }

    companion object {
        private const val ERROR_CODE_INSIGHTS_READ = "ERR-INSIGHTS-READ"
    }
}
