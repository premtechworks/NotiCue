package dev.premtechworks.noticue.feature.insights

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.apps.NotificationLaunchResult
import dev.premtechworks.noticue.core.apps.NotificationLauncher
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.domain.insights.InsightsRange
import dev.premtechworks.noticue.domain.insights.InsightsSummary
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.feature.inbox.AppHistoryBottomSheet
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import dev.premtechworks.noticue.service.NotificationIntentCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Local Insights screen (SPEC.md F-32, F-33, PR-10; DESIGN.md D-14, §3.8, §7.5).
 *
 * - Range selector (Today / 7 days / 30 days) always remains visible and interactive across
 *   populated, empty, loading, and error states.
 * - Range switches crossfade smoothly over 200 ms without a full reload flash.
 * - Displays counts, suppression counts, share percentages, and app icons/labels only — never
 *   notification title or body text on this screen.
 * - Tapping any app row opens D-05 (AppHistoryBottomSheet) scoped to the active range.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    viewModel: InsightsViewModel,
    intentCache: NotificationIntentCache,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current
    val usePlainListFallback = density.fontScale > 1.5f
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

    val isModalOpen = uiState.selectedDetail != null

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("insights_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.insights_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("insights_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
            )
        },
        snackbarHost = {
            if (!isModalOpen) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "range_selector") {
                    InsightsRangeSelector(
                        selectedRange = uiState.selectedRange,
                        onSelectRange = viewModel::selectRange,
                    )
                }

                item(key = "insights_body") {
                    Crossfade(
                        targetState = uiState.contentState,
                        animationSpec = tween(durationMillis = 200),
                        label = "insights_content_crossfade",
                    ) { state ->
                        when (state) {
                            InsightsContentState.Pending -> {
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            InsightsContentState.Loading -> {
                                InsightsChartSkeleton()
                            }
                            is InsightsContentState.Error -> {
                                NotiCueErrorState(
                                    errorCode = state.errorCode,
                                    onRetry = viewModel::retry,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                            is InsightsContentState.Loaded -> {
                                InsightsLoadedContent(
                                    summary = state.summary,
                                    otherExpanded = uiState.otherExpanded,
                                    usePlainListFallback = usePlainListFallback,
                                    onToggleOtherExpanded = viewModel::toggleOtherExpanded,
                                    onOpenApp = viewModel::openAppHistory,
                                )
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    val activeDetail = uiState.selectedDetail
    if (activeDetail != null) {
        AppHistoryBottomSheet(
            packageName = activeDetail.packageName,
            appLabel = activeDetail.appLabel,
            records = uiState.detailRecords,
            nowMillis = nowMillis,
            scopeSubtitle = insightsRangeLabel(uiState.selectedRange),
            swipeResetNonce = uiState.swipeResetNonce,
            snackbarHostState = snackbarHostState,
            onDismissSheet = viewModel::closeAppHistory,
            onClickRecord = launchNotification,
            onDismissRecord = viewModel::dismissRecord,
            onDeleteRecord = viewModel::deleteRecord,
            onDismissAllForApp = viewModel::dismissAllScopedForSelectedApp,
            onDeleteAllForApp = viewModel::deleteAllScopedForSelectedApp,
            onPackageCopied = {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = packageCopiedText,
                        duration = SnackbarDuration.Short,
                    )
                }
            },
            onOtpCopied = handleOtpCopied,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InsightsRangeSelector(
    selectedRange: InsightsRange,
    onSelectRange: (InsightsRange) -> Unit,
) {
    val ranges = remember {
        listOf(
            InsightsRange.TODAY,
            InsightsRange.SEVEN_DAYS,
            InsightsRange.THIRTY_DAYS,
        )
    }
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("insights_range_selector"),
    ) {
        ranges.forEachIndexed { index, range ->
            val tag = when (range) {
                InsightsRange.TODAY -> "insights_range_today"
                InsightsRange.SEVEN_DAYS -> "insights_range_7d"
                InsightsRange.THIRTY_DAYS -> "insights_range_30d"
            }
            SegmentedButton(
                selected = selectedRange == range,
                onClick = { onSelectRange(range) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = ranges.size),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(tag),
                label = {
                    Text(
                        text = insightsRangeShortLabel(range),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun InsightsLoadedContent(
    summary: InsightsSummary,
    otherExpanded: Boolean,
    usePlainListFallback: Boolean,
    onToggleOtherExpanded: () -> Unit,
    onOpenApp: (packageName: String, appLabel: String) -> Unit,
) {
    val rangeFullLabel = insightsRangeLabel(summary.range)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        InsightsOverviewCard(
            rangeLabel = rangeFullLabel,
            totalCount = summary.totalCount,
            totalSuppressedCount = summary.totalSuppressedCount,
            appCount = summary.rankedApps.size,
        )

        if (summary.totalCount == 0) {
            NotiCueEmptyState(
                icon = Icons.Outlined.BarChart,
                title = stringResource(R.string.insights_empty_title),
                body = stringResource(R.string.insights_empty_body),
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .testTag("insights_empty_state"),
            )
        } else {
            InsightsBarChartCard(
                summary = summary,
                otherExpanded = otherExpanded,
                usePlainListFallback = usePlainListFallback,
                onToggleOtherExpanded = onToggleOtherExpanded,
                onOpenApp = onOpenApp,
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                SectionHeader(
                    text = stringResource(
                        R.string.insights_all_apps_header,
                        summary.rankedApps.size,
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                )
                GroupedCard(
                    modifier = Modifier.testTag("insights_ranked_list_card"),
                ) {
                    summary.rankedApps.forEachIndexed { index, row ->
                        InsightRankedAppRow(
                            row = row,
                            onClick = { onOpenApp(row.packageName, row.appLabel) },
                            modifier = Modifier.testTag("insights_list_row_${row.packageName}"),
                        )
                        if (index < summary.rankedApps.lastIndex) {
                            CardRowDivider()
                        }
                    }
                }
            }
        }

        InsightsPrivacyFootnote()
    }
}
