package dev.premtechworks.noticue.feature.search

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.SwipeableNotificationCard
import dev.premtechworks.noticue.core.ui.theme.AmoledOverlayBorder
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.model.NotificationTag

/**
 * Shared Tag-Scoped Results Sheet used by both Search shortcuts (D-06 -> D-07)
 * and Assistant 24-hour digest rows (D-18 -> D-07; SPEC.md F-26, F-27, F-29).
 *
 * - Reuses D-05 sheet anatomy: header + rule explanation + Active/Dismissed tabs + scoped actions.
 * - Enables per-record explicit OTP reveal & digits-only copy (F-27, PR-05).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagResultsBottomSheet(
    tag: NotificationTag,
    records: List<NotificationItem>,
    nowMillis: Long,
    swipeResetNonce: Int,
    snackbarHostState: SnackbarHostState?,
    onDismissSheet: () -> Unit,
    onClickRecord: (NotificationItem) -> Unit,
    onDismissRecord: (NotificationItem) -> Unit,
    onDeleteRecord: (NotificationItem) -> Unit,
    onOtpCopied: (showInAppConfirmation: Boolean) -> Unit,
    timeRangeLabel: String? = null,
    onDismissAllVisible: ((List<Long>) -> Unit)? = null,
    onDeleteAllVisible: ((List<Long>) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tagTitle = tagSheetDisplayName(tag)
    val activeRecords = remember(records) { records.filter { it.status == NotificationStatus.ACTIVE } }
    val dismissedRecords = remember(records) { records.filter { it.status == NotificationStatus.DISMISSED } }

    val initialTab = remember(tag) {
        if (activeRecords.isNotEmpty() || dismissedRecords.isEmpty()) {
            NotificationStatus.ACTIVE
        } else {
            NotificationStatus.DISMISSED
        }
    }
    var selectedTab by rememberSaveable(tag) { mutableStateOf(initialTab) }
    var showWhyDialog by rememberSaveable(tag) { mutableStateOf(false) }
    var showDeleteAllDialog by rememberSaveable(tag) { mutableStateOf(false) }

    val visibleRecords = if (selectedTab == NotificationStatus.ACTIVE) activeRecords else dismissedRecords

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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("search_tag_sheet"),
            ) {
                // Header: icon, tag title + count, scoped actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = tagSheetIcon(tag),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tagTitle,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        val countSummary = pluralStringResource(
                            R.plurals.tag_sheet_total_count,
                            records.size,
                            records.size,
                        )
                        val subtitle = if (timeRangeLabel != null) {
                            "$countSummary · $timeRangeLabel"
                        } else {
                            countSummary
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (onDismissAllVisible != null && activeRecords.isNotEmpty()) {
                        IconButton(
                            onClick = { onDismissAllVisible(activeRecords.map { it.id }) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tag_sheet_dismiss_all"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DoneAll,
                                contentDescription = stringResource(R.string.tag_sheet_dismiss_all_cd, tagTitle),
                            )
                        }
                    }
                    if (onDeleteAllVisible != null && records.isNotEmpty()) {
                        IconButton(
                            onClick = { showDeleteAllDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tag_sheet_delete_all"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = stringResource(R.string.tag_sheet_delete_all_cd, tagTitle),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                // Rule summary + "Why am I seeing this?" button (D-07)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Text(
                        text = tagSheetRuleSummary(tag),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { showWhyDialog = true },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tag_sheet_why_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.tag_sheet_why_button))
                    }
                }

                if (records.isEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val emptyBody = if (timeRangeLabel != null) {
                            stringResource(
                                R.string.tag_sheet_empty_in_range,
                                tagTitle.lowercase(),
                                timeRangeLabel,
                            )
                        } else {
                            stringResource(R.string.search_tag_sheet_empty)
                        }
                        NotiCueEmptyState(
                            icon = tagSheetIcon(tag),
                            title = tagTitle,
                            body = emptyBody,
                        )
                    }
                } else {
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
                            modifier = Modifier.testTag("tag_sheet_tab_active"),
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
                            modifier = Modifier.testTag("tag_sheet_tab_dismissed"),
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
                                text = stringResource(R.string.tag_sheet_empty_tab),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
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
                                        showRuleDetails = true,
                                        allowOtpRevealAndCopy = true,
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

    if (showWhyDialog) {
        AlertDialog(
            onDismissRequest = { showWhyDialog = false },
            title = { Text(text = stringResource(R.string.tag_sheet_why_title, tagTitle.lowercase())) },
            text = { Text(text = tagSheetWhyParagraph(tag)) },
            confirmButton = {
                TextButton(
                    onClick = { showWhyDialog = false },
                    modifier = Modifier.testTag("tag_sheet_why_dismiss"),
                ) {
                    Text(text = stringResource(R.string.action_got_it))
                }
            },
        )
    }

    if (showDeleteAllDialog && onDeleteAllVisible != null) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text(text = stringResource(R.string.tag_sheet_delete_confirm_title, tagTitle.lowercase())) },
            text = {
                Text(
                    text = pluralStringResource(
                        R.plurals.tag_sheet_delete_confirm_body,
                        records.size,
                        records.size,
                        tagTitle,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDialog = false
                        onDeleteAllVisible(records.map { it.id })
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.testTag("tag_sheet_confirm_delete_all"),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
fun tagSheetDisplayName(tag: NotificationTag): String = when (tag) {
    NotificationTag.OTP -> stringResource(R.string.assistant_codes)
    NotificationTag.TRANSACTION -> stringResource(R.string.assistant_payments)
    NotificationTag.PROMOTIONAL -> stringResource(R.string.assistant_promos)
    NotificationTag.GROUP_CHAT -> stringResource(R.string.settings_hide_group_chats)
    NotificationTag.CONTENT -> stringResource(R.string.feeds_title)
}

fun tagSheetIcon(tag: NotificationTag): ImageVector = when (tag) {
    NotificationTag.OTP -> Icons.Outlined.Password
    NotificationTag.TRANSACTION -> Icons.Outlined.Payments
    NotificationTag.PROMOTIONAL -> Icons.Outlined.LocalOffer
    else -> Icons.Outlined.Search
}

@Composable
private fun tagSheetRuleSummary(tag: NotificationTag): String = when (tag) {
    NotificationTag.OTP -> stringResource(R.string.search_tag_rule_otp)
    NotificationTag.TRANSACTION -> stringResource(R.string.search_tag_rule_transaction)
    NotificationTag.PROMOTIONAL -> stringResource(R.string.search_tag_rule_promo)
    else -> stringResource(R.string.privacy_reassurance)
}

@Composable
private fun tagSheetWhyParagraph(tag: NotificationTag): String = when (tag) {
    NotificationTag.OTP -> stringResource(R.string.tag_sheet_why_otp)
    NotificationTag.TRANSACTION -> stringResource(R.string.tag_sheet_why_transaction)
    NotificationTag.PROMOTIONAL -> stringResource(R.string.tag_sheet_why_promo)
    else -> stringResource(R.string.privacy_reassurance)
}
