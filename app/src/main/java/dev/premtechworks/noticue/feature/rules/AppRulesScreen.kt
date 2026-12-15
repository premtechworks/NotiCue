package dev.premtechworks.noticue.feature.rules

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.AppProfileItem

private data class PendingBulkAction(
    val apps: List<AppProfileItem>,
    val targetAllowed: Boolean,
)

/**
 * Unified App Management screen replacing App Rules and Apps (SPEC.md F-20, F-21, F-34, PR-13;
 * DESIGN.md D-10, D-17).
 *
 * - Summary stat cards ("Bypass suppression" & "Suppressed") at the top.
 * - 3-way pill segmented control: All apps | Allowed | Suppressed.
 * - Single inline "Search installed apps" bar filtering currently installed apps only.
 * - App cards with live NotiCue suppression Switch and "App settings >" navigation to AppDetailScreen.
 * - Bulk actions ("Suppress all" / "Allow all") behind a compact top-bar menu with confirmation + Undo.
 * - "How app rules & notification hiding work" guide behind the top-right Info (i) icon sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRulesScreen(
    viewModel: AppRulesViewModel,
    onOpenAppDetail: (AppProfileItem) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }
    var showBulkMenu by remember { mutableStateOf(false) }
    var pendingBulkAction by remember { mutableStateOf<PendingBulkAction?>(null) }

    val undoLabel = stringResource(R.string.action_undo)
    val updateFailedText = stringResource(R.string.error_load_title)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshInstalledApps()
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            when (event) {
                is AppRulesSnackbarEvent.RuleChanged -> {
                    val message = if (event.newSuppressed) {
                        context.getString(R.string.app_rules_snackbar_suppressed, event.app.label)
                    } else {
                        context.getString(R.string.app_rules_snackbar_allowed, event.app.label)
                    }
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoRuleChange(
                            app = event.app,
                            previousSuppressed = !event.newSuppressed,
                        )
                    }
                }
                is AppRulesSnackbarEvent.BulkRuleChanged -> {
                    val message = context.resources.getQuantityString(
                        if (event.newSuppressed) {
                            R.plurals.app_rules_snackbar_bulk_suppressed
                        } else {
                            R.plurals.app_rules_snackbar_bulk_allowed
                        },
                        event.apps.size,
                        event.apps.size,
                    )
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoBulkRuleChange(
                            apps = event.apps,
                            previousSuppressed = !event.newSuppressed,
                        )
                    }
                }
                AppRulesSnackbarEvent.UpdateFailed -> {
                    snackbarHostState.showSnackbar(message = updateFailedText)
                }
            }
        }
    }

    val loaded = uiState.contentState as? AppRulesContentState.Loaded
    val hasBulkActions = loaded != null &&
        (loaded.allowedApps.isNotEmpty() || loaded.suppressedApps.isNotEmpty())

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_rules_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("app_rules_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
                actions = {
                    if (hasBulkActions && loaded != null) {
                        Box {
                            IconButton(
                                onClick = { showBulkMenu = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("app_rules_bulk_menu"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.app_rules_bulk_menu_cd),
                                )
                            }
                            DropdownMenu(
                                expanded = showBulkMenu,
                                onDismissRequest = { showBulkMenu = false },
                            ) {
                                if (loaded.allowedApps.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    R.string.app_rules_bulk_suppress_all_count,
                                                    loaded.allowedApps.size,
                                                ),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.VisibilityOff,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showBulkMenu = false
                                            pendingBulkAction = PendingBulkAction(
                                                apps = loaded.allowedApps,
                                                targetAllowed = false,
                                            )
                                        },
                                        modifier = Modifier.testTag("app_rules_bulk_suppress_all"),
                                    )
                                }
                                if (loaded.suppressedApps.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    R.string.app_rules_bulk_allow_all_count,
                                                    loaded.suppressedApps.size,
                                                ),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.NotificationsActive,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showBulkMenu = false
                                            pendingBulkAction = PendingBulkAction(
                                                apps = loaded.suppressedApps,
                                                targetAllowed = true,
                                            )
                                        },
                                        modifier = Modifier.testTag("app_rules_bulk_allow_all"),
                                    )
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = { showInfoSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("app_rules_limits_icon"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.app_rules_info_cd),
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
            when (val state = uiState.contentState) {
                AppRulesContentState.Pending -> Box(modifier = Modifier.fillMaxSize())
                AppRulesContentState.Loading -> NotificationSkeletonList()
                is AppRulesContentState.Error -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    NotiCueErrorState(
                        errorCode = state.errorCode,
                        onRetry = viewModel::retry,
                    )
                }
                is AppRulesContentState.Loaded -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                            .testTag("app_rules_list"),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 28.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Subtitle line
                        item(key = "subtitle") {
                            Text(
                                text = stringResource(R.string.app_rules_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        // Summary Stat Cards (Top Row)
                        item(key = "stats_row") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SummaryStatCard(
                                    count = state.totalAllowedCount,
                                    label = stringResource(R.string.app_rules_stat_bypass),
                                    onClick = { viewModel.selectTab(AppRulesTab.ALLOWED) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("app_rules_stat_bypass"),
                                )
                                SummaryStatCard(
                                    count = state.totalSuppressedCount,
                                    label = stringResource(R.string.app_rules_stat_suppressed),
                                    onClick = { viewModel.selectTab(AppRulesTab.SUPPRESSED) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("app_rules_stat_suppressed"),
                                )
                            }
                        }

                        // 3-Way Filter Segmented Control: All apps | Allowed | Suppressed
                        item(key = "filter_segments") {
                            AppManagementSegmentedFilter(
                                selectedTab = uiState.selectedTab,
                                onSelectTab = viewModel::selectTab,
                            )
                        }

                        // Single Inline Search Bar
                        item(key = "search_bar") {
                            val surfaceTokens = NotiCueTheme.surfaceTokens
                            OutlinedTextField(
                                value = viewModel.searchQuery,
                                onValueChange = viewModel::onSearchQueryChange,
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.app_rules_search_placeholder),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingIcon = {
                                    if (viewModel.searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = { viewModel.onSearchQueryChange("") },
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.search_clear_cd),
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    unfocusedContainerColor = surfaceTokens.searchBarContainerColor,
                                    unfocusedBorderColor = if (surfaceTokens.isAmoledActive) {
                                        surfaceTokens.searchBarBorderColor
                                    } else {
                                        Color.Transparent
                                    },
                                    focusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_rules_search_input"),
                            )
                        }

                        // YOUR APPS section header
                        item(key = "your_apps_header") {
                            Text(
                                text = stringResource(R.string.app_rules_section_your_apps).uppercase(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }

                        if (state.visibleApps.isEmpty()) {
                            item(key = "empty_state") {
                                AppRulesEmptyState(
                                    tab = uiState.selectedTab,
                                    query = uiState.searchQuery.trim(),
                                    onClearSearch = { viewModel.onSearchQueryChange("") },
                                )
                            }
                        } else {
                            items(
                                items = state.visibleApps,
                                key = { it.packageName },
                            ) { app ->
                                AppManagementCard(
                                    app = app,
                                    onAllowedChange = { allowed ->
                                        viewModel.setAppAllowed(app, allowed)
                                    },
                                    onOpenDetail = { onOpenAppDetail(app) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingBulkAction?.let { action ->
        val count = action.apps.size
        val title = pluralStringResource(
            if (action.targetAllowed) {
                R.plurals.app_rules_bulk_confirm_allow_title
            } else {
                R.plurals.app_rules_bulk_confirm_suppress_title
            },
            count,
            count,
        )
        val body = pluralStringResource(
            if (action.targetAllowed) {
                R.plurals.app_rules_bulk_confirm_allow_body
            } else {
                R.plurals.app_rules_bulk_confirm_suppress_body
            },
            count,
            count,
        )
        AlertDialog(
            onDismissRequest = { pendingBulkAction = null },
            title = { Text(text = title) },
            text = {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setAppsAllowedBatch(
                            apps = action.apps,
                            allowed = action.targetAllowed,
                        )
                        pendingBulkAction = null
                    },
                    modifier = Modifier.testTag("app_rules_bulk_confirm_button"),
                ) {
                    Text(
                        text = stringResource(
                            if (action.targetAllowed) {
                                R.string.app_rules_bulk_allow_all
                            } else {
                                R.string.app_rules_bulk_suppress_all
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingBulkAction = null },
                    modifier = Modifier.testTag("app_rules_bulk_cancel_button"),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showInfoSheet) {
        SuppressionLimitsBottomSheet(onDismiss = { showInfoSheet = false })
    }
}

@Composable
private fun SummaryStatCard(
    count: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surfaceTokens = NotiCueTheme.surfaceTokens
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (surfaceTokens.isAmoledActive) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppManagementSegmentedFilter(
    selectedTab: AppRulesTab,
    onSelectTab: (AppRulesTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val segments = listOf(
        Triple(AppRulesTab.ALL, R.string.app_rules_tab_all, "app_rules_tab_all"),
        Triple(AppRulesTab.ALLOWED, R.string.app_rules_tab_allowed, "app_rules_tab_allowed"),
        Triple(AppRulesTab.SUPPRESSED, R.string.app_rules_tab_suppressed, "app_rules_tab_suppressed"),
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = NotiCueTheme.surfaceTokens.cardBorder,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            segments.forEach { (tab, labelRes, tag) ->
                val isSelected = selectedTab == tab
                val label = stringResource(labelRes)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable(role = Role.Tab) { onSelectTab(tab) }
                        .semantics {
                            selected = isSelected
                            contentDescription = label
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag(tag),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppManagementCard(
    app: AppProfileItem,
    onAllowedChange: (Boolean) -> Unit,
    onOpenDetail: () -> Unit,
) {
    val isAllowed = !app.isSuppressed
    val stateText = stringResource(
        if (isAllowed) R.string.app_rules_state_allowed else R.string.app_rules_state_suppressed,
    )
    val switchLabel = stringResource(R.string.app_rules_switch_cd, app.label)
    val appSettingsLabel = stringResource(R.string.app_rules_app_settings_link)

    Card(
        onClick = onOpenDetail,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_rule_row_${app.packageName}"),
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
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconAvatar(
                    packageName = app.packageName,
                    appLabel = app.label,
                    size = 44.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = isAllowed,
                    onCheckedChange = onAllowedChange,
                    modifier = Modifier
                        .semantics { contentDescription = "$switchLabel, $stateText" }
                        .testTag("app_rule_switch_${app.packageName}"),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = appSettingsLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun AppRulesEmptyState(
    tab: AppRulesTab,
    query: String,
    onClearSearch: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (query.isNotEmpty()) {
            NotiCueEmptyState(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.app_rules_search_empty_title),
                body = stringResource(R.string.app_rules_search_empty_body, query),
                primaryActionLabel = stringResource(R.string.search_clear_cd),
                onPrimaryAction = onClearSearch,
            )
        } else {
            when (tab) {
                AppRulesTab.ALL -> NotiCueEmptyState(
                    icon = Icons.Outlined.VisibilityOff,
                    title = stringResource(R.string.app_rules_empty_all_title),
                    body = stringResource(R.string.app_rules_empty_all_body),
                )
                AppRulesTab.ALLOWED -> NotiCueEmptyState(
                    icon = Icons.Outlined.VisibilityOff,
                    title = stringResource(R.string.app_rules_empty_allowed_title),
                    body = stringResource(R.string.app_rules_empty_allowed_body),
                )
                AppRulesTab.SUPPRESSED -> NotiCueEmptyState(
                    icon = Icons.Outlined.VisibilityOff,
                    title = stringResource(R.string.app_rules_empty_suppressed_title),
                    body = stringResource(R.string.app_rules_empty_suppressed_body),
                )
            }
        }
    }
}

/**
 * Modal bottom sheet explaining App Management rules (Bypass suppression vs. Suppressed),
 * rule precedence, persistent notification snoozing, and Android limits (SPEC.md F-20 AC-20.5).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuppressionLimitsBottomSheet(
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
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.suppression_limits_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            InfoSection(
                heading = stringResource(R.string.suppression_limits_section_tabs),
                body = stringResource(R.string.suppression_limits_section_tabs_body),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            InfoSection(
                heading = stringResource(R.string.suppression_limits_section_precedence),
                body = stringResource(R.string.suppression_limits_section_precedence_body),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            InfoSection(
                heading = stringResource(R.string.suppression_limits_section_limits),
                body = stringResource(R.string.suppression_limits_section_limits_body),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("suppression_limits_dismiss"),
                ) {
                    Text(text = stringResource(R.string.action_got_it))
                }
            }
        }
    }
}

@Composable
private fun InfoSection(
    heading: String,
    body: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
