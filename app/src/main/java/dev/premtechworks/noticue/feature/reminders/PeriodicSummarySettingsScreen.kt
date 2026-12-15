package dev.premtechworks.noticue.feature.reminders

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.rememberMinuteTicker
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.reminders.DigestCustomValidation
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import dev.premtechworks.noticue.worker.ReminderNotificationPoster
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Dedicated configuration screen for Periodic Summary reminders (SPEC.md F-30, F-31; DESIGN.md D-11).
 *
 * Uses progressive disclosure: when disabled, scheduling controls collapse cleanly; custom duration
 * inputs appear only when Custom is selected; and the next scheduled check preview updates live
 * from the active draft before saving.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PeriodicSummarySettingsScreen(
    viewModel: RemindersViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val config = uiState.digestConfig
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
    val permissionDeniedText = stringResource(R.string.reminders_permission_denied_snackbar)
    val settingsUnavailableText = stringResource(R.string.access_settings_unavailable)
    val digestEnabledText = stringResource(R.string.digest_snackbar_enabled)
    val digestDisabledText = stringResource(R.string.digest_snackbar_disabled)
    val digestUpdatedText = stringResource(R.string.digest_snackbar_schedule_updated)
    val digestNoteSavedText = stringResource(R.string.digest_snackbar_note_saved)
    val digestTestSkippedText = stringResource(R.string.digest_snackbar_test_skipped_empty)
    val digestTestDeniedText = stringResource(R.string.digest_snackbar_test_permission_denied)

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
                is RemindersSnackbarEvent.DigestToggled -> {
                    snackbarHostState.showSnackbar(
                        message = if (event.enabled) digestEnabledText else digestDisabledText,
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.DigestScheduleUpdated -> {
                    snackbarHostState.showSnackbar(
                        message = digestUpdatedText,
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.DigestNoteSaved -> {
                    snackbarHostState.showSnackbar(
                        message = digestNoteSavedText,
                        duration = SnackbarDuration.Short,
                    )
                }
                is RemindersSnackbarEvent.DigestTestSent -> {
                    val sentMsg = context.resources.getQuantityString(
                        R.plurals.digest_snackbar_test_sent,
                        event.count,
                        event.count,
                    )
                    snackbarHostState.showSnackbar(
                        message = sentMsg,
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.DigestTestSkippedEmpty -> {
                    snackbarHostState.showSnackbar(
                        message = digestTestSkippedText,
                        duration = SnackbarDuration.Short,
                    )
                }
                RemindersSnackbarEvent.DigestTestPermissionDenied -> {
                    snackbarHostState.showSnackbar(
                        message = digestTestDeniedText,
                        duration = SnackbarDuration.Short,
                    )
                }
                else -> Unit
            }
        }
    }

    // Local draft state for schedule editing (saved atomically via "Save schedule")
    val initialSplit = remember(config.customIntervalMinutes) {
        DigestReminderLogic.splitCustomMinutes(config.customIntervalMinutes)
    }
    var draftIntervalType by remember { mutableStateOf(config.intervalType) }
    var draftHour by remember { mutableIntStateOf(config.dailyHour) }
    var draftMinute by remember { mutableIntStateOf(config.dailyMinute) }
    var draftWeeklyDay by remember { mutableIntStateOf(config.weeklyDayOfWeek) }
    var draftCustomDays by remember { mutableStateOf(initialSplit.first.toString()) }
    var draftCustomHours by remember { mutableStateOf(initialSplit.second.toString()) }
    var draftCustomMinutes by remember { mutableStateOf(initialSplit.third.toString()) }
    var draftStartAtMillis by remember { mutableStateOf(config.customStartAtMillis) }
    var draftSummaryMessage by remember { mutableStateOf(config.customNote) }

    LaunchedEffect(
        config.intervalType,
        config.dailyHour,
        config.dailyMinute,
        config.weeklyDayOfWeek,
        config.customIntervalMinutes,
        config.customStartAtMillis,
        config.customNote,
    ) {
        val (d, h, m) = DigestReminderLogic.splitCustomMinutes(config.customIntervalMinutes)
        draftIntervalType = config.intervalType
        draftHour = config.dailyHour
        draftMinute = config.dailyMinute
        draftWeeklyDay = config.weeklyDayOfWeek
        draftCustomDays = d.toString()
        draftCustomHours = h.toString()
        draftCustomMinutes = m.toString()
        draftStartAtMillis = config.customStartAtMillis
        draftSummaryMessage = config.customNote
    }

    var showSummaryTimePicker by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }

    val parsedDays = draftCustomDays.toIntOrNull() ?: 0
    val parsedHours = draftCustomHours.toIntOrNull() ?: 0
    val parsedMinutes = draftCustomMinutes.toIntOrNull() ?: 0

    val customValidation = remember(draftIntervalType, parsedDays, parsedHours, parsedMinutes, config.customIntervalMinutes) {
        if (draftIntervalType == DigestIntervalType.CUSTOM) {
            DigestReminderLogic.validateCustomInterval(parsedDays, parsedHours, parsedMinutes)
        } else {
            DigestCustomValidation.Valid(config.customIntervalMinutes)
        }
    }
    val isCustomValid = customValidation is DigestCustomValidation.Valid
    val effectiveCustomMinutes = (customValidation as? DigestCustomValidation.Valid)?.totalMinutes
        ?: config.customIntervalMinutes

    val previewConfig = remember(
        config.enabled,
        draftIntervalType,
        draftHour,
        draftMinute,
        draftWeeklyDay,
        effectiveCustomMinutes,
        draftStartAtMillis,
        draftSummaryMessage,
    ) {
        DigestScheduleConfig(
            enabled = config.enabled,
            intervalType = draftIntervalType,
            dailyHour = draftHour,
            dailyMinute = draftMinute,
            weeklyDayOfWeek = draftWeeklyDay,
            customIntervalMinutes = effectiveCustomMinutes,
            customStartAtMillis = draftStartAtMillis,
            customNote = draftSummaryMessage,
        )
    }

    val nextDueFormatted = remember(previewConfig, nowMillis, todayLabel, tomorrowLabel, yesterdayLabel) {
        val schedule = DigestReminderLogic.computeWorkSchedule(previewConfig, nowMillis)
        ReminderLogic.formatDueTime(
            dueAtMillis = schedule.nextScheduledAtMillis,
            nowMillis = nowMillis,
            todayLabel = todayLabel,
            tomorrowLabel = tomorrowLabel,
            yesterdayLabel = yesterdayLabel,
        )
    }

    val hasUnsavedChanges = remember(
        config,
        draftIntervalType,
        draftHour,
        draftMinute,
        draftWeeklyDay,
        customValidation,
        draftStartAtMillis,
        draftSummaryMessage,
    ) {
        draftIntervalType != config.intervalType ||
            draftHour != config.dailyHour ||
            draftMinute != config.dailyMinute ||
            draftWeeklyDay != config.weeklyDayOfWeek ||
            (draftIntervalType == DigestIntervalType.CUSTOM &&
                customValidation is DigestCustomValidation.Valid &&
                customValidation.totalMinutes != config.customIntervalMinutes) ||
            draftStartAtMillis != config.customStartAtMillis ||
            draftSummaryMessage.trim() != config.customNote.trim()
    }

    val toggleCd = stringResource(R.string.digest_toggle_cd)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("periodic_summary_settings_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.digest_settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("digest_settings_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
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
                    .testTag("digest_settings_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!canPostNotifications) {
                    item(key = "permission_banner") {
                        ReminderPermissionBanner(onAllowClick = requestOrOpenNotificationSettings)
                    }
                }

                // 1. Master Toggle Card
                item(key = "master_toggle") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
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
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.digest_master_toggle_title),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.digest_master_toggle_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = viewModel::setDigestEnabled,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .semantics { contentDescription = toggleCd }
                                    .testTag("digest_settings_master_switch"),
                            )
                        }
                    }
                }

                // Paused hint when disabled
                if (!config.enabled) {
                    item(key = "paused_hint") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("digest_settings_paused_hint"),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ) {
                            Text(
                                text = stringResource(R.string.digest_paused_settings_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                // 2. Smoothly collapsible scheduling configuration
                item(key = "schedule_configuration") {
                    AnimatedVisibility(
                        visible = config.enabled,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            // Summary Frequency Section
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = stringResource(R.string.digest_frequency_section_title),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )

                                FrequencySelectorCard(
                                    selectedType = draftIntervalType,
                                    draftHour = draftHour,
                                    draftMinute = draftMinute,
                                    draftWeeklyDay = draftWeeklyDay,
                                    customDaysInput = draftCustomDays,
                                    customHoursInput = draftCustomHours,
                                    customMinutesInput = draftCustomMinutes,
                                    parsedDays = parsedDays,
                                    parsedHours = parsedHours,
                                    parsedMinutes = parsedMinutes,
                                    customValidation = customValidation,
                                    onSelectType = { type ->
                                        draftIntervalType = type
                                        viewModel.clearDigestCustomValidationError()
                                    },
                                    onSelectWeeklyDay = { draftWeeklyDay = it },
                                    onOpenTimePicker = { showSummaryTimePicker = true },
                                    onCustomDaysChange = { draftCustomDays = it },
                                    onCustomHoursChange = { draftCustomHours = it },
                                    onCustomMinutesChange = { draftCustomMinutes = it },
                                )
                            }

                            // Optional Start Date & Time + Summary Message
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                StartDateTimeCard(
                                    startAtMillis = draftStartAtMillis,
                                    nowMillis = nowMillis,
                                    todayLabel = todayLabel,
                                    tomorrowLabel = tomorrowLabel,
                                    yesterdayLabel = yesterdayLabel,
                                    onPickClick = { showStartDatePicker = true },
                                    onClearClick = { draftStartAtMillis = null },
                                )

                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    ),
                                    border = NotiCueTheme.surfaceTokens.cardBorder,
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    OutlinedTextField(
                                        value = draftSummaryMessage,
                                        onValueChange = { updated ->
                                            draftSummaryMessage = updated.take(
                                                DigestReminderLogic.MAX_CUSTOM_NOTE_CHARS,
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(
                                                    R.string.digest_summary_message_label,
                                                ),
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                text = stringResource(
                                                    R.string.digest_summary_message_placeholder,
                                                ),
                                            )
                                        },
                                        trailingIcon = if (draftSummaryMessage.isNotEmpty()) {
                                            {
                                                IconButton(
                                                    onClick = { draftSummaryMessage = "" },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Close,
                                                        contentDescription = stringResource(
                                                            R.string.digest_summary_message_clear_cd,
                                                        ),
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        maxLines = 2,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp)
                                            .testTag("digest_summary_message_input"),
                                    )
                                }
                            }

                            // Next Scheduled Check Preview + Bottom Action Hierarchy
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("digest_next_check_preview"),
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(20.dp),
                                        )
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.digest_next_check_preview,
                                                    nextDueFormatted,
                                                ),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.digest_only_when_waiting_long,
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                // Primary CTA: Save schedule (Filled Button)
                                Button(
                                    onClick = {
                                        viewModel.saveDigestSchedule(
                                            intervalType = draftIntervalType,
                                            dailyHour = draftHour,
                                            dailyMinute = draftMinute,
                                            weeklyDayOfWeek = draftWeeklyDay,
                                            customDays = parsedDays,
                                            customHours = parsedHours,
                                            customMinutes = parsedMinutes,
                                            startAtMillis = draftStartAtMillis,
                                            summaryMessage = draftSummaryMessage,
                                        )
                                    },
                                    enabled = hasUnsavedChanges && isCustomValid,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("digest_save_schedule_button"),
                                ) {
                                    Text(text = stringResource(R.string.digest_save_schedule_action))
                                }

                                // Secondary CTA: Send summary now (Filled Tonal Button)
                                FilledTonalButton(
                                    onClick = viewModel::sendTestDigestNow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("digest_send_now_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.digest_send_now_action))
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

    if (showSummaryTimePicker) {
        SummaryTimePickerDialog(
            initialHour = draftHour,
            initialMinute = draftMinute,
            onDismiss = { showSummaryTimePicker = false },
            onConfirm = { hour, minute ->
                showSummaryTimePicker = false
                draftHour = hour
                draftMinute = minute
            },
        )
    }

    if (showStartDatePicker) {
        StartDatePickerDialog(
            currentAnchorMillis = draftStartAtMillis,
            nowMillis = nowMillis,
            onDismiss = { showStartDatePicker = false },
            onDatePicked = { updated ->
                showStartDatePicker = false
                draftStartAtMillis = updated
                showStartTimePicker = true
            },
        )
    }

    if (showStartTimePicker) {
        StartTimePickerDialog(
            currentAnchorMillis = draftStartAtMillis,
            nowMillis = nowMillis,
            onDismiss = { showStartTimePicker = false },
            onTimePicked = { updated ->
                showStartTimePicker = false
                draftStartAtMillis = updated
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrequencySelectorCard(
    selectedType: DigestIntervalType,
    draftHour: Int,
    draftMinute: Int,
    draftWeeklyDay: Int,
    customDaysInput: String,
    customHoursInput: String,
    customMinutesInput: String,
    parsedDays: Int,
    parsedHours: Int,
    parsedMinutes: Int,
    customValidation: DigestCustomValidation,
    onSelectType: (DigestIntervalType) -> Unit,
    onSelectWeeklyDay: (Int) -> Unit,
    onOpenTimePicker: () -> Unit,
    onCustomDaysChange: (String) -> Unit,
    onCustomHoursChange: (String) -> Unit,
    onCustomMinutesChange: (String) -> Unit,
) {
    val options = listOf(
        Triple(DigestIntervalType.EVERY_1_HOUR, R.string.digest_freq_1h, "digest_freq_1h"),
        Triple(DigestIntervalType.EVERY_6_HOURS, R.string.digest_freq_6h, "digest_freq_6h"),
        Triple(DigestIntervalType.DAILY, R.string.digest_freq_daily, "digest_freq_daily"),
        Triple(DigestIntervalType.WEEKLY, R.string.digest_freq_weekly, "digest_freq_weekly"),
        Triple(DigestIntervalType.CUSTOM, R.string.digest_freq_custom, "digest_freq_custom"),
    )
    val formattedTime = remember(draftHour, draftMinute) {
        DigestReminderLogic.formatTimeOfDay(draftHour, draftMinute)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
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
                .selectableGroup()
                .padding(vertical = 4.dp),
        ) {
            options.forEachIndexed { index, (type, labelRes, tag) ->
                val isSelected = selectedType == type
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = isSelected,
                            onClick = { onSelectType(type) },
                            role = Role.RadioButton,
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag(tag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                    )
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Progressive disclosure for Daily / Weekly time & day controls
                AnimatedVisibility(
                    visible = isSelected && (type == DigestIntervalType.DAILY || type == DigestIntervalType.WEEKLY),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 52.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (type == DigestIntervalType.WEEKLY) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.digest_weekly_day_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    for (isoDay in 1..7) {
                                        val shortDay = remember(isoDay) {
                                            DigestReminderLogic.formatDayOfWeekShort(isoDay)
                                        }
                                        FilterChip(
                                            selected = draftWeeklyDay == isoDay,
                                            onClick = { onSelectWeeklyDay(isoDay) },
                                            label = { Text(text = shortDay) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("digest_day_$isoDay"),
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button, onClick = onOpenTimePicker)
                                .testTag("digest_time_picker_button"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Schedule,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.digest_time_of_day_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = formattedTime,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                // Progressive disclosure for Custom interval fields + live human-readable preview
                AnimatedVisibility(
                    visible = isSelected && type == DigestIntervalType.CUSTOM,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    val isError = customValidation !is DigestCustomValidation.Valid
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedTextField(
                                value = customDaysInput,
                                onValueChange = { raw ->
                                    onCustomDaysChange(raw.filter(Char::isDigit).take(2))
                                },
                                label = { Text(text = stringResource(R.string.digest_custom_days)) },
                                singleLine = true,
                                isError = isError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("digest_custom_days_input"),
                            )
                            OutlinedTextField(
                                value = customHoursInput,
                                onValueChange = { raw ->
                                    onCustomHoursChange(raw.filter(Char::isDigit).take(2))
                                },
                                label = { Text(text = stringResource(R.string.digest_custom_hours)) },
                                singleLine = true,
                                isError = isError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("digest_custom_hours_input"),
                            )
                            OutlinedTextField(
                                value = customMinutesInput,
                                onValueChange = { raw ->
                                    onCustomMinutesChange(raw.filter(Char::isDigit).take(3))
                                },
                                label = { Text(text = stringResource(R.string.digest_custom_minutes)) },
                                singleLine = true,
                                isError = isError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("digest_custom_minutes_input"),
                            )
                        }

                        when (customValidation) {
                            is DigestCustomValidation.Valid -> {
                                val humanDuration = remember(parsedDays, parsedHours, parsedMinutes) {
                                    DigestReminderLogic.formatHumanDuration(
                                        days = parsedDays,
                                        hours = parsedHours,
                                        minutes = parsedMinutes,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.digest_custom_repeats_preview,
                                        humanDuration,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("digest_custom_human_preview"),
                                )
                            }
                            DigestCustomValidation.BelowMinimumInterval -> {
                                Text(
                                    text = stringResource(R.string.digest_custom_error_min),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("digest_custom_error"),
                                )
                            }
                            DigestCustomValidation.ExceedsMaximumInterval -> {
                                Text(
                                    text = stringResource(R.string.digest_custom_error_max),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("digest_custom_error"),
                                )
                            }
                        }
                    }
                }

                if (index < options.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StartDateTimeCard(
    startAtMillis: Long?,
    nowMillis: Long,
    todayLabel: String,
    tomorrowLabel: String,
    yesterdayLabel: String,
    onPickClick: () -> Unit,
    onClearClick: () -> Unit,
) {
    val formattedAnchor = remember(startAtMillis, nowMillis, todayLabel, tomorrowLabel, yesterdayLabel) {
        startAtMillis?.let { anchor ->
            ReminderLogic.formatDueTime(
                dueAtMillis = anchor,
                nowMillis = nowMillis,
                todayLabel = todayLabel,
                tomorrowLabel = tomorrowLabel,
                yesterdayLabel = yesterdayLabel,
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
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
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = onPickClick)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("digest_start_datetime_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CalendarToday,
                contentDescription = null,
                tint = if (formattedAnchor != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.digest_start_datetime_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = formattedAnchor ?: stringResource(R.string.digest_start_datetime_unset),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (formattedAnchor != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("digest_start_datetime_value"),
                )
            }
            if (startAtMillis != null) {
                val clearCd = stringResource(R.string.digest_start_datetime_clear_cd)
                TextButton(
                    onClick = onClearClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = clearCd }
                        .testTag("digest_start_datetime_clear"),
                ) {
                    Text(text = stringResource(R.string.digest_start_datetime_clear))
                }
            }
        }
    }
}
