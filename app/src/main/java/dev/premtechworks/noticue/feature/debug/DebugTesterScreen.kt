package dev.premtechworks.noticue.feature.debug

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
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
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.permissions.NotificationAccessHelper
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.core.ui.AccessStatusPill
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.domain.model.EngineCounts
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.service.EngineDiagnostics
import kotlinx.coroutines.launch

/**
 * Debug-only engine verification screen (Stage 2).
 * Posts synthetic test notifications on a dedicated debug channel and displays live Room
 * decrypted records + engine diagnostics so capture and AES-GCM storage can be tested in an emulator.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DebugTesterScreen(
    accessState: NotificationAccessState,
    captureEnabled: Boolean,
    diagnostics: EngineDiagnostics,
    counts: EngineCounts,
    recentRecords: List<NotificationItem>,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var hasPostPermission by remember {
        mutableStateOf(DebugNotificationPoster.hasPostNotificationPermission(context))
    }
    var customTitle by rememberSaveable { mutableStateOf("") }
    var customBody by rememberSaveable { mutableStateOf("") }

    val deniedMsg = stringResource(R.string.debug_post_perm_denied)
    val postedMsg = stringResource(R.string.debug_posted_feedback)
    val clearedMsg = stringResource(R.string.debug_cleared_feedback)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPostPermission = granted
        if (!granted) {
            scope.launch { snackbarHostState.showSnackbar(deniedMsg) }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPostPermission = DebugNotificationPoster.hasPostNotificationPermission(context)
    }

    fun triggerPost(action: () -> Boolean) {
        if (!hasPostPermission) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }
        if (action()) {
            scope.launch { snackbarHostState.showSnackbar(postedMsg) }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.debug_tester_title)) },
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.debug_tester_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                item {
                    SectionHeader(text = stringResource(R.string.debug_status_section))
                    GroupedCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AccessStatusPill(state = accessState)
                            if (accessState != NotificationAccessState.GRANTED) {
                                Button(
                                    onClick = {
                                        NotificationAccessHelper.openNotificationListenerSettings(context)
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("debug_open_listener_settings"),
                                ) {
                                    Text(text = stringResource(R.string.onboarding_open_notification_access))
                                }
                            }
                            Text(
                                text = stringResource(
                                    if (diagnostics.isListenerConnected) {
                                        R.string.debug_listener_connected
                                    } else {
                                        R.string.debug_listener_disconnected
                                    }
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (diagnostics.isListenerConnected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = stringResource(
                                    if (captureEnabled) R.string.debug_capture_active else R.string.debug_capture_paused
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.debug_counts_summary,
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
                            if (diagnostics.droppedEvents > 0) {
                                Text(
                                    text = stringResource(R.string.debug_dropped_events, diagnostics.droppedEvents),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                if (!hasPostPermission) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.debug_post_perm_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = stringResource(R.string.debug_post_perm_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Button(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("debug_request_post_perm_button"),
                                ) {
                                    Text(text = stringResource(R.string.debug_post_perm_button))
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.debug_presets_section))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postStandard(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_standard_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_standard))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postOrUpdateSameKey(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_update_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_update))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postStacked(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_stacked_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_stacked))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postPromotional(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_promo_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_promo))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postGroupChat(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_group_chat_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_group_chat))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postOtp(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_otp_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_otp))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postPayment(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_payment_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_payment))
                        }
                        FilledTonalButton(
                            onClick = { triggerPost { DebugNotificationPoster.postOngoing(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_ongoing_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_ongoing))
                        }
                        OutlinedButton(
                            onClick = { triggerPost { DebugNotificationPoster.postEmptyText(context) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_post_empty_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_empty))
                        }
                        OutlinedButton(
                            onClick = {
                                DebugNotificationPoster.cancelAllDebugNotifications(context)
                                scope.launch { snackbarHostState.showSnackbar(clearedMsg) }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("debug_clear_shade_button"),
                        ) {
                            Text(text = stringResource(R.string.debug_btn_clear_shade))
                        }
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.debug_custom_section))
                    GroupedCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = customTitle,
                                onValueChange = { customTitle = it },
                                label = { Text(stringResource(R.string.debug_custom_title_label)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("debug_custom_title_input"),
                            )
                            OutlinedTextField(
                                value = customBody,
                                onValueChange = { customBody = it },
                                label = { Text(stringResource(R.string.debug_custom_body_label)) },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("debug_custom_body_input"),
                            )
                            Button(
                                onClick = {
                                    triggerPost {
                                        DebugNotificationPoster.postCustom(
                                            context = context,
                                            title = customTitle,
                                            body = customBody,
                                        )
                                    }
                                },
                                enabled = customTitle.isNotBlank() || customBody.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("debug_post_custom_button"),
                            ) {
                                Text(text = stringResource(R.string.debug_custom_send))
                            }
                        }
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.debug_recent_section))
                }

                if (recentRecords.isEmpty()) {
                    item {
                        GroupedCard {
                            Text(
                                text = stringResource(R.string.debug_recent_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(items = recentRecords, key = { it.id }) { item ->
                        DebugCapturedRow(item = item)
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun DebugCapturedRow(item: NotificationItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "#${item.id} · ${item.appLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    val stackSuffix = item.stackCount?.let { " · count=$it" } ?: ""
                    val ongoingSuffix = if (!item.isClearable) " · ongoing" else ""
                    Text(
                        text = "${item.status.name}$stackSuffix$ongoingSuffix",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (!item.title.isNullOrBlank()) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (!item.body.isNullOrBlank()) {
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                )
            }
        }
    }
}
