package dev.premtechworks.noticue.feature.export

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.repository.ExportOutcome
import dev.premtechworks.noticue.data.repository.ExportRepository
import dev.premtechworks.noticue.data.repository.ExportWorkPhase
import dev.premtechworks.noticue.data.repository.FallbackBackupFile
import dev.premtechworks.noticue.data.repository.ImportFileInspection
import dev.premtechworks.noticue.data.repository.ImportUnlockOutcome
import dev.premtechworks.noticue.data.repository.RestoreApplyOutcome
import dev.premtechworks.noticue.domain.export.ExportEnvelope
import dev.premtechworks.noticue.domain.export.ExportPayloadCodec
import dev.premtechworks.noticue.domain.export.ExportRestoreCounts
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Arrays

enum class ExportWorkBanner {
    ENCRYPTING,
    WRITING_FILE,
    INSPECTING_FILE,
    DECRYPTING,
    RESTORING,
}

sealed interface ExportErrorBanner {
    data class UnsupportedVersion(val fileVersion: Int, val supportedVersion: Int) : ExportErrorBanner
    data object InvalidFile : ExportErrorBanner
    data object FileTooLarge : ExportErrorBanner
    data object ReadFailed : ExportErrorBanner
    data object EncryptionFailed : ExportErrorBanner
    data object WriteFailed : ExportErrorBanner
    data object InvalidSchema : ExportErrorBanner
    data object DatabaseWriteFailed : ExportErrorBanner
    data object FilePickerUnavailable : ExportErrorBanner
}

sealed interface ExportDialogState {
    data object None : ExportDialogState
    data object ExportPassphrase : ExportDialogState
    data class ImportPassphrase(
        val wrongPassphraseError: Boolean = false,
        val isDecrypting: Boolean = false,
    ) : ExportDialogState

    data class RestoreConfirm(
        val counts: ExportRestoreCounts,
        val isApplying: Boolean = false,
    ) : ExportDialogState

    data class FallbackExportSaved(
        val savedPath: String,
        val bytesWritten: Long,
    ) : ExportDialogState

    data class FallbackImportPicker(
        val files: List<FallbackBackupFile> = emptyList(),
        val isLoading: Boolean = true,
    ) : ExportDialogState
}

data class ExportRestoreUiState(
    val includeNotifications: Boolean = false,
    val lastExportAtMillis: Long? = null,
    val lastExportBytes: Long? = null,
    val workBanner: ExportWorkBanner? = null,
    val errorBanner: ExportErrorBanner? = null,
    val dialogState: ExportDialogState = ExportDialogState.None,
    val lastRestoreSummary: ExportRestoreCounts? = null,
) {
    val isBusy: Boolean
        get() = workBanner != null
}

sealed interface ExportUiEvent {
    data class ExportCompleted(
        val bytesWritten: Long,
        val counts: ExportRestoreCounts,
        val savedLocationLabel: String? = null,
    ) : ExportUiEvent

    data class RestoreCompleted(val counts: ExportRestoreCounts) : ExportUiEvent
}

private data class LocalExportState(
    val includeNotifications: Boolean = false,
    val workBanner: ExportWorkBanner? = null,
    val errorBanner: ExportErrorBanner? = null,
    val dialogState: ExportDialogState = ExportDialogState.None,
    val lastRestoreSummary: ExportRestoreCounts? = null,
)

/**
 * Coordinates the encrypted export & restore UI flow (SPEC.md F-37, PR-03, PR-06; DESIGN.md D-13).
 *
 * Sensitive material (pending passphrase char array and raw backup bytes) is held strictly in
 * process memory inside this ViewModel (never in savedInstanceState / Compose Bundles) and zeroed
 * immediately upon completion, cancellation, or ViewModel clearing.
 */
class ExportRestoreViewModel(
    private val exportRepository: ExportRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalExportState())

    private val _events = MutableSharedFlow<ExportUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ExportUiEvent> = _events.asSharedFlow()

    private var pendingExportPassphrase: CharArray? = null
    private var pendingImportBytes: ByteArray? = null
    private var pendingEnvelope: ExportEnvelope? = null

    val uiState: StateFlow<ExportRestoreUiState> = combine(
        settingsRepository.settingsFlow,
        localState,
    ) { settings, local ->
        ExportRestoreUiState(
            includeNotifications = local.includeNotifications,
            lastExportAtMillis = settings.lastExportAtMillis,
            lastExportBytes = settings.lastExportBytes,
            workBanner = local.workBanner,
            errorBanner = local.errorBanner,
            dialogState = local.dialogState,
            lastRestoreSummary = local.lastRestoreSummary,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ExportRestoreUiState(),
    )

    fun setIncludeNotifications(include: Boolean) {
        if (localState.value.workBanner != null) return
        localState.update { it.copy(includeNotifications = include) }
    }

    fun dismissErrorBanner() {
        localState.update { it.copy(errorBanner = null) }
    }

    fun dismissRestoreSummary() {
        localState.update { it.copy(lastRestoreSummary = null) }
    }

    fun startExportFlow() {
        if (localState.value.workBanner != null) return
        clearPendingExportPassphrase()
        localState.update {
            it.copy(
                errorBanner = null,
                dialogState = ExportDialogState.ExportPassphrase,
            )
        }
    }

    fun prepareExportLocation(passphraseChars: CharArray): String {
        clearPendingExportPassphrase()
        pendingExportPassphrase = passphraseChars.copyOf()
        Arrays.fill(passphraseChars, '\u0000')

        localState.update {
            it.copy(
                errorBanner = null,
                dialogState = ExportDialogState.None,
            )
        }
        return ExportPayloadCodec.defaultBackupFilename()
    }

    fun onExportFileCancelled() {
        clearPendingExportPassphrase()
    }

    fun onFilePickerUnavailable() {
        clearPendingExportPassphrase()
        clearPendingImportData()
        localState.update {
            it.copy(
                workBanner = null,
                dialogState = ExportDialogState.None,
                errorBanner = ExportErrorBanner.FilePickerUnavailable,
            )
        }
    }

    fun onExportDestinationSelected(destinationUri: Uri) {
        val passphrase = pendingExportPassphrase ?: return
        pendingExportPassphrase = null
        val includeNotifications = localState.value.includeNotifications

        viewModelScope.launch {
            runExportWork { onPhaseChanged ->
                exportRepository.exportToUri(
                    destinationUri = destinationUri,
                    includeNotifications = includeNotifications,
                    passphraseChars = passphrase,
                    onPhaseChanged = onPhaseChanged,
                )
            }
        }
    }

    /**
     * Triggered when SAF `ACTION_CREATE_DOCUMENT` throws `ActivityNotFoundException` on a device
     * without a system document picker. Writes directly to `MediaStore.Downloads` (API 29+) or
     * app-external storage with zero storage permissions and displays the exact saved path.
     */
    fun onExportFallbackToDownloads(suggestedFilename: String) {
        val passphrase = pendingExportPassphrase ?: return
        pendingExportPassphrase = null
        val includeNotifications = localState.value.includeNotifications

        viewModelScope.launch {
            runExportWork { onPhaseChanged ->
                exportRepository.exportToFallbackStorage(
                    suggestedFilename = suggestedFilename,
                    includeNotifications = includeNotifications,
                    passphraseChars = passphrase,
                    onPhaseChanged = onPhaseChanged,
                )
            }
        }
    }

    /**
     * Triggered when SAF `ACTION_OPEN_DOCUMENT` throws `ActivityNotFoundException`. Queries
     * `MediaStore.Downloads` and app-external storage with zero storage permissions and shows an
     * in-app backup picker dialog.
     */
    fun onImportFallbackToLocalFiles() {
        if (localState.value.workBanner != null) return
        clearPendingImportData()

        viewModelScope.launch {
            localState.update {
                it.copy(
                    errorBanner = null,
                    dialogState = ExportDialogState.FallbackImportPicker(isLoading = true),
                )
            }
            val files = exportRepository.listFallbackBackupFiles()
            localState.update {
                it.copy(
                    dialogState = ExportDialogState.FallbackImportPicker(
                        files = files,
                        isLoading = false,
                    ),
                )
            }
        }
    }

    fun onFallbackBackupSelected(file: FallbackBackupFile) {
        localState.update { it.copy(dialogState = ExportDialogState.None) }
        onImportSourceSelected(file.uri)
    }

    private suspend fun runExportWork(
        action: suspend ((ExportWorkPhase) -> Unit) -> ExportOutcome,
    ) {
        localState.update {
            it.copy(
                errorBanner = null,
                workBanner = ExportWorkBanner.ENCRYPTING,
            )
        }
        val outcome = action { phase ->
            val banner = when (phase) {
                ExportWorkPhase.ENCRYPTING -> ExportWorkBanner.ENCRYPTING
                ExportWorkPhase.WRITING_FILE -> ExportWorkBanner.WRITING_FILE
            }
            localState.update { it.copy(workBanner = banner) }
        }
        when (outcome) {
            is ExportOutcome.Success -> {
                localState.update {
                    it.copy(
                        workBanner = null,
                        errorBanner = null,
                        dialogState = if (outcome.savedLocationLabel != null) {
                            ExportDialogState.FallbackExportSaved(
                                savedPath = outcome.savedLocationLabel,
                                bytesWritten = outcome.bytesWritten,
                            )
                        } else {
                            ExportDialogState.None
                        },
                    )
                }
                _events.tryEmit(
                    ExportUiEvent.ExportCompleted(
                        bytesWritten = outcome.bytesWritten,
                        counts = outcome.counts,
                        savedLocationLabel = outcome.savedLocationLabel,
                    ),
                )
            }
            ExportOutcome.EncryptionFailed -> {
                localState.update {
                    it.copy(
                        workBanner = null,
                        errorBanner = ExportErrorBanner.EncryptionFailed,
                    )
                }
            }
            ExportOutcome.WriteFailed -> {
                localState.update {
                    it.copy(
                        workBanner = null,
                        errorBanner = ExportErrorBanner.WriteFailed,
                    )
                }
            }
        }
    }

    fun onImportSourceSelected(sourceUri: Uri) {
        if (localState.value.workBanner != null) return
        clearPendingImportData()

        viewModelScope.launch {
            localState.update {
                it.copy(
                    errorBanner = null,
                    lastRestoreSummary = null,
                    workBanner = ExportWorkBanner.INSPECTING_FILE,
                )
            }
            when (val inspection = exportRepository.inspectImportUri(sourceUri)) {
                is ImportFileInspection.ReadyForPassphrase -> {
                    pendingImportBytes = inspection.rawBytes
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.ImportPassphrase(),
                        )
                    }
                }
                is ImportFileInspection.UnsupportedNewerVersion -> {
                    localState.update {
                        it.copy(
                            workBanner = null,
                            errorBanner = ExportErrorBanner.UnsupportedVersion(
                                fileVersion = inspection.fileVersion,
                                supportedVersion = inspection.supportedVersion,
                            ),
                        )
                    }
                }
                ImportFileInspection.InvalidFormat -> {
                    localState.update {
                        it.copy(
                            workBanner = null,
                            errorBanner = ExportErrorBanner.InvalidFile,
                        )
                    }
                }
                ImportFileInspection.FileTooLarge -> {
                    localState.update {
                        it.copy(
                            workBanner = null,
                            errorBanner = ExportErrorBanner.FileTooLarge,
                        )
                    }
                }
                ImportFileInspection.ReadFailed -> {
                    localState.update {
                        it.copy(
                            workBanner = null,
                            errorBanner = ExportErrorBanner.ReadFailed,
                        )
                    }
                }
            }
        }
    }

    fun onImportPassphraseSubmitted(passphraseChars: CharArray) {
        val rawBytes = pendingImportBytes
        if (rawBytes == null) {
            Arrays.fill(passphraseChars, '\u0000')
            localState.update { it.copy(dialogState = ExportDialogState.None) }
            return
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    workBanner = ExportWorkBanner.DECRYPTING,
                    dialogState = ExportDialogState.ImportPassphrase(
                        wrongPassphraseError = false,
                        isDecrypting = true,
                    ),
                )
            }
            when (val outcome = exportRepository.unlockImportPayload(rawBytes, passphraseChars)) {
                is ImportUnlockOutcome.ReadyToApply -> {
                    clearPendingImportBytes()
                    pendingEnvelope = outcome.envelope
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.RestoreConfirm(
                                counts = outcome.counts,
                                isApplying = false,
                            ),
                        )
                    }
                }
                ImportUnlockOutcome.WrongPassphrase -> {
                    // Keep dialog open and keep rawBytes ready for immediate retry (D-13, AC-37.3)
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.ImportPassphrase(
                                wrongPassphraseError = true,
                                isDecrypting = false,
                            ),
                        )
                    }
                }
                is ImportUnlockOutcome.UnsupportedNewerVersion -> {
                    clearPendingImportData()
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.None,
                            errorBanner = ExportErrorBanner.UnsupportedVersion(
                                fileVersion = outcome.fileVersion,
                                supportedVersion = outcome.supportedVersion,
                            ),
                        )
                    }
                }
                ImportUnlockOutcome.InvalidSchema -> {
                    clearPendingImportData()
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.None,
                            errorBanner = ExportErrorBanner.InvalidSchema,
                        )
                    }
                }
            }
        }
    }

    fun onClearImportPassphraseError() {
        val current = localState.value.dialogState
        if (current is ExportDialogState.ImportPassphrase && current.wrongPassphraseError) {
            localState.update {
                it.copy(dialogState = current.copy(wrongPassphraseError = false))
            }
        }
    }

    fun onConfirmRestore() {
        val envelope = pendingEnvelope ?: run {
            localState.update { it.copy(dialogState = ExportDialogState.None) }
            return
        }
        val currentDialog = localState.value.dialogState
        if (currentDialog !is ExportDialogState.RestoreConfirm || currentDialog.isApplying) return

        viewModelScope.launch {
            localState.update {
                it.copy(
                    workBanner = ExportWorkBanner.RESTORING,
                    dialogState = currentDialog.copy(isApplying = true),
                )
            }
            when (val result = exportRepository.applyRestoredEnvelope(envelope)) {
                is RestoreApplyOutcome.Success -> {
                    clearPendingImportData()
                    localState.update {
                        it.copy(
                            workBanner = null,
                            errorBanner = null,
                            dialogState = ExportDialogState.None,
                            lastRestoreSummary = result.counts,
                        )
                    }
                    _events.tryEmit(ExportUiEvent.RestoreCompleted(result.counts))
                }
                RestoreApplyOutcome.DatabaseWriteFailed -> {
                    clearPendingImportData()
                    localState.update {
                        it.copy(
                            workBanner = null,
                            dialogState = ExportDialogState.None,
                            errorBanner = ExportErrorBanner.DatabaseWriteFailed,
                        )
                    }
                }
            }
        }
    }

    fun onDismissDialog() {
        val current = localState.value.dialogState
        val isLockedWorking = (current is ExportDialogState.ImportPassphrase && current.isDecrypting) ||
            (current is ExportDialogState.RestoreConfirm && current.isApplying)
        if (isLockedWorking) return

        clearPendingExportPassphrase()
        clearPendingImportData()
        localState.update { it.copy(dialogState = ExportDialogState.None) }
    }

    override fun onCleared() {
        clearPendingExportPassphrase()
        clearPendingImportData()
        super.onCleared()
    }

    private fun clearPendingExportPassphrase() {
        pendingExportPassphrase?.let { Arrays.fill(it, '\u0000') }
        pendingExportPassphrase = null
    }

    private fun clearPendingImportBytes() {
        pendingImportBytes?.let { Arrays.fill(it, 0.toByte()) }
        pendingImportBytes = null
    }

    private fun clearPendingImportData() {
        clearPendingImportBytes()
        pendingEnvelope = null
    }

    class Factory(
        private val exportRepository: ExportRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExportRestoreViewModel(
                exportRepository = exportRepository,
                settingsRepository = settingsRepository,
            ) as T
        }
    }
}
