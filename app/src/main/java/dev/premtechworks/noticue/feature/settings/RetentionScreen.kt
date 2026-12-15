package dev.premtechworks.noticue.feature.settings

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SettingsSystemDaydream
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SettingNavigationRow
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.domain.retention.RetentionPolicy

/**
 * Storage & retention screen (SPEC.md F-08, F-09, PR-07; DESIGN.md D-12).
 * Provides live record/size readouts, automatic retention controls, 6 bulk deletion actions
 * with explicit count confirmations (no undo for bulk deletions), and entry to D-12a full reset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RetentionScreen(
    viewModel: RetentionViewModel,
    onNavigateDeleteEverything: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingConfirmScope by remember { mutableStateOf<BulkDeleteScope?>(null) }
    var autoDismissMenuExpanded by remember { mutableStateOf(false) }
    var frequencyMenuExpanded by remember { mutableStateOf(false) }
    var deleteByGroupExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshDatabaseBytes()
        viewModel.events.collect { event ->
            val message = when (event) {
                is RetentionEvent.Deleted -> context.resources.getQuantityString(
                    R.plurals.retention_deleted_snackbar,
                    event.count,
                    event.count,
                )
                is RetentionEvent.SweepCompleted -> {
                    if (event.result.totalAffected == 0) {
                        context.getString(R.string.retention_sweep_none)
                    } else {
                        context.getString(
                            R.string.retention_sweep_result,
                            event.result.autoDismissedCount,
                            event.result.totalDeleted,
                        )
                    }
                }
                RetentionEvent.OperationFailed -> context.getString(R.string.error_load_title)
                RetentionEvent.FullResetCompleted -> null
            }
            if (message != null) {
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.retention_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        enabled = !uiState.isWorking,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("navigate_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                if (uiState.isWorking) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    // 1. Live size readout (DESIGN.md D-12 #5)
                    item {
                        SectionHeader(text = stringResource(R.string.retention_storage_header))
                        GroupedCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics(mergeDescendants = true) {},
                                ) {
                                    Text(
                                        text = stringResource(R.string.retention_records_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = if (uiState.isLoading) {
                                            stringResource(R.string.retention_loading_dash)
                                        } else {
                                            uiState.totalCount.toString()
                                        },
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("retention_total_count"),
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics(mergeDescendants = true) {},
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    Text(
                                        text = stringResource(R.string.retention_db_size_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End,
                                    )
                                    Text(
                                        text = if (uiState.isLoading) {
                                            stringResource(R.string.retention_loading_dash)
                                        } else {
                                            RetentionPolicy.formatByteSize(uiState.databaseBytes)
                                        },
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.testTag("retention_db_size"),
                                    )
                                }
                            }
                        }
                    }

                    // 2. Automation card (F-08, D-12 #2)
                    item {
                        val settings = uiState.settings
                        SectionHeader(text = stringResource(R.string.retention_automation_header))
                        GroupedCard {
                            SwitchSettingRow(
                                icon = Icons.Outlined.DoneAll,
                                title = stringResource(R.string.retention_auto_dismiss_title),
                                description = pluralStringResource(
                                    R.plurals.retention_auto_dismiss_desc,
                                    settings.autoDismissDays,
                                    settings.autoDismissDays,
                                ),
                                checked = settings.autoDismissEnabled,
                                enabled = !uiState.isWorking,
                                onCheckedChange = viewModel::setAutoDismissEnabled,
                                modifier = Modifier.testTag("retention_auto_dismiss_switch"),
                            )

                            if (settings.autoDismissEnabled) {
                                CardRowDivider()
                                Box {
                                    RetentionPickerRow(
                                        icon = Icons.Outlined.Schedule,
                                        title = stringResource(R.string.retention_auto_dismiss_after_title),
                                        value = pluralStringResource(
                                            R.plurals.retention_days_value,
                                            settings.autoDismissDays,
                                            settings.autoDismissDays,
                                        ),
                                        enabled = !uiState.isWorking,
                                        onClick = { autoDismissMenuExpanded = true },
                                        modifier = Modifier.testTag("retention_auto_dismiss_days_row"),
                                    )
                                    DropdownMenu(
                                        expanded = autoDismissMenuExpanded,
                                        onDismissRequest = { autoDismissMenuExpanded = false },
                                    ) {
                                        RetentionPolicy.ALLOWED_AUTO_DISMISS_DAYS.forEach { days ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        pluralStringResource(
                                                            R.plurals.retention_days_value,
                                                            days,
                                                            days,
                                                        ),
                                                    )
                                                },
                                                onClick = {
                                                    autoDismissMenuExpanded = false
                                                    viewModel.setAutoDismissDays(days)
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            CardRowDivider()
                            SwitchSettingRow(
                                icon = Icons.Outlined.AutoDelete,
                                title = stringResource(R.string.retention_auto_delete_title),
                                description = stringResource(R.string.retention_auto_delete_desc),
                                checked = settings.autoDeleteEnabled,
                                enabled = !uiState.isWorking,
                                onCheckedChange = viewModel::setAutoDeleteEnabled,
                                modifier = Modifier.testTag("retention_auto_delete_switch"),
                            )

                            CardRowDivider()
                            Box {
                                RetentionPickerRow(
                                    icon = Icons.Outlined.History,
                                    title = stringResource(R.string.retention_frequency_title),
                                    description = stringResource(R.string.retention_frequency_desc),
                                    value = pluralStringResource(
                                        R.plurals.retention_days_value,
                                        settings.retentionDays,
                                        settings.retentionDays,
                                    ),
                                    enabled = !uiState.isWorking,
                                    onClick = { frequencyMenuExpanded = true },
                                    modifier = Modifier.testTag("retention_frequency_row"),
                                )
                                DropdownMenu(
                                    expanded = frequencyMenuExpanded,
                                    onDismissRequest = { frequencyMenuExpanded = false },
                                ) {
                                    RetentionPolicy.ALLOWED_RETENTION_DAYS.forEach { days ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    pluralStringResource(
                                                        R.plurals.retention_days_value,
                                                        days,
                                                        days,
                                                    ),
                                                )
                                            },
                                            onClick = {
                                                frequencyMenuExpanded = false
                                                viewModel.setRetentionDays(days)
                                            },
                                        )
                                    }
                                }
                            }

                            CardRowDivider()
                            SwitchSettingRow(
                                icon = Icons.Outlined.Storage,
                                title = stringResource(R.string.retention_limit_title),
                                description = stringResource(
                                    R.string.retention_limit_desc,
                                    settings.historyLimit,
                                ),
                                checked = settings.historyLimitEnabled,
                                enabled = !uiState.isWorking,
                                onCheckedChange = viewModel::setHistoryLimitEnabled,
                                modifier = Modifier.testTag("retention_limit_switch"),
                            )

                            CardRowDivider()
                            SettingNavigationRow(
                                icon = Icons.Outlined.CleaningServices,
                                title = stringResource(R.string.retention_run_sweep_title),
                                description = stringResource(R.string.retention_run_sweep_desc),
                                onClick = { if (!uiState.isWorking) viewModel.runSweepNow() },
                                modifier = Modifier.testTag("retention_run_sweep_row"),
                            )
                        }
                    }

                    // 3. Delete card (F-09 #1..#5, D-12 #3)
                    item {
                        SectionHeader(text = stringResource(R.string.retention_delete_header))
                        GroupedCard {
                            DestructiveDeleteRow(
                                icon = Icons.Outlined.DeleteForever,
                                title = stringResource(R.string.retention_delete_all_title),
                                description = stringResource(R.string.retention_delete_all_desc),
                                count = uiState.totalCount,
                                isLoading = uiState.isLoading,
                                isWorking = uiState.isWorking,
                                onClick = { pendingConfirmScope = BulkDeleteScope.ALL },
                                modifier = Modifier.testTag("delete_all_row"),
                            )
                            CardRowDivider()
                            DestructiveDeleteRow(
                                icon = Icons.Outlined.DeleteSweep,
                                title = stringResource(
                                    R.string.retention_delete_older_title,
                                    uiState.settings.retentionDays,
                                ),
                                description = stringResource(R.string.retention_delete_older_desc),
                                count = uiState.olderThanRetentionCount,
                                isLoading = uiState.isLoading,
                                isWorking = uiState.isWorking,
                                onClick = { pendingConfirmScope = BulkDeleteScope.OLDER_THAN_RETENTION },
                                modifier = Modifier.testTag("delete_older_row"),
                            )
                            CardRowDivider()
                            DestructiveDeleteRow(
                                icon = Icons.Outlined.DeleteOutline,
                                title = stringResource(R.string.retention_delete_dismissed_title),
                                description = stringResource(R.string.retention_delete_dismissed_desc),
                                count = uiState.dismissedCount,
                                isLoading = uiState.isLoading,
                                isWorking = uiState.isWorking,
                                onClick = { pendingConfirmScope = BulkDeleteScope.DISMISSED },
                                modifier = Modifier.testTag("delete_dismissed_row"),
                            )
                            CardRowDivider()
                            DestructiveDeleteRow(
                                icon = Icons.Outlined.VisibilityOff,
                                title = stringResource(R.string.retention_delete_hidden_title),
                                description = stringResource(R.string.retention_delete_hidden_desc),
                                count = uiState.hiddenCount,
                                isLoading = uiState.isLoading,
                                isWorking = uiState.isWorking,
                                onClick = { pendingConfirmScope = BulkDeleteScope.HIDDEN },
                                modifier = Modifier.testTag("delete_hidden_row"),
                            )
                            CardRowDivider()
                            DestructiveDeleteRow(
                                icon = Icons.Outlined.SettingsSystemDaydream,
                                title = stringResource(R.string.retention_delete_system_title),
                                description = stringResource(R.string.retention_delete_system_desc),
                                count = uiState.systemCount,
                                isLoading = uiState.isLoading,
                                isWorking = uiState.isWorking,
                                onClick = { pendingConfirmScope = BulkDeleteScope.SYSTEM },
                                modifier = Modifier.testTag("delete_system_row"),
                            )
                        }
                    }

                    // 4. Delete by group card (F-09 #6, D-12 #4)
                    item {
                        SectionHeader(text = stringResource(R.string.retention_delete_by_group_header))
                        GroupedCard {
                            val groupExpandState = stringResource(
                                if (deleteByGroupExpanded) R.string.a11y_state_expanded else R.string.a11y_state_collapsed,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.Button) {
                                        deleteByGroupExpanded = !deleteByGroupExpanded
                                    }
                                    .semantics(mergeDescendants = true) {
                                        stateDescription = groupExpandState
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                    .testTag("delete_by_group_header_row"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.retention_delete_by_group_header),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.retention_delete_by_group_subtitle),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = if (deleteByGroupExpanded) {
                                        Icons.Outlined.ExpandLess
                                    } else {
                                        Icons.Outlined.ExpandMore
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            AnimatedVisibility(visible = deleteByGroupExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 12.dp),
                                ) {
                                    CardRowDivider()
                                    if (uiState.groupItems.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.retention_delete_by_group_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(16.dp),
                                        )
                                    } else {
                                        uiState.groupItems.forEach { group ->
                                            val checked = group.categoryName in uiState.selectedGroups
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .minimumInteractiveComponentSize()
                                                    .toggleable(
                                                        value = checked,
                                                        enabled = !uiState.isWorking,
                                                        role = Role.Checkbox,
                                                        onValueChange = {
                                                            viewModel.toggleGroupSelection(group.categoryName)
                                                        },
                                                    )
                                                    .semantics(mergeDescendants = true) {}
                                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = null,
                                                    enabled = !uiState.isWorking,
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Text(
                                                    text = group.categoryName,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    text = pluralStringResource(
                                                        R.plurals.retention_delete_count_badge,
                                                        group.recordCount,
                                                        group.recordCount,
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))
                                        val selectedCount = uiState.selectedGroups.size
                                        val unionCount = uiState.selectedGroupsRecordCount
                                        Button(
                                            onClick = { pendingConfirmScope = BulkDeleteScope.SELECTED_GROUPS },
                                            enabled = !uiState.isWorking && selectedCount > 0 && unionCount > 0,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("delete_selected_groups_button"),
                                        ) {
                                            Text(
                                                text = if (selectedCount > 0) {
                                                    pluralStringResource(
                                                        R.plurals.retention_delete_by_group_button,
                                                        selectedCount,
                                                        selectedCount,
                                                        unionCount,
                                                    )
                                                } else {
                                                    stringResource(R.string.retention_delete_by_group_button_none)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. Full reset entry point (F-10, D-12a)
                    item {
                        SectionHeader(text = stringResource(R.string.retention_reset_header))
                        GroupedCard {
                            SettingNavigationRow(
                                icon = Icons.Outlined.RestartAlt,
                                title = stringResource(R.string.retention_reset_row_title),
                                description = stringResource(R.string.retention_reset_row_desc),
                                isWarning = true,
                                onClick = { if (!uiState.isWorking) onNavigateDeleteEverything() },
                                modifier = Modifier.testTag("open_delete_everything_row"),
                            )
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    pendingConfirmScope?.let { scope ->
        BulkDeleteConfirmDialog(
            scope = scope,
            uiState = uiState,
            onDismiss = { pendingConfirmScope = null },
            onConfirm = {
                pendingConfirmScope = null
                viewModel.executeBulkDelete(scope)
            },
        )
    }
}

@Composable
private fun RetentionPickerRow(
    icon: ImageVector,
    title: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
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
            )
            if (description != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun DestructiveDeleteRow(
    icon: ImageVector,
    title: String,
    description: String,
    count: Int,
    isLoading: Boolean,
    isWorking: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = !isLoading && !isWorking && count > 0
    val countText = if (isLoading) {
        stringResource(R.string.retention_loading_dash)
    } else {
        pluralStringResource(R.plurals.retention_delete_count_badge, count, count)
    }
    val effectiveDesc = if (!isLoading && count == 0) {
        stringResource(R.string.retention_delete_empty_reason)
    } else {
        description
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title, $countText. $effectiveDesc"
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = effectiveDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = countText,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BulkDeleteConfirmDialog(
    scope: BulkDeleteScope,
    uiState: RetentionUiState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val count = when (scope) {
        BulkDeleteScope.ALL -> uiState.totalCount
        BulkDeleteScope.OLDER_THAN_RETENTION -> uiState.olderThanRetentionCount
        BulkDeleteScope.DISMISSED -> uiState.dismissedCount
        BulkDeleteScope.HIDDEN -> uiState.hiddenCount
        BulkDeleteScope.SYSTEM -> uiState.systemCount
        BulkDeleteScope.SELECTED_GROUPS -> uiState.selectedGroupsRecordCount
    }
    val body = when (scope) {
        BulkDeleteScope.ALL -> stringResource(R.string.retention_confirm_body_all, count)
        BulkDeleteScope.OLDER_THAN_RETENTION -> stringResource(
            R.string.retention_confirm_body_older,
            count,
            uiState.settings.retentionDays,
        )
        BulkDeleteScope.DISMISSED -> stringResource(R.string.retention_confirm_body_dismissed, count)
        BulkDeleteScope.HIDDEN -> stringResource(R.string.retention_confirm_body_hidden, count)
        BulkDeleteScope.SYSTEM -> stringResource(R.string.retention_confirm_body_system, count)
        BulkDeleteScope.SELECTED_GROUPS -> stringResource(
            R.string.retention_confirm_body_groups,
            count,
            uiState.selectedGroups.size,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = pluralStringResource(R.plurals.retention_confirm_title, count, count))
        },
        text = { Text(text = body) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("bulk_delete_confirm_button"),
            ) {
                Text(text = stringResource(R.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}
