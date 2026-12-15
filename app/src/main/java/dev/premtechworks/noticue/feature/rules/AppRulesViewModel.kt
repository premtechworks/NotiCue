package dev.premtechworks.noticue.feature.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.core.apps.InstalledAppsProvider
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.model.AppProfileItem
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

enum class AppRulesTab {
    ALL,
    ALLOWED,
    SUPPRESSED,
}

sealed interface AppRulesContentState {
    data object Pending : AppRulesContentState
    data object Loading : AppRulesContentState
    data class Error(val errorCode: String) : AppRulesContentState
    data class Loaded(
        val totalAllowedCount: Int,
        val totalSuppressedCount: Int,
        val allowedApps: List<AppProfileItem>,
        val suppressedApps: List<AppProfileItem>,
        val visibleApps: List<AppProfileItem>,
    ) : AppRulesContentState
}

data class AppRulesUiState(
    val selectedTab: AppRulesTab = AppRulesTab.ALL,
    val searchQuery: String = "",
    val contentState: AppRulesContentState = AppRulesContentState.Pending,
)

sealed interface AppRulesSnackbarEvent {
    data class RuleChanged(
        val app: AppProfileItem,
        val newSuppressed: Boolean,
    ) : AppRulesSnackbarEvent

    data class BulkRuleChanged(
        val apps: List<AppProfileItem>,
        val newSuppressed: Boolean,
    ) : AppRulesSnackbarEvent

    data object UpdateFailed : AppRulesSnackbarEvent
}

private sealed interface RawProfilesSnapshot {
    data object Loading : RawProfilesSnapshot
    data class Success(val profiles: List<AppProfileItem>) : RawProfilesSnapshot
    data class Failure(val errorCode: String) : RawProfilesSnapshot
}

private data class InstalledAppsSnapshot(
    val apps: List<AppProfileItem>?,
    val revision: Long = 0L,
)

/**
 * ViewModel for per-app Allowed / Suppressed rules (SPEC.md F-21, §5.2, PR-13; DESIGN.md D-10).
 * Merges currently installed launchable apps discovered via the narrow ACTION_MAIN/CATEGORY_LAUNCHER
 * <queries> declaration with persisted Room app profiles, filtering out uninstalled packages via
 * PackageManager while preserving database rules and notification history for future reinstalls.
 */
class AppRulesViewModel(
    private val repository: NotificationRepository,
    private val installedAppsProvider: InstalledAppsProvider,
    private val onPackagesSuppressed: (Set<String>) -> Unit = {},
    private val onPackagesAllowed: (Set<String>) -> Unit = {},
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    var searchQuery by mutableStateOf("")
        private set

    private val selectedTabFlow = MutableStateFlow(AppRulesTab.ALL)
    private val searchQueryFlow = MutableStateFlow("")
    private val installedAppsFlow = MutableStateFlow(
        InstalledAppsSnapshot(
            apps = installedAppsProvider.getCachedLaunchableApps(),
            revision = 0L,
        ),
    )
    private val delayedLoadingElapsedFlow = MutableStateFlow(false)

    private val _snackbarEvents = MutableSharedFlow<AppRulesSnackbarEvent>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<AppRulesSnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
        loadLaunchableApps(forceRefresh = true)
    }

    fun refreshInstalledApps() {
        loadLaunchableApps(forceRefresh = true)
    }

    private fun loadLaunchableApps(forceRefresh: Boolean) {
        viewModelScope.launch {
            val fresh = runCatching {
                installedAppsProvider.loadLaunchableApps(forceRefresh = forceRefresh)
            }.getOrElse {
                installedAppsFlow.value.apps.orEmpty()
            }
            installedAppsFlow.value = InstalledAppsSnapshot(
                apps = fresh,
                revision = installedAppsFlow.value.revision + 1L,
            )
        }
    }

    private fun combineProfiles(
        persistedState: RepositoryLoadState<List<AppProfileItem>>,
        installedSnapshot: InstalledAppsSnapshot,
        isPackageInstalled: (String) -> Boolean,
    ): RawProfilesSnapshot {
        val installed = installedSnapshot.apps ?: return RawProfilesSnapshot.Loading
        return when (persistedState) {
            is RepositoryLoadState.Failed -> RawProfilesSnapshot.Failure(ERROR_CODE_RULES_READ)
            is RepositoryLoadState.Ready -> RawProfilesSnapshot.Success(
                mergeAppProfiles(
                    installed = installed,
                    persisted = persistedState.data,
                    isPackageInstalled = isPackageInstalled,
                ),
            )
            RepositoryLoadState.Loading -> if (installed.isNotEmpty()) {
                RawProfilesSnapshot.Success(installed)
            } else {
                RawProfilesSnapshot.Loading
            }
        }
    }

    private val rawProfilesFlow = combine(
        repository.appProfilesState,
        installedAppsFlow,
    ) { persistedState, installedSnapshot ->
        combineProfiles(
            persistedState = persistedState,
            installedSnapshot = installedSnapshot,
            isPackageInstalled = installedAppsProvider::isPackageInstalled,
        )
    }

    private fun buildContentState(
        raw: RawProfilesSnapshot,
        tab: AppRulesTab,
        query: String,
        loadingElapsed: Boolean,
    ): AppRulesContentState = when (raw) {
        RawProfilesSnapshot.Loading -> if (loadingElapsed) {
            AppRulesContentState.Loading
        } else {
            AppRulesContentState.Pending
        }
        is RawProfilesSnapshot.Failure -> AppRulesContentState.Error(raw.errorCode)
        is RawProfilesSnapshot.Success -> {
            val trimmedQuery = query.trim().lowercase()
            val sorted = raw.profiles.sortedBy { it.label.lowercase() }
            val totalAllowed = sorted.count { !it.isSuppressed }
            val totalSuppressed = sorted.size - totalAllowed
            val filtered = if (trimmedQuery.isEmpty()) {
                sorted
            } else {
                sorted.filter {
                    it.label.lowercase().contains(trimmedQuery) ||
                        it.packageName.lowercase().contains(trimmedQuery)
                }
            }
            val allowed = filtered.filter { !it.isSuppressed }
            val suppressed = filtered.filter { it.isSuppressed }
            val visible = when (tab) {
                AppRulesTab.ALL -> filtered
                AppRulesTab.ALLOWED -> allowed
                AppRulesTab.SUPPRESSED -> suppressed
            }
            AppRulesContentState.Loaded(
                totalAllowedCount = totalAllowed,
                totalSuppressedCount = totalSuppressed,
                allowedApps = allowed,
                suppressedApps = suppressed,
                visibleApps = visible,
            )
        }
    }

    private fun buildInitialUiState(): AppRulesUiState {
        val raw = combineProfiles(
            persistedState = repository.appProfilesState.value,
            installedSnapshot = installedAppsFlow.value,
            // Synchronous main-thread initialization uses only already-cached results (zero Binder I/O)
            isPackageInstalled = { pkg -> installedAppsProvider.getCachedPackageInstalled(pkg) == true },
        )
        return AppRulesUiState(
            selectedTab = AppRulesTab.ALL,
            contentState = buildContentState(
                raw = raw,
                tab = AppRulesTab.ALL,
                query = "",
                loadingElapsed = false,
            ),
        )
    }

    val uiState: StateFlow<AppRulesUiState> = combine(
        rawProfilesFlow,
        selectedTabFlow,
        searchQueryFlow,
        delayedLoadingElapsedFlow,
    ) { raw, tab, query, loadingElapsed ->
        AppRulesUiState(
            selectedTab = tab,
            searchQuery = query,
            contentState = buildContentState(
                raw = raw,
                tab = tab,
                query = query,
                loadingElapsed = loadingElapsed,
            ),
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = buildInitialUiState(),
        )

    fun selectTab(tab: AppRulesTab) {
        selectedTabFlow.value = tab
    }

    fun onSearchQueryChange(query: String) {
        searchQuery = query
        searchQueryFlow.value = query
    }

    fun setAppAllowed(app: AppProfileItem, allowed: Boolean) {
        val newSuppressed = !allowed
        viewModelScope.launch {
            runCatching { repository.upsertAppSuppressed(app, newSuppressed) }
                .onSuccess {
                    if (newSuppressed) {
                        onPackagesSuppressed(setOf(app.packageName))
                    } else {
                        onPackagesAllowed(setOf(app.packageName))
                    }
                    _snackbarEvents.tryEmit(
                        AppRulesSnackbarEvent.RuleChanged(
                            app = app,
                            newSuppressed = newSuppressed,
                        ),
                    )
                }
                .onFailure {
                    _snackbarEvents.tryEmit(AppRulesSnackbarEvent.UpdateFailed)
                }
        }
    }

    fun undoRuleChange(app: AppProfileItem, previousSuppressed: Boolean) {
        viewModelScope.launch {
            runCatching { repository.upsertAppSuppressed(app, previousSuppressed) }
                .onSuccess {
                    if (previousSuppressed) {
                        onPackagesSuppressed(setOf(app.packageName))
                    } else {
                        onPackagesAllowed(setOf(app.packageName))
                    }
                }
                .onFailure {
                    _snackbarEvents.tryEmit(AppRulesSnackbarEvent.UpdateFailed)
                }
        }
    }

    fun setAppsAllowedBatch(apps: List<AppProfileItem>, allowed: Boolean) {
        if (apps.isEmpty()) return
        val newSuppressed = !allowed
        viewModelScope.launch {
            runCatching { repository.upsertAppsSuppressed(apps, newSuppressed) }
                .onSuccess {
                    val packageNames = apps.mapTo(mutableSetOf()) { it.packageName }
                    if (newSuppressed) {
                        onPackagesSuppressed(packageNames)
                    } else {
                        onPackagesAllowed(packageNames)
                    }
                    _snackbarEvents.tryEmit(
                        AppRulesSnackbarEvent.BulkRuleChanged(
                            apps = apps,
                            newSuppressed = newSuppressed,
                        ),
                    )
                }
                .onFailure {
                    _snackbarEvents.tryEmit(AppRulesSnackbarEvent.UpdateFailed)
                }
        }
    }

    fun undoBulkRuleChange(apps: List<AppProfileItem>, previousSuppressed: Boolean) {
        if (apps.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.upsertAppsSuppressed(apps, previousSuppressed) }
                .onSuccess {
                    val packageNames = apps.mapTo(mutableSetOf()) { it.packageName }
                    if (previousSuppressed) {
                        onPackagesSuppressed(packageNames)
                    } else {
                        onPackagesAllowed(packageNames)
                    }
                }
                .onFailure {
                    _snackbarEvents.tryEmit(AppRulesSnackbarEvent.UpdateFailed)
                }
        }
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        repository.retrySharedStreams()
        loadLaunchableApps(forceRefresh = true)
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    class Factory(
        private val repository: NotificationRepository,
        private val installedAppsProvider: InstalledAppsProvider,
        private val onPackagesSuppressed: (Set<String>) -> Unit = {},
        private val onPackagesAllowed: (Set<String>) -> Unit = {},
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AppRulesViewModel::class.java))
            return AppRulesViewModel(
                repository = repository,
                installedAppsProvider = installedAppsProvider,
                onPackagesSuppressed = onPackagesSuppressed,
                onPackagesAllowed = onPackagesAllowed,
            ) as T
        }
    }

    companion object {
        const val ERROR_CODE_RULES_READ = "ERR-RULES-READ"

        /**
         * Merges device-discovered launchable apps with persisted Room [AppProfileItem] rows,
         * excluding any persisted package that is no longer installed on the device.
         *
         * Persisted suppression state always wins; labels fall back to live installed labels
         * when a persisted row only had a raw package name. Stored rules remain intact in Room
         * so reinstalling an app later restores its previous rule seamlessly.
         */
        fun mergeAppProfiles(
            installed: List<AppProfileItem>,
            persisted: List<AppProfileItem>,
            isPackageInstalled: (String) -> Boolean,
        ): List<AppProfileItem> {
            val installedPackageNames = installed.mapTo(HashSet(installed.size)) { it.packageName }
            val merged = LinkedHashMap<String, AppProfileItem>()
            for (profile in persisted) {
                val pkg = profile.packageName
                if (installedPackageNames.contains(pkg) || isPackageInstalled(pkg)) {
                    merged[pkg] = profile
                }
            }
            for (app in installed) {
                val existing = merged[app.packageName]
                if (existing == null) {
                    merged[app.packageName] = app
                } else {
                    val resolvedLabel = if (existing.label == existing.packageName && app.label.isNotBlank()) {
                        app.label
                    } else {
                        existing.label
                    }
                    val resolvedCategory = if (existing.derivedCategory == "Other" && app.derivedCategory != "Other") {
                        app.derivedCategory
                    } else {
                        existing.derivedCategory
                    }
                    merged[app.packageName] = existing.copy(
                        label = resolvedLabel,
                        derivedCategory = resolvedCategory,
                        isContent = existing.isContent || app.isContent,
                    )
                }
            }
            return merged.values.sortedBy { it.label.lowercase() }
        }
    }
}
