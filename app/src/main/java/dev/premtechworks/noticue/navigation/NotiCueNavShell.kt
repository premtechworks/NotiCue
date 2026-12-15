package dev.premtechworks.noticue.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.di.AppContainer
import dev.premtechworks.noticue.data.preferences.AppPalette
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.feature.apps.AppsScreen
import dev.premtechworks.noticue.feature.apps.AppsViewModel
import dev.premtechworks.noticue.feature.assistant.AssistantScreen
import dev.premtechworks.noticue.feature.assistant.AssistantViewModel
import dev.premtechworks.noticue.feature.debug.DebugTesterScreen
import dev.premtechworks.noticue.feature.export.ExportRestoreScreen
import dev.premtechworks.noticue.feature.export.ExportRestoreViewModel
import dev.premtechworks.noticue.feature.feeds.FeedsScreen
import dev.premtechworks.noticue.feature.feeds.FeedsViewModel
import dev.premtechworks.noticue.feature.groups.GroupsScreen
import dev.premtechworks.noticue.feature.groups.GroupsViewModel
import dev.premtechworks.noticue.feature.inbox.InboxScreen
import dev.premtechworks.noticue.feature.inbox.InboxViewModel
import dev.premtechworks.noticue.feature.insights.InsightsScreen
import dev.premtechworks.noticue.feature.insights.InsightsViewModel
import dev.premtechworks.noticue.feature.onboarding.OnboardingScreen
import dev.premtechworks.noticue.feature.reminders.PeriodicSummarySettingsScreen
import dev.premtechworks.noticue.feature.reminders.RemindersScreen
import dev.premtechworks.noticue.feature.reminders.RemindersViewModel
import androidx.navigation.toRoute
import dev.premtechworks.noticue.feature.rules.AppDetailScreen
import dev.premtechworks.noticue.feature.rules.AppRulesScreen
import dev.premtechworks.noticue.feature.rules.AppRulesViewModel
import dev.premtechworks.noticue.feature.search.SearchScreen
import dev.premtechworks.noticue.feature.search.SearchViewModel
import dev.premtechworks.noticue.feature.settings.AboutScreen
import dev.premtechworks.noticue.feature.settings.AccessScreen
import dev.premtechworks.noticue.feature.settings.AppLockScreen
import dev.premtechworks.noticue.feature.settings.AppUiState
import dev.premtechworks.noticue.feature.settings.AppearanceScreen
import dev.premtechworks.noticue.feature.settings.DeleteEverythingScreen
import dev.premtechworks.noticue.feature.settings.PrivacyPolicyScreen
import dev.premtechworks.noticue.feature.settings.RetentionScreen
import dev.premtechworks.noticue.feature.settings.RetentionViewModel
import dev.premtechworks.noticue.feature.settings.SettingsScreen
import dev.premtechworks.noticue.worker.DigestNotificationPoster
import dev.premtechworks.noticue.worker.ReminderNotificationPoster

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(
        route = InboxRoute,
        labelRes = R.string.nav_inbox,
        selectedIcon = Icons.Filled.Inbox,
        unselectedIcon = Icons.Outlined.Inbox,
        testTag = "nav_inbox",
    ),
    TopLevelDestination(
        route = SearchRoute,
        labelRes = R.string.nav_search,
        selectedIcon = Icons.Filled.Search,
        unselectedIcon = Icons.Outlined.Search,
        testTag = "nav_search",
    ),
    TopLevelDestination(
        route = FeedsRoute,
        labelRes = R.string.nav_feeds,
        selectedIcon = Icons.Filled.Newspaper,
        unselectedIcon = Icons.Outlined.Newspaper,
        testTag = "nav_feeds",
    ),
    TopLevelDestination(
        route = SettingsRoute,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
)

/**
 * Adaptive 4-destination navigation shell (SPEC.md F-40, DESIGN.md D-01).
 * Uses NavigationBar on Compact widths and NavigationRail on Medium/Expanded widths.
 */
@Composable
fun NotiCueNavShell(
    appContainer: AppContainer,
    uiState: AppUiState,
    windowWidthSizeClass: WindowWidthSizeClass,
    pendingDeepLinkRoute: String? = null,
    onConsumeDeepLink: () -> Unit = {},
    onCompleteOnboarding: () -> Unit,
    onToggleCapture: (Boolean) -> Unit,
    onToggleHideGroupChats: (Boolean) -> Unit,
    onToggleHidePromotions: (Boolean) -> Unit,
    onToggleHideContent: (Boolean) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectPalette: (AppPalette) -> Unit,
    onToggleAmoledMode: (Boolean) -> Unit,
    onSetAppLockEnabled: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onFullResetCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val isTopLevelDestination = TopLevelDestinations.any { dest ->
        currentDestination?.hasRoute(dest.route::class) == true
    }
    val useNavRail = windowWidthSizeClass != WindowWidthSizeClass.Compact

    val startDestination: Any = if (uiState.settings.onboardingCompleted) {
        InboxRoute
    } else {
        OnboardingRoute
    }

    // F-31 AC-31.2 + Digest Summary Reminder deep-link routing:
    // Tapping an individual reminder opens RemindersRoute; tapping a digest summary opens InboxRoute.
    LaunchedEffect(pendingDeepLinkRoute, uiState.settings.onboardingCompleted) {
        if (!uiState.settings.onboardingCompleted || pendingDeepLinkRoute.isNullOrBlank()) {
            return@LaunchedEffect
        }
        when (pendingDeepLinkRoute) {
            ReminderNotificationPoster.ROUTE_REMINDERS -> {
                navController.navigate(RemindersRoute) {
                    launchSingleTop = true
                }
                onConsumeDeepLink()
            }
            DigestNotificationPoster.ROUTE_INBOX -> {
                navController.navigate(InboxRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = false
                    }
                    launchSingleTop = true
                }
                onConsumeDeepLink()
            }
        }
    }

    val navigateToTopLevel: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val surfaceTokens = NotiCueTheme.surfaceTokens

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (isTopLevelDestination && !useNavRail) {
                Column {
                    surfaceTokens.navBarTopDividerColor?.let { dividerColor ->
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = dividerColor,
                        )
                    }
                    NavigationBar(
                        containerColor = surfaceTokens.navBarContainerColor,
                        tonalElevation = if (surfaceTokens.isAmoledActive) 0.dp else 3.dp,
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(text = label) },
                                alwaysShowLabel = true,
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            if (isTopLevelDestination && useNavRail) {
                NavigationRail(
                    containerColor = surfaceTokens.navBarContainerColor,
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    TopLevelDestinations.forEach { dest ->
                        val selected = currentDestination?.hasRoute(dest.route::class) == true
                        val label = stringResource(dest.labelRes)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToTopLevel(dest.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = label,
                                )
                            },
                            label = { Text(text = label) },
                            alwaysShowLabel = true,
                            modifier = Modifier.testTag(dest.testTag),
                        )
                    }
                }
                surfaceTokens.navBarTopDividerColor?.let { dividerColor ->
                    VerticalDivider(
                        thickness = 1.dp,
                        color = dividerColor,
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                NotiCueNavHost(
                    appContainer = appContainer,
                    navController = navController,
                    startDestination = startDestination,
                    uiState = uiState,
                    windowWidthSizeClass = windowWidthSizeClass,
                    onNavigateToTopLevel = navigateToTopLevel,
                    onCompleteOnboarding = {
                        onCompleteOnboarding()
                        navController.navigate(InboxRoute) {
                            popUpTo(OnboardingRoute) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onToggleCapture = onToggleCapture,
                    onToggleHideGroupChats = onToggleHideGroupChats,
                    onToggleHidePromotions = onToggleHidePromotions,
                    onToggleHideContent = onToggleHideContent,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleDynamicColor = onToggleDynamicColor,
                    onSelectPalette = onSelectPalette,
                    onToggleAmoledMode = onToggleAmoledMode,
                    onSetAppLockEnabled = onSetAppLockEnabled,
                    onLockNow = onLockNow,
                    onFullResetCompleted = onFullResetCompleted,
                )
            }
        }
    }
}

@Composable
private fun NotiCueNavHost(
    appContainer: AppContainer,
    navController: NavHostController,
    startDestination: Any,
    uiState: AppUiState,
    windowWidthSizeClass: WindowWidthSizeClass,
    onNavigateToTopLevel: (Any) -> Unit,
    onCompleteOnboarding: () -> Unit,
    onToggleCapture: (Boolean) -> Unit,
    onToggleHideGroupChats: (Boolean) -> Unit,
    onToggleHidePromotions: (Boolean) -> Unit,
    onToggleHideContent: (Boolean) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectPalette: (AppPalette) -> Unit,
    onToggleAmoledMode: (Boolean) -> Unit,
    onSetAppLockEnabled: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onFullResetCompleted: () -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { fadeIn(animationSpec = tween(220)) },
        exitTransition = { fadeOut(animationSpec = tween(220)) },
        popEnterTransition = { fadeIn(animationSpec = tween(220)) },
        popExitTransition = { fadeOut(animationSpec = tween(220)) },
    ) {
        composable<OnboardingRoute> {
            OnboardingScreen(
                onComplete = onCompleteOnboarding,
                onOpenPrivacyPolicy = { navController.navigate(PrivacyPolicyRoute) },
            )
        }

        composable<InboxRoute> {
            val inboxViewModel: InboxViewModel = viewModel(
                factory = InboxViewModel.Factory(
                    repository = appContainer.notificationRepository,
                    groupRepository = appContainer.groupRepository,
                ),
            )
            InboxScreen(
                viewModel = inboxViewModel,
                intentCache = appContainer.notificationIntentCache,
                accessState = uiState.accessState,
                captureEnabled = uiState.settings.captureEnabled,
                diagnostics = uiState.diagnostics,
                windowWidthSizeClass = windowWidthSizeClass,
                onOpenAccessScreen = { navController.navigate(AccessRoute) },
                onOpenSettings = { onNavigateToTopLevel(SettingsRoute) },
                onOpenGroups = { navController.navigate(GroupsRoute) },
                onOpenDebugTester = {
                    if (BuildConfig.DEBUG) navController.navigate(DebugTesterRoute)
                },
            )
        }

        composable<SearchRoute> {
            val searchViewModel: SearchViewModel = viewModel(
                factory = SearchViewModel.Factory(
                    repository = appContainer.notificationRepository,
                    groupRepository = appContainer.groupRepository,
                ),
            )
            SearchScreen(
                viewModel = searchViewModel,
                intentCache = appContainer.notificationIntentCache,
            )
        }

        composable<FeedsRoute> {
            val feedsViewModel: FeedsViewModel = viewModel(
                factory = FeedsViewModel.Factory(
                    notificationRepository = appContainer.notificationRepository,
                    groupRepository = appContainer.groupRepository,
                ),
            )
            FeedsScreen(
                viewModel = feedsViewModel,
                intentCache = appContainer.notificationIntentCache,
                windowWidthSizeClass = windowWidthSizeClass,
                onOpenGroups = { navController.navigate(GroupsRoute) },
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(
                settings = uiState.settings,
                accessState = uiState.accessState,
                onToggleCapture = onToggleCapture,
                onToggleHideGroupChats = onToggleHideGroupChats,
                onToggleHidePromotions = onToggleHidePromotions,
                onToggleHideContent = onToggleHideContent,
                onNavigateAppRules = { navController.navigate(AppRulesRoute) },
                onNavigateReminders = { navController.navigate(RemindersRoute) },
                onNavigateRetention = { navController.navigate(RetentionRoute) },
                onNavigateExport = { navController.navigate(ExportRestoreRoute) },
                onNavigateInsights = { navController.navigate(InsightsRoute) },
                onNavigateAppearance = { navController.navigate(AppearanceRoute) },
                onNavigateAssistant = { navController.navigate(AssistantRoute) },
                onNavigateGroups = { navController.navigate(GroupsRoute) },
                onNavigateAccess = { navController.navigate(AccessRoute) },
                onNavigateAppLock = { navController.navigate(AppLockRoute) },
                onNavigateAbout = { navController.navigate(AboutRoute) },
                onNavigateDebugTester = {
                    if (BuildConfig.DEBUG) navController.navigate(DebugTesterRoute)
                },
            )
        }

        // Settings nested screens (DESIGN.md D-10..D-20)
        composable<AppRulesRoute> {
            val rulesViewModel: AppRulesViewModel = viewModel(
                factory = AppRulesViewModel.Factory(
                    repository = appContainer.notificationRepository,
                    installedAppsProvider = appContainer.installedAppsProvider,
                    onPackagesSuppressed = { suppressedPackages ->
                        appContainer.capturePipeline.enqueueActiveShadeScan(suppressedPackages)
                    },
                    onPackagesAllowed = { allowedPackages ->
                        appContainer.capturePipeline.enqueueReleaseSnoozed(allowedPackages)
                    },
                ),
            )
            AppRulesScreen(
                viewModel = rulesViewModel,
                onOpenAppDetail = { app ->
                    navController.navigate(
                        AppDetailRoute(
                            packageName = app.packageName,
                            appLabel = app.label,
                        ),
                    )
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AppDetailRoute> { entry ->
            val route = entry.toRoute<AppDetailRoute>()
            AppDetailScreen(
                packageName = route.packageName,
                initialAppLabel = route.appLabel,
                repository = appContainer.notificationRepository,
                onNavigateBack = { navController.popBackStack() },
                onPackageSuppressed = { suppressedPackage ->
                    appContainer.capturePipeline.enqueueActiveShadeScan(setOf(suppressedPackage))
                },
                onPackageAllowed = { allowedPackage ->
                    appContainer.capturePipeline.enqueueReleaseSnoozed(setOf(allowedPackage))
                },
            )
        }

        composable<RemindersRoute> {
            val remindersViewModel: RemindersViewModel = viewModel(
                factory = RemindersViewModel.Factory(
                    reminderRepository = appContainer.reminderRepository,
                    notificationRepository = appContainer.notificationRepository,
                    digestReminderManager = appContainer.digestReminderManager,
                ),
            )
            RemindersScreen(
                viewModel = remindersViewModel,
                onOpenPeriodicSummarySettings = {
                    navController.navigate(PeriodicSummarySettingsRoute)
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<PeriodicSummarySettingsRoute> {
            val remindersViewModel: RemindersViewModel = viewModel(
                factory = RemindersViewModel.Factory(
                    reminderRepository = appContainer.reminderRepository,
                    notificationRepository = appContainer.notificationRepository,
                    digestReminderManager = appContainer.digestReminderManager,
                ),
            )
            PeriodicSummarySettingsScreen(
                viewModel = remindersViewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<RetentionRoute> {
            val retentionViewModel: RetentionViewModel = viewModel(
                factory = RetentionViewModel.Factory(appContainer),
            )
            RetentionScreen(
                viewModel = retentionViewModel,
                onNavigateDeleteEverything = { navController.navigate(DeleteEverythingRoute) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<DeleteEverythingRoute> {
            val retentionViewModel: RetentionViewModel = viewModel(
                factory = RetentionViewModel.Factory(appContainer),
            )
            DeleteEverythingScreen(
                viewModel = retentionViewModel,
                onResetComplete = {
                    onFullResetCompleted()
                    navController.navigate(OnboardingRoute) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ExportRestoreRoute> {
            val exportViewModel: ExportRestoreViewModel = viewModel(
                factory = ExportRestoreViewModel.Factory(
                    exportRepository = appContainer.exportRepository,
                    settingsRepository = appContainer.settingsRepository,
                ),
            )
            ExportRestoreScreen(
                viewModel = exportViewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<InsightsRoute> {
            val insightsViewModel: InsightsViewModel = viewModel(
                factory = InsightsViewModel.Factory(
                    repository = appContainer.notificationRepository,
                ),
            )
            InsightsScreen(
                viewModel = insightsViewModel,
                intentCache = appContainer.notificationIntentCache,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AppearanceRoute> {
            AppearanceScreen(
                settings = uiState.settings,
                onSelectThemeMode = onSelectThemeMode,
                onToggleDynamicColor = onToggleDynamicColor,
                onSelectPalette = onSelectPalette,
                onToggleAmoledMode = onToggleAmoledMode,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<GroupsRoute> {
            val groupsViewModel: GroupsViewModel = viewModel(
                factory = GroupsViewModel.Factory(
                    groupRepository = appContainer.groupRepository,
                    notificationRepository = appContainer.notificationRepository,
                    installedAppsProvider = appContainer.installedAppsProvider,
                ),
            )
            GroupsScreen(
                viewModel = groupsViewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AppsRoute> {
            val appsViewModel: AppsViewModel = viewModel(
                factory = AppsViewModel.Factory(
                    repository = appContainer.notificationRepository,
                ),
            )
            AppsScreen(
                viewModel = appsViewModel,
                accessState = uiState.accessState,
                onOpenAccess = { navController.navigate(AccessRoute) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AssistantRoute> {
            val assistantViewModel: AssistantViewModel = viewModel(
                factory = AssistantViewModel.Factory(
                    repository = appContainer.notificationRepository,
                    settingsRepository = appContainer.settingsRepository,
                ),
            )
            AssistantScreen(
                viewModel = assistantViewModel,
                intentCache = appContainer.notificationIntentCache,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AccessRoute> {
            AccessScreen(
                accessState = uiState.accessState,
                diagnostics = uiState.diagnostics,
                counts = uiState.engineCounts,
                onReplayOnboarding = { navController.navigate(OnboardingRoute) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AppLockRoute> {
            AppLockScreen(
                appLockEnabled = uiState.settings.appLockEnabled,
                onSetAppLockEnabled = onSetAppLockEnabled,
                onLockNow = onLockNow,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AboutRoute> {
            AboutScreen(
                onOpenPrivacyPolicy = { navController.navigate(PrivacyPolicyRoute) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<PrivacyPolicyRoute> {
            PrivacyPolicyScreen(
                onNavigateBack = { navController.popBackStack() },
            )
        }

        if (BuildConfig.DEBUG) {
            composable<DebugTesterRoute> {
                DebugTesterScreen(
                    accessState = uiState.accessState,
                    captureEnabled = uiState.settings.captureEnabled,
                    diagnostics = uiState.diagnostics,
                    counts = uiState.engineCounts,
                    recentRecords = uiState.recentDebugRecords,
                    onNavigateBack = { navController.popBackStack() },
                )
            }
        }
    }
}
