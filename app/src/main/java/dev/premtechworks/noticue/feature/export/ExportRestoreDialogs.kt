package dev.premtechworks.noticue.feature.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.crypto.BackupEnvelopeCrypto
import dev.premtechworks.noticue.core.crypto.PassphraseStrength
import dev.premtechworks.noticue.domain.export.ExportPayloadCodec
import dev.premtechworks.noticue.domain.export.ExportRestoreCounts

/**
 * Passphrase creation dialog for exporting an encrypted backup (DESIGN.md D-13).
 *
 * Passphrase inputs are stored only in `remember` (never `rememberSaveable`) so secrets are never
 * written to Android savedInstanceState Bundles.
 */
@Composable
fun ExportPassphraseDialog(
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    val strength = remember(passphrase) {
        BackupEnvelopeCrypto.evaluatePassphraseStrength(passphrase)
    }
    val meetsMinLength = passphrase.length >= BackupEnvelopeCrypto.MIN_PASSPHRASE_LENGTH
    val matchesConfirm = confirmPassphrase.isNotEmpty() && passphrase == confirmPassphrase
    val showMismatch = confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val canSubmit = meetsMinLength && matchesConfirm

    val submit: () -> Unit = {
        if (canSubmit) {
            onConfirm(passphrase.toCharArray())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
            )
        },
        title = {
            Text(text = stringResource(R.string.export_dialog_create_title))
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.export_dialog_passphrase_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.export_field_passphrase)) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPassphrase = !showPassphrase },
                            modifier = Modifier.testTag("export_passphrase_visibility_button"),
                        ) {
                            Icon(
                                imageVector = if (showPassphrase) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = stringResource(
                                    if (showPassphrase) {
                                        R.string.export_hide_passphrase_cd
                                    } else {
                                        R.string.export_show_passphrase_cd
                                    },
                                ),
                            )
                        }
                    },
                    isError = passphrase.isNotEmpty() && !meetsMinLength,
                    supportingText = {
                        PassphraseStrengthRow(
                            passphraseLength = passphrase.length,
                            strength = strength,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_passphrase_input"),
                )

                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = { confirmPassphrase = it },
                    label = { Text(stringResource(R.string.export_field_confirm_passphrase)) },
                    singleLine = true,
                    visualTransformation = if (showConfirm) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        IconButton(
                            onClick = { showConfirm = !showConfirm },
                            modifier = Modifier.testTag("export_confirm_visibility_button"),
                        ) {
                            Icon(
                                imageVector = if (showConfirm) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = stringResource(
                                    if (showConfirm) {
                                        R.string.export_hide_confirm_passphrase_cd
                                    } else {
                                        R.string.export_show_confirm_passphrase_cd
                                    },
                                ),
                            )
                        }
                    },
                    isError = showMismatch,
                    supportingText = if (showMismatch) {
                        {
                            Text(
                                text = stringResource(R.string.export_error_passphrase_mismatch),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_confirm_passphrase_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = submit,
                enabled = canSubmit,
                modifier = Modifier.testTag("export_passphrase_continue_button"),
            ) {
                Text(stringResource(R.string.export_dialog_choose_location))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_passphrase_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun PassphraseStrengthRow(
    passphraseLength: Int,
    strength: PassphraseStrength,
) {
    if (passphraseLength == 0) {
        Text(
            text = stringResource(R.string.export_passphrase_min_chars),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val (progress, labelRes, color) = when (strength) {
        PassphraseStrength.TOO_SHORT -> Triple(
            0.25f,
            R.string.export_strength_too_short,
            MaterialTheme.colorScheme.error,
        )
        PassphraseStrength.FAIR -> Triple(
            0.5f,
            R.string.export_strength_fair,
            MaterialTheme.colorScheme.tertiary,
        )
        PassphraseStrength.GOOD -> Triple(
            0.75f,
            R.string.export_strength_good,
            MaterialTheme.colorScheme.primary,
        )
        PassphraseStrength.STRONG -> Triple(
            1f,
            R.string.export_strength_strong,
            MaterialTheme.colorScheme.primary,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

/**
 * Passphrase unlock dialog for restoring an encrypted backup (SPEC.md AC-37.3; DESIGN.md D-13).
 * Stays open with an inline error when the passphrase is wrong.
 */
@Composable
fun ImportPassphraseDialog(
    wrongPassphraseError: Boolean,
    isDecrypting: Boolean,
    onPassphraseEdited: () -> Unit,
    onUnlock: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }

    val canUnlock = !isDecrypting && passphrase.isNotEmpty()
    val submit: () -> Unit = {
        if (canUnlock) {
            onUnlock(passphrase.toCharArray())
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isDecrypting) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
            )
        },
        title = {
            Text(text = stringResource(R.string.export_dialog_unlock_title))
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.export_dialog_unlock_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        if (wrongPassphraseError) onPassphraseEdited()
                    },
                    enabled = !isDecrypting,
                    label = { Text(stringResource(R.string.export_field_passphrase)) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPassphrase = !showPassphrase },
                            enabled = !isDecrypting,
                            modifier = Modifier.testTag("import_passphrase_visibility_button"),
                        ) {
                            Icon(
                                imageVector = if (showPassphrase) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = stringResource(
                                    if (showPassphrase) {
                                        R.string.export_hide_passphrase_cd
                                    } else {
                                        R.string.export_show_passphrase_cd
                                    },
                                ),
                            )
                        }
                    },
                    isError = wrongPassphraseError,
                    supportingText = if (wrongPassphraseError) {
                        {
                            Text(
                                text = stringResource(R.string.export_error_wrong_passphrase),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_passphrase_input"),
                )

                if (isDecrypting) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = stringResource(R.string.export_work_decrypting),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = submit,
                enabled = canUnlock,
                modifier = Modifier.testTag("import_unlock_button"),
            ) {
                Text(stringResource(R.string.export_dialog_unlock_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDecrypting,
                modifier = Modifier.testTag("import_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Confirmation dialog shown after successful decryption and schema validation so the user can
 * review exact backup counts before replacing local data (DESIGN.md D-13; SPEC.md AC-37.1, AC-37.2).
 */
@Composable
fun RestoreConfirmationDialog(
    counts: ExportRestoreCounts,
    isApplying: Boolean,
    onConfirmRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val exportedAtText = remember(counts.exportedAtMillis) {
        ExportPayloadCodec.formatExportTimestamp(counts.exportedAtMillis)
    }

    AlertDialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.Restore,
                contentDescription = null,
            )
        },
        title = {
            Text(text = stringResource(R.string.export_confirm_title))
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.export_confirm_exported_at, exportedAtText),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RestoreCountRow(
                            label = stringResource(R.string.export_category_notifications),
                            value = if (counts.includesNotifications) {
                                pluralStringResource(
                                    R.plurals.export_count_notifications,
                                    counts.recordsCount,
                                    counts.recordsCount,
                                )
                            } else {
                                stringResource(R.string.export_category_not_included_kept)
                            },
                        )
                        RestoreCountRow(
                            label = stringResource(R.string.export_category_reminders),
                            value = if (counts.includesNotifications) {
                                pluralStringResource(
                                    R.plurals.export_count_reminders,
                                    counts.remindersCount,
                                    counts.remindersCount,
                                )
                            } else {
                                stringResource(R.string.export_category_not_included_kept)
                            },
                        )
                        RestoreCountRow(
                            label = stringResource(R.string.export_category_groups),
                            value = pluralStringResource(
                                R.plurals.export_count_groups,
                                counts.groupsCount,
                                counts.groupsCount,
                            ),
                        )
                        RestoreCountRow(
                            label = stringResource(R.string.export_category_app_rules),
                            value = pluralStringResource(
                                R.plurals.export_count_app_rules,
                                counts.appRulesCount,
                                counts.appRulesCount,
                            ),
                        )
                        RestoreCountRow(
                            label = stringResource(R.string.export_category_settings),
                            value = stringResource(R.string.export_category_settings_included),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = stringResource(
                            if (counts.includesNotifications) {
                                R.string.export_confirm_warning_full
                            } else {
                                R.string.export_confirm_warning_settings_only
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (isApplying) {
                    Spacer(modifier = Modifier.height(2.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = stringResource(R.string.export_work_restoring),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmRestore,
                enabled = !isApplying,
                modifier = Modifier.testTag("export_confirm_restore_button"),
            ) {
                Text(stringResource(R.string.export_confirm_restore_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isApplying,
                modifier = Modifier.testTag("export_confirm_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun RestoreCountRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
