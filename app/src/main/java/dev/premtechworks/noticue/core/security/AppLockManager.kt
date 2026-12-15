package dev.premtechworks.noticue.core.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Device authentication capability for NotiCue's optional App Lock (SPEC.md F-36 AC-36.4).
 */
enum class AppLockCapability {
    /** Biometrics enrolled and device credential fallback available. */
    BIOMETRIC_AND_CREDENTIAL,

    /** No biometric enrolled, but device PIN/pattern/password is set (AC-36.4). */
    DEVICE_CREDENTIAL_ONLY,

    /** No biometric or device screen lock configured on this device. */
    NONE_ENROLLED,
}

sealed interface AuthPromptOutcome {
    data object Succeeded : AuthPromptOutcome
    data object Cancelled : AuthPromptOutcome
    data class Failed(val message: String?) : AuthPromptOutcome
}

/**
 * Thin wrapper around Jetpack BiometricPrompt and BiometricManager (SPEC.md F-36; DESIGN.md D-19a).
 * Uses platform authentication UI only; never stores or logs biometric data or credentials.
 */
object AppLockManager {

    fun checkCapability(context: Context): AppLockCapability {
        val biometricManager = BiometricManager.from(context)
        val biometricStatus = biometricManager.canAuthenticate(Authenticators.BIOMETRIC_WEAK)
        if (biometricStatus == BiometricManager.BIOMETRIC_SUCCESS) {
            return AppLockCapability.BIOMETRIC_AND_CREDENTIAL
        }

        val combinedStatus = biometricManager.canAuthenticate(
            Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL,
        )
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = keyguardManager?.isDeviceSecure == true

        return if (combinedStatus == BiometricManager.BIOMETRIC_SUCCESS || isDeviceSecure) {
            AppLockCapability.DEVICE_CREDENTIAL_ONLY
        } else {
            AppLockCapability.NONE_ENROLLED
        }
    }

    /**
     * Launches the platform BiometricPrompt with device-credential fallback.
     * On API 30+, [preferDeviceCredentialOnly] can invoke PIN/pattern/password directly.
     */
    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        preferDeviceCredentialOnly: Boolean = false,
        onResult: (AuthPromptOutcome) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onResult(AuthPromptOutcome.Succeeded)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                if (cancelled) {
                    onResult(AuthPromptOutcome.Cancelled)
                } else {
                    onResult(AuthPromptOutcome.Failed(errString.toString().takeIf { it.isNotBlank() }))
                }
            }

            override fun onAuthenticationFailed() {
                // Platform dialog remains visible for another attempt; do not close the gate.
            }
        }

        val allowedAuthenticators = if (
            preferDeviceCredentialOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            Authenticators.DEVICE_CREDENTIAL
        } else {
            Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(allowedAuthenticators)
            .build()

        runCatching {
            BiometricPrompt(activity, executor, callback).authenticate(promptInfo)
        }.onFailure {
            onResult(AuthPromptOutcome.Failed(null))
        }
    }

    fun openDeviceSecuritySettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
