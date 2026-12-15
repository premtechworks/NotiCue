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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.security.AppLockCapability
import dev.premtechworks.noticue.core.security.AppLockManager
import dev.premtechworks.noticue.core.security.AuthPromptOutcome
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import kotlinx.coroutines.launch

/**
 * App lock configuration screen (SPEC.md F-36 AC-36.1..AC-36.6, PR-08; DESIGN.md D-09, D-19a).
 *
 * - Explains device capability (biometrics+PIN, device-credential-only, or no lock enrolled).
 * - Requires successful authentication before turning App lock OFF (AC-36.6) and verifies
 *   authentication before turning ON so users cannot accidentally lock themselves out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLockScreen(
    appLockEnabled: Boolean,
    onSetAppLockEnabled: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var capability by remember { mutableStateOf(AppLockManager.checkCapability(context)) }
    var isAuthenticating by remember { mutableStateOf(false) }
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }

    // Re-check device lock enrolment whenever user returns from system Security settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        capability = AppLockManager.checkCapability(context)
    }

    val enablePromptTitle = stringResource(R.string.app_lock_prompt_enable_title)
    val enablePromptSubtitle = stringResource(R.string.app_lock_prompt_enable_subtitle)
    val disablePromptTitle = stringResource(R.string.app_lock_prompt_disable_title)
    val disablePromptSubtitle = stringResource(R.string.app_lock_prompt_disable_subtitle)
    val enabledMsg = stringResource(R.string.app_lock_snackbar_enabled)
    val disabledMsg = stringResource(R.string.app_lock_snackbar_disabled)
    val cancelledMsg = stringResource(R.string.app_lock_snackbar_cancelled)
    val failedMsg = stringResource(R.string.app_lock_snackbar_failed)
    val securityUnavailableMsg = stringResource(R.string.app_lock_security_unavailable)

    fun requestToggle(targetEnabled: Boolean) {
        if (isAuthenticating || activity == null) return
        if (targetEnabled && capability == AppLockCapability.NONE_ENROLLED) return

        // Turning OFF must require successful authentication first (SPEC.md F-36 AC-36.6).
        // Turning ON also verifies the device credential works (AC-36.4).
        isAuthenticating = true
        AppLockManager.authenticate(
            activity = activity,
            title = if (targetEnabled) enablePromptTitle else disablePromptTitle,
            subtitle = if (targetEnabled) enablePromptSubtitle else disablePromptSubtitle,
            preferDeviceCredentialOnly = capability == AppLockCapability.DEVICE_CREDENTIAL_ONLY,
            onResult = { outcome ->
                isAuthenticating = false
                when (outcome) {
                    AuthPromptOutcome.Succeeded -> {
                        onSetAppLockEnabled(targetEnabled)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = if (targetEnabled) enabledMsg else disabledMsg,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                    AuthPromptOutcome.Cancelled -> {
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = cancelledMsg,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                    is AuthPromptOutcome.Failed -> {
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = outcome.message ?: failedMsg,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.app_lock_title)) },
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
                            .testTag("app_lock_info_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.app_lock_info_cd),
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
                    CapabilityBannerCard(
                        capability = capability,
                        onOpenSecuritySettings = {
                            if (!AppLockManager.openDeviceSecuritySettings(context)) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = securityUnavailableMsg,
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }
                        },
                    )
                }

                item {
                    GroupedCard {
                        SwitchSettingRow(
                            icon = Icons.Outlined.Lock,
                            title = stringResource(R.string.app_lock_toggle_title),
                            description = stringResource(R.string.app_lock_toggle_desc),
                            checked = appLockEnabled,
                            enabled = !isAuthenticating &&
                                (capability != AppLockCapability.NONE_ENROLLED || appLockEnabled),
                            onCheckedChange = { requestToggle(it) },
                            modifier = Modifier.testTag("app_lock_master_switch"),
                        )
                    }
                }

                if (appLockEnabled) {
                    item {
                        OutlinedButton(
                            onClick = onLockNow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("app_lock_now_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.app_lock_test_now))
                        }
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
                    text = stringResource(R.string.app_lock_behaviour_header),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                GroupedCard {
                    BehaviourInfoRow(
                        icon = Icons.Outlined.Timer,
                        text = stringResource(R.string.app_lock_behaviour_timeout),
                    )
                    CardRowDivider()
                    BehaviourInfoRow(
                        icon = Icons.Outlined.VisibilityOff,
                        text = stringResource(R.string.app_lock_behaviour_recents),
                    )
                    CardRowDivider()
                    BehaviourInfoRow(
                        icon = Icons.Outlined.Shield,
                        text = stringResource(R.string.app_lock_behaviour_encryption),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { showInfoSheet = false },
                        modifier = Modifier.testTag("app_lock_info_dismiss"),
                    ) {
                        Text(text = stringResource(R.string.action_got_it))
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityBannerCard(
    capability: AppLockCapability,
    onOpenSecuritySettings: () -> Unit,
) {
    val containerColor = when (capability) {
        AppLockCapability.BIOMETRIC_AND_CREDENTIAL -> MaterialTheme.colorScheme.secondaryContainer
        AppLockCapability.DEVICE_CREDENTIAL_ONLY -> MaterialTheme.colorScheme.surfaceContainerHigh
        AppLockCapability.NONE_ENROLLED -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (capability) {
        AppLockCapability.BIOMETRIC_AND_CREDENTIAL -> MaterialTheme.colorScheme.onSecondaryContainer
        AppLockCapability.DEVICE_CREDENTIAL_ONLY -> MaterialTheme.colorScheme.onSurface
        AppLockCapability.NONE_ENROLLED -> MaterialTheme.colorScheme.onErrorContainer
    }
    val icon = when (capability) {
        AppLockCapability.BIOMETRIC_AND_CREDENTIAL -> Icons.Outlined.Fingerprint
        AppLockCapability.DEVICE_CREDENTIAL_ONLY -> Icons.Outlined.PhonelinkLock
        AppLockCapability.NONE_ENROLLED -> Icons.Outlined.WarningAmber
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        border = NotiCueTheme.surfaceTokens.cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        if (capability == AppLockCapability.NONE_ENROLLED) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.app_lock_status_none_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.app_lock_status_none_body),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenSecuritySettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("app_lock_open_security_settings_button"),
                ) {
                    Text(text = stringResource(R.string.app_lock_open_security_settings))
                }
            }
        } else {
            val compactTextRes = if (capability == AppLockCapability.BIOMETRIC_AND_CREDENTIAL) {
                R.string.app_lock_status_biometric_compact
            } else {
                R.string.app_lock_status_credential_compact
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(compactTextRes),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BehaviourInfoRow(
    icon: ImageVector,
    text: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
