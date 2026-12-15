package dev.premtechworks.noticue.feature.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import dev.premtechworks.noticue.domain.model.NotificationTag
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SearchScope {
    ALL,
    ACTIVE,
    DISMISSED,
}

data class TagShortcutCount(
    val tag: NotificationTag,
    val count: Int,
)

sealed interface SearchContentState {
    data object Pending : SearchContentState
    data object Loading : SearchContentState
    data class Error(val errorCode: String) : SearchContentState
    data class Initial(
        val totalScopedCount: Int,
    ) : SearchContentState
    data class NoResults(
        val query: String,
        val hasActiveFilters: Boolean = false,
    ) : SearchContentState
    data class Populated(
        val results: List<NotificationItem>,
        val highlightTerms: List<String>,
    ) : SearchContentState
}

data class SearchDetailSelection(
    val packageName: String,
    val highlightedRecordId: Long,
)

/**
 * Asynchronous search results & filter metadata state.
 *
 * Raw text-field input is intentionally excluded from this StateFlow and stored synchronously in
 * [SearchViewModel.searchQuery] so background search emissions can never overwrite the TextField
 * or reset Android's IME InputConnection buffer.
 */
data class SearchUiState(
    val executedQuery: String = "",
    val scope: SearchScope = SearchScope.ALL,
    val selectedSmartTag: NotificationTag? = null,
    val selectedGroup: String? = null,
    val availableGroups: List<String> = emptyList(),
    val tagShortcuts: List<TagShortcutCount> = defaultTagShortcuts(),
    val contentState: SearchContentState = SearchContentState.Pending,
    val selectedDetail: SearchDetailSelection? = null,
    val detailRecords: List<NotificationItem> = emptyList(),
    val appProfiles: Map<String, AppProfileItem> = emptyMap(),
    val swipeResetNonce: Int = 0,
) {
    val activeFilterCount: Int
        get() = (if (scope != SearchScope.ALL) 1 else 0) +
            (if (selectedSmartTag != null) 1 else 0) +
            (if (selectedGroup != null) 1 else 0)
}

private fun defaultTagShortcuts(): List<TagShortcutCount> = listOf(
    TagShortcutCount(NotificationTag.OTP, 0),
    TagShortcutCount(NotificationTag.TRANSACTION, 0),
    TagShortcutCount(NotificationTag.PROMOTIONAL, 0),
)

private sealed interface SearchRawData {
    data object Loading : SearchRawData
    data class Success(
        val records: List<NotificationItem>,
        val profiles: List<AppProfileItem>,
        val groups: List<AppGroup>,
    ) : SearchRawData
    data class Failure(val errorCode: String) : SearchRawData
}

/**
 * ViewModel for offline decrypted full-text Search and tag shortcut panels (SPEC.md F-18, F-25, F-26; DESIGN.md D-06, D-07).
 *
 * - [searchQuery] is updated synchronously on the main thread via Compose Snapshot state so rapid
 *   typing, Backspace, and Clear never drop keystrokes or snap back.
 * - Background query execution is debounced by 300 ms (0 ms on clear/empty) and offloaded to
 *   [Dispatchers.IO] via [flatMapLatest] so stale searches are cancelled immediately.
 * - Queries stay in memory only, are never logged, and are cleared when leaving Search (PR-11).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repository: NotificationRepository,
    private val groupRepository: GroupRepository,
    private val searchDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    /**
     * Synchronous Compose input state bound directly to the search TextField.
     * Never mutated from background coroutines or async Flow emissions.
     */
    var searchQuery by mutableStateOf("")
        private set

    private val rawQueryFlow = MutableStateFlow("")
    private val scopeFlow = MutableStateFlow(SearchScope.ALL)
    private val selectedSmartTagFlow = MutableStateFlow<NotificationTag?>(null)
    private val selectedGroupFlow = MutableStateFlow<String?>(null)
    private val selectedDetailFlow = MutableStateFlow<SearchDetailSelection?>(null)
    private val swipeResetNonceFlow = MutableStateFlow(0)
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)

    private val _snackbarEvents = MutableSharedFlow<HistorySnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<HistorySnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    /**
     * Debounces non-empty queries by [SEARCH_DEBOUNCE_MS] while bypassing debounce immediately
     * when the query is cleared ("" or whitespace-only) and cancelling any stale pending query.
     */
    private val effectiveQueryFlow: Flow<String> = debounceSearchQueries(
        rawQueries = rawQueryFlow,
        debounceMillis = SEARCH_DEBOUNCE_MS,
    )

    private fun combineRawData(
        recordsState: RepositoryLoadState<List<NotificationItem>>,
        profilesState: RepositoryLoadState<List<AppProfileItem>>,
        groupsState: RepositoryLoadState<List<AppGroup>>,
    ): SearchRawData = when {
        recordsState is RepositoryLoadState.Failed ||
            profilesState is RepositoryLoadState.Failed ||
            groupsState is RepositoryLoadState.Failed -> SearchRawData.Failure(ERROR_CODE_SEARCH_READ)
        recordsState is RepositoryLoadState.Ready &&
            profilesState is RepositoryLoadState.Ready &&
            groupsState is RepositoryLoadState.Ready -> SearchRawData.Success(
            records = recordsState.data,
            profiles = profilesState.data,
            groups = groupsState.data,
        )
        else -> SearchRawData.Loading
    }

    private val rawDataFlow = combine(
        repository.allNotificationsState,
        repository.appProfilesState,
        groupRepository.groupsState,
        ::combineRawData,
    )

    private data class QueryParams(
        val effectiveQuery: String = "",
        val scope: SearchScope = SearchScope.ALL,
        val smartTag: NotificationTag? = null,
        val group: String? = null,
        val detail: SearchDetailSelection? = null,
        val swipeResetNonce: Int = 0,
    )

    private data class SearchPipelineInput(
        val rawData: SearchRawData,
        val params: QueryParams,
        val loadingElapsed: Boolean,
    )

    private val paramsFlow = combine(
        effectiveQueryFlow,
        scopeFlow,
        selectedSmartTagFlow,
        selectedGroupFlow,
        selectedDetailFlow,
    ) { effectiveQuery, scope, smartTag, group, detail ->
        QueryParams(
            effectiveQuery = effectiveQuery,
            scope = scope,
            smartTag = smartTag,
            group = group,
            detail = detail,
            swipeResetNonce = 0,
        )
    }.combine(swipeResetNonceFlow) { params, nonce ->
        params.copy(swipeResetNonce = nonce)
    }

    private fun buildInitialUiState(): SearchUiState {
        val raw = combineRawData(
            recordsState = repository.allNotificationsState.value,
            profilesState = repository.appProfilesState.value,
            groupsState = groupRepository.groupsState.value,
        )
        return when (raw) {
            is SearchRawData.Success -> buildSearchState(raw, QueryParams())
            is SearchRawData.Failure -> SearchUiState(
                contentState = SearchContentState.Error(raw.errorCode),
            )
            SearchRawData.Loading -> SearchUiState()
        }
    }

    val uiState: StateFlow<SearchUiState> = combine(
        rawDataFlow,
        paramsFlow,
        delayedLoadingElapsedFlow,
        ::SearchPipelineInput,
    )
        .flatMapLatest { input ->
            flow {
                val state = when (val rawData = input.rawData) {
                    SearchRawData.Loading -> SearchUiState(
                        executedQuery = input.params.effectiveQuery,
                        scope = input.params.scope,
                        selectedSmartTag = input.params.smartTag,
                        selectedGroup = input.params.group,
                        swipeResetNonce = input.params.swipeResetNonce,
                        contentState = if (input.loadingElapsed) {
                            SearchContentState.Loading
                        } else {
                            SearchContentState.Pending
                        },
                    )
                    is SearchRawData.Failure -> SearchUiState(
                        executedQuery = input.params.effectiveQuery,
                        scope = input.params.scope,
                        selectedSmartTag = input.params.smartTag,
                        selectedGroup = input.params.group,
                        swipeResetNonce = input.params.swipeResetNonce,
                        contentState = SearchContentState.Error(rawData.errorCode),
                    )
                    is SearchRawData.Success -> buildSearchState(rawData, input.params)
                }
                emit(state)
            }.flowOn(searchDispatcher)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    private fun buildSearchState(
        rawData: SearchRawData.Success,
        params: QueryParams,
    ): SearchUiState {
        val profileMap = rawData.profiles.associateBy { it.packageName }
        val groupMemberships = GroupResolver.resolveGroupMemberships(
            groups = rawData.groups,
            profiles = rawData.profiles,
        )
        val availableGroups = groupMemberships.keys.toList()
        val effectiveGroup = params.group?.takeIf { it in groupMemberships }

        val statusScoped = when (params.scope) {
            SearchScope.ALL -> rawData.records
            SearchScope.ACTIVE -> rawData.records.filter { it.status == NotificationStatus.ACTIVE }
            SearchScope.DISMISSED -> rawData.records.filter { it.status == NotificationStatus.DISMISSED }
        }

        val groupScoped = if (effectiveGroup == null) {
            statusScoped
        } else {
            val allowedPackages = groupMemberships[effectiveGroup].orEmpty()
            statusScoped.filter { item -> item.packageName in allowedPackages }
        }

        // Tag shortcut counts in current scope & category (SPEC.md F-26 AC-26.1)
        val tagShortcuts = listOf(
            NotificationTag.OTP,
            NotificationTag.TRANSACTION,
            NotificationTag.PROMOTIONAL,
        ).map { tag ->
            TagShortcutCount(
                tag = tag,
                count = groupScoped.count { tag in it.tags },
            )
        }

        val filteredRecords = if (params.smartTag == null) {
            groupScoped
        } else {
            groupScoped.filter { params.smartTag in it.tags }
        }

        val hasActiveFilters = params.scope != SearchScope.ALL ||
            params.smartTag != null ||
            effectiveGroup != null

        val trimmedQuery = params.effectiveQuery
        val contentState = if (trimmedQuery.isEmpty() && !hasActiveFilters) {
            SearchContentState.Initial(totalScopedCount = groupScoped.size)
        } else {
            val terms = if (trimmedQuery.isNotEmpty()) {
                SearchEngine.tokenizeQuery(trimmedQuery)
            } else {
                emptyList()
            }
            val matches = if (trimmedQuery.isNotEmpty()) {
                SearchEngine.filterAndRank(filteredRecords, trimmedQuery)
            } else {
                filteredRecords.sortedByDescending { it.updatedAt }
            }
            if (matches.isEmpty()) {
                SearchContentState.NoResults(
                    query = trimmedQuery,
                    hasActiveFilters = hasActiveFilters,
                )
            } else {
                SearchContentState.Populated(
                    results = matches,
                    highlightTerms = terms,
                )
            }
        }

        val detailRecords = params.detail?.let { sel ->
            rawData.records.filter { it.packageName == sel.packageName }
        } ?: emptyList()

        return SearchUiState(
            executedQuery = trimmedQuery,
            scope = params.scope,
            selectedSmartTag = params.smartTag,
            selectedGroup = effectiveGroup,
            availableGroups = availableGroups,
            tagShortcuts = tagShortcuts,
            contentState = contentState,
            selectedDetail = params.detail,
            detailRecords = detailRecords,
            appProfiles = profileMap,
            swipeResetNonce = params.swipeResetNonce,
        )
    }

    fun onQueryChange(newQuery: String) {
        searchQuery = newQuery
        rawQueryFlow.value = newQuery
    }

    fun clearQuery() {
        searchQuery = ""
        rawQueryFlow.value = ""
    }

    fun selectScope(scope: SearchScope) {
        scopeFlow.value = scope
    }

    fun selectSmartTag(tag: NotificationTag?) {
        selectedSmartTagFlow.value = tag
    }

    fun selectGroup(group: String?) {
        selectedGroupFlow.value = group
    }

    fun applyFilters(
        scope: SearchScope,
        smartTag: NotificationTag?,
        group: String?,
    ) {
        scopeFlow.value = scope
        selectedSmartTagFlow.value = smartTag
        selectedGroupFlow.value = group
    }

    fun clearAllFilters() {
        scopeFlow.value = SearchScope.ALL
        selectedSmartTagFlow.value = null
        selectedGroupFlow.value = null
    }

    fun openDetail(item: NotificationItem) {
        selectedDetailFlow.value = SearchDetailSelection(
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
        groupRepository.retrySharedStreams()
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

    fun undoDeleteMany(tokens: List<DeletedRecordUndoToken>) {
        viewModelScope.launch {
            runCatching { repository.restoreDeletedRecords(tokens) }
                .onSuccess { swipeResetNonceFlow.value += 1 }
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
            require(modelClass.isAssignableFrom(SearchViewModel::class.java))
            return SearchViewModel(repository, groupRepository) as T
        }
    }

    companion object {
        const val ERROR_CODE_SEARCH_READ = "ERR-SEARCH-READ"
        const val SEARCH_DEBOUNCE_MS = 300L

        /**
         * Pure debouncing operator: cancels superseded intermediate queries via [flatMapLatest]
         * and emits empty/cleared queries immediately without waiting for [debounceMillis].
         */
        internal fun debounceSearchQueries(
            rawQueries: Flow<String>,
            debounceMillis: Long = SEARCH_DEBOUNCE_MS,
        ): Flow<String> = rawQueries
            .map { it.trim() }
            .distinctUntilChanged()
            .flatMapLatest { trimmed ->
                if (trimmed.isEmpty()) {
                    flowOf("")
                } else {
                    flow {
                        delay(debounceMillis)
                        emit(trimmed)
                    }
                }
            }
    }
}
