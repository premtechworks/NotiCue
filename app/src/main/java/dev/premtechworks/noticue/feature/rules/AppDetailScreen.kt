package dev.premtechworks.noticue.feature.rules

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.data.repository.RepositoryLoadState
import dev.premtechworks.noticue.domain.model.AppProfileItem
import kotlinx.coroutines.launch

/**
 * Unified App Detail screen opened from App Management (SPEC.md F-21, F-34; DESIGN.md D-10, D-17).
 *
 * Combines NotiCue's live per-app suppression rule ("Bypass suppression") with direct shortcuts
 * to Android's native system notification settings and notification channels/categories.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    packageName: String,
    initialAppLabel: String,
    repository: NotificationRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPackageSuppressed: (String) -> Unit = {},
    onPackageAllowed: (String) -> Unit = {},
) {
    val profilesState by repository.appProfilesState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val persistedProfile = remember(profilesState, packageName) {
        (profilesState as? RepositoryLoadState.Ready)?.data?.firstOrNull {
            it.packageName == packageName
        }
    }

    val resolvedApp = remember(persistedProfile, packageName, initialAppLabel) {
        persistedProfile ?: AppProfileItem(
            packageName = packageName,
            label = initialAppLabel.ifBlank { packageName },
            isSuppressed = false,
            isContent = false,
            derivedCategory = "Other",
            firstSeenAt = 0L,
            lastSeenAt = 0L,
        )
    }

    val isBypassEnabled = !resolvedApp.isSuppressed
    val unavailableMessage = stringResource(R.string.app_detail_settings_unavailable, resolvedApp.label)
    val updateFailedMessage = stringResource(R.string.error_load_title)
    val bypassTitle = stringResource(R.string.app_detail_bypass_title)
    val bypassDesc = stringResource(R.string.app_detail_bypass_desc)

    val handleOpenSystemSettings: () -> Unit = {
        val opened = openAppNotificationSettings(context, resolvedApp.packageName)
        if (!opened) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = unavailableMessage,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = resolvedApp.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("app_detail_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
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
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                // Centered App Identity Header
                AppIconAvatar(
                    packageName = resolvedApp.packageName,
                    appLabel = resolvedApp.label,
                    size = 72.dp,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = resolvedApp.label,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.app_detail_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(28.dp))

                // Section 1: NOTICUE SETTINGS
                GroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp, bottom = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.app_detail_section_noticue).uppercase(),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .toggleable(
                                    value = isBypassEnabled,
                                    role = Role.Switch,
                                    onValueChange = { bypass ->
                                        scope.launch {
                                            runCatching {
                                                repository.upsertAppSuppressed(resolvedApp, !bypass)
                                            }.onSuccess {
                                                if (!bypass) {
                                                    onPackageSuppressed(resolvedApp.packageName)
                                                } else {
                                                    onPackageAllowed(resolvedApp.packageName)
                                                }
                                            }.onFailure {
                                                snackbarHostState.showSnackbar(
                                                    message = updateFailedMessage,
                                                    duration = SnackbarDuration.Short,
                                                )
                                            }
                                        }
                                    },
                                )
                                .semantics {
                                    contentDescription = "$bypassTitle, $bypassDesc"
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("app_detail_bypass_switch"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bypassTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = bypassDesc,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Switch(
                                checked = isBypassEnabled,
                                onCheckedChange = null,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Section 2: ANDROID SETTINGS
                GroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp, bottom = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.app_detail_section_android).uppercase(),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        AndroidSettingsActionRow(
                            leadingIcon = Icons.Outlined.NotificationsNone,
                            title = stringResource(R.string.app_detail_system_notifications_title),
                            description = stringResource(R.string.app_detail_system_notifications_desc),
                            trailingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                            onClick = handleOpenSystemSettings,
                            modifier = Modifier.testTag("app_detail_system_notifications_row"),
                        )
                        CardRowDivider()
                        AndroidSettingsActionRow(
                            leadingIcon = Icons.Outlined.Tune,
                            title = stringResource(R.string.app_detail_categories_title),
                            description = stringResource(R.string.app_detail_categories_desc),
                            trailingIcon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            onClick = handleOpenSystemSettings,
                            modifier = Modifier.testTag("app_detail_categories_row"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun AndroidSettingsActionRow(
    leadingIcon: ImageVector,
    title: String,
    description: String,
    trailingIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Launches Android's native notification settings (including channels/categories) for [packageName],
 * falling back to App Details settings if unavailable. Keeps the settings screen in-task when
 * started from an [Activity] so system Back returns cleanly to NotiCue.
 */
private fun openAppNotificationSettings(context: Context, packageName: String): Boolean {
    val activity = context.findActivity()
    val notificationIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        if (activity == null) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    if (runCatching { (activity ?: context).startActivity(notificationIntent) }.isSuccess) {
        return true
    }
    val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
        if (activity == null) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching { (activity ?: context).startActivity(detailsIntent) }.isSuccess
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
