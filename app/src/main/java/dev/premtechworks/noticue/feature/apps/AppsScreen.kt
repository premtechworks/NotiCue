package dev.premtechworks.noticue.feature.apps

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueErrorState
import dev.premtechworks.noticue.core.ui.NotificationSkeletonList
import dev.premtechworks.noticue.domain.apps.AppDirectoryEntry
import kotlinx.coroutines.launch

/**
 * Apps directory screen (SPEC.md F-34, AC-34.1..AC-34.5, PR-13; DESIGN.md D-17).
 *
 * Lists every app that has produced at least one stored notification, sorted by locale collation,
 * with total count at top, monospace copyable package name (long-press row to copy), per-app
 * notification count, and a trailing action to open that app's system notification settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    viewModel: AppsViewModel,
    accessState: NotificationAccessState,
    onOpenAccess: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val onCopyPackageName: (AppDirectoryEntry) -> Unit = remember(context, haptics, snackbarHostState, scope) {
        { entry ->
            val copied = copyPackageNameToClipboard(context, entry.packageName)
            if (copied) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.apps_snackbar_copied_package, entry.packageName),
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    val onOpenAppSettings: (AppDirectoryEntry) -> Unit = remember(context, snackbarHostState, scope) {
        { entry ->
            val opened = openSystemNotificationSettings(context, entry.packageName)
            if (!opened) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.apps_open_settings_failed, entry.appLabel),
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.settings_apps)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("apps_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.setSearchActive(!viewModel.isSearchActive) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("apps_search_toggle"),
                    ) {
                        Icon(
                            imageVector = if (viewModel.isSearchActive) Icons.Outlined.Close else Icons.Outlined.Search,
                            contentDescription = stringResource(
                                if (viewModel.isSearchActive) R.string.search_clear_cd else R.string.apps_search_cd,
                            ),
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
                if (viewModel.isSearchActive) {
                    OutlinedTextField(
                        value = viewModel.searchQuery,
                        onValueChange = viewModel::onSearchQueryChange,
                        placeholder = { Text(text = stringResource(R.string.apps_search_placeholder)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Outlined.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (viewModel.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = viewModel::clearSearch,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("apps_search_clear"),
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
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("apps_search_input"),
                    )
                }

                when (val state = uiState.contentState) {
                    AppsContentState.Loading -> {
                        NotificationSkeletonList(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("apps_loading_list"),
                        )
                    }

                    AppsContentState.Error -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            NotiCueErrorState(
                                errorCode = "APPS_LOAD",
                                onRetry = viewModel::retry,
                                modifier = Modifier.testTag("apps_error_state"),
                            )
                        }
                    }

                    is AppsContentState.Loaded -> {
                        val isAccessGranted = accessState == NotificationAccessState.GRANTED
                        if (state.totalCount == 0) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                NotiCueEmptyState(
                                    icon = Icons.Outlined.Apps,
                                    title = stringResource(R.string.apps_empty_title),
                                    body = if (isAccessGranted) {
                                        stringResource(R.string.apps_empty_body)
                                    } else {
                                        stringResource(R.string.apps_empty_body_no_access)
                                    },
                                    primaryActionLabel = if (isAccessGranted) {
                                        null
                                    } else {
                                        stringResource(R.string.apps_empty_access_action)
                                    },
                                    onPrimaryAction = if (isAccessGranted) null else onOpenAccess,
                                    primaryActionTestTag = "apps_empty_access_button",
                                    modifier = Modifier.testTag("apps_empty_state"),
                                )
                            }
                        } else if (state.visibleApps.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                NotiCueEmptyState(
                                    icon = Icons.Outlined.SearchOff,
                                    title = stringResource(R.string.apps_search_empty_title),
                                    body = stringResource(R.string.apps_search_empty_body, uiState.searchQuery.trim()),
                                    primaryActionLabel = stringResource(R.string.apps_search_clear_action),
                                    onPrimaryAction = viewModel::clearSearch,
                                    primaryActionTestTag = "apps_search_clear_empty_button",
                                    modifier = Modifier.testTag("apps_search_empty_state"),
                                )
                            }
                        } else {
                            val isFiltered = uiState.searchQuery.isNotBlank()
                            AppsDirectoryHeader(
                                visibleCount = state.visibleApps.size,
                                totalCount = state.totalCount,
                                isFiltered = isFiltered,
                            )

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("apps_directory_list"),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = 32.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(
                                    items = state.visibleApps,
                                    key = { it.packageName },
                                ) { entry ->
                                    AppDirectoryRow(
                                        entry = entry,
                                        onCopyPackageName = { onCopyPackageName(entry) },
                                        onOpenSettings = { onOpenAppSettings(entry) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppsDirectoryHeader(
    visibleCount: Int,
    totalCount: Int,
    isFiltered: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text(
            text = if (isFiltered) {
                stringResource(R.string.apps_filtered_count, visibleCount, totalCount)
            } else {
                pluralStringResource(R.plurals.apps_total_count, totalCount, totalCount)
            },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .semantics { heading() }
                .testTag("apps_total_count"),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.apps_copy_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppDirectoryRow(
    entry: AppDirectoryEntry,
    onCopyPackageName: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val countCd = pluralStringResource(
        R.plurals.apps_row_count_cd,
        entry.notificationCount,
        entry.notificationCount,
    )
    val rowDescription = stringResource(
        R.string.apps_row_cd,
        entry.appLabel,
        entry.packageName,
        countCd,
    )
    val copyActionLabel = stringResource(R.string.apps_copy_package_action)
    val openSettingsCd = stringResource(R.string.apps_open_settings_cd, entry.appLabel)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("apps_row_${entry.packageName}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Long-pressing the row info copies the package name; tapping does nothing (D-17, AC-34.5).
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = onCopyPackageName,
                        onLongClickLabel = copyActionLabel,
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = rowDescription
                        customActions = listOf(
                            CustomAccessibilityAction(label = copyActionLabel) {
                                onCopyPackageName()
                                true
                            },
                        )
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconAvatar(
                    packageName = entry.packageName,
                    appLabel = entry.appLabel,
                    size = 40.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = entry.appLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                text = entry.notificationCount.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.packageName,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("apps_settings_button_${entry.packageName}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = openSettingsCd,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

private fun copyPackageNameToClipboard(context: Context, packageName: String): Boolean {
    return try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("package_name", packageName))
        true
    } catch (_: Exception) {
        false
    }
}

/**
 * Opens Android's system notification settings for [packageName] (SPEC.md F-34 AC-34.3, AC-34.4).
 * Keeps the settings activity in the current task when launched from an [Activity] so system Back
 * returns cleanly to NotiCue. Never throws; returns false if no handler can be opened.
 */
private fun openSystemNotificationSettings(context: Context, packageName: String): Boolean {
    return try {
        val activity = context.findActivity()
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            if (activity == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        (activity ?: context).startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
