package dev.premtechworks.noticue.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.apps.NotificationLaunchResult
import dev.premtechworks.noticue.core.apps.NotificationLauncher
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.SwipeableNotificationCard
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationTag
import dev.premtechworks.noticue.feature.inbox.AppHistoryBottomSheet
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import dev.premtechworks.noticue.service.NotificationIntentCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Offline full-text Search screen (SPEC.md F-18, F-25, F-26; DESIGN.md D-06, D-07).
 *
 * - Queries stay in memory only and are dropped on exit (PR-11).
 * - Multi-word AND, case-insensitive, prefix-aware, with OTP exclusion (PR-05) and substring highlight.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    intentCache: NotificationIntentCache,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nowMillis = rememberMinuteTicker()
    val resultsListState = rememberLazyListState()
    var showFiltersSheet by remember { mutableStateOf(false) }

    val undoLabel = stringResource(R.string.action_undo)
    val dismissedOneText = stringResource(R.string.snackbar_dismissed_one)
    val deletedOneText = stringResource(R.string.snackbar_deleted_one)
    val packageCopiedText = stringResource(R.string.snackbar_package_copied)
    val otpCopiedText = stringResource(R.string.assistant_code_copied_snackbar)
    val launchUnavailableText = stringResource(R.string.snackbar_launch_unavailable)
    val actionFailedText = stringResource(R.string.error_load_title)

    val handleOtpCopied: (Boolean) -> Unit = { showInAppConfirmation ->
        if (showInAppConfirmation) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = otpCopiedText,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    val launchNotification: (NotificationItem) -> Unit = { item ->
        val result = NotificationLauncher.launch(
            context = context,
            item = item,
            intentCache = intentCache,
        )
        if (result == NotificationLaunchResult.UNAVAILABLE) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = launchUnavailableText,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    // PR-11 / D-06: Drop the in-memory query when leaving Search so nothing persists.
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.clearQuery()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collectLatest { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            when (event) {
                is HistorySnackbarEvent.DismissedOne -> {
                    val result = snackbarHostState.showSnackbar(
                        message = dismissedOneText,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoDismiss(listOf(event.recordId))
                    }
                }
                is HistorySnackbarEvent.DismissedMany -> {
                    val msg = context.resources.getQuantityString(
                        R.plurals.snackbar_dismissed_many,
                        event.recordIds.size,
                        event.recordIds.size,
                    )
                    val result = snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoDismiss(event.recordIds)
                    }
                }
                is HistorySnackbarEvent.DeletedOne -> {
                    val result = snackbarHostState.showSnackbar(
                        message = deletedOneText,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoDelete(event.undoToken)
                    }
                }
                is HistorySnackbarEvent.DeletedManyForUndo -> {
                    val msg = context.resources.getQuantityString(
                        R.plurals.snackbar_deleted_many,
                        event.undoTokens.size,
                        event.undoTokens.size,
                    )
                    val result = snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoDeleteMany(event.undoTokens)
                    }
                }
                is HistorySnackbarEvent.DeletedMany -> {
                    val msg = context.resources.getQuantityString(
                        R.plurals.snackbar_deleted_many,
                        event.count,
                        event.count,
                    )
                    snackbarHostState.showSnackbar(message = msg)
                }
                HistorySnackbarEvent.ActionFailed -> {
                    snackbarHostState.showSnackbar(message = actionFailedText)
                }
            }
        }
    }

    val isModalOpen = uiState.selectedDetail != null || showFiltersSheet

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            if (!isModalOpen) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.search_title)) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Isolated docked search field pinned above results; reads synchronous Compose state
            // so typing, Backspace, and Clear never recompose the results list or lose IME focus.
            SearchInputBar(
                queryProvider = { viewModel.searchQuery },
                executedQuery = uiState.executedQuery,
                onQueryChange = viewModel::onQueryChange,
                onClearQuery = viewModel::clearQuery,
                onImeSearch = {
                    scope.launch {
                        if (resultsListState.layoutInfo.totalItemsCount > 0) {
                            resultsListState.animateScrollToItem(0)
                        }
                    }
                },
            )

            // Single compact horizontal filter bar (Filters sheet trigger + Status + Category + Clear all)
            SearchFilterBar(
                scope = uiState.scope,
                selectedSmartTag = uiState.selectedSmartTag,
                selectedGroup = uiState.selectedGroup,
                availableGroups = uiState.availableGroups,
                activeFilterCount = uiState.activeFilterCount,
                onOpenFiltersSheet = { showFiltersSheet = true },
                onSelectScope = viewModel::selectScope,
                onSelectSmartTag = viewModel::selectSmartTag,
                onSelectGroup = viewModel::selectGroup,
                onClearAllFilters = viewModel::clearAllFilters,
            )

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Main content area: Pending -> Loading (>300ms) -> Error -> Initial -> NoResults -> Populated
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (val state = uiState.contentState) {
                    SearchContentState.Pending -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                    SearchContentState.Loading -> {
                        NotificationSkeletonList(modifier = Modifier.testTag("search_loading_skeletons"))
                    }
                    is SearchContentState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            NotiCueErrorState(
                                errorCode = state.errorCode,
                                onRetry = viewModel::retry,
                            )
                        }
                    }
                    is SearchContentState.Initial -> {
                        SearchQuickFiltersEmptyState(
                            tagShortcuts = uiState.tagShortcuts,
                            onSelectQuickFilter = viewModel::selectSmartTag,
                        )
                    }
                    is SearchContentState.NoResults -> {
                        val hasQuery = state.query.isNotEmpty()
                        val bodyText = when {
                            hasQuery && state.hasActiveFilters -> stringResource(
                                R.string.search_no_results_query_and_filters_body,
                                state.query,
                            )
                            hasQuery -> stringResource(R.string.search_no_results_body, state.query)
                            else -> stringResource(R.string.search_no_results_filters_only_body)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            contentAlignment = Alignment.Center,
                        ) {
                            NotiCueEmptyState(
                                icon = Icons.Outlined.SearchOff,
                                title = stringResource(R.string.search_no_results_title),
                                body = bodyText,
                                primaryActionLabel = if (hasQuery) {
                                    stringResource(R.string.search_clear_cd)
                                } else {
                                    stringResource(R.string.search_filter_clear_filters)
                                },
                                onPrimaryAction = if (hasQuery) {
                                    viewModel::clearQuery
                                } else {
                                    viewModel::clearAllFilters
                                },
                                primaryActionTestTag = "search_no_results_clear",
                                secondaryActionLabel = if (hasQuery && state.hasActiveFilters) {
                                    stringResource(R.string.search_filter_clear_filters)
                                } else {
                                    null
                                },
                                onSecondaryAction = if (hasQuery && state.hasActiveFilters) {
                                    viewModel::clearAllFilters
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    is SearchContentState.Populated -> {
                        val scopeSummary = buildList {
                            add(scopeLabel(uiState.scope))
                            uiState.selectedSmartTag?.let { add(tagSheetDisplayName(it)) }
                            uiState.selectedGroup?.let { add(it) }
                        }.joinToString(separator = " · ")
                        val headerText = pluralStringResource(
                            R.plurals.search_results_header,
                            state.results.size,
                            state.results.size,
                            scopeSummary,
                        )
                        val allowOtpActions = uiState.selectedSmartTag == NotificationTag.OTP
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = headerText,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .semantics {
                                        heading()
                                        liveRegion = LiveRegionMode.Polite
                                    }
                                    .testTag("search_results_header"),
                            )
                            LazyColumn(
                                state = resultsListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .testTag("search_results_list"),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 2.dp,
                                    bottom = 24.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(
                                    items = state.results,
                                    key = { it.id },
                                ) { item ->
                                    key(item.id, item.status, uiState.swipeResetNonce) {
                                        SwipeableNotificationCard(
                                            item = item,
                                            nowMillis = nowMillis,
                                            allowOtpRevealAndCopy = allowOtpActions,
                                            highlightTerms = state.highlightTerms,
                                            resetKey = uiState.swipeResetNonce,
                                            onClick = { viewModel.openDetail(item) },
                                            onDismiss = { viewModel.dismissRecord(item) },
                                            onDelete = { viewModel.deleteRecord(item) },
                                            onOtpCopied = if (allowOtpActions) handleOtpCopied else null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Per-App History Sheet opened at the tapped search result (D-05, D-06)
    val detail = uiState.selectedDetail
    if (detail != null) {
        val appLabel = uiState.appProfiles[detail.packageName]?.label
            ?: uiState.detailRecords.firstOrNull()?.appLabel
            ?: detail.packageName
        AppHistoryBottomSheet(
            packageName = detail.packageName,
            appLabel = appLabel,
            records = uiState.detailRecords,
            nowMillis = nowMillis,
            highlightedRecordId = detail.highlightedRecordId,
            swipeResetNonce = uiState.swipeResetNonce,
            snackbarHostState = snackbarHostState,
            onDismissSheet = viewModel::closeDetail,
            onClickRecord = launchNotification,
            onDismissRecord = viewModel::dismissRecord,
            onDeleteRecord = viewModel::deleteRecord,
            onDismissAllForApp = { viewModel.dismissAllForPackage(detail.packageName) },
            onDeleteAllForApp = { viewModel.deleteAllForPackage(detail.packageName) },
            onPackageCopied = {
                scope.launch { snackbarHostState.showSnackbar(packageCopiedText) }
            },
            onOtpCopied = handleOtpCopied,
        )
    }

    // Filters ModalBottomSheet triggered by the "Filters" chip
    if (showFiltersSheet) {
        SearchFiltersBottomSheet(
            currentScope = uiState.scope,
            currentSmartTag = uiState.selectedSmartTag,
            currentGroup = uiState.selectedGroup,
            availableGroups = uiState.availableGroups,
            tagShortcuts = uiState.tagShortcuts,
            onApply = viewModel::applyFilters,
            onDismiss = { showFiltersSheet = false },
        )
    }
}

@Composable
private fun SearchInputBar(
    queryProvider: () -> String,
    executedQuery: String,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onImeSearch: () -> Unit,
) {
    val query = queryProvider()
    val trimmedQuery = query.trim()
    val isPendingSearch = trimmedQuery.isNotEmpty() && trimmedQuery != executedQuery

    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(text = stringResource(R.string.search_placeholder)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = onClearQuery,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("search_clear_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.search_clear_cd),
                        )
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = NotiCueTheme.surfaceTokens.searchBarContainerColor,
                unfocusedBorderColor = NotiCueTheme.surfaceTokens.searchBarBorderColor,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onImeSearch() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("search_query_input"),
        )

        // Subtle debounce/search progress indicator without layout jump (D-06)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .padding(horizontal = 24.dp),
        ) {
            if (isPendingSearch) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.Center),
                )
            }
        }
    }
}
