package dev.premtechworks.noticue.feature.reminders

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.reminders.DigestSummarySnapshot
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Compact, tappable Periodic Summary overview card displayed at the top of [RemindersScreen].
 *
 * Shows the prominent suppressed notification count, inline Enable/Disable switch, and concise
 * schedule status (or muted "Paused" badge when disabled). Tapping the card opens
 * [PeriodicSummarySettingsScreen].
 */
@Composable
internal fun PeriodicSummaryOverviewCard(
    config: DigestScheduleConfig,
    suppressedSummary: DigestSummarySnapshot,
    nowMillis: Long,
    todayLabel: String,
    tomorrowLabel: String,
    yesterdayLabel: String,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val waitingCount = suppressedSummary.totalSuppressedCount
    val frequencyLabel = formatFrequencySummary(config)
    val nextDueFormatted = remember(config, nowMillis, todayLabel, tomorrowLabel, yesterdayLabel) {
        val schedule = DigestReminderLogic.computeWorkSchedule(config, nowMillis)
        ReminderLogic.formatDueTime(
            dueAtMillis = schedule.nextScheduledAtMillis,
            nowMillis = nowMillis,
            todayLabel = todayLabel,
            tomorrowLabel = tomorrowLabel,
            yesterdayLabel = yesterdayLabel,
        )
    }

    val scheduleSummaryLine = stringResource(
        R.string.digest_overview_schedule_line,
        frequencyLabel,
        nextDueFormatted,
    )
    val pausedLabel = stringResource(R.string.digest_paused_status)
    val toggleCd = stringResource(R.string.digest_toggle_cd)
    val cardCd = stringResource(
        R.string.digest_overview_card_cd,
        if (config.enabled) scheduleSummaryLine else pausedLabel,
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("digest_overview_card"),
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
                .clickable(
                    role = Role.Button,
                    onClick = onOpenSettings,
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row: feature icon + "Periodic summary" + inline Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (config.enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Summarize,
                            contentDescription = null,
                            tint = if (config.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.digest_overview_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Switch(
                    checked = config.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = toggleCd }
                        .testTag("digest_overview_toggle"),
                )
            }

            // Prominent waiting count + trailing Configure chevron
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { contentDescription = cardCd },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = waitingCount.toString(),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = when {
                            waitingCount > 0 && config.enabled -> MaterialTheme.colorScheme.primary
                            waitingCount > 0 -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("digest_overview_waiting_count"),
                    )
                    Text(
                        text = if (waitingCount > 0) {
                            pluralStringResource(R.plurals.digest_waiting_label, waitingCount)
                        } else {
                            stringResource(R.string.digest_waiting_none)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.digest_configure_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Schedule status line (when enabled) or muted "Paused" status (when disabled)
            if (config.enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = scheduleSummaryLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("digest_overview_schedule_text"),
                    )
                    Text(
                        text = stringResource(R.string.digest_only_when_waiting_short),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.testTag("digest_overview_paused_badge"),
                    ) {
                        Text(
                            text = pausedLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.digest_only_when_waiting_short),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun formatFrequencySummary(config: DigestScheduleConfig): String {
    return when (config.intervalType) {
        DigestIntervalType.EVERY_1_HOUR -> stringResource(R.string.digest_freq_1h)
        DigestIntervalType.EVERY_6_HOURS -> stringResource(R.string.digest_freq_6h)
        DigestIntervalType.DAILY -> {
            val formattedTime = remember(config.dailyHour, config.dailyMinute) {
                DigestReminderLogic.formatTimeOfDay(config.dailyHour, config.dailyMinute)
            }
            stringResource(R.string.digest_freq_daily_summary, formattedTime)
        }
        DigestIntervalType.WEEKLY -> {
            val dayShort = remember(config.weeklyDayOfWeek) {
                DigestReminderLogic.formatDayOfWeekShort(config.weeklyDayOfWeek)
            }
            val formattedTime = remember(config.dailyHour, config.dailyMinute) {
                DigestReminderLogic.formatTimeOfDay(config.dailyHour, config.dailyMinute)
            }
            stringResource(R.string.digest_freq_weekly_summary, dayShort, formattedTime)
        }
        DigestIntervalType.CUSTOM -> {
            val durationText = remember(config.customIntervalMinutes) {
                DigestReminderLogic.formatHumanDuration(config.customIntervalMinutes)
            }
            stringResource(R.string.digest_freq_custom_summary, durationText)
        }
    }
}

@Composable
internal fun ReminderPermissionBanner(
    onAllowClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reminders_permission_banner"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.reminders_permission_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = stringResource(R.string.reminders_permission_banner_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(modifier = Modifier.height(2.dp))
            FilledTonalButton(
                onClick = onAllowClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reminders_banner_allow_button"),
            ) {
                Text(text = stringResource(R.string.reminders_permission_allow_action))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SummaryTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.digest_time_picker_title)) },
        text = { TimePicker(state = timePickerState) },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(timePickerState.hour, timePickerState.minute) },
                modifier = Modifier.testTag("digest_time_picker_confirm"),
            ) {
                Text(text = stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StartDatePickerDialog(
    currentAnchorMillis: Long?,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onDatePicked: (updatedMillis: Long) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val initialZoned = Instant.ofEpochMilli(currentAnchorMillis ?: (nowMillis + 60L * 60L * 1000L))
        .atZone(zone)
    val initialUtcDateMillis = initialZoned.toLocalDate()
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcDateMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selectedUtc = datePickerState.selectedDateMillis
                    if (selectedUtc != null) {
                        val selectedDate = Instant.ofEpochMilli(selectedUtc)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                        val keepTime = initialZoned.toLocalTime().withSecond(0).withNano(0)
                        val updatedMillis = ZonedDateTime.of(selectedDate, keepTime, zone)
                            .toInstant()
                            .toEpochMilli()
                        onDatePicked(updatedMillis)
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(text = stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StartTimePickerDialog(
    currentAnchorMillis: Long?,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onTimePicked: (updatedMillis: Long) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val anchorZoned = Instant.ofEpochMilli(currentAnchorMillis ?: (nowMillis + 60L * 60L * 1000L))
        .atZone(zone)
    val timePickerState = rememberTimePickerState(
        initialHour = anchorZoned.hour,
        initialMinute = anchorZoned.minute,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.reminders_time_picker_title)) },
        text = { TimePicker(state = timePickerState) },
        confirmButton = {
            TextButton(
                onClick = {
                    val date = anchorZoned.toLocalDate()
                    val time = LocalTime.of(timePickerState.hour, timePickerState.minute)
                    val updatedMillis = ZonedDateTime.of(date, time, zone)
                        .toInstant()
                        .toEpochMilli()
                    onTimePicked(updatedMillis)
                },
            ) {
                Text(text = stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

internal fun openAppNotificationSettings(context: Context): Boolean {
    return try {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
