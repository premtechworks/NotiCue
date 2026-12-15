package dev.premtechworks.noticue.feature.inbox

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.apps.NotificationLaunchResult
import dev.premtechworks.noticue.core.apps.NotificationLauncher
import dev.premtechworks.noticue.core.permissions.NotificationAccessHelper
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.SwipeableNotificationCard
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.service.EngineDiagnostics
import dev.premtechworks.noticue.service.NotificationIntentCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Full Inbox destination implementing SPEC.md F-04, F-07, F-11..F-18 and DESIGN.md D-02..D-05.
 *
 * - Compact/Medium: single pane + ModalBottomSheet for per-app history.
 * - Expanded (>=840 dp): list-detail two-pane layout with per-app history on the right.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    intentCache: NotificationIntentCache,
    accessState: NotificationAccessState,
    captureEnabled: Boolean,
    diagnostics: EngineDiagnostics,
    windowWidthSizeClass: WindowWidthSizeClass,
    onOpenAccessScreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenDebugTester: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nowMillis = rememberMinuteTicker()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var showDismissAllConfirm by rememberSaveable { mutableStateOf(false) }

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
                    snackbarHostState.showSnackbar(
                        message = msg,
                        duration = SnackbarDuration.Short,
                    )
                }
                HistorySnackbarEvent.ActionFailed -> {
                    snackbarHostState.showSnackbar(
                        message = actionFailedText,
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    val loadedState = uiState.contentState as? InboxListContentState.Loaded
    val isExpandedLayout = windowWidthSizeClass == WindowWidthSizeClass.Expanded
    val accessMissing = accessState != NotificationAccessState.GRANTED
    val isDetailModalOpen = !isExpandedLayout && uiState.selectedPackageForDetail != null
    val canDismissAll = !accessMissing &&
        uiState.selectedTab == NotificationStatus.ACTIVE &&
        (loadedState?.allVisibleActiveIds?.isNotEmpty() == true)

    val listState = rememberLazyListState()
    val isFilterFabExpanded = rememberIsScrollingUp(listState)
    val filterGroupLabel = uiState.selectedGroup ?: stringResource(R.string.filter_all)
    val filterFabCd = stringResource(R.string.filter_pill_cd, filterGroupLabel)
    val showFloatingFilterFab = !accessMissing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            if (!isDetailModalOpen) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        floatingActionButton = {
            if (showFloatingFilterFab && !isExpandedLayout) {
                InboxFloatingFilterButton(
                    groupLabel = filterGroupLabel,
                    isGroupSelected = uiState.selectedGroup != null,
                    expanded = isFilterFabExpanded,
                    contentDescription = filterFabCd,
                    onClick = { showFilterSheet = true },
                )
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.selectedGroup ?: stringResource(R.string.inbox_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                scrollBehavior = scrollBehavior,
                actions = {
                    if (!accessMissing) {
                        val hiddenToggleStateText = stringResource(
                            if (uiState.hiddenOnly) R.string.a11y_state_on else R.string.a11y_state_off,
                        )
                        IconButton(
                            onClick = viewModel::toggleHiddenOnly,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .semantics {
                                    toggleableState = ToggleableState(uiState.hiddenOnly)
                                    stateDescription = hiddenToggleStateText
                                }
                                .testTag("inbox_hidden_filter_toggle"),
                        ) {
                            Icon(
                                imageVector = if (uiState.hiddenOnly) {
                                    Icons.Filled.VisibilityOff
                                } else {
                                    Icons.Outlined.VisibilityOff
                                },
                                contentDescription = stringResource(R.string.filter_hidden_only_cd),
                                tint = if (uiState.hiddenOnly) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    if (canDismissAll) {
                        IconButton(
                            onClick = {
                                val count = loadedState?.allVisibleActiveIds?.size ?: 0
                                if (count > 20) {
                                    showDismissAllConfirm = true
                                } else {
                                    viewModel.dismissAllVisibleActive()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inbox_dismiss_all_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DoneAll,
                                contentDescription = stringResource(R.string.dismiss_all_cd),
                            )
                        }
                    }
                    if (BuildConfig.DEBUG) {
                        IconButton(
                            onClick = onOpenDebugTester,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inbox_debug_tester_icon"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = stringResource(R.string.inbox_open_debug_tester_cd),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                // Non-blocking banners (D-02 capture paused, F-05 AC-05.3 DB write error)
                if (!accessMissing && !captureEnabled && !uiState.capturePausedBannerDismissed) {
                    InboxNoticeBanner(
                        icon = Icons.Outlined.PauseCircleOutline,
                        text = stringResource(R.string.capture_off_banner),
                        actionLabel = stringResource(R.string.capture_off_banner_action),
                        onAction = onOpenSettings,
                        onDismiss = viewModel::dismissCapturePausedBanner,
                        isError = false,
                    )
                }
                if (diagnostics.lastWriteErrorCode != null) {
                    InboxNoticeBanner(
                        icon = Icons.Outlined.WarningAmber,
                        text = stringResource(R.string.capture_error_banner),
                        actionLabel = stringResource(R.string.error_retry),
                        onAction = viewModel::retry,
                        onDismiss = null,
                        isError = true,
                    )
                }

                // Active / Dismissed status tabs (F-14, D-02)
                val activeLabel = when (val state = uiState.contentState) {
                    is InboxListContentState.Loaded -> stringResource(
                        R.string.tab_with_count,
                        stringResource(R.string.tab_active),
                        state.activeCount,
                    )
                    is InboxListContentState.Error -> stringResource(
                        R.string.tab_with_unknown_count,
                        stringResource(R.string.tab_active),
                    )
                    else -> stringResource(R.string.tab_active)
                }
                val dismissedLabel = when (val state = uiState.contentState) {
                    is InboxListContentState.Loaded -> stringResource(
                        R.string.tab_with_count,
                        stringResource(R.string.tab_dismissed),
                        state.dismissedCount,
                    )
                    is InboxListContentState.Error -> stringResource(
                        R.string.tab_with_unknown_count,
                        stringResource(R.string.tab_dismissed),
                    )
                    else -> stringResource(R.string.tab_dismissed)
                }

                PrimaryTabRow(
                    selectedTabIndex = if (uiState.selectedTab == NotificationStatus.ACTIVE) 0 else 1,
                ) {
                    Tab(
                        selected = uiState.selectedTab == NotificationStatus.ACTIVE,
                        onClick = { viewModel.selectTab(NotificationStatus.ACTIVE) },
                        text = { Text(text = activeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("inbox_tab_active"),
                    )
                    Tab(
                        selected = uiState.selectedTab == NotificationStatus.DISMISSED,
                        onClick = { viewModel.selectTab(NotificationStatus.DISMISSED) },
                        text = { Text(text = dismissedLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("inbox_tab_dismissed"),
                    )
                }

                // Only render a compact removable chip when Hidden-only mode is explicitly active;
                // the primary group filter pill now floats at bottom-end so cards start immediately
                // beneath the Active / Dismissed tab divider.
                if (!accessMissing && uiState.hiddenOnly) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.Start,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = true,
                            onClick = viewModel::toggleHiddenOnly,
                            label = {
                                Text(
                                    text = stringResource(R.string.filter_hidden_only_active),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("inbox_hidden_chip"),
                        )
                    }
                }

                // Main content area: Access Missing -> Pending -> Loading (>300ms) -> Error -> Empty -> Populated
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (accessMissing) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            contentAlignment = Alignment.Center,
                        ) {
                            NotiCueEmptyState(
                                icon = Icons.Outlined.NotificationsOff,
                                title = stringResource(R.string.access_missing_title),
                                body = stringResource(R.string.access_missing_body),
                                primaryActionLabel = stringResource(R.string.access_open_settings),
                                onPrimaryAction = {
                                    NotificationAccessHelper.openNotificationListenerSettings(context)
                                },
                                primaryActionTestTag = "inbox_open_access_settings",
                                secondaryActionLabel = stringResource(R.string.access_learn_more),
                                onSecondaryAction = onOpenAccessScreen,
                            )
                        }
                    } else {
                        when (val state = uiState.contentState) {
                            InboxListContentState.Pending -> {
                                // Quiet <300 ms wait so neither empty state nor skeletons flash (F-18 AC-18.2, AC-18.4)
                                Box(modifier = Modifier.fillMaxSize())
                            }
                            InboxListContentState.Loading -> {
                                NotificationSkeletonList(modifier = Modifier.testTag("inbox_loading_skeletons"))
                            }
                            is InboxListContentState.Error -> {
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
                            is InboxListContentState.Loaded -> {
                                PullToRefreshBox(
                                    isRefreshing = uiState.isRefreshing,
                                    onRefresh = viewModel::refresh,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    if (state.entries.isEmpty()) {
                                        InboxEmptyListState(
                                            tab = uiState.selectedTab,
                                            selectedGroup = uiState.selectedGroup,
                                            hiddenOnly = uiState.hiddenOnly,
                                            onClearFilters = viewModel::clearFilters,
                                            onOpenDebugTester = if (BuildConfig.DEBUG) onOpenDebugTester else null,
                                        )
                                    } else {
                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("inbox_notification_list"),
                                            contentPadding = PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 12.dp,
                                                bottom = 88.dp,
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(
                                                items = state.entries,
                                                key = { it.representative.packageName },
                                            ) { entry ->
                                                val item = entry.representative
                                                key(
                                                    item.packageName,
                                                    item.id,
                                                    item.status,
                                                    uiState.swipeResetNonce,
                                                ) {
                                                    SwipeableNotificationCard(
                                                        item = item,
                                                        nowMillis = nowMillis,
                                                        effectiveStackCount = entry.consolidatedBadgeCount,
                                                        isHighlightedOutline = isExpandedLayout &&
                                                            uiState.selectedPackageForDetail == item.packageName,
                                                        resetKey = uiState.swipeResetNonce,
                                                        onClick = { viewModel.openAppHistory(item.packageName) },
                                                        onDismiss = { viewModel.dismissConsolidatedEntry(entry) },
                                                        onDelete = { viewModel.deleteConsolidatedEntry(entry) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // On Expanded 2-pane layouts, keep the floating filter button anchored inside the left list pane.
                    if (showFloatingFilterFab && isExpandedLayout) {
                        InboxFloatingFilterButton(
                            groupLabel = filterGroupLabel,
                            isGroupSelected = uiState.selectedGroup != null,
                            expanded = isFilterFabExpanded,
                            contentDescription = filterFabCd,
                            onClick = { showFilterSheet = true },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp),
                        )
                    }
                }
            }

            // Expanded (>=840 dp) side detail pane (DESIGN.md §3.6, D-05)
            if (isExpandedLayout && !accessMissing) {
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val selectedPkg = uiState.selectedPackageForDetail
                    if (selectedPkg == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.app_history_select_prompt),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val appLabel = uiState.appProfiles[selectedPkg]?.label
                            ?: uiState.allRecordsForDetail.firstOrNull()?.appLabel
                            ?: selectedPkg
                        AppHistoryContent(
                            packageName = selectedPkg,
                            appLabel = appLabel,
                            records = uiState.allRecordsForDetail,
                            nowMillis = nowMillis,
                            swipeResetNonce = uiState.swipeResetNonce,
                            showCloseButton = true,
                            onClose = viewModel::closeAppHistory,
                            onClickRecord = launchNotification,
                            onDismissRecord = viewModel::dismissRecord,
                            onDeleteRecord = viewModel::deleteRecord,
                            onDismissAllForApp = { viewModel.dismissAllForPackage(selectedPkg) },
                            onDeleteAllForApp = { viewModel.deleteAllForPackage(selectedPkg) },
                            onPackageCopied = {
                                scope.launch { snackbarHostState.showSnackbar(packageCopiedText) }
                            },
                            onOtpCopied = handleOtpCopied,
                        )
                    }
                }
            }
        }
    }

    // Compact/Medium ModalBottomSheet for Per-App History (D-05, F-17)
    val selectedPkg = uiState.selectedPackageForDetail
    if (!isExpandedLayout && selectedPkg != null) {
        val appLabel = uiState.appProfiles[selectedPkg]?.label
            ?: uiState.allRecordsForDetail.firstOrNull()?.appLabel
            ?: selectedPkg
        AppHistoryBottomSheet(
            packageName = selectedPkg,
            appLabel = appLabel,
            records = uiState.allRecordsForDetail,
            nowMillis = nowMillis,
            swipeResetNonce = uiState.swipeResetNonce,
            snackbarHostState = snackbarHostState,
            onDismissSheet = viewModel::closeAppHistory,
            onClickRecord = launchNotification,
            onDismissRecord = viewModel::dismissRecord,
            onDeleteRecord = viewModel::deleteRecord,
            onDismissAllForApp = { viewModel.dismissAllForPackage(selectedPkg) },
            onDeleteAllForApp = { viewModel.deleteAllForPackage(selectedPkg) },
            onPackageCopied = {
                scope.launch { snackbarHostState.showSnackbar(packageCopiedText) }
            },
            onOtpCopied = handleOtpCopied,
        )
    }

    // Filter by Group Bottom Sheet (D-04, F-14)
    if (showFilterSheet) {
        FilterGroupBottomSheet(
            options = loadedState?.groupOptions
                ?: listOf(GroupFilterOption(name = null, count = 0)),
            selectedGroup = uiState.selectedGroup,
            onSelectGroup = { group ->
                viewModel.selectGroup(group)
                showFilterSheet = false
            },
            onManageGroups = {
                showFilterSheet = false
                onOpenGroups()
            },
            onDismiss = { showFilterSheet = false },
        )
    }

    // Dismiss-all confirmation when >20 records are affected (D-02, F-15)
    if (showDismissAllConfirm) {
        val count = loadedState?.allVisibleActiveIds?.size ?: 0
        AlertDialog(
            onDismissRequest = { showDismissAllConfirm = false },
            title = { Text(text = stringResource(R.string.dismiss_all_confirm_title, count)) },
            text = { Text(text = stringResource(R.string.dismiss_all_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDismissAllConfirm = false
                        viewModel.dismissAllVisibleActive()
                    },
                    modifier = Modifier.testTag("inbox_confirm_dismiss_all"),
                ) {
                    Text(text = stringResource(R.string.action_dismiss))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDismissAllConfirm = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun InboxNoticeBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)?,
    isError: Boolean,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .let { base ->
                if (isError) base.semantics { liveRegion = LiveRegionMode.Polite } else base
            },
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.banner_dismiss_cd),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(text = actionLabel)
                }
            }
        }
    }
}

@Composable
private fun InboxEmptyListState(
    tab: NotificationStatus,
    selectedGroup: String?,
    hiddenOnly: Boolean,
    onClearFilters: () -> Unit,
    onOpenDebugTester: (() -> Unit)?,
) {
    val (title, body, showClearAction) = when {
        hiddenOnly -> Triple(
            stringResource(R.string.inbox_hidden_empty_title),
            stringResource(R.string.inbox_hidden_empty_body),
            true,
        )
        selectedGroup != null -> Triple(
            stringResource(R.string.inbox_group_empty_title, selectedGroup),
            stringResource(R.string.inbox_group_empty_body),
            true,
        )
        tab == NotificationStatus.DISMISSED -> Triple(
            stringResource(R.string.inbox_dismissed_empty_title),
            stringResource(R.string.inbox_dismissed_empty_body),
            false,
        )
        else -> Triple(
            stringResource(R.string.inbox_empty_title),
            stringResource(R.string.inbox_empty_body),
            false,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        NotiCueEmptyState(
            icon = Icons.Outlined.Inbox,
            title = title,
            body = body,
            primaryActionLabel = when {
                showClearAction -> stringResource(R.string.filter_show_all)
                onOpenDebugTester != null && tab == NotificationStatus.ACTIVE -> stringResource(R.string.settings_debug_tester)
                else -> null
            },
            onPrimaryAction = when {
                showClearAction -> onClearFilters
                onOpenDebugTester != null && tab == NotificationStatus.ACTIVE -> onOpenDebugTester
                else -> null
            },
            primaryActionTestTag = if (showClearAction) "inbox_clear_filter_button" else "inbox_empty_debug_button",
        )
    }
}

/**
 * Filter-by-group ModalBottomSheet (DESIGN.md D-04, SPEC.md F-14).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterGroupBottomSheet(
    options: List<GroupFilterOption>,
    selectedGroup: String?,
    onSelectGroup: (String?) -> Unit,
    onManageGroups: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    NotiCueModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
                .testTag("filter_group_sheet"),
        ) {
            Text(
                text = stringResource(R.string.filter_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .semantics { heading() },
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(
                    items = options,
                    key = { it.name ?: "__ALL__" },
                ) { option ->
                    val isSelected = option.name == selectedGroup
                    val label = option.name ?: stringResource(R.string.filter_all)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(text = label) },
                        leadingContent = {
                            Icon(
                                imageVector = if (option.name == null) {
                                    Icons.Outlined.Inbox
                                } else {
                                    Icons.Outlined.Category
                                },
                                contentDescription = null,
                            )
                        },
                        trailingContent = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = option.count.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelectGroup(option.name) },
                            )
                            .testTag("filter_option_${option.name ?: "all"}"),
                    )
                    if (option.name == null && options.size > 1) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.filter_footer_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onManageGroups) {
                    Text(text = stringResource(R.string.filter_manage_groups))
                }
            }
        }
    }
}

@Composable
private fun InboxFloatingFilterButton(
    groupLabel: String,
    isGroupSelected: Boolean,
    expanded: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fabShape = FloatingActionButtonDefaults.extendedFabShape
    val overlayBorder = NotiCueTheme.surfaceTokens.overlayBorder
    ExtendedFloatingActionButton(
        onClick = onClick,
        expanded = expanded,
        shape = fabShape,
        icon = {
            Icon(
                imageVector = Icons.Outlined.FilterList,
                contentDescription = null,
            )
        },
        text = {
            Text(
                text = groupLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        containerColor = if (isGroupSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (isGroupSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        modifier = modifier
            .then(
                if (overlayBorder != null) {
                    Modifier.border(border = overlayBorder, shape = fabShape)
                } else {
                    Modifier
                },
            )
            .minimumInteractiveComponentSize()
            .semantics { this.contentDescription = contentDescription }
            .testTag("inbox_filter_pill"),
    )
}

@Composable
private fun rememberIsScrollingUp(listState: LazyListState): Boolean {
    var previousIndex by remember(listState) { mutableIntStateOf(listState.firstVisibleItemIndex) }
    var previousScrollOffset by remember(listState) { mutableIntStateOf(listState.firstVisibleItemScrollOffset) }
    return remember(listState) {
        derivedStateOf {
            val currentIndex = listState.firstVisibleItemIndex
            val currentOffset = listState.firstVisibleItemScrollOffset
            val scrollingUp = when {
                currentIndex == 0 && currentOffset == 0 -> true
                previousIndex != currentIndex -> previousIndex > currentIndex
                else -> previousScrollOffset >= currentOffset
            }
            previousIndex = currentIndex
            previousScrollOffset = currentOffset
            scrollingUp
        }
    }.value
}

