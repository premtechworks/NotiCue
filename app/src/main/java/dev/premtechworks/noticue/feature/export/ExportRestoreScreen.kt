package dev.premtechworks.noticue.feature.export

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.export.ExportPayloadCodec
import dev.premtechworks.noticue.domain.export.ExportRestoreCounts

private const val EXPORT_SCREEN_TAG = "ExportRestoreScreen"

/**
 * Stable SAF contract for creating an encrypted backup file with `CATEGORY_OPENABLE` and wildcard
 * MIME matching so document providers never reject the intent (SPEC.md F-37, §5.2).
 */
private class CreateBackupDocumentContract : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String): Intent {
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_TITLE, input)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return if (resultCode == Activity.RESULT_OK) intent?.data else null
    }
}

/**
 * Encrypted Export & Restore screen (SPEC.md F-37, PR-03, PR-06, AC-44.2; DESIGN.md D-13).
 *
 * Uses permissionless Scoped Storage: Android's Storage Access Framework (`ACTION_CREATE_DOCUMENT`
 * and `OpenDocument` with wildcard MIME type) launched directly without `resolveActivity()` gating,
 * with a zero-permission `MediaStore.Downloads` (API 29+) / app-external fallback when a device
 * lacks a system document picker (`ActivityNotFoundException`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportRestoreScreen(
    viewModel: ExportRestoreViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showEncryptionInfoSheet by rememberSaveable { mutableStateOf(false) }

    // Remember contract instances so rememberLauncherForActivityResult never unregisters and
    // re-registers across recompositions (prevents IllegalStateException on launch).
    val createDocumentContract = remember { CreateBackupDocumentContract() }
    val openDocumentContract = remember { ActivityResultContracts.OpenDocument() }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = createDocumentContract,
    ) { uri ->
        if (uri != null) {
            viewModel.onExportDestinationSelected(uri)
        } else {
            viewModel.onExportFileCancelled()
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = openDocumentContract,
    ) { uri ->
        if (uri != null) {
            viewModel.onImportSourceSelected(uri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ExportUiEvent.ExportCompleted -> {
                    val formattedSize = ExportPayloadCodec.formatByteSize(event.bytesWritten)
                    val message = if (event.savedLocationLabel != null) {
                        context.getString(
                            R.string.export_snackbar_saved_path,
                            event.savedLocationLabel,
                            formattedSize,
                        )
                    } else {
                        context.getString(R.string.export_snackbar_saved, formattedSize)
                    }
                    snackbarHostState.showSnackbar(message = message)
                }
                is ExportUiEvent.RestoreCompleted -> {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.export_snackbar_restored),
                    )
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_export)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("export_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showEncryptionInfoSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_info_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.export_info_cd),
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val activeWork = uiState.workBanner
                if (activeWork != null) {
                    item(key = "work_banner") {
                        ExportWorkBannerCard(phase = activeWork)
                    }
                }

                val activeError = uiState.errorBanner
                if (activeError != null) {
                    item(key = "error_banner") {
                        ExportErrorBannerCard(
                            error = activeError,
                            onDismiss = viewModel::dismissErrorBanner,
                        )
                    }
                }

                val restoreSummary = uiState.lastRestoreSummary
                if (restoreSummary != null) {
                    item(key = "restore_summary") {
                        RestoreResultSummaryCard(
                            counts = restoreSummary,
                            onDismiss = viewModel::dismissRestoreSummary,
                        )
                    }
                }

                item(key = "export_section") {
                    SectionHeader(text = stringResource(R.string.export_section_backup))
                    GroupedCard {
                        SwitchSettingRow(
                            icon = Icons.Outlined.NotificationsNone,
                            title = stringResource(R.string.export_include_notifications_title),
                            description = stringResource(
                                if (uiState.includeNotifications) {
                                    R.string.export_include_notifications_on_desc
                                } else {
                                    R.string.export_include_notifications_off_desc
                                },
                            ),
                            checked = uiState.includeNotifications,
                            enabled = !uiState.isBusy,
                            onCheckedChange = viewModel::setIncludeNotifications,
                            modifier = Modifier.testTag("export_include_notifications_switch"),
                        )

                        CardRowDivider()

                        ExportMetadataReadoutRow(
                            label = stringResource(R.string.export_last_export_label),
                            value = uiState.lastExportAtMillis?.let {
                                ExportPayloadCodec.formatExportTimestamp(it)
                            } ?: stringResource(R.string.export_last_export_never),
                            testTag = "export_last_export_value",
                        )

                        CardRowDivider()

                        ExportMetadataReadoutRow(
                            label = stringResource(R.string.export_file_size_label),
                            value = uiState.lastExportBytes?.let {
                                ExportPayloadCodec.formatByteSize(it)
                            } ?: stringResource(R.string.export_file_size_none),
                            testTag = "export_file_size_value",
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Button(
                                onClick = viewModel::startExportFlow,
                                enabled = !uiState.isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("export_save_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.export_save_action))
                            }
                        }
                    }
                }

                item(key = "restore_section") {
                    SectionHeader(text = stringResource(R.string.export_section_restore))
                    GroupedCard {
                        RestoreFromFileRow(
                            enabled = !uiState.isBusy,
                            onClick = {
                                try {
                                    openDocumentLauncher.launch(arrayOf("*/*"))
                                } catch (e: Exception) {
                                    NotiCueLog.w(
                                        EXPORT_SCREEN_TAG,
                                        "SAF open-document unavailable (${e.javaClass.simpleName}); falling back to Scoped Storage picker",
                                    )
                                    viewModel.onImportFallbackToLocalFiles()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showEncryptionInfoSheet) {
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NotiCueModalBottomSheet(
            onDismissRequest = { showEncryptionInfoSheet = false },
            sheetState = infoSheetState,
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
                    text = stringResource(R.string.export_section_security),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                PrivacyExplanationCard()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { showEncryptionInfoSheet = false },
                        modifier = Modifier.testTag("export_info_dismiss"),
                    ) {
                        Text(text = stringResource(R.string.action_got_it))
                    }
                }
            }
        }
    }

    when (val dialog = uiState.dialogState) {
        ExportDialogState.None -> Unit
        ExportDialogState.ExportPassphrase -> {
            ExportPassphraseDialog(
                onConfirm = { passphraseChars ->
                    val suggestedFilename = viewModel.prepareExportLocation(passphraseChars)
                    try {
                        createDocumentLauncher.launch(suggestedFilename)
                    } catch (e: Exception) {
                        NotiCueLog.w(
                            EXPORT_SCREEN_TAG,
                            "SAF create-document unavailable (${e.javaClass.simpleName}); falling back to MediaStore.Downloads",
                        )
                        viewModel.onExportFallbackToDownloads(suggestedFilename)
                    }
                },
                onDismiss = viewModel::onDismissDialog,
            )
        }
        is ExportDialogState.ImportPassphrase -> {
            ImportPassphraseDialog(
                wrongPassphraseError = dialog.wrongPassphraseError,
                isDecrypting = dialog.isDecrypting,
                onPassphraseEdited = viewModel::onClearImportPassphraseError,
                onUnlock = viewModel::onImportPassphraseSubmitted,
                onDismiss = viewModel::onDismissDialog,
            )
        }
        is ExportDialogState.RestoreConfirm -> {
            RestoreConfirmationDialog(
                counts = dialog.counts,
                isApplying = dialog.isApplying,
                onConfirmRestore = viewModel::onConfirmRestore,
                onDismiss = viewModel::onDismissDialog,
            )
        }
        is ExportDialogState.FallbackExportSaved -> {
            FallbackExportSavedDialog(
                savedPath = dialog.savedPath,
                bytesWritten = dialog.bytesWritten,
                onDismiss = viewModel::onDismissDialog,
            )
        }
        is ExportDialogState.FallbackImportPicker -> {
            FallbackBackupPickerDialog(
                files = dialog.files,
                isLoading = dialog.isLoading,
                onSelectFile = viewModel::onFallbackBackupSelected,
                onDismiss = viewModel::onDismissDialog,
            )
        }
    }
}

@Composable
private fun ExportMetadataReadoutRow(
    label: String,
    value: String,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RestoreFromFileRow(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("export_restore_row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.FileOpen,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.export_restore_action),
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.export_restore_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExportWorkBannerCard(phase: ExportWorkBanner) {
    val labelRes = when (phase) {
        ExportWorkBanner.ENCRYPTING -> R.string.export_work_encrypting
        ExportWorkBanner.WRITING_FILE -> R.string.export_work_writing
        ExportWorkBanner.INSPECTING_FILE -> R.string.export_work_inspecting
        ExportWorkBanner.DECRYPTING -> R.string.export_work_decrypting
        ExportWorkBanner.RESTORING -> R.string.export_work_restoring
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag("export_work_banner"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f),
            )
        }
    }
}

@Composable
private fun ExportErrorBannerCard(
    error: ExportErrorBanner,
    onDismiss: () -> Unit,
) {
    val titleRes = when (error) {
        is ExportErrorBanner.UnsupportedVersion -> R.string.export_error_unsupported_version_title
        ExportErrorBanner.InvalidFile -> R.string.export_error_invalid_file_title
        ExportErrorBanner.FileTooLarge -> R.string.export_error_file_too_large_title
        ExportErrorBanner.ReadFailed -> R.string.export_error_read_failed_title
        ExportErrorBanner.EncryptionFailed -> R.string.export_error_encryption_failed_title
        ExportErrorBanner.WriteFailed -> R.string.export_error_write_failed_title
        ExportErrorBanner.InvalidSchema -> R.string.export_error_invalid_schema_title
        ExportErrorBanner.DatabaseWriteFailed -> R.string.export_error_db_write_failed_title
        ExportErrorBanner.FilePickerUnavailable -> R.string.export_error_picker_unavailable_title
    }
    val body = when (error) {
        is ExportErrorBanner.UnsupportedVersion -> stringResource(
            R.string.export_error_unsupported_version_body,
            error.fileVersion,
            error.supportedVersion,
        )
        ExportErrorBanner.InvalidFile -> stringResource(R.string.export_error_invalid_file_body)
        ExportErrorBanner.FileTooLarge -> stringResource(R.string.export_error_file_too_large_body)
        ExportErrorBanner.ReadFailed -> stringResource(R.string.export_error_read_failed_body)
        ExportErrorBanner.EncryptionFailed -> stringResource(R.string.export_error_encryption_failed_body)
        ExportErrorBanner.WriteFailed -> stringResource(R.string.export_error_write_failed_body)
        ExportErrorBanner.InvalidSchema -> stringResource(R.string.export_error_invalid_schema_body)
        ExportErrorBanner.DatabaseWriteFailed -> stringResource(R.string.export_error_db_write_failed_body)
        ExportErrorBanner.FilePickerUnavailable -> stringResource(R.string.export_error_picker_unavailable_body)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive }
            .testTag("export_error_banner"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_error_dismiss_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.export_dismiss_banner_cd),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun RestoreResultSummaryCard(
    counts: ExportRestoreCounts,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("export_restore_summary_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.export_restore_summary_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = if (counts.includesNotifications) {
                        stringResource(
                            R.string.export_restore_summary_full,
                            pluralStringResource(
                                R.plurals.export_count_notifications,
                                counts.recordsCount,
                                counts.recordsCount,
                            ),
                            pluralStringResource(
                                R.plurals.export_count_reminders,
                                counts.remindersCount,
                                counts.remindersCount,
                            ),
                            pluralStringResource(
                                R.plurals.export_count_groups,
                                counts.groupsCount,
                                counts.groupsCount,
                            ),
                            pluralStringResource(
                                R.plurals.export_count_app_rules,
                                counts.appRulesCount,
                                counts.appRulesCount,
                            ),
                        )
                    } else {
                        stringResource(
                            R.string.export_restore_summary_settings_only,
                            pluralStringResource(
                                R.plurals.export_count_groups,
                                counts.groupsCount,
                                counts.groupsCount,
                            ),
                            pluralStringResource(
                                R.plurals.export_count_app_rules,
                                counts.appRulesCount,
                                counts.appRulesCount,
                            ),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_restore_summary_dismiss_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.export_dismiss_banner_cd),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun PrivacyExplanationCard() {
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
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.export_privacy_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.export_privacy_card_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
