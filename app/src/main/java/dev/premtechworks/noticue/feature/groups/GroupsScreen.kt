package dev.premtechworks.noticue.feature.groups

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.GroupNameValidation
import kotlinx.coroutines.flow.collectLatest

/**
 * App Groups management screen (SPEC.md F-22, F-23, F-24; DESIGN.md D-16).
 *
 * - Pinned non-editable "All" group card first (AC-22.6).
 * - Group cards with live member/notification counts, Delete notifications (AC-22.4), Edit, and Delete (AC-22.2).
 * - Full-height editor ModalBottomSheet with name validation (AC-22.1), Feeds inclusion toggle,
 *   searchable checkbox app picker (history apps first, then launchable apps), and dirty-state confirm.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    viewModel: GroupsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingDeleteGroup by remember { mutableStateOf<AppGroup?>(null) }
    var pendingDeleteNotifsGroup by remember { mutableStateOf<GroupCardUiModel?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collectLatest { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val message = when (event) {
                is GroupsSnackbarEvent.Created -> context.getString(R.string.groups_snackbar_created, event.name)
                is GroupsSnackbarEvent.Updated -> context.getString(R.string.groups_snackbar_updated, event.name)
                is GroupsSnackbarEvent.DeletedGroup -> context.getString(R.string.groups_snackbar_deleted, event.name)
                is GroupsSnackbarEvent.DeletedNotifications -> context.resources.getQuantityString(
                    R.plurals.snackbar_deleted_many,
                    event.count,
                    event.count,
                )
                GroupsSnackbarEvent.SaveFailed -> context.getString(R.string.groups_snackbar_save_failed)
            }
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.groups_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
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
                actions = {
                    IconButton(
                        onClick = viewModel::openCreateEditor,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("groups_create_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.groups_add_cd),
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

                when (val state = uiState.contentState) {
                    GroupsContentState.Pending -> Box(modifier = Modifier.fillMaxSize())
                    GroupsContentState.Loading -> {
                        NotificationSkeletonList(
                            showAvatar = false,
                            modifier = Modifier.testTag("groups_loading_skeletons"),
                        )
                    }
                    is GroupsContentState.Error -> {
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
                    is GroupsContentState.Loaded -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("groups_list"),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Pinned non-editable "All" card (SPEC.md F-22 AC-22.6; DESIGN.md D-16 #3)
                            item(key = "__ALL_GROUP__") {
                                AllGroupCard(
                                    allAppsCount = state.allAppsCount,
                                    allNotificationsCount = state.allNotificationsCount,
                                )
                            }

                            if (state.groups.isEmpty()) {
                                item(key = "__ONLY_ALL_HINT__") {
                                    NotiCueEmptyState(
                                        icon = Icons.Outlined.Category,
                                        title = stringResource(R.string.groups_only_all_title),
                                        body = stringResource(R.string.groups_only_all_body),
                                        primaryActionLabel = stringResource(R.string.groups_create_cta),
                                        onPrimaryAction = viewModel::openCreateEditor,
                                        primaryActionTestTag = "groups_empty_create_button",
                                    )
                                }
                            } else {
                                items(
                                    items = state.groups,
                                    key = { it.group.id },
                                ) { cardModel ->
                                    GroupCard(
                                        model = cardModel,
                                        enabled = !uiState.isWorking,
                                        onEdit = { viewModel.openEditEditor(cardModel.group) },
                                        onDeleteGroup = { pendingDeleteGroup = cardModel.group },
                                        onDeleteNotifications = { pendingDeleteNotifsGroup = cardModel },
                                    )
                                }
                            }

                            item(key = "__BOTTOM_SPACER__") {
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // Group Editor ModalBottomSheet (DESIGN.md D-16 #4)
    val editor = uiState.editor
    val loadedState = uiState.contentState as? GroupsContentState.Loaded
    if (editor != null && loadedState != null) {
        GroupEditorBottomSheet(
            editor = editor,
            historyApps = loadedState.historyApps,
            installedOnlyApps = loadedState.installedOnlyApps,
            onNameChange = viewModel::updateEditorName,
            onContentFeedChange = viewModel::updateEditorContentFeed,
            onQueryChange = viewModel::updatePickerQuery,
            onTogglePackage = viewModel::toggleMemberPackage,
            onSave = viewModel::saveEditor,
            onDismiss = viewModel::closeEditor,
        )
    }

    // Confirm Delete Group (F-22 AC-22.2: group only, apps & records untouched)
    pendingDeleteGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGroup = null },
            title = { Text(text = stringResource(R.string.groups_delete_confirm_title, group.name)) },
            text = { Text(text = stringResource(R.string.groups_delete_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteGroup = null
                        viewModel.deleteGroup(group)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("groups_confirm_delete_button"),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGroup = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Confirm Delete Notifications in Group (F-22 AC-22.4: removes records, keeps group intact)
    pendingDeleteNotifsGroup?.let { cardModel ->
        AlertDialog(
            onDismissRequest = { pendingDeleteNotifsGroup = null },
            title = {
                Text(
                    text = stringResource(
                        R.string.groups_delete_notifs_confirm_title,
                        cardModel.group.name,
                    ),
                )
            },
            text = {
                Text(
                    text = pluralStringResource(
                        R.plurals.groups_delete_notifs_confirm_body,
                        cardModel.notificationCount,
                        cardModel.notificationCount,
                        cardModel.group.name,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteNotifsGroup = null
                        viewModel.deleteNotificationsInGroup(cardModel.group)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("groups_confirm_delete_notifs_button"),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteNotifsGroup = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AllGroupCard(
    allAppsCount: Int,
    allNotificationsCount: Int,
) {
    val appsText = pluralStringResource(R.plurals.groups_member_count, allAppsCount, allAppsCount)
    val notifsText = pluralStringResource(
        R.plurals.groups_notification_count,
        allNotificationsCount,
        allNotificationsCount,
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("group_card_all"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Inbox,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.groups_all_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$appsText · $notifsText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.groups_all_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupCard(
    model: GroupCardUiModel,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDeleteGroup: () -> Unit,
    onDeleteNotifications: () -> Unit,
) {
    val group = model.group
    val memberSentence = pluralStringResource(
        R.plurals.groups_member_count,
        model.memberCount,
        model.memberCount,
    )
    val notifSentence = pluralStringResource(
        R.plurals.groups_notification_count,
        model.notificationCount,
        model.notificationCount,
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_card_${group.id}"),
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
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (group.isContentFeed) {
                                Icons.Outlined.Newspaper
                            } else {
                                Icons.Outlined.Category
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (group.isContentFeed) {
                            GroupTagBadge(
                                label = stringResource(R.string.groups_feeds_badge),
                                isAccent = true,
                            )
                        }
                        if (group.isDefault) {
                            GroupTagBadge(
                                label = stringResource(R.string.groups_seeded_badge),
                                isAccent = false,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$memberSentence · $notifSentence",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val deleteNotifsCd = stringResource(R.string.groups_action_delete_notifs_cd, group.name)
                TextButton(
                    onClick = onDeleteNotifications,
                    enabled = enabled && model.notificationCount > 0,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = deleteNotifsCd }
                        .testTag("group_delete_notifs_${group.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.groups_action_delete_notifications),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        enabled = enabled,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("group_edit_${group.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.groups_action_edit_cd, group.name),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onDeleteGroup,
                        enabled = enabled,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("group_delete_${group.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.groups_action_delete_cd, group.name),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupTagBadge(
    label: String,
    isAccent: Boolean,
) {
    Surface(
        shape = CircleShape,
        color = if (isAccent) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (isAccent) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupEditorBottomSheet(
    editor: GroupEditorState,
    historyApps: List<PickerAppItem>,
    installedOnlyApps: List<PickerAppItem>,
    onNameChange: (String) -> Unit,
    onContentFeedChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onTogglePackage: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDiscardDialog by remember { mutableStateOf(false) }

    val requestClose: () -> Unit = {
        if (editor.hasUnsavedChanges && !editor.isSaving) {
            showDiscardDialog = true
        } else if (!editor.isSaving) {
            onDismiss()
        }
    }

    val query = editor.pickerQuery.trim()
    val filteredHistory = remember(historyApps, query) {
        if (query.isEmpty()) {
            historyApps
        } else {
            historyApps.filter {
                it.profile.label.contains(query, ignoreCase = true) ||
                    it.profile.packageName.contains(query, ignoreCase = true)
            }
        }
    }
    val filteredInstalled = remember(installedOnlyApps, query) {
        if (query.isEmpty()) {
            installedOnlyApps
        } else {
            installedOnlyApps.filter {
                it.profile.label.contains(query, ignoreCase = true) ||
                    it.profile.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    val errorText = when (editor.nameError) {
        GroupNameValidation.Empty -> stringResource(R.string.groups_editor_error_empty)
        GroupNameValidation.ReservedAll -> stringResource(R.string.groups_editor_error_reserved)
        GroupNameValidation.Duplicate -> stringResource(R.string.groups_editor_error_duplicate)
        else -> null
    }

    NotiCueModalBottomSheet(
        onDismissRequest = requestClose,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .testTag("group_editor_sheet"),
        ) {
            // Sheet header: Close + Title + Save
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = requestClose,
                    enabled = !editor.isSaving,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("group_editor_close"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
                Text(
                    text = stringResource(
                        if (editor.isEditingExisting) {
                            R.string.groups_editor_edit_title
                        } else {
                            R.string.groups_editor_new_title
                        },
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                        .semantics { heading() },
                )
                Button(
                    onClick = onSave,
                    enabled = !editor.isSaving,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("group_editor_save"),
                ) {
                    if (editor.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(text = stringResource(R.string.groups_editor_save))
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "__NAME_FIELD__") {
                    OutlinedTextField(
                        value = editor.name,
                        onValueChange = onNameChange,
                        label = { Text(text = stringResource(R.string.groups_editor_name_label)) },
                        placeholder = { Text(text = stringResource(R.string.groups_editor_name_placeholder)) },
                        isError = errorText != null,
                        supportingText = errorText?.let { msg ->
                            { Text(text = msg) }
                        },
                        singleLine = true,
                        enabled = !editor.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_editor_name_input"),
                    )
                }

                item(key = "__FEEDS_TOGGLE__") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SwitchSettingRow(
                            icon = Icons.Outlined.Newspaper,
                            title = stringResource(R.string.groups_editor_feeds_toggle_title),
                            description = stringResource(R.string.groups_editor_feeds_toggle_desc),
                            checked = editor.isContentFeed,
                            enabled = !editor.isSaving,
                            onCheckedChange = onContentFeedChange,
                            modifier = Modifier.testTag("group_editor_feeds_switch"),
                        )
                    }
                }

                item(key = "__PICKER_HEADER__") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SectionHeader(
                            text = stringResource(
                                R.string.groups_editor_apps_header,
                                editor.selectedMembers.size,
                            ),
                        )
                        OutlinedTextField(
                            value = editor.pickerQuery,
                            onValueChange = onQueryChange,
                            placeholder = {
                                Text(text = stringResource(R.string.groups_editor_search_placeholder))
                            },
                            leadingIcon = {
                                Icon(imageVector = Icons.Outlined.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (editor.pickerQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onQueryChange("") },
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
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("group_editor_app_search"),
                        )
                    }
                }

                if (filteredHistory.isEmpty() && filteredInstalled.isEmpty()) {
                    item(key = "__EMPTY_PICKER__") {
                        Text(
                            text = if (query.isNotEmpty()) {
                                stringResource(R.string.groups_editor_search_empty, query)
                            } else {
                                stringResource(R.string.groups_editor_no_apps)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp),
                        )
                    }
                } else {
                    if (filteredHistory.isNotEmpty()) {
                        item(key = "__HISTORY_SECTION__") {
                            SectionHeader(text = stringResource(R.string.groups_editor_section_history))
                        }
                        items(
                            items = filteredHistory,
                            key = { "hist_${it.profile.packageName}" },
                        ) { item ->
                            PickerAppRow(
                                item = item,
                                checked = item.profile.packageName in editor.selectedMembers,
                                enabled = !editor.isSaving,
                                onToggle = { onTogglePackage(item.profile.packageName) },
                            )
                        }
                    }

                    if (filteredInstalled.isNotEmpty()) {
                        item(key = "__INSTALLED_SECTION__") {
                            SectionHeader(text = stringResource(R.string.groups_editor_section_installed))
                        }
                        items(
                            items = filteredInstalled,
                            key = { "inst_${it.profile.packageName}" },
                        ) { item ->
                            PickerAppRow(
                                item = item,
                                checked = item.profile.packageName in editor.selectedMembers,
                                enabled = !editor.isSaving,
                                onToggle = { onTogglePackage(item.profile.packageName) },
                            )
                        }
                    }
                }

                item(key = "__EDITOR_BOTTOM_SPACER__") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(text = stringResource(R.string.groups_discard_title)) },
            text = { Text(text = stringResource(R.string.groups_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDismiss()
                    },
                    modifier = Modifier.testTag("group_editor_discard_confirm"),
                ) {
                    Text(text = stringResource(R.string.groups_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(text = stringResource(R.string.groups_discard_keep))
                }
            },
        )
    }
}

@Composable
private fun PickerAppRow(
    item: PickerAppItem,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (checked) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                )
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("group_picker_app_${item.profile.packageName}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIconAvatar(
                packageName = item.profile.packageName,
                appLabel = item.profile.label,
                size = 36.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.profile.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.profile.derivedCategory,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        }
    }
}
