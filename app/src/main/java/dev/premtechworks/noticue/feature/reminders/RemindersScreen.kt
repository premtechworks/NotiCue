package dev.premtechworks.noticue.feature.reminders

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.reminders.ReminderItem
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import dev.premtechworks.noticue.domain.reminders.ReminderState
import dev.premtechworks.noticue.worker.ReminderNotificationPoster
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class ReminderDisplayStatus {
    UPCOMING,
    OVERDUE,
    COMPLETED,
    CANCELLED,
}

/**
 * Main Reminders Overview & Management screen (SPEC.md F-30, F-31, PR-02, PR-04; DESIGN.md D-11).
 *
 * Organized into two focused sections:
 * - Section A: Compact, tappable Periodic Summary overview card (opens [PeriodicSummarySettingsScreen]).
 * - Section B: Individual reminders list with a single consolidated `+` creation trigger in the top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(
    viewModel: RemindersViewModel,
    onOpenPeriodicSummarySettings: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nowMillis = rememberMinuteTicker()

    var canPostNotifications by remember {
        mutableStateOf(ReminderNotificationPoster.canPostNotifications(context))
    }
    var hasRequestedRuntimePermission by remember { mutableStateOf(false) }

    val todayLabel = stringResource(R.string.reminders_day_today)
    val tomorrowLabel = stringResource(R.string.reminders_day_tomorrow)
    val yesterdayLabel = stringResource(R.string.reminders_day_yesterday)
    val deletedSnackbarText = stringResource(R.string.reminders_snackbar_deleted)
    val saveFailedText = stringResource(R.string.reminders_snackbar_save_failed)
    val permissionDeniedText = stringResource(R.string.reminders_permission_denied_snackbar)
    val settingsUnavailableText = stringResource(R.string.access_settings_unavailable)
    val digestEnabledText = stringResource(R.string.digest_snackbar_enabled)
    val digestDisabledText = stringResource(R.string.digest_snackbar_disabled)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        canPostNotifications = granted && ReminderNotificationPoster.canPostNotifications(context)
        if (!canPostNotifications) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = permissionDeniedText,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    val requestOrOpenNotificationSettings: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasRequestedRuntimePermission) {
            hasRequestedRuntimePermission = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!openAppNotificationSettings(context)) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = settingsUnavailableText,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canPostNotifications = ReminderNotificationPoster.canPostNotifications(context)
        viewModel.refreshOnResume()
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collectLatest { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            when (event) {
                is RemindersSnackbarEvent.Scheduled -> {
                    val formattedTime = ReminderLogic.formatDueTime(
                        dueAtMillis = event.dueAtMillis,
                        nowMillis = System.currentTimeMillis(),
                        todayLabel = todayLabel,
                        tomorrowLabel = tomorrowLabel,
                        yesterdayLabel = yesterdayLabel,
                    )
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.reminders_snackbar_scheduled, formattedTime),
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.Deleted -> {
                    snackbarHostState.showSnackbar(
                        message = deletedSnackbarText,
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.SaveFailed -> {
                    snackbarHostState.showSnackbar(
                        message = saveFailedText,
                        duration = SnackbarDuration.Short,
                    )
                }
                is RemindersSnackbarEvent.DigestToggled -> {
                    snackbarHostState.showSnackbar(
                        message = if (event.enabled) digestEnabledText else digestDisabledText,
                        duration = SnackbarDuration.Short,
                    )
                }
                else -> Unit
            }
        }
    }

    val activeReminderCount = remember(uiState.contentState) {
        (uiState.contentState as? RemindersContentState.Loaded)?.partitioned?.upcoming?.size ?: 0
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("reminders_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.reminders_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reminders_back"),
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
                            .testTag("reminders_add_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.reminders_new_cd),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                    .testTag("reminders_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!canPostNotifications) {
                    item(key = "permission_banner") {
                        ReminderPermissionBanner(
                            onAllowClick = requestOrOpenNotificationSettings,
                        )
                    }
                }

                // Section A: Compact Periodic Summary Overview Card
                item(key = "periodic_summary_overview") {
                    PeriodicSummaryOverviewCard(
                        config = uiState.digestConfig,
                        suppressedSummary = uiState.suppressedSummary,
                        nowMillis = nowMillis,
                        todayLabel = todayLabel,
                        tomorrowLabel = tomorrowLabel,
                        yesterdayLabel = yesterdayLabel,
                        onToggleEnabled = viewModel::setDigestEnabled,
                        onOpenSettings = onOpenPeriodicSummarySettings,
                    )
                }

                // Section B: Individual Reminders Header (24dp total separation from Section A)
                item(key = "header_individual_reminders") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_individual_section_header),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (activeReminderCount > 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.testTag("reminders_active_count_badge"),
                        ) {
                            Text(
                                text = if (activeReminderCount == 0) {
                                    stringResource(R.string.reminders_active_count_zero)
                                } else {
                                    pluralStringResource(
                                        R.plurals.reminders_active_count,
                                        activeReminderCount,
                                        activeReminderCount,
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (activeReminderCount > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                when (val state = uiState.contentState) {
                    RemindersContentState.Pending -> {
                        item(key = "individual_pending") {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    RemindersContentState.Loading -> {
                        item(key = "individual_loading") {
                            NotificationSkeletonList(count = 3)
                        }
                    }
                    is RemindersContentState.Error -> {
                        item(key = "individual_error") {
                            NotiCueErrorState(
                                errorCode = state.errorCode,
                                onRetry = viewModel::retry,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            )
                        }
                    }
                    is RemindersContentState.Loaded -> {
                        val upcoming = state.partitioned.upcoming
                        val earlier = state.partitioned.earlier

                        if (upcoming.isEmpty() && earlier.isEmpty()) {
                            item(key = "individual_empty") {
                                IndividualRemindersEmptyCard(
                                    onCreateClick = viewModel::openCreateEditor,
                                )
                            }
                        } else {
                            if (upcoming.isNotEmpty()) {
                                items(
                                    items = upcoming,
                                    key = { it.id },
                                ) { reminder ->
                                    ReminderRowCard(
                                        reminder = reminder,
                                        nowMillis = nowMillis,
                                        todayLabel = todayLabel,
                                        tomorrowLabel = tomorrowLabel,
                                        yesterdayLabel = yesterdayLabel,
                                        onEditClick = { viewModel.openEditEditor(reminder) },
                                        onDeleteClick = { viewModel.requestDeleteReminder(reminder) },
                                    )
                                }
                            }

                            if (earlier.isNotEmpty()) {
                                item(key = "header_earlier") {
                                    Text(
                                        text = stringResource(
                                            R.string.reminders_section_earlier,
                                            earlier.size,
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(
                                            start = 4.dp,
                                            top = if (upcoming.isEmpty()) 0.dp else 12.dp,
                                        ),
                                    )
                                }
                                items(
                                    items = earlier,
                                    key = { it.id },
                                ) { reminder ->
                                    ReminderRowCard(
                                        reminder = reminder,
                                        nowMillis = nowMillis,
                                        todayLabel = todayLabel,
                                        tomorrowLabel = tomorrowLabel,
                                        yesterdayLabel = yesterdayLabel,
                                        onEditClick = { viewModel.openEditEditor(reminder) },
                                        onDeleteClick = { viewModel.requestDeleteReminder(reminder) },
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    val editorState = uiState.editorState
    if (editorState != null) {
        ReminderEditorBottomSheet(
            editorState = editorState,
            capturedNotifications = uiState.capturedNotifications,
            canPostNotifications = canPostNotifications,
            nowMillis = nowMillis,
            onRequestNotificationPermission = requestOrOpenNotificationSettings,
            onUpdateTitle = viewModel::updateEditorTitle,
            onUpdateNote = viewModel::updateEditorNote,
            onUpdateDueAt = viewModel::updateEditorDueAt,
            onSelectSourceNotification = viewModel::selectEditorSourceNotification,
            onSave = viewModel::saveEditor,
            onRequestDelete = viewModel::requestDeleteEditingReminder,
            onDismiss = viewModel::dismissEditor,
        )
    }

    val pendingDelete = uiState.pendingDeleteReminder
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelDeleteConfirmation,
            title = { Text(text = stringResource(R.string.reminders_delete_confirm_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.reminders_delete_confirm_body,
                        pendingDelete.title,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmDeleteReminder,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.testTag("reminder_confirm_delete"),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDeleteConfirmation) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun IndividualRemindersEmptyCard(
    onCreateClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reminders_empty_state"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    role = Role.Button,
                    onClick = onCreateClick,
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminders_empty_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reminders_empty_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReminderRowCard(
    reminder: ReminderItem,
    nowMillis: Long,
    todayLabel: String,
    tomorrowLabel: String,
    yesterdayLabel: String,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val dueText = remember(reminder.dueAt, nowMillis, todayLabel, tomorrowLabel, yesterdayLabel) {
        ReminderLogic.formatDueTime(
            dueAtMillis = reminder.dueAt,
            nowMillis = nowMillis,
            todayLabel = todayLabel,
            tomorrowLabel = tomorrowLabel,
            yesterdayLabel = yesterdayLabel,
        )
    }

    val displayStatus = when {
        reminder.state == ReminderState.PENDING && reminder.dueAt <= nowMillis -> {
            ReminderDisplayStatus.OVERDUE
        }
        reminder.state == ReminderState.PENDING -> ReminderDisplayStatus.UPCOMING
        reminder.state == ReminderState.MISSED -> ReminderDisplayStatus.OVERDUE
        reminder.state == ReminderState.FIRED -> ReminderDisplayStatus.COMPLETED
        else -> ReminderDisplayStatus.CANCELLED
    }

    val stateLabel = when (displayStatus) {
        ReminderDisplayStatus.UPCOMING -> stringResource(R.string.reminders_state_upcoming)
        ReminderDisplayStatus.OVERDUE -> stringResource(R.string.reminders_state_overdue)
        ReminderDisplayStatus.COMPLETED -> stringResource(R.string.reminders_state_completed)
        ReminderDisplayStatus.CANCELLED -> stringResource(R.string.reminders_state_cancelled)
    }

    val isMuted = displayStatus == ReminderDisplayStatus.COMPLETED ||
        displayStatus == ReminderDisplayStatus.CANCELLED

    val sourceAppName = reminder.sourceAppLabel?.takeIf { it.isNotBlank() }
        ?: if (reminder.sourceRecordId == null) {
            stringResource(R.string.reminders_source_deleted_label)
        } else {
            stringResource(R.string.reminders_saved_notification_fallback)
        }

    val cardCd = stringResource(
        R.string.reminders_row_cd,
        reminder.title,
        dueText,
        stateLabel,
        sourceAppName,
    )
    val moreCd = stringResource(R.string.reminders_more_options_cd, reminder.title)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reminder_row_${reminder.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isMuted) {
                MaterialTheme.colorScheme.surfaceContainerLowest
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onEditClick)
                .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top row: Title + Status Pill + Quick Actions overflow menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = cardCd },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = reminder.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (isMuted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                ReminderStatusBadge(
                    status = displayStatus,
                    label = stateLabel,
                )

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reminder_more_${reminder.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = moreCd,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.reminders_action_edit)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onEditClick()
                            },
                            modifier = Modifier.testTag("reminder_action_edit_${reminder.id}"),
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.action_delete),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            },
                            modifier = Modifier.testTag("reminder_action_delete_${reminder.id}"),
                        )
                    }
                }
            }

            // Optional user note
            if (!reminder.note.isNullOrBlank()) {
                Text(
                    text = reminder.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }

            // Source app & notification preview metadata
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!reminder.sourcePackageName.isNullOrBlank() && !reminder.sourceAppLabel.isNullOrBlank()) {
                    AppIconAvatar(
                        packageName = reminder.sourcePackageName,
                        appLabel = reminder.sourceAppLabel,
                        size = 22.dp,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = sourceAppName,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMuted) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val previewSnippet = listOfNotNull(
                        reminder.sourceTitle?.takeIf { it.isNotBlank() && it != reminder.title },
                        reminder.sourceBody?.takeIf { it.isNotBlank() },
                    ).joinToString(separator = " — ")

                    if (previewSnippet.isNotEmpty()) {
                        Text(
                            text = previewSnippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (reminder.state == ReminderState.CANCELLED && reminder.sourceRecordId == null) {
                        Text(
                            text = stringResource(R.string.reminders_source_deleted_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Scheduled trigger date & time
            Row(
                modifier = Modifier.padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val timeColor = if (displayStatus == ReminderDisplayStatus.OVERDUE) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = timeColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = dueText,
                    style = MaterialTheme.typography.bodySmall,
                    color = timeColor,
                )
            }
        }
    }
}

@Composable
private fun ReminderStatusBadge(
    status: ReminderDisplayStatus,
    label: String,
) {
    val (container, content, icon) = when (status) {
        ReminderDisplayStatus.UPCOMING -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Outlined.Schedule,
        )
        ReminderDisplayStatus.OVERDUE -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline,
        )
        ReminderDisplayStatus.COMPLETED -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Outlined.CheckCircle,
        )
        ReminderDisplayStatus.CANCELLED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.Block,
        )
    }

    Surface(
        shape = CircleShape,
        color = container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = content,
            )
        }
    }
}
