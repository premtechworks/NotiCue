package dev.premtechworks.noticue.feature.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.AppIconCache
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.SwipeableNotificationCard
import dev.premtechworks.noticue.core.ui.theme.AmoledOverlayBorder
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus

/**
 * Per-App History Sheet presented as a Material 3 ModalBottomSheet on Compact/Medium widths
 * (SPEC.md F-17, DESIGN.md D-05).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppHistoryBottomSheet(
    packageName: String,
    appLabel: String,
    records: List<NotificationItem>,
    nowMillis: Long,
    onDismissSheet: () -> Unit,
    onClickRecord: (NotificationItem) -> Unit,
    onDismissRecord: (NotificationItem) -> Unit,
    onDeleteRecord: (NotificationItem) -> Unit,
    onDismissAllForApp: () -> Unit,
    onDeleteAllForApp: () -> Unit,
    onPackageCopied: () -> Unit = {},
    onOtpCopied: ((showInAppConfirmation: Boolean) -> Unit)? = null,
    highlightedRecordId: Long? = null,
    scopeSubtitle: String? = null,
    swipeResetNonce: Int = 0,
    snackbarHostState: SnackbarHostState? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    NotiCueModalBottomSheet(
        onDismissRequest = onDismissSheet,
        sheetState = sheetState,
        nonAmoledContainerColor = MaterialTheme.colorScheme.surface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f),
        ) {
            AppHistoryContent(
                packageName = packageName,
                appLabel = appLabel,
                records = records,
                nowMillis = nowMillis,
                highlightedRecordId = highlightedRecordId,
                scopeSubtitle = scopeSubtitle,
                swipeResetNonce = swipeResetNonce,
                showCloseButton = false,
                onClose = onDismissSheet,
                onClickRecord = onClickRecord,
                onDismissRecord = onDismissRecord,
                onDeleteRecord = onDeleteRecord,
                onDismissAllForApp = onDismissAllForApp,
                onDeleteAllForApp = onDeleteAllForApp,
                onPackageCopied = onPackageCopied,
                onOtpCopied = onOtpCopied,
                modifier = Modifier.fillMaxSize(),
            )
            if (snackbarHostState != null) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * Reusable per-app history surface used inside both ModalBottomSheet (Compact/Medium)
 * and the right-hand detail pane on Expanded screens (DESIGN.md §3.6, D-05).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppHistoryContent(
    packageName: String,
    appLabel: String,
    records: List<NotificationItem>,
    nowMillis: Long,
    onClose: () -> Unit,
    onClickRecord: (NotificationItem) -> Unit,
    onDismissRecord: (NotificationItem) -> Unit,
    onDeleteRecord: (NotificationItem) -> Unit,
    onDismissAllForApp: () -> Unit,
    onDeleteAllForApp: () -> Unit,
    onPackageCopied: () -> Unit = {},
    modifier: Modifier = Modifier,
    onOtpCopied: ((showInAppConfirmation: Boolean) -> Unit)? = null,
    highlightedRecordId: Long? = null,
    scopeSubtitle: String? = null,
    swipeResetNonce: Int = 0,
    showCloseButton: Boolean = true,
) {
    val context = LocalContext.current
    val isInstalled = remember(packageName) { AppIconCache.isPackageInstalled(context, packageName) }

    val activeRecords = remember(records) { records.filter { it.status == NotificationStatus.ACTIVE } }
    val dismissedRecords = remember(records) { records.filter { it.status == NotificationStatus.DISMISSED } }

    // Default tab follows the highlighted record if coming from Search, otherwise Active (or Dismissed if Active is empty)
    val initialTab = remember(packageName, highlightedRecordId) {
        val highlighted = highlightedRecordId?.let { id -> records.firstOrNull { it.id == id } }
        when {
            highlighted != null -> highlighted.status
            activeRecords.isNotEmpty() -> NotificationStatus.ACTIVE
            dismissedRecords.isNotEmpty() -> NotificationStatus.DISMISSED
            else -> NotificationStatus.ACTIVE
        }
    }
    var selectedTab by rememberSaveable(packageName, highlightedRecordId) { mutableStateOf(initialTab) }
    var showDeleteConfirmDialog by rememberSaveable(packageName) { mutableStateOf(false) }

    val visibleRecords = if (selectedTab == NotificationStatus.ACTIVE) activeRecords else dismissedRecords
    val listState = rememberLazyListState()

    LaunchedEffect(highlightedRecordId, visibleRecords) {
        if (highlightedRecordId != null) {
            val index = visibleRecords.indexOfFirst { it.id == highlightedRecordId }
            if (index >= 0) {
                listState.animateScrollToItem(index)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("app_history_sheet"),
    ) {
        // Header (D-05): 40 dp icon, app label, total count, copyable monospace package name, scoped actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconAvatar(
                packageName = packageName,
                appLabel = appLabel,
                size = 40.dp,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                val countText = pluralStringResource(
                    R.plurals.app_history_total_count,
                    records.size,
                    records.size,
                )
                Text(
                    text = if (scopeSubtitle.isNullOrBlank()) countText else "$countText · $scopeSubtitle",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (activeRecords.isNotEmpty()) {
                IconButton(
                    onClick = onDismissAllForApp,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("app_history_dismiss_all"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DoneAll,
                        contentDescription = stringResource(R.string.app_history_dismiss_all_cd, appLabel),
                    )
                }
            }
            if (records.isNotEmpty()) {
                IconButton(
                    onClick = { showDeleteConfirmDialog = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("app_history_delete_all"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.app_history_delete_all_cd, appLabel),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (showCloseButton) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("app_history_close"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
        }

        if (!isInstalled) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.app_history_uninstalled_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                NotiCueEmptyState(
                    icon = Icons.Outlined.Inbox,
                    title = stringResource(R.string.app_history_empty_title),
                    body = stringResource(R.string.app_history_empty_body),
                    primaryActionLabel = stringResource(R.string.action_close),
                    onPrimaryAction = onClose,
                )
            }
        } else {
            Spacer(modifier = Modifier.height(4.dp))
            val tabDividerColor = if (NotiCueTheme.surfaceTokens.isAmoledActive) {
                AmoledOverlayBorder
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
            PrimaryTabRow(
                selectedTabIndex = if (selectedTab == NotificationStatus.ACTIVE) 0 else 1,
                containerColor = Color.Transparent,
                divider = { HorizontalDivider(color = tabDividerColor) },
            ) {
                Tab(
                    selected = selectedTab == NotificationStatus.ACTIVE,
                    onClick = { selectedTab = NotificationStatus.ACTIVE },
                    text = {
                        Text(
                            text = stringResource(
                                R.string.tab_with_count,
                                stringResource(R.string.tab_active),
                                activeRecords.size,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.testTag("app_history_tab_active"),
                )
                Tab(
                    selected = selectedTab == NotificationStatus.DISMISSED,
                    onClick = { selectedTab = NotificationStatus.DISMISSED },
                    text = {
                        Text(
                            text = stringResource(
                                R.string.tab_with_count,
                                stringResource(R.string.tab_dismissed),
                                dismissedRecords.size,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.testTag("app_history_tab_dismissed"),
                )
            }

            if (visibleRecords.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.app_history_tab_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = visibleRecords,
                        key = { it.id },
                    ) { item ->
                        key(item.id, item.status, swipeResetNonce) {
                            SwipeableNotificationCard(
                                item = item,
                                nowMillis = nowMillis,
                                showAppHeader = false,
                                showRuleDetails = true,
                                allowOtpRevealAndCopy = true,
                                isHighlightedOutline = item.id == highlightedRecordId,
                                resetKey = swipeResetNonce,
                                onClick = { onClickRecord(item) },
                                onDismiss = { onDismissRecord(item) },
                                onDelete = { onDeleteRecord(item) },
                                onOtpCopied = onOtpCopied,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = {
                Text(text = stringResource(R.string.app_history_delete_confirm_title, appLabel))
            },
            text = {
                Text(
                    text = pluralStringResource(
                        R.plurals.app_history_delete_confirm_body,
                        records.size,
                        records.size,
                        appLabel,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteAllForApp()
                        onClose()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.testTag("app_history_confirm_delete"),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
