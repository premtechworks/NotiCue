package dev.premtechworks.noticue.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.apps.NotificationLaunchResult
import dev.premtechworks.noticue.core.apps.NotificationLauncher
import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.CountBadge
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.PrivacyReassuranceLine
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.domain.assistant.AssistantDigestSummary
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationTag
import dev.premtechworks.noticue.feature.inbox.AppHistoryBottomSheet
import dev.premtechworks.noticue.feature.inbox.HistorySnackbarEvent
import dev.premtechworks.noticue.feature.search.TagResultsBottomSheet
import dev.premtechworks.noticue.service.NotificationIntentCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Local Assistant screen (SPEC.md F-27, F-28, F-29, PR-05, PR-12; DESIGN.md D-18).
 *
 * - Master Assistant switch (default ON) + opt-in Copy codes automatically switch (default OFF,
 *   gated by clipboard-risk confirmation dialog and disabled when master is OFF).
 * - 24-hour local digest reconciling identically with Search tag shortcuts; never renders any
 *   full OTP code on this screen (AC-29.4, PR-05).
 * - Tapping any digest row opens the shared TagResultsBottomSheet (D-07) with explicit per-record
 *   OTP reveal and digits-only copy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    viewModel: AssistantViewModel,
    intentCache: NotificationIntentCache,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nowMillis = rememberMinuteTicker()

    var showAutoCopyConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }

    val undoLabel = stringResource(R.string.action_undo)
    val dismissedOneText = stringResource(R.string.snackbar_dismissed_one)
    val deletedOneText = stringResource(R.string.snackbar_deleted_one)
    val packageCopiedText = stringResource(R.string.snackbar_package_copied)
    val otpCopiedText = stringResource(R.string.assistant_code_copied_snackbar)
    val autoCopyOnText = stringResource(R.string.assistant_auto_copy_snackbar_on)
    val autoCopyOffText = stringResource(R.string.assistant_auto_copy_snackbar_off)
    val launchUnavailableText = stringResource(R.string.snackbar_launch_unavailable)
    val actionFailedText = stringResource(R.string.error_load_title)
    val last24hRangeLabel = stringResource(R.string.assistant_last_24h_short)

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
                    snackbarHostState.showSnackbar(message = msg)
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

    val isModalOpen = uiState.selectedTagSheet != null || uiState.selectedDetail != null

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
                title = {
                    Text(
                        text = stringResource(R.string.assistant_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("assistant_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showInfoSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("assistant_info_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.assistant_info_cd),
                        )
                    }
                },
            )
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
                    .widthIn(max = 720.dp)
                    .testTag("assistant_content_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                // 1. Controls card: Master toggle + Opt-in auto-copy toggle (D-18, F-28)
                item {
                    SectionHeader(text = stringResource(R.string.assistant_section_controls))
                    GroupedCard {
                        SwitchSettingRow(
                            icon = Icons.Outlined.Bolt,
                            title = stringResource(R.string.assistant_master_title),
                            description = stringResource(R.string.assistant_master_desc),
                            checked = uiState.assistantEnabled,
                            onCheckedChange = viewModel::setAssistantEnabled,
                            modifier = Modifier.testTag("assistant_master_switch"),
                        )
                        CardRowDivider()
                        SwitchSettingRow(
                            icon = Icons.Outlined.ContentCopy,
                            title = stringResource(R.string.assistant_auto_copy_title),
                            description = if (uiState.assistantEnabled) {
                                stringResource(R.string.assistant_auto_copy_desc)
                            } else {
                                stringResource(R.string.assistant_auto_copy_disabled_desc)
                            },
                            checked = uiState.assistantEnabled && uiState.autoCopyOtp,
                            enabled = uiState.assistantEnabled,
                            onCheckedChange = { requestedOn ->
                                if (requestedOn) {
                                    // F-28 AC-28.4 & PR-12: Require explicit clipboard-risk confirmation
                                    showAutoCopyConfirmDialog = true
                                } else {
                                    viewModel.setAutoCopyOtp(false)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            message = autoCopyOffText,
                                            duration = SnackbarDuration.Short,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("assistant_auto_copy_switch"),
                        )
                    }
                }

                if (!uiState.assistantEnabled) {
                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("assistant_paused_note"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.assistant_master_paused_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // 2. Local 24-hour digest card (F-29, D-18)
                item {
                    SectionHeader(text = stringResource(R.string.assistant_last_24h))
                    when (val digestState = uiState.digestState) {
                        AssistantDigestState.Pending -> {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        AssistantDigestState.Loading -> {
                            DigestSkeletonCard()
                        }
                        is AssistantDigestState.Error -> {
                            GroupedCard {
                                NotiCueErrorState(
                                    errorCode = digestState.errorCode,
                                    onRetry = viewModel::retry,
                                )
                            }
                        }
                        is AssistantDigestState.Loaded -> {
                            AssistantDigestCard(
                                summary = digestState.summary,
                                onOpenTag = viewModel::openTagSheet,
                                onCopyLatestOtp = { digits ->
                                    val result = OtpClipboardHelper.copyOtpCode(context, digits)
                                    if (result.copied) {
                                        handleOtpCopied(result.shouldShowInAppConfirmation)
                                    }
                                },
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(20.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrivacyReassuranceLine()
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showInfoSheet) {
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NotiCueModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            sheetState = infoSheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.assistant_explain_header),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                GroupedCard(modifier = Modifier.testTag("assistant_explanation_card")) {
                    ExplanationItemRow(
                        icon = Icons.Outlined.Bolt,
                        title = stringResource(R.string.assistant_explain_local_title),
                        body = stringResource(R.string.assistant_explain_local_body),
                    )
                    CardRowDivider()
                    ExplanationItemRow(
                        icon = Icons.Outlined.Lock,
                        title = stringResource(R.string.assistant_explain_storage_title),
                        body = stringResource(R.string.assistant_explain_storage_body),
                    )
                    CardRowDivider()
                    ExplanationItemRow(
                        icon = Icons.Outlined.ContentCopy,
                        title = stringResource(R.string.assistant_explain_clipboard_title),
                        body = stringResource(R.string.assistant_explain_clipboard_body),
                    )
                    CardRowDivider()
                    ExplanationItemRow(
                        icon = Icons.Outlined.Shield,
                        title = stringResource(R.string.assistant_explain_control_title),
                        body = stringResource(R.string.assistant_explain_control_body),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { showInfoSheet = false },
                        modifier = Modifier.testTag("assistant_info_dismiss"),
                    ) {
                        Text(text = stringResource(R.string.action_got_it))
                    }
                }
            }
        }
    }

    // Clipboard-risk confirmation dialog when enabling automatic OTP copy (F-28 AC-28.4, PR-12)
    if (showAutoCopyConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showAutoCopyConfirmDialog = false },
            title = { Text(text = stringResource(R.string.assistant_auto_copy_dialog_title)) },
            text = { Text(text = stringResource(R.string.assistant_auto_copy_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAutoCopyConfirmDialog = false
                        viewModel.setAutoCopyOtp(true)
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(
                                message = autoCopyOnText,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    },
                    modifier = Modifier.testTag("assistant_auto_copy_confirm"),
                ) {
                    Text(text = stringResource(R.string.assistant_auto_copy_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAutoCopyConfirmDialog = false },
                    modifier = Modifier.testTag("assistant_auto_copy_cancel"),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Shared Tag-Scoped Results Sheet (D-07, F-27, F-29 AC-29.2)
    val activeTag = uiState.selectedTagSheet
    if (activeTag != null) {
        TagResultsBottomSheet(
            tag = activeTag,
            records = uiState.tagSheetRecords,
            nowMillis = nowMillis,
            swipeResetNonce = uiState.swipeResetNonce,
            snackbarHostState = if (uiState.selectedDetail == null) snackbarHostState else null,
            timeRangeLabel = last24hRangeLabel,
            onDismissSheet = viewModel::closeTagSheet,
            onClickRecord = { item ->
                viewModel.closeTagSheet()
                viewModel.openDetail(item)
            },
            onDismissRecord = viewModel::dismissRecord,
            onDeleteRecord = viewModel::deleteRecord,
            onOtpCopied = handleOtpCopied,
            onDismissAllVisible = viewModel::dismissIds,
            onDeleteAllVisible = viewModel::deleteIdsPermanent,
        )
    }

    // Per-App History Sheet when tapping a record inside the Tag Results Sheet (D-05)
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
}

@Composable
private fun AssistantDigestCard(
    summary: AssistantDigestSummary,
    onOpenTag: (NotificationTag) -> Unit,
    onCopyLatestOtp: (String) -> Unit,
) {
    GroupedCard(modifier = Modifier.testTag("assistant_digest_card")) {
        // Row 1: One-time codes (+ explicit "Copy latest" action when an extractable code exists,
        // without EVER displaying the digits on this screen — AC-29.4, PR-05)
        DigestRow(
            icon = Icons.Outlined.Password,
            title = stringResource(R.string.assistant_codes),
            subtitle = summary.latestOtpAppLabel?.let { appName ->
                stringResource(R.string.assistant_latest_otp_from, appName)
            },
            count = summary.otpCount,
            onClick = { onOpenTag(NotificationTag.OTP) },
            modifier = Modifier.testTag("assistant_digest_row_otp"),
        )
        if (summary.latestOtpDigits != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 56.dp, end = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val copyLatestCd = stringResource(R.string.assistant_copy_latest_cd)
                FilledTonalButton(
                    onClick = { onCopyLatestOtp(summary.latestOtpDigits) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = copyLatestCd }
                        .testTag("assistant_copy_latest_otp"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.assistant_copy_latest))
                }
            }
        }
        CardRowDivider()

        // Row 2: Payments / Transactions
        DigestRow(
            icon = Icons.Outlined.Payments,
            title = stringResource(R.string.assistant_payments),
            subtitle = null,
            count = summary.transactionCount,
            onClick = { onOpenTag(NotificationTag.TRANSACTION) },
            modifier = Modifier.testTag("assistant_digest_row_transaction"),
        )
        CardRowDivider()

        // Row 3: Promotions
        DigestRow(
            icon = Icons.Outlined.LocalOffer,
            title = stringResource(R.string.assistant_promos),
            subtitle = null,
            count = summary.promotionalCount,
            onClick = { onOpenTag(NotificationTag.PROMOTIONAL) },
            modifier = Modifier.testTag("assistant_digest_row_promotional"),
        )

        // AC-29.3: Explanatory empty note when no tagged records arrived in the last 24h
        if (summary.isEmpty) {
            CardRowDivider()
            Text(
                text = stringResource(R.string.assistant_digest_empty_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("assistant_digest_empty_note"),
            )
        }
    }
}

@Composable
private fun DigestRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rowCd = stringResource(R.string.assistant_digest_row_cd, title, count)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = rowCd
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (count > 0) {
            CountBadge(count = count)
        } else {
            Text(
                text = "0",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExplanationItemRow(
    icon: ImageVector,
    title: String,
    body: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DigestSkeletonCard() {
    GroupedCard(modifier = Modifier.testTag("assistant_digest_skeleton")) {
        repeat(3) { index ->
            if (index > 0) CardRowDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Box(
                    modifier = Modifier
                        .size(width = 28.dp, height = 18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
        }
    }
}
