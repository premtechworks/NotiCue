package dev.premtechworks.noticue.feature.settings

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.core.di.AppContainer
import dev.premtechworks.noticue.core.permissions.NotificationAccessHelper
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.data.preferences.AppPalette
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.domain.model.EngineCounts
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.service.EngineDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Holds app-wide UI state for onboarding gate, theme settings, live access status,
 * app-lock gate (F-36), and engine telemetry.
 * Covers: SPEC.md F-01, F-03, F-04, F-05, F-35, F-36, F-42.
 */
data class AppUiState(
    val isLoading: Boolean = true,
    val isLocked: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val accessState: NotificationAccessState = NotificationAccessState.UNKNOWN,
    val diagnostics: EngineDiagnostics = EngineDiagnostics(),
    val engineCounts: EngineCounts = EngineCounts(),
    val recentDebugRecords: List<NotificationItem> = emptyList(),
)

class AppStateViewModel(
    private val appContainer: AppContainer,
) : ViewModel() {

    private val settingsRepository = appContainer.settingsRepository
    private val notificationRepository = appContainer.notificationRepository
    private val capturePipeline = appContainer.capturePipeline

    private val accessStateFlow = MutableStateFlow(NotificationAccessState.UNKNOWN)
    private val isLockedFlow = MutableStateFlow(false)

    private var hasEvaluatedColdStartLock = false
    private var backgroundedAtElapsedMs: Long? = null

    private val recentDebugFlow = if (BuildConfig.DEBUG) {
        notificationRepository.observeRecentNotifications(limit = 10)
            .onStart { emit(emptyList()) }
    } else {
        flowOf(emptyList())
    }

    init {
        // Warm shared hot streams on app launch so Inbox, Search, Feeds, and Assistant
        // have cached snapshots ready before the user switches tabs.
        appContainer.groupRepository.groupsState
    }

    private val trackedSettingsFlow = settingsRepository.settingsFlow.onEach { settings ->
        if (!hasEvaluatedColdStartLock) {
            hasEvaluatedColdStartLock = true
            // F-36 AC-36.1: With App lock enabled, cold start shows the lock gate immediately.
            if (settings.appLockEnabled) {
                isLockedFlow.value = true
            }
        } else if (!settings.appLockEnabled && isLockedFlow.value) {
            isLockedFlow.value = false
        }
    }

    private val coreStateFlow = combine(
        trackedSettingsFlow,
        accessStateFlow,
        capturePipeline.diagnostics,
        notificationRepository.observeEngineCounts().onStart { emit(EngineCounts()) },
        recentDebugFlow,
    ) { settings, accessState, diagnostics, counts, recentDebug ->
        AppUiState(
            isLoading = false,
            settings = settings,
            accessState = accessState,
            diagnostics = diagnostics,
            engineCounts = counts,
            recentDebugRecords = recentDebug,
        )
    }

    val uiState: StateFlow<AppUiState> = combine(
        coreStateFlow,
        isLockedFlow,
    ) { core, isLocked ->
        core.copy(isLocked = isLocked)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppUiState(isLoading = true),
    )

    fun refreshAccessState(context: Context) {
        accessStateFlow.value = NotificationAccessHelper.checkAccessState(context)
    }

    /**
     * Records when the app enters the background (excluding config changes) for F-36 60 s lock timeout.
     */
    fun onAppBackgrounded() {
        backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
    }

    /**
     * Re-locks the app if it remained in the background for at least [UserSettings.lockTimeoutSeconds] (60 s).
     */
    fun onAppForegrounded() {
        val bgElapsed = backgroundedAtElapsedMs ?: return
        backgroundedAtElapsedMs = null
        val settings = uiState.value.settings
        if (!settings.appLockEnabled) return
        val timeoutMs = settings.lockTimeoutSeconds * 1_000L
        if (SystemClock.elapsedRealtime() - bgElapsed >= timeoutMs) {
            isLockedFlow.value = true
        }
    }

    fun onUnlockSucceeded() {
        isLockedFlow.value = false
    }

    fun onLockNow() {
        if (uiState.value.settings.appLockEnabled) {
            isLockedFlow.value = true
        }
    }

    fun onFullResetCompleted() {
        backgroundedAtElapsedMs = null
        isLockedFlow.value = false
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsRepository.setOnboardingCompleted(true)
            appContainer.onOnboardingCompleted()
        }
    }

    fun setCaptureEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setCaptureEnabled(enabled)
            if (!enabled) {
                capturePipeline.enqueueReleaseSnoozed(targetPackages = null)
            }
        }
    }

    fun setHideGroupChats(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHideGroupChats(enabled)
        }
    }

    fun setHidePromotions(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHidePromotions(enabled)
        }
    }

    fun setHideContent(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHideContent(enabled)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDynamicColor(enabled)
        }
    }

    fun setPalette(palette: AppPalette) {
        viewModelScope.launch {
            settingsRepository.setPalette(palette)
        }
    }

    fun setAmoledMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAmoledMode(enabled)
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAppLockEnabled(enabled)
            if (!enabled) {
                isLockedFlow.value = false
            }
        }
    }

    class Factory(
        private val appContainer: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AppStateViewModel::class.java))
            return AppStateViewModel(appContainer = appContainer) as T
        }
    }
}
