package dev.premtechworks.noticue.feature.apps

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.domain.apps.AppDirectoryEntry
import dev.premtechworks.noticue.domain.apps.AppsDirectoryLogic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.util.Locale

sealed interface AppsContentState {
    data object Loading : AppsContentState
    data class Loaded(
        val totalCount: Int,
        val visibleApps: List<AppDirectoryEntry>,
    ) : AppsContentState

    data object Error : AppsContentState
}

data class AppsUiState(
    val contentState: AppsContentState = AppsContentState.Loading,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
)

private sealed interface DirectoryLoadState {
    data object Loading : DirectoryLoadState
    data class Ready(val sortedApps: List<AppDirectoryEntry>) : DirectoryLoadState
    data object Error : DirectoryLoadState
}

/**
 * ViewModel for the history-derived Apps directory (SPEC.md F-34, PR-13; DESIGN.md D-17).
 *
 * Derives its list exclusively from SQLite `notification_record` counts (zero decryption and
 * zero installed-app enumeration), sorts by locale collation, and supports live search over
 * app labels and package names.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppsViewModel(
    private val repository: NotificationRepository,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _isSearchActive = mutableStateOf(false)
    val isSearchActive: Boolean
        get() = _isSearchActive.value

    var searchQuery by mutableStateOf("")
        private set

    private val searchActiveFlow = MutableStateFlow(false)
    private val searchQueryFlow = MutableStateFlow("")
    private val retryTriggerFlow = MutableStateFlow(0)

    private val directoryFlow = retryTriggerFlow
        .flatMapLatest {
            repository.observeAppDirectoryEntries()
                .map<List<AppDirectoryEntry>, DirectoryLoadState> { raw ->
                    DirectoryLoadState.Ready(
                        sortedApps = AppsDirectoryLogic.normalizeAndSort(
                            entries = raw,
                            locale = Locale.getDefault(),
                        ),
                    )
                }
                .onStart { emit(DirectoryLoadState.Loading) }
                .catch { emit(DirectoryLoadState.Error) }
        }
        .flowOn(computationDispatcher)

    val uiState: StateFlow<AppsUiState> = combine(
        directoryFlow,
        searchActiveFlow,
        searchQueryFlow,
    ) { directoryState, isSearchActive, query ->
        val contentState = when (directoryState) {
            DirectoryLoadState.Loading -> AppsContentState.Loading
            DirectoryLoadState.Error -> AppsContentState.Error
            is DirectoryLoadState.Ready -> {
                val filtered = AppsDirectoryLogic.filter(
                    sortedEntries = directoryState.sortedApps,
                    query = query,
                )
                AppsContentState.Loaded(
                    totalCount = directoryState.sortedApps.size,
                    visibleApps = filtered,
                )
            }
        }
        AppsUiState(
            contentState = contentState,
            isSearchActive = isSearchActive,
            searchQuery = query,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppsUiState(),
    )

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        searchActiveFlow.value = active
        if (!active) {
            searchQuery = ""
            searchQueryFlow.value = ""
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQuery = query
        searchQueryFlow.value = query
    }

    fun clearSearch() {
        searchQuery = ""
        searchQueryFlow.value = ""
    }

    fun retry() {
        repository.retrySharedStreams()
        retryTriggerFlow.value += 1
    }

    class Factory(
        private val repository: NotificationRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppsViewModel(repository = repository) as T
        }
    }
}
