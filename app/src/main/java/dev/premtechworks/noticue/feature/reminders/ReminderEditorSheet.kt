package dev.premtechworks.noticue.feature.reminders

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.RelativeTimeFormatter
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.reminders.ReminderValidationResult
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Create / edit reminder ModalBottomSheet (SPEC.md F-30 AC-30.1..AC-30.6, F-31 AC-31.3; DESIGN.md D-11).
 *
 * - Requires selecting a captured notification to re-alert (AC-30.6).
 * - Shows an inline permission notice when POST_NOTIFICATIONS is missing (AC-31.3, D-11).
 * - Uses platform Material 3 DatePickerDialog and TimePicker dialogs plus quick-offset chips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderEditorBottomSheet(
    editorState: ReminderEditorState,
    capturedNotifications: List<NotificationItem>,
    canPostNotifications: Boolean,
    nowMillis: Long,
    onRequestNotificationPermission: () -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateNote: (String) -> Unit,
    onUpdateDueAt: (Long) -> Unit,
    onSelectSourceNotification: (NotificationItem) -> Unit,
    onSave: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    var showNotificationPicker by rememberSaveable { mutableStateOf(false) }

    val zoneId = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }
    val dueZoned = remember(editorState.dueAtMillis, zoneId) {
        Instant.ofEpochMilli(editorState.dueAtMillis).atZone(zoneId)
    }
    val dateLabel = remember(dueZoned, locale) {
        DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", locale).format(dueZoned)
    }
    val timeLabel = remember(dueZoned, locale) {
        DateTimeFormatter.ofPattern("h:mm a", locale).format(dueZoned)
    }

    val selectedNotification = remember(capturedNotifications, editorState.selectedSourceRecordId) {
        capturedNotifications.firstOrNull { it.id == editorState.selectedSourceRecordId }
    }

    NotiCueModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        nonAmoledContainerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("reminder_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (editorState.isEditing) {
                        stringResource(R.string.reminders_editor_edit_title)
                    } else {
                        stringResource(R.string.reminders_editor_new_title)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (editorState.isEditing) {
                    IconButton(
                        onClick = onRequestDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reminder_editor_delete"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.reminders_delete_cd),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // Permission notice inside sheet when POST_NOTIFICATIONS is missing (D-11 component 5, AC-31.3)
            if (!canPostNotifications) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_editor_permission_notice"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.reminders_permission_sheet_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Text(
                            text = stringResource(R.string.reminders_permission_sheet_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(
                            onClick = onRequestNotificationPermission,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            modifier = Modifier.testTag("reminder_editor_allow_notifications"),
                        ) {
                            Text(text = stringResource(R.string.reminders_permission_allow_action))
                        }
                    }
                }
            }

            // Linked notification picker (AC-30.6)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.reminders_source_section_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (capturedNotifications.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_source_none_available),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    OutlinedCard(
                        onClick = { showNotificationPicker = true },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reminder_source_picker_card"),
                    ) {
                        if (selectedNotification != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AppIconAvatar(
                                    packageName = selectedNotification.packageName,
                                    appLabel = selectedNotification.appLabel,
                                    size = 32.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedNotification.appLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = selectedNotification.title
                                            ?: stringResource(R.string.card_no_title),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val previewBody = selectedNotification.body
                                    if (!previewBody.isNullOrBlank()) {
                                        Text(
                                            text = previewBody,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.reminders_source_change),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.reminders_source_pick_prompt),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
                if (editorState.validationError == ReminderValidationResult.MissingSourceNotification) {
                    Text(
                        text = stringResource(R.string.reminders_error_missing_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // Title field
            OutlinedTextField(
                value = editorState.title,
                onValueChange = onUpdateTitle,
                label = { Text(text = stringResource(R.string.reminders_field_title)) },
                placeholder = { Text(text = stringResource(R.string.reminders_field_title_placeholder)) },
                singleLine = true,
                isError = editorState.validationError == ReminderValidationResult.EmptyTitle,
                supportingText = if (editorState.validationError == ReminderValidationResult.EmptyTitle) {
                    { Text(text = stringResource(R.string.reminders_error_empty_title)) }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reminder_title_input"),
            )

            // Optional note field
            OutlinedTextField(
                value = editorState.note,
                onValueChange = onUpdateNote,
                label = { Text(text = stringResource(R.string.reminders_field_note)) },
                placeholder = { Text(text = stringResource(R.string.reminders_field_note_placeholder)) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reminder_note_input"),
            )

            // Quick-pick time chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = { onUpdateDueAt(System.currentTimeMillis() + 2L * 60L * 1000L) },
                    label = { Text(text = stringResource(R.string.reminders_quick_2m)) },
                    modifier = Modifier.testTag("reminder_quick_2m"),
                )
                AssistChip(
                    onClick = { onUpdateDueAt(System.currentTimeMillis() + 15L * 60L * 1000L) },
                    label = { Text(text = stringResource(R.string.reminders_quick_15m)) },
                    modifier = Modifier.testTag("reminder_quick_15m"),
                )
                AssistChip(
                    onClick = { onUpdateDueAt(System.currentTimeMillis() + 60L * 60L * 1000L) },
                    label = { Text(text = stringResource(R.string.reminders_quick_1h)) },
                    modifier = Modifier.testTag("reminder_quick_1h"),
                )
                AssistChip(
                    onClick = {
                        val tomorrow9am = LocalDate.now(zoneId)
                            .plusDays(1)
                            .atTime(LocalTime.of(9, 0))
                            .atZone(zoneId)
                            .toInstant()
                            .toEpochMilli()
                        onUpdateDueAt(tomorrow9am)
                    },
                    label = { Text(text = stringResource(R.string.reminders_quick_tomorrow_morning)) },
                    modifier = Modifier.testTag("reminder_quick_tomorrow"),
                )
            }

            // Date & Time picker rows (D-11)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable(role = Role.Button) { showDatePicker = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("reminder_date_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CalendarToday,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.reminders_date_label),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable(role = Role.Button) { showTimePicker = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("reminder_time_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccessTime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.reminders_time_label),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Inline error for past time (AC-30.2)
            if (editorState.validationError == ReminderValidationResult.PastDueTime) {
                Text(
                    text = stringResource(R.string.reminders_error_past_time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("reminder_past_time_error"),
                )
            }

            Text(
                text = stringResource(R.string.reminders_inexact_window_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Save button
            Button(
                onClick = onSave,
                enabled = !editorState.isSaving && capturedNotifications.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("reminder_save_button"),
            ) {
                if (editorState.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = if (editorState.isEditing) {
                            stringResource(R.string.reminders_save_changes)
                        } else {
                            stringResource(R.string.reminders_save_new)
                        },
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        val initialDateUtcMillis = dueZoned.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialDateUtcMillis,
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedUtcMillis = datePickerState.selectedDateMillis
                        if (selectedUtcMillis != null) {
                            val pickedDate = Instant.ofEpochMilli(selectedUtcMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            val combined = ZonedDateTime.of(
                                pickedDate,
                                dueZoned.toLocalTime(),
                                zoneId,
                            ).toInstant().toEpochMilli()
                            onUpdateDueAt(combined)
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(text = stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = dueZoned.hour,
            initialMinute = dueZoned.minute,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(text = stringResource(R.string.reminders_time_picker_title)) },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val combined = ZonedDateTime.of(
                            dueZoned.toLocalDate(),
                            LocalTime.of(timePickerState.hour, timePickerState.minute),
                            zoneId,
                        ).toInstant().toEpochMilli()
                        onUpdateDueAt(combined)
                        showTimePicker = false
                    },
                ) {
                    Text(text = stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showNotificationPicker) {
        SourceNotificationPickerDialog(
            notifications = capturedNotifications,
            selectedId = editorState.selectedSourceRecordId,
            nowMillis = nowMillis,
            onSelect = { item ->
                onSelectSourceNotification(item)
                showNotificationPicker = false
            },
            onDismiss = { showNotificationPicker = false },
        )
    }
}

@Composable
private fun SourceNotificationPickerDialog(
    notifications: List<NotificationItem>,
    selectedId: Long?,
    nowMillis: Long,
    onSelect: (NotificationItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(notifications, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) {
            notifications.take(100)
        } else {
            notifications.filter { item ->
                item.appLabel.lowercase().contains(needle) ||
                    item.title?.lowercase()?.contains(needle) == true ||
                    item.body?.lowercase()?.contains(needle) == true
            }.take(100)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.reminders_source_picker_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(text = stringResource(R.string.reminders_source_search_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.search_clear_cd),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_source_search_input"),
                )

                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.reminders_source_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = filtered,
                            key = { it.id },
                        ) { item ->
                            val isSelected = item.id == selectedId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.Button) { onSelect(item) }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AppIconAvatar(
                                    packageName = item.packageName,
                                    appLabel = item.appLabel,
                                    size = 30.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = item.appLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = RelativeTimeFormatter.format(context, item.postedAt, nowMillis),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = item.title ?: stringResource(R.string.card_no_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!item.body.isNullOrBlank()) {
                                        Text(
                                            text = item.body,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_close))
            }
        },
    )
}
