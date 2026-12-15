package dev.premtechworks.noticue.feature.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.security.AppLockCapability
import dev.premtechworks.noticue.core.security.AppLockManager
import dev.premtechworks.noticue.core.security.AuthPromptOutcome
import dev.premtechworks.noticue.core.ui.PrivacyReassuranceLine

/**
 * Full-screen lock gate shown on cold start and after 60 s in background when App lock is enabled
 * (SPEC.md F-36 AC-36.1..AC-36.5, PR-08; DESIGN.md D-19a).
 *
 * Composed exclusively (without the NavHost underneath) so focus and screen readers remain confined
 * to the lock gate. Pressing Back exits the app instead of bypassing the lock.
 */
@Composable
fun LockGateScreen(
    activity: FragmentActivity,
    onUnlocked: () -> Unit,
    onExitApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val capability = remember(context) { AppLockManager.checkCapability(context) }

    var isAuthenticating by remember { mutableStateOf(false) }
    var failureCount by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val promptTitle = stringResource(R.string.lock_gate_prompt_title)
    val promptSubtitle = stringResource(R.string.lock_gate_prompt_subtitle)
    val cancelledMessage = stringResource(R.string.lock_gate_error_cancelled)
    val failedMessage = stringResource(R.string.lock_gate_error_failed)
    val noCredentialMessage = stringResource(R.string.lock_gate_no_credential)

    // Back exits the app rather than bypassing the lock gate (DESIGN.md D-19a).
    BackHandler(onBack = onExitApp)

    fun launchAuth(preferDeviceCredentialOnly: Boolean) {
        if (isAuthenticating) return
        if (capability == AppLockCapability.NONE_ENROLLED) {
            errorMessage = noCredentialMessage
            return
        }
        isAuthenticating = true
        errorMessage = null
        AppLockManager.authenticate(
            activity = activity,
            title = promptTitle,
            subtitle = promptSubtitle,
            preferDeviceCredentialOnly = preferDeviceCredentialOnly,
            onResult = { outcome ->
                isAuthenticating = false
                when (outcome) {
                    AuthPromptOutcome.Succeeded -> onUnlocked()
                    AuthPromptOutcome.Cancelled -> {
                        failureCount += 1
                        errorMessage = cancelledMessage
                    }
                    is AuthPromptOutcome.Failed -> {
                        failureCount += 1
                        errorMessage = outcome.message ?: failedMessage
                    }
                }
            },
        )
    }

    // Trigger prompt once when the lock gate appears; retries are strictly user-initiated (D-19a).
    LaunchedEffect(Unit) {
        if (capability != AppLockCapability.NONE_ENROLLED) {
            launchAuth(preferDeviceCredentialOnly = capability == AppLockCapability.DEVICE_CREDENTIAL_ONLY)
        } else {
            errorMessage = noCredentialMessage
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("lock_gate_screen"),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(80.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.lock_gate_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.lock_gate_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("lock_gate_error_text"),
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                if (capability == AppLockCapability.NONE_ENROLLED) {
                    Button(
                        onClick = { AppLockManager.openDeviceSecuritySettings(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("lock_gate_open_security_button"),
                    ) {
                        Text(text = stringResource(R.string.app_lock_open_security_settings))
                    }
                } else {
                    Button(
                        onClick = {
                            launchAuth(
                                preferDeviceCredentialOnly = capability == AppLockCapability.DEVICE_CREDENTIAL_ONLY,
                            )
                        },
                        enabled = !isAuthenticating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("lock_gate_unlock_button"),
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(text = stringResource(R.string.lock_gate_unlock))
                    }

                    // Show "Use device PIN" fallback when biometrics unavailable or after 2 failures (D-19a).
                    if (capability == AppLockCapability.DEVICE_CREDENTIAL_ONLY || failureCount >= 2) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = { launchAuth(preferDeviceCredentialOnly = true) },
                            enabled = !isAuthenticating,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("lock_gate_use_pin_button"),
                        ) {
                            Text(text = stringResource(R.string.lock_gate_use_pin))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
                PrivacyReassuranceLine()
            }
        }
    }
}
