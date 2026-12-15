package dev.premtechworks.noticue.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes for NotiCue screens.
 */
@Serializable
data object OnboardingRoute

// Four primary destinations (D-01 / F-40)
@Serializable
data object InboxRoute

@Serializable
data object SearchRoute

@Serializable
data object FeedsRoute

@Serializable
data object SettingsRoute

// Settings nested destinations (D-10 through D-20)
@Serializable
data object AppRulesRoute

@Serializable
data class AppDetailRoute(
    val packageName: String,
    val appLabel: String,
)

@Serializable
data object RemindersRoute

@Serializable
data object PeriodicSummarySettingsRoute

@Serializable
data object RetentionRoute

@Serializable
data object DeleteEverythingRoute

@Serializable
data object ExportRestoreRoute

@Serializable
data object InsightsRoute

@Serializable
data object AppearanceRoute

@Serializable
data object GroupsRoute

@Serializable
data object AppsRoute

@Serializable
data object AssistantRoute

@Serializable
data object AccessRoute

@Serializable
data object AppLockRoute

@Serializable
data object AboutRoute

@Serializable
data object PrivacyPolicyRoute

@Serializable
data object DebugTesterRoute
