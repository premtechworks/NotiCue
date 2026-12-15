package dev.premtechworks.noticue.feature.feeds

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.apps.NotificationLaunchResult
import dev.premtechworks.noticue.core.apps.NotificationLauncher
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.HiddenMarkerChip
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.RelativeTimeFormatter
import dev.premtechworks.noticue.core.ui.SwipeableNotificationCard
import dev.premtechworks.noticue.core.ui.hideReasonLabel
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.FeedPresentationMode
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.feature.inbox.AppHistoryBottomSheet
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import dev.premtechworks.noticue.feature.search.SearchEngine
import dev.premtechworks.noticue.service.NotificationIntentCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Feeds reading destination (SPEC.md F-24, F-18; DESIGN.md D-08).
 *
 * - Horizontally scrollable chip row: All, News, Audio, Video, Images + custom Feeds groups.
 * - Active / Dismissed tabs preserving chip and List/Grid mode across switches (AC-24.4).
 * - SingleChoiceSegmentedButtonRow List/Grid toggle with 200 ms crossfade and adaptive grid columns (AC-24.3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedsScreen(
    viewModel: FeedsViewModel,
    intentCache: NotificationIntentCache,
    windowWidthSizeClass: WindowWidthSizeClass,
    onOpenGroups: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nowMillis = rememberMinuteTicker()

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
                    snackbarHostState.showSnackbar(message = msg)
                }
                HistorySnackbarEvent.ActionFailed -> {
                    snackbarHostState.showSnackbar(message = actionFailedText)
                }
            }
        }
    }

    val isDetailModalOpen = uiState.selectedPackageForDetail != null
    val gridColumnCount = when (windowWidthSizeClass) {
        WindowWidthSizeClass.Compact -> 2
        WindowWidthSizeClass.Medium -> 3
        else -> 4
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            if (!isDetailModalOpen) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.feeds_title)) },
                actions = {
                    FeedLayoutSegmentedToggle(
                        selected = uiState.presentationMode,
                        onSelect = viewModel::selectPresentationMode,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val loaded = uiState.contentState as? FeedsContentState.Loaded

            // Active / Dismissed status tabs (F-24 AC-24.4)
            val activeLabel = if (loaded != null) {
                stringResource(R.string.tab_with_count, stringResource(R.string.tab_active), loaded.activeCount)
            } else {
                stringResource(R.string.tab_active)
            }
            val dismissedLabel = if (loaded != null) {
                stringResource(
                    R.string.tab_with_count,
                    stringResource(R.string.tab_dismissed),
                    loaded.dismissedCount,
                )
            } else {
                stringResource(R.string.tab_dismissed)
            }

            PrimaryTabRow(
                selectedTabIndex = if (uiState.selectedTab == NotificationStatus.ACTIVE) 0 else 1,
            ) {
                Tab(
                    selected = uiState.selectedTab == NotificationStatus.ACTIVE,
                    onClick = { viewModel.selectTab(NotificationStatus.ACTIVE) },
                    text = { Text(text = activeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("feeds_tab_active"),
                )
                Tab(
                    selected = uiState.selectedTab == NotificationStatus.DISMISSED,
                    onClick = { viewModel.selectTab(NotificationStatus.DISMISSED) },
                    text = { Text(text = dismissedLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("feeds_tab_dismissed"),
                )
            }

            // Horizontally scrollable content category chips (F-24, DESIGN.md D-08)
            if (loaded != null && loaded.chips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    loaded.chips.forEach { chip ->
                        val chipLabel = if (chip.count > 0) {
                            stringResource(R.string.feeds_chip_with_count, chip.label, chip.count)
                        } else {
                            chip.label
                        }
                        FilterChip(
                            selected = uiState.selectedChipKey == chip.key,
                            onClick = { viewModel.selectChip(chip.key) },
                            label = { Text(text = chipLabel, maxLines = 1) },
                            modifier = Modifier.testTag("feeds_chip_${chip.key ?: "all"}"),
                        )
                    }
                }
            }

            // Main content area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (val state = uiState.contentState) {
                    FeedsContentState.Pending -> Box(modifier = Modifier.fillMaxSize())
                    FeedsContentState.Loading -> {
                        NotificationSkeletonList(modifier = Modifier.testTag("feeds_loading_skeletons"))
                    }
                    is FeedsContentState.Error -> {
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
                    is FeedsContentState.Loaded -> {
                        if (state.items.isEmpty()) {
                            FeedsEmptyState(
                                tab = uiState.selectedTab,
                                selectedChipKey = uiState.selectedChipKey,
                                hasAnyContentRecords = state.hasAnyContentRecords,
                                onShowAll = { viewModel.selectChip(null) },
                                onOpenGroups = onOpenGroups,
                            )
                        } else {
                            // 200 ms crossfade between List and Grid presentations (DESIGN.md D-08)
                            AnimatedContent(
                                targetState = uiState.presentationMode,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(200)) togetherWith
                                        fadeOut(animationSpec = tween(200))
                                },
                                label = "feeds_presentation_mode",
                            ) { mode ->
                                when (mode) {
                                    FeedPresentationMode.LIST -> {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("feeds_list_view"),
                                            contentPadding = PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 4.dp,
                                                bottom = 24.dp,
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(
                                                items = state.items,
                                                key = { it.id },
                                            ) { item ->
                                                key(item.id, item.status, uiState.swipeResetNonce) {
                                                    SwipeableNotificationCard(
                                                        item = item,
                                                        nowMillis = nowMillis,
                                                        effectiveStackCount = null,
                                                        showCountBadge = false,
                                                        resetKey = uiState.swipeResetNonce,
                                                        onClick = { viewModel.openAppHistory(item.packageName) },
                                                        onDismiss = { viewModel.dismissRecord(item) },
                                                        onDelete = { viewModel.deleteRecord(item) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    FeedPresentationMode.GRID -> {
                                        LazyVerticalGrid(
                                            columns = GridCells.Fixed(gridColumnCount),
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("feeds_grid_view"),
                                            contentPadding = PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 4.dp,
                                                bottom = 24.dp,
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            items(
                                                items = state.items,
                                                key = { it.id },
                                            ) { item ->
                                                FeedGridCard(
                                                    item = item,
                                                    nowMillis = nowMillis,
                                                    onClick = { viewModel.openAppHistory(item.packageName) },
                                                    onDismissAction = if (item.status == NotificationStatus.ACTIVE) {
                                                        { viewModel.dismissRecord(item) }
                                                    } else {
                                                        null
                                                    },
                                                    onDeleteAction = { viewModel.deleteRecord(item) },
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
        }
    }

    // Per-App History Sheet when tapping any feed item (D-05, D-08)
    val selectedPkg = uiState.selectedPackageForDetail
    if (selectedPkg != null) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedLayoutSegmentedToggle(
    selected: FeedPresentationMode,
    onSelect: (FeedPresentationMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentModeLabel = stringResource(
        if (selected == FeedPresentationMode.LIST) R.string.feeds_view_list else R.string.feeds_view_grid,
    )
    val groupCd = stringResource(R.string.feeds_view_toggle_cd, currentModeLabel)
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.semantics { contentDescription = groupCd },
    ) {
        SegmentedButton(
            selected = selected == FeedPresentationMode.LIST,
            onClick = { onSelect(FeedPresentationMode.LIST) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            icon = {},
            modifier = Modifier.testTag("feeds_toggle_list"),
        ) {
            Icon(
                imageVector = Icons.Outlined.ViewAgenda,
                contentDescription = stringResource(R.string.feeds_view_list_cd),
                modifier = Modifier.size(18.dp),
            )
        }
        SegmentedButton(
            selected = selected == FeedPresentationMode.GRID,
            onClick = { onSelect(FeedPresentationMode.GRID) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            icon = {},
            modifier = Modifier.testTag("feeds_toggle_grid"),
        ) {
            Icon(
                imageVector = Icons.Outlined.GridView,
                contentDescription = stringResource(R.string.feeds_view_grid_cd),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun FeedGridCard(
    item: NotificationItem,
    nowMillis: Long,
    onClick: () -> Unit,
    onDismissAction: (() -> Unit)?,
    onDeleteAction: () -> Unit,
) {
    val context = LocalContext.current
    val relativeTime = remember(item.updatedAt, nowMillis) {
        RelativeTimeFormatter.format(context, item.updatedAt, nowMillis)
    }
    val maskedTitle = remember(item.title, item.otpCode) {
        SearchEngine.maskOtpInText(item.title, item.otpCode)
    }
    val maskedBody = remember(item.body, item.otpCode) {
        SearchEngine.maskOtpInText(item.body, item.otpCode)
    }
    val displayTitle = maskedTitle ?: stringResource(R.string.card_no_title)
    val hiddenLabel = if (item.hiddenFromShade) hideReasonLabel(item.hideReason) else null
    val dismissLabel = stringResource(R.string.action_dismiss)
    val deleteLabel = stringResource(R.string.action_delete)

    val a11yDescription = buildString {
        append(item.appLabel)
        append(", ")
        append(relativeTime)
        if (hiddenLabel != null) {
            append(", ")
            append(hiddenLabel)
        }
        append(", ")
        append(displayTitle)
        if (!maskedBody.isNullOrBlank()) {
            append(", ")
            append(maskedBody)
        }
    }
    val a11yActions = buildList {
        if (onDismissAction != null) {
            add(
                CustomAccessibilityAction(label = dismissLabel) {
                    onDismissAction()
                    true
                },
            )
        }
        add(
            CustomAccessibilityAction(label = deleteLabel) {
                onDeleteAction()
                true
            },
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = a11yDescription
                customActions = a11yActions
            }
            .testTag("feeds_grid_card_${item.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIconAvatar(
                    packageName = item.packageName,
                    appLabel = item.appLabel,
                    size = 28.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = relativeTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (hiddenLabel != null) {
                HiddenMarkerChip(label = hiddenLabel)
            }

            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (!maskedBody.isNullOrBlank()) {
                Text(
                    text = maskedBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FeedsEmptyState(
    tab: NotificationStatus,
    selectedChipKey: String?,
    hasAnyContentRecords: Boolean,
    onShowAll: () -> Unit,
    onOpenGroups: () -> Unit,
) {
    val title: String
    val body: String
    val showClearChip: Boolean

    when {
        selectedChipKey != null -> {
            title = stringResource(R.string.feeds_empty_chip_title, selectedChipKey)
            body = stringResource(R.string.feeds_empty_chip_body, selectedChipKey)
            showClearChip = hasAnyContentRecords
        }
        tab == NotificationStatus.DISMISSED -> {
            title = stringResource(R.string.feeds_empty_dismissed_title)
            body = stringResource(R.string.feeds_empty_dismissed_body)
            showClearChip = false
        }
        else -> {
            title = stringResource(R.string.feeds_empty_title)
            body = stringResource(R.string.feeds_empty_body)
            showClearChip = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        NotiCueEmptyState(
            icon = Icons.Outlined.Newspaper,
            title = title,
            body = body,
            primaryActionLabel = if (showClearChip) {
                stringResource(R.string.filter_show_all)
            } else {
                stringResource(R.string.feeds_manage_groups_cta)
            },
            onPrimaryAction = if (showClearChip) onShowAll else onOpenGroups,
            primaryActionTestTag = if (showClearChip) "feeds_show_all_button" else "feeds_manage_groups_button",
            secondaryActionLabel = if (showClearChip) {
                stringResource(R.string.feeds_manage_groups_cta)
            } else {
                null
            },
            onSecondaryAction = if (showClearChip) onOpenGroups else null,
        )
    }
}
