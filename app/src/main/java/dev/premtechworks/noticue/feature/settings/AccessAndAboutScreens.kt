package dev.premtechworks.noticue.feature.settings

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.permissions.NotificationAccessHelper
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.core.ui.AccessStatusPill
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.PrivacyReassuranceLine
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SettingNavigationRow
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.EngineCounts
import dev.premtechworks.noticue.service.EngineDiagnostics
import kotlinx.coroutines.launch

/**
 * Access screen (SPEC.md F-04, F-39, F-42 AC-42.4, DESIGN.md D-19).
 * Includes live Notification Access state, Android 13+ restricted-settings App Info link,
 * battery-optimisation deep link (without programmatic exemption), live engine diagnostics,
 * and onboarding replay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessScreen(
    accessState: NotificationAccessState,
    diagnostics: EngineDiagnostics,
    counts: EngineCounts,
    onReplayOnboarding: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val unavailableMsg = stringResource(R.string.access_settings_unavailable)
    var isBatteryUnrestricted by remember {
        mutableStateOf(NotificationAccessHelper.isIgnoringBatteryOptimizations(context))
    }
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isBatteryUnrestricted = NotificationAccessHelper.isIgnoringBatteryOptimizations(context)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.access_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("navigate_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showInfoSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("access_info_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.access_info_cd),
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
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
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.access_notification_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            AccessStatusPill(state = accessState)
                            Text(
                                text = stringResource(R.string.access_notification_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    if (!NotificationAccessHelper.openNotificationListenerSettings(context)) {
                                        scope.launch { snackbarHostState.showSnackbar(unavailableMsg) }
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("access_open_listener_settings_button"),
                            ) {
                                Text(text = stringResource(R.string.onboarding_open_notification_access))
                            }
                        }
                    }
                }

                if (accessState != NotificationAccessState.GRANTED) {
                    item {
                        RestrictedSettingsGuideCard(
                            onOpenAppInfo = {
                                if (!NotificationAccessHelper.openAppDetailsSettings(context)) {
                                    scope.launch { snackbarHostState.showSnackbar(unavailableMsg) }
                                }
                            },
                        )
                    }
                }

                item {
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.BatteryAlert,
                            title = stringResource(R.string.access_battery_title),
                            description = stringResource(
                                if (isBatteryUnrestricted) {
                                    R.string.access_battery_status_unrestricted
                                } else {
                                    R.string.access_battery_status_optimised
                                }
                            ),
                            onClick = {
                                if (!NotificationAccessHelper.openBatteryOptimizationSettings(context)) {
                                    scope.launch { snackbarHostState.showSnackbar(unavailableMsg) }
                                }
                            },
                            modifier = Modifier.testTag("access_battery_row"),
                        )
                        CardRowDivider()
                        SettingNavigationRow(
                            icon = Icons.Outlined.Replay,
                            title = stringResource(R.string.access_replay_onboarding),
                            description = stringResource(R.string.access_replay_onboarding_desc),
                            onClick = onReplayOnboarding,
                            modifier = Modifier.testTag("access_replay_onboarding_row"),
                        )
                    }
                }
            }
        }
    }

    if (showInfoSheet) {
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NotiCueModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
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
                    text = stringResource(R.string.access_info_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                SectionHeader(text = stringResource(R.string.access_diagnostics_header))
                GroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val listenerLabel = stringResource(
                            if (diagnostics.isListenerConnected) {
                                R.string.debug_listener_connected
                            } else {
                                R.string.debug_listener_disconnected
                            }
                        )
                        Text(
                            text = stringResource(R.string.access_diagnostics_listener, listenerLabel),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(
                                R.string.access_diagnostics_records,
                                counts.total,
                                counts.active,
                                counts.dismissed,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.access_diagnostics_encryption),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                RestrictedSettingsGuideCard(
                    onOpenAppInfo = {
                        showInfoSheet = false
                        if (!NotificationAccessHelper.openAppDetailsSettings(context)) {
                            scope.launch { snackbarHostState.showSnackbar(unavailableMsg) }
                        }
                    },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { showInfoSheet = false },
                        modifier = Modifier.testTag("access_info_dismiss"),
                    ) {
                        Text(text = stringResource(R.string.action_got_it))
                    }
                }
            }
        }
    }
}

@Composable
private fun RestrictedSettingsGuideCard(
    onOpenAppInfo: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_restricted_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.onboarding_restricted_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
                onClick = onOpenAppInfo,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("access_open_app_info_button"),
            ) {
                Text(text = stringResource(R.string.onboarding_open_app_info))
            }
        }
    }
}

/**
 * Offline About screen (SPEC.md F-38, DESIGN.md D-20). No external browser links.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onOpenPrivacyPolicy: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.about_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("navigate_back_button"),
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
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(16.dp))

                GroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${stringResource(R.string.about_version_label)}: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = "${stringResource(R.string.about_licence_label)}: ${stringResource(R.string.about_licence_value)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.no_network_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                SectionHeader(text = stringResource(R.string.settings_section_privacy))
                GroupedCard {
                    SettingNavigationRow(
                        icon = Icons.Outlined.Policy,
                        title = stringResource(R.string.about_privacy_policy),
                        description = stringResource(R.string.about_privacy_policy_desc),
                        onClick = onOpenPrivacyPolicy,
                        modifier = Modifier.testTag("about_privacy_policy_row"),
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.about_independence_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(16.dp))
                PrivacyReassuranceLine()
            }
        }
    }
}

/**
 * Bundled offline privacy policy page (SPEC.md F-38 AC-38.3/38.4, F-42).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.privacy_policy_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("navigate_back_button"),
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
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Text(
                    text = stringResource(R.string.privacy_policy_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(24.dp))
                PrivacyReassuranceLine()
            }
        }
    }
}
