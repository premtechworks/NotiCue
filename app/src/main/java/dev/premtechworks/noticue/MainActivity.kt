package dev.premtechworks.noticue

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.feature.lock.LockGateScreen
import dev.premtechworks.noticue.feature.settings.AppStateViewModel
import dev.premtechworks.noticue.navigation.NotiCueNavShell
import dev.premtechworks.noticue.worker.ReminderNotificationPoster
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Single Activity host for NotiCue (FragmentActivity required for Jetpack BiometricPrompt).
 * Enforces edge-to-edge drawing (F-40), dynamic dark/light system bars (F-35),
 * adaptive WindowSizeClass navigation (D-01), live notification-access checks (F-04),
 * reminder notification deep-link routing (F-31 AC-31.2), and biometric/device-PIN App lock
 * with FLAG_SECURE recents protection (F-36, PR-08).
 */
class MainActivity : FragmentActivity() {

    private lateinit var appStateViewModel: AppStateViewModel
    private val pendingDeepLinkRoute = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureDeepLinkFromIntent(intent)

        val appContainer = (application as NotiCueApplication).container
        appStateViewModel = ViewModelProvider(
            this,
            AppStateViewModel.Factory(appContainer),
        )[AppStateViewModel::class.java]

        setContent {
            val uiState by appStateViewModel.uiState.collectAsStateWithLifecycle()
            val deepLinkRoute by pendingDeepLinkRoute.collectAsStateWithLifecycle()
            val windowSizeClass = calculateWindowSizeClass(this)

            // Refresh real notification-access state and reconcile pending reminders on resume
            // (F-04 AC-04.2, F-30 AC-30.5 time-zone / overdue evaluation)
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                appStateViewModel.refreshAccessState(this)
                lifecycleScope.launch {
                    appContainer.reminderRepository.reconcilePendingReminders()
                    appContainer.digestReminderManager.ensureScheduledIfEnabled()
                }
            }

            // PR-08 / F-36 AC-36.5: Prevent recent-apps snapshots and screenshots whenever App lock
            // is enabled or the lock gate is active so notification history never leaks.
            val secureWindow = uiState.settings.appLockEnabled || uiState.isLocked
            DisposableEffect(secureWindow) {
                if (secureWindow) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose {}
            }

            val darkTheme = when (uiState.settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val amoledActive = darkTheme && uiState.settings.isAmoledMode

            // Keep edge-to-edge status/nav bar icon contrast synced to active theme (pure black in AMOLED)
            DisposableEffect(darkTheme, amoledActive) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                        darkScrim = if (amoledActive) {
                            Color.BLACK
                        } else {
                            Color.argb(0x80, 0x1b, 0x1b, 0x1b)
                        },
                    ) { darkTheme },
                )
                onDispose {}
            }

            NotiCueTheme(
                themeMode = uiState.settings.themeMode,
                dynamicColor = uiState.settings.dynamicColor,
                palette = uiState.settings.palette,
                isAmoledMode = uiState.settings.isAmoledMode,
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    when {
                        uiState.isLoading -> {
                            // Brief blank surface while DataStore loads (<50 ms) to avoid flashing history
                            Box(modifier = Modifier.fillMaxSize())
                        }
                        uiState.isLocked -> {
                            // D-19a: Lock gate is the sole focusable subtree while locked.
                            LockGateScreen(
                                activity = this,
                                onUnlocked = appStateViewModel::onUnlockSucceeded,
                                onExitApp = { finish() },
                            )
                        }
                        else -> {
                            NotiCueNavShell(
                                appContainer = appContainer,
                                uiState = uiState,
                                windowWidthSizeClass = windowSizeClass.widthSizeClass,
                                pendingDeepLinkRoute = deepLinkRoute,
                                onConsumeDeepLink = { pendingDeepLinkRoute.value = null },
                                onCompleteOnboarding = appStateViewModel::completeOnboarding,
                                onToggleCapture = appStateViewModel::setCaptureEnabled,
                                onToggleHideGroupChats = appStateViewModel::setHideGroupChats,
                                onToggleHidePromotions = appStateViewModel::setHidePromotions,
                                onToggleHideContent = appStateViewModel::setHideContent,
                                onSelectThemeMode = appStateViewModel::setThemeMode,
                                onToggleDynamicColor = appStateViewModel::setDynamicColor,
                                onToggleAmoledMode = appStateViewModel::setAmoledMode,
                                onSelectPalette = appStateViewModel::setPalette,
                                onSetAppLockEnabled = appStateViewModel::setAppLockEnabled,
                                onLockNow = appStateViewModel::onLockNow,
                                onFullResetCompleted = appStateViewModel::onFullResetCompleted,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLinkFromIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        if (::appStateViewModel.isInitialized) {
            appStateViewModel.onAppForegrounded()
        }
    }

    override fun onStop() {
        if (::appStateViewModel.isInitialized && !isChangingConfigurations) {
            appStateViewModel.onAppBackgrounded()
        }
        super.onStop()
    }

    private fun captureDeepLinkFromIntent(intent: Intent?) {
        val route = intent?.getStringExtra(ReminderNotificationPoster.EXTRA_OPEN_ROUTE)
        if (!route.isNullOrBlank()) {
            pendingDeepLinkRoute.value = route
            intent.removeExtra(ReminderNotificationPoster.EXTRA_OPEN_ROUTE)
        }
    }
}
