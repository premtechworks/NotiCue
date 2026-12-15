package dev.premtechworks.noticue.feature.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.repository.DigestReminderManager
import dev.premtechworks.noticue.data.repository.DigestTestOutcome
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.ReminderRepository
import dev.premtechworks.noticue.data.repository.ReminderSaveOutcome
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.reminders.DigestCustomValidation
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestScheduleConfig
import dev.premtechworks.noticue.domain.reminders.DigestSummarySnapshot
import dev.premtechworks.noticue.domain.reminders.PartitionedReminders
import dev.premtechworks.noticue.domain.reminders.ReminderItem
import dev.premtechworks.noticue.domain.reminders.ReminderLogic
import dev.premtechworks.noticue.domain.reminders.ReminderValidationResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

sealed interface RemindersContentState {
    data object Pending : RemindersContentState
    data object Loading : RemindersContentState
    data class Error(val errorCode: String) : RemindersContentState
    data class Loaded(val partitioned: PartitionedReminders) : RemindersContentState
}

data class ReminderEditorState(
    val editingReminderId: Long? = null,
    val title: String = "",
    val note: String = "",
    val dueAtMillis: Long = System.currentTimeMillis() + DEFAULT_OFFSET_MILLIS,
    val selectedSourceRecordId: Long? = null,
    val validationError: ReminderValidationResult? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean get() = editingReminderId != null

    companion object {
        const val DEFAULT_OFFSET_MILLIS: Long = 15L * 60L * 1000L
    }
}

sealed interface RemindersSnackbarEvent {
    data class Scheduled(val dueAtMillis: Long) : RemindersSnackbarEvent
    data object Deleted : RemindersSnackbarEvent
    data object SaveFailed : RemindersSnackbarEvent
    data class DigestToggled(val enabled: Boolean) : RemindersSnackbarEvent
    data object DigestScheduleUpdated : RemindersSnackbarEvent
    data object DigestNoteSaved : RemindersSnackbarEvent
    data class DigestTestSent(val count: Int) : RemindersSnackbarEvent
    data object DigestTestSkippedEmpty : RemindersSnackbarEvent
    data object DigestTestPermissionDenied : RemindersSnackbarEvent
}

data class RemindersUiState(
    val contentState: RemindersContentState = RemindersContentState.Pending,
    val capturedNotifications: List<NotificationItem> = emptyList(),
    val editorState: ReminderEditorState? = null,
    val pendingDeleteReminder: ReminderItem? = null,
    val digestConfig: DigestScheduleConfig = DigestScheduleConfig(),
    val suppressedSummary: DigestSummarySnapshot = DigestSummarySnapshot(0, emptyList()),
    val digestCustomValidationError: DigestCustomValidation? = null,
)

/**
 * ViewModel for the local Reminders screen combining:
 * 1. Primary "Summary Digest Reminders" (periodic WorkManager summaries with Smart Suppression).
 * 2. "Individual Notification Re-alerts" (per-notification one-shot WorkManager reminders).
 */
class RemindersViewModel(
    private val reminderRepository: ReminderRepository,
    private val notificationRepository: NotificationRepository,
    private val digestReminderManager: DigestReminderManager,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val delayedLoadingElapsedFlow = MutableStateFlow(false)
    private val editorStateFlow = MutableStateFlow<ReminderEditorState?>(null)
    private val pendingDeleteFlow = MutableStateFlow<ReminderItem?>(null)
    private val digestCustomValidationErrorFlow = MutableStateFlow<DigestCustomValidation?>(null)

    private val _snackbarEvents = MutableSharedFlow<RemindersSnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<RemindersSnackbarEvent> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
        viewModelScope.launch {
            reminderRepository.reconcilePendingReminders()
            digestReminderManager.ensureScheduledIfEnabled()
        }
    }

    private fun buildInitialUiState(): RemindersUiState {
        val remindersLoad = reminderRepository.remindersState.value
        val recordsLoad = notificationRepository.allNotificationsState.value
        val contentState = when (remindersLoad) {
            is RepositoryLoadState.Ready -> RemindersContentState.Loaded(
                ReminderLogic.partition(remindersLoad.data),
            )
            is RepositoryLoadState.Failed -> RemindersContentState.Error(ERROR_CODE_REMINDERS_READ)
            RepositoryLoadState.Loading -> RemindersContentState.Pending
        }
        val captured = (recordsLoad as? RepositoryLoadState.Ready)?.data.orEmpty()
        return RemindersUiState(
            contentState = contentState,
            capturedNotifications = captured,
            digestConfig = digestReminderManager.digestConfigState.value,
            suppressedSummary = digestReminderManager.activeSuppressedSummaryState.value,
        )
    }

    private val individualStateFlow = combine(
        reminderRepository.remindersState,
        notificationRepository.allNotificationsState,
        editorStateFlow,
        pendingDeleteFlow,
        delayedLoadingElapsedFlow,
    ) { remindersLoad, recordsLoad, editor, pendingDelete, loadingElapsed ->
        val contentState = when (remindersLoad) {
            is RepositoryLoadState.Ready -> RemindersContentState.Loaded(
                ReminderLogic.partition(remindersLoad.data),
            )
            is RepositoryLoadState.Failed -> RemindersContentState.Error(ERROR_CODE_REMINDERS_READ)
            RepositoryLoadState.Loading -> if (loadingElapsed) {
                RemindersContentState.Loading
            } else {
                RemindersContentState.Pending
            }
        }
        val captured = (recordsLoad as? RepositoryLoadState.Ready)?.data.orEmpty()
        RemindersUiState(
            contentState = contentState,
            capturedNotifications = captured,
            editorState = editor,
            pendingDeleteReminder = pendingDelete,
        )
    }

    val uiState: StateFlow<RemindersUiState> = combine(
        individualStateFlow,
        digestReminderManager.digestConfigState,
        digestReminderManager.activeSuppressedSummaryState,
        digestCustomValidationErrorFlow,
    ) { base, digestConfig, suppressedSummary, customError ->
        base.copy(
            digestConfig = digestConfig,
            suppressedSummary = suppressedSummary,
            digestCustomValidationError = customError,
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = buildInitialUiState(),
        )

    fun refreshOnResume() {
        viewModelScope.launch {
            reminderRepository.reconcilePendingReminders()
            digestReminderManager.ensureScheduledIfEnabled()
        }
    }

    fun retry() {
        delayedLoadingElapsedFlow.value = false
        reminderRepository.retryStream()
        viewModelScope.launch {
            delay(300L)
            delayedLoadingElapsedFlow.value = true
        }
    }

    // --- Summary Digest Reminders actions ---

    fun setDigestEnabled(enabled: Boolean) {
        viewModelScope.launch {
            digestReminderManager.setEnabled(enabled)
            _snackbarEvents.emit(RemindersSnackbarEvent.DigestToggled(enabled))
        }
    }

    fun selectDigestInterval(intervalType: DigestIntervalType) {
        digestCustomValidationErrorFlow.value = null
        viewModelScope.launch {
            digestReminderManager.setIntervalType(intervalType)
            if (uiState.value.digestConfig.enabled) {
                _snackbarEvents.emit(RemindersSnackbarEvent.DigestScheduleUpdated)
            }
        }
    }

    fun updateDigestTimeOfDay(hour: Int, minute: Int) {
        viewModelScope.launch {
            digestReminderManager.setTimeOfDay(hour, minute)
            if (uiState.value.digestConfig.enabled) {
                _snackbarEvents.emit(RemindersSnackbarEvent.DigestScheduleUpdated)
            }
        }
    }

    fun updateDigestWeeklyDay(dayOfWeekIso: Int) {
        viewModelScope.launch {
            digestReminderManager.setWeeklyDay(dayOfWeekIso)
            if (uiState.value.digestConfig.enabled) {
                _snackbarEvents.emit(RemindersSnackbarEvent.DigestScheduleUpdated)
            }
        }
    }

    fun applyDigestCustomSchedule(
        days: Int,
        hours: Int,
        minutes: Int,
        startAtMillis: Long?,
    ) {
        viewModelScope.launch {
            val result = digestReminderManager.applyCustomSchedule(
                days = days,
                hours = hours,
                minutes = minutes,
                startAtMillis = startAtMillis,
            )
            if (result is DigestCustomValidation.Valid) {
                digestCustomValidationErrorFlow.value = null
                _snackbarEvents.emit(RemindersSnackbarEvent.DigestScheduleUpdated)
            } else {
                digestCustomValidationErrorFlow.value = result
            }
        }
    }

    fun clearDigestCustomValidationError() {
        digestCustomValidationErrorFlow.value = null
    }

    fun saveDigestCustomNote(note: String) {
        viewModelScope.launch {
            digestReminderManager.saveCustomNote(note)
            _snackbarEvents.emit(RemindersSnackbarEvent.DigestNoteSaved)
        }
    }

    fun saveDigestSchedule(
        intervalType: DigestIntervalType,
        dailyHour: Int,
        dailyMinute: Int,
        weeklyDayOfWeek: Int,
        customDays: Int,
        customHours: Int,
        customMinutes: Int,
        startAtMillis: Long?,
        summaryMessage: String,
    ) {
        viewModelScope.launch {
            val result = digestReminderManager.saveSchedule(
                intervalType = intervalType,
                dailyHour = dailyHour,
                dailyMinute = dailyMinute,
                weeklyDayOfWeek = weeklyDayOfWeek,
                customDays = customDays,
                customHours = customHours,
                customMinutes = customMinutes,
                startAtMillis = startAtMillis,
                summaryMessage = summaryMessage,
            )
            if (result is DigestCustomValidation.Valid) {
                digestCustomValidationErrorFlow.value = null
                _snackbarEvents.emit(RemindersSnackbarEvent.DigestScheduleUpdated)
            } else {
                digestCustomValidationErrorFlow.value = result
            }
        }
    }

    fun sendTestDigestNow() {
        viewModelScope.launch {
            when (val outcome = digestReminderManager.sendTestDigestNow(nowMillis = clock())) {
                is DigestTestOutcome.Sent -> {
                    _snackbarEvents.emit(RemindersSnackbarEvent.DigestTestSent(outcome.suppressedCount))
                }
                DigestTestOutcome.SkippedEmpty -> {
                    _snackbarEvents.emit(RemindersSnackbarEvent.DigestTestSkippedEmpty)
                }
                DigestTestOutcome.PermissionDenied -> {
                    _snackbarEvents.emit(RemindersSnackbarEvent.DigestTestPermissionDenied)
                }
            }
        }
    }

    // --- Individual Notification Re-alerts actions ---

    fun openCreateEditor() {
        val now = clock()
        val defaultDueAt = defaultFutureDueMillis(now)
        val firstNotification = uiState.value.capturedNotifications.firstOrNull()
        val defaultTitle = firstNotification?.let { item ->
            item.title?.trim()?.takeIf { it.isNotEmpty() } ?: item.appLabel
        }.orEmpty()
        editorStateFlow.value = ReminderEditorState(
            editingReminderId = null,
            title = defaultTitle,
            note = "",
            dueAtMillis = defaultDueAt,
            selectedSourceRecordId = firstNotification?.id,
            validationError = null,
            isSaving = false,
        )
    }

    fun openEditEditor(reminder: ReminderItem) {
        val now = clock()
        val initialDue = if (reminder.dueAt > now) reminder.dueAt else defaultFutureDueMillis(now)
        val existingSourceStillPresent = reminder.sourceRecordId?.let { sourceId ->
            uiState.value.capturedNotifications.any { it.id == sourceId }
        } == true
        editorStateFlow.value = ReminderEditorState(
            editingReminderId = reminder.id,
            title = reminder.title,
            note = reminder.note.orEmpty(),
            dueAtMillis = initialDue,
            selectedSourceRecordId = if (existingSourceStillPresent) {
                reminder.sourceRecordId
            } else {
                uiState.value.capturedNotifications.firstOrNull()?.id
            },
            validationError = null,
            isSaving = false,
        )
    }

    fun dismissEditor() {
        editorStateFlow.value = null
    }

    fun updateEditorTitle(title: String) {
        editorStateFlow.value = editorStateFlow.value?.copy(
            title = title,
            validationError = null,
        )
    }

    fun updateEditorNote(note: String) {
        editorStateFlow.value = editorStateFlow.value?.copy(note = note)
    }

    fun updateEditorDueAt(dueAtMillis: Long) {
        editorStateFlow.value = editorStateFlow.value?.copy(
            dueAtMillis = dueAtMillis,
            validationError = null,
        )
    }

    fun selectEditorSourceNotification(notification: NotificationItem) {
        val current = editorStateFlow.value ?: return
        val nextTitle = if (current.title.isBlank()) {
            notification.title?.trim()?.takeIf { it.isNotEmpty() } ?: notification.appLabel
        } else {
            current.title
        }
        editorStateFlow.value = current.copy(
            selectedSourceRecordId = notification.id,
            title = nextTitle,
            validationError = null,
        )
    }

    fun saveEditor() {
        val draft = editorStateFlow.value ?: return
        if (draft.isSaving) return

        val source = uiState.value.capturedNotifications.firstOrNull {
            it.id == draft.selectedSourceRecordId
        }
        val now = clock()
        val preCheck = ReminderLogic.validateDraft(
            title = draft.title,
            sourceRecordId = source?.id,
            dueAtMillis = draft.dueAtMillis,
            nowMillis = now,
        )
        if (preCheck != ReminderValidationResult.Valid) {
            editorStateFlow.value = draft.copy(validationError = preCheck)
            return
        }

        editorStateFlow.value = draft.copy(isSaving = true, validationError = null)
        viewModelScope.launch {
            val outcome = if (draft.editingReminderId == null) {
                reminderRepository.createReminder(
                    title = draft.title,
                    note = draft.note,
                    dueAtMillis = draft.dueAtMillis,
                    sourceNotification = source,
                    nowMillis = clock(),
                )
            } else {
                reminderRepository.updateReminder(
                    reminderId = draft.editingReminderId,
                    title = draft.title,
                    note = draft.note,
                    dueAtMillis = draft.dueAtMillis,
                    sourceNotification = source,
                    nowMillis = clock(),
                )
            }

            when (outcome) {
                is ReminderSaveOutcome.Saved -> {
                    editorStateFlow.value = null
                    _snackbarEvents.emit(RemindersSnackbarEvent.Scheduled(outcome.dueAtMillis))
                }
                is ReminderSaveOutcome.Invalid -> {
                    editorStateFlow.value = editorStateFlow.value?.copy(
                        isSaving = false,
                        validationError = outcome.reason,
                    )
                }
                ReminderSaveOutcome.Failed -> {
                    editorStateFlow.value = editorStateFlow.value?.copy(isSaving = false)
                    _snackbarEvents.emit(RemindersSnackbarEvent.SaveFailed)
                }
            }
        }
    }

    fun requestDeleteReminder(reminder: ReminderItem) {
        pendingDeleteFlow.value = reminder
    }

    fun requestDeleteEditingReminder() {
        val editingId = editorStateFlow.value?.editingReminderId ?: return
        val loaded = (uiState.value.contentState as? RemindersContentState.Loaded)?.partitioned ?: return
        val target = (loaded.upcoming + loaded.earlier).firstOrNull { it.id == editingId } ?: return
        pendingDeleteFlow.value = target
    }

    fun cancelDeleteConfirmation() {
        pendingDeleteFlow.value = null
    }

    fun confirmDeleteReminder() {
        val target = pendingDeleteFlow.value ?: return
        pendingDeleteFlow.value = null
        if (editorStateFlow.value?.editingReminderId == target.id) {
            editorStateFlow.value = null
        }
        viewModelScope.launch {
            val deleted = reminderRepository.deleteReminder(target.id)
            if (deleted) {
                _snackbarEvents.emit(RemindersSnackbarEvent.Deleted)
            }
        }
    }

    private fun defaultFutureDueMillis(nowMillis: Long): Long {
        val target = Instant.ofEpochMilli(nowMillis + ReminderEditorState.DEFAULT_OFFSET_MILLIS)
            .atZone(ZoneId.systemDefault())
            .withSecond(0)
            .withNano(0)
        return target.toInstant().toEpochMilli()
    }

    class Factory(
        private val reminderRepository: ReminderRepository,
        private val notificationRepository: NotificationRepository,
        private val digestReminderManager: DigestReminderManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RemindersViewModel(
                reminderRepository = reminderRepository,
                notificationRepository = notificationRepository,
                digestReminderManager = digestReminderManager,
            ) as T
        }
    }

    companion object {
        private const val ERROR_CODE_REMINDERS_READ = "ERR-REMINDER-READ"
    }
}
