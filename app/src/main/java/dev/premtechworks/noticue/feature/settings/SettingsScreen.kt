package dev.premtechworks.noticue.feature.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import java.text.NumberFormat
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.permissions.NotificationAccessState
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SettingNavigationRow
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import dev.premtechworks.noticue.domain.reminders.DigestReminderLogic

/**
 * Settings hub matching DESIGN.md D-09 grouped card layout.
 * Covers: SPEC.md F-03, F-04, F-35, F-38, F-39.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    accessState: NotificationAccessState,
    onToggleCapture: (Boolean) -> Unit,
    onToggleHideGroupChats: (Boolean) -> Unit,
    onToggleHidePromotions: (Boolean) -> Unit,
    onToggleHideContent: (Boolean) -> Unit,
    onNavigateAppRules: () -> Unit,
    onNavigateReminders: () -> Unit,
    onNavigateRetention: () -> Unit,
    onNavigateExport: () -> Unit,
    onNavigateInsights: () -> Unit,
    onNavigateAppearance: () -> Unit,
    onNavigateAssistant: () -> Unit,
    onNavigateGroups: () -> Unit,
    onNavigateAccess: () -> Unit,
    onNavigateAppLock: () -> Unit,
    onNavigateAbout: () -> Unit,
    onNavigateDebugTester: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accessMissing = accessState != NotificationAccessState.GRANTED
    val isDarkEffective = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val baseThemeLabel = when (settings.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_mode_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_mode_light)
        ThemeMode.DARK -> stringResource(R.string.theme_mode_dark)
    }
    val themeModeLabel = if (isDarkEffective && settings.isAmoledMode) {
        stringResource(R.string.settings_appearance_amoled_suffix, baseThemeLabel)
    } else {
        baseThemeLabel
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val groupChatsOnMsg = stringResource(R.string.snackbar_rule_group_chats_on)
    val groupChatsOffMsg = stringResource(R.string.snackbar_rule_group_chats_off)
    val promosOnMsg = stringResource(R.string.snackbar_rule_promos_on)
    val promosOffMsg = stringResource(R.string.snackbar_rule_promos_off)
    val contentOnMsg = stringResource(R.string.snackbar_rule_content_on)
    val contentOffMsg = stringResource(R.string.snackbar_rule_content_off)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                item {
                    SectionHeader(text = stringResource(R.string.settings_section_saving))
                    GroupedCard {
                        SwitchSettingRow(
                            icon = Icons.Outlined.NotificationsActive,
                            title = stringResource(R.string.settings_capture),
                            description = stringResource(R.string.settings_capture_desc),
                            checked = settings.captureEnabled,
                            onCheckedChange = onToggleCapture,
                            modifier = Modifier.testTag("settings_capture_switch"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_rules))
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.Apps,
                            title = stringResource(R.string.settings_app_rules),
                            description = stringResource(R.string.settings_app_rules_desc),
                            onClick = onNavigateAppRules,
                            modifier = Modifier.testTag("settings_app_rules_row"),
                        )
                        CardRowDivider()
                        SwitchSettingRow(
                            icon = Icons.Outlined.Forum,
                            title = stringResource(R.string.settings_hide_group_chats),
                            description = stringResource(R.string.settings_hide_group_chats_desc),
                            checked = settings.hideGroupChats,
                            onCheckedChange = { enabled ->
                                onToggleHideGroupChats(enabled)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = if (enabled) groupChatsOnMsg else groupChatsOffMsg,
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            },
                            modifier = Modifier.testTag("settings_hide_group_chats_switch"),
                        )
                        CardRowDivider()
                        SwitchSettingRow(
                            icon = Icons.Outlined.LocalOffer,
                            title = stringResource(R.string.settings_hide_promos),
                            description = stringResource(R.string.settings_hide_promos_desc),
                            checked = settings.hidePromotions,
                            onCheckedChange = { enabled ->
                                onToggleHidePromotions(enabled)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = if (enabled) promosOnMsg else promosOffMsg,
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            },
                            modifier = Modifier.testTag("settings_hide_promos_switch"),
                        )
                        CardRowDivider()
                        SwitchSettingRow(
                            icon = Icons.Outlined.Newspaper,
                            title = stringResource(R.string.settings_hide_content),
                            description = stringResource(R.string.settings_hide_content_desc),
                            checked = settings.hideContent,
                            onCheckedChange = { enabled ->
                                onToggleHideContent(enabled)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = if (enabled) contentOnMsg else contentOffMsg,
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            },
                            modifier = Modifier.testTag("settings_hide_content_switch"),
                        )
                        CardRowDivider()
                        val remindersSubtitle = if (settings.digestReminderEnabled) {
                            val freqLabel = when (settings.digestIntervalType) {
                                DigestIntervalType.EVERY_1_HOUR -> stringResource(R.string.digest_freq_1h)
                                DigestIntervalType.EVERY_6_HOURS -> stringResource(R.string.digest_freq_6h)
                                DigestIntervalType.DAILY -> stringResource(R.string.digest_freq_daily)
                                DigestIntervalType.WEEKLY -> stringResource(R.string.digest_freq_weekly)
                                DigestIntervalType.CUSTOM -> DigestReminderLogic.formatCustomDuration(
                                    settings.digestCustomIntervalMinutes,
                                )
                            }
                            stringResource(R.string.settings_reminders_subtitle_active, freqLabel)
                        } else {
                            stringResource(R.string.settings_reminders_subtitle_paused)
                        }
                        SettingNavigationRow(
                            icon = Icons.Outlined.Alarm,
                            title = stringResource(R.string.settings_reminders),
                            description = remindersSubtitle,
                            onClick = onNavigateReminders,
                            modifier = Modifier.testTag("settings_reminders_row"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_storage))
                    val formattedLimit = remember(settings.historyLimit) {
                        NumberFormat.getIntegerInstance().format(settings.historyLimit)
                    }
                    val retentionSubtitle = if (settings.autoDeleteEnabled) {
                        stringResource(
                            R.string.settings_retention_subtitle_on,
                            settings.retentionDays,
                            formattedLimit,
                        )
                    } else {
                        stringResource(R.string.settings_retention_subtitle_manual)
                    }
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.DeleteSweep,
                            title = stringResource(R.string.settings_retention),
                            description = retentionSubtitle,
                            onClick = onNavigateRetention,
                            modifier = Modifier.testTag("settings_retention_row"),
                        )
                        CardRowDivider()
                        SettingNavigationRow(
                            icon = Icons.Outlined.Save,
                            title = stringResource(R.string.settings_export),
                            description = stringResource(R.string.settings_export_desc),
                            onClick = onNavigateExport,
                            modifier = Modifier.testTag("settings_export_row"),
                        )
                        CardRowDivider()
                        SettingNavigationRow(
                            icon = Icons.Outlined.BarChart,
                            title = stringResource(R.string.settings_insights),
                            description = stringResource(R.string.settings_insights_desc),
                            onClick = onNavigateInsights,
                            modifier = Modifier.testTag("settings_insights_row"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_privacy))
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.Key,
                            title = stringResource(R.string.settings_access),
                            description = stringResource(
                                if (accessMissing) R.string.settings_access_off else R.string.settings_access_on
                            ),
                            isWarning = accessMissing,
                            onClick = onNavigateAccess,
                            modifier = Modifier.testTag("settings_access_row"),
                        )
                        CardRowDivider()
                        SettingNavigationRow(
                            icon = Icons.Outlined.Lock,
                            title = stringResource(R.string.settings_lock),
                            description = stringResource(
                                if (settings.appLockEnabled) {
                                    R.string.settings_lock_on_desc
                                } else {
                                    R.string.settings_lock_off_desc
                                },
                            ),
                            onClick = onNavigateAppLock,
                            modifier = Modifier.testTag("settings_lock_row"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_appearance))
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.Palette,
                            title = stringResource(R.string.settings_appearance),
                            description = themeModeLabel,
                            onClick = onNavigateAppearance,
                            modifier = Modifier.testTag("settings_appearance_row"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_organisation))
                    GroupedCard {
                        val assistantSubtitle = when {
                            !settings.assistantEnabled -> stringResource(R.string.settings_assistant_subtitle_off)
                            settings.autoCopyOtp -> stringResource(R.string.settings_assistant_subtitle_auto_copy)
                            else -> stringResource(R.string.settings_assistant_subtitle_on)
                        }
                        SettingNavigationRow(
                            icon = Icons.Outlined.Bolt,
                            title = stringResource(R.string.settings_assistant),
                            description = assistantSubtitle,
                            onClick = onNavigateAssistant,
                            modifier = Modifier.testTag("settings_assistant_row"),
                        )
                        CardRowDivider()
                        SettingNavigationRow(
                            icon = Icons.Outlined.Category,
                            title = stringResource(R.string.settings_groups),
                            description = stringResource(R.string.settings_groups_desc),
                            onClick = onNavigateGroups,
                            modifier = Modifier.testTag("settings_groups_row"),
                        )
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.settings_section_about))
                    GroupedCard {
                        SettingNavigationRow(
                            icon = Icons.Outlined.Info,
                            title = stringResource(R.string.settings_about),
                            description = stringResource(R.string.settings_about_desc),
                            onClick = onNavigateAbout,
                            modifier = Modifier.testTag("settings_about_row"),
                        )
                    }
                }

                if (BuildConfig.DEBUG) {
                    item {
                        SectionHeader(text = stringResource(R.string.settings_section_debug))
                        GroupedCard {
                            SettingNavigationRow(
                                icon = Icons.Outlined.BugReport,
                                title = stringResource(R.string.settings_debug_tester),
                                description = stringResource(R.string.settings_debug_tester_desc),
                                onClick = onNavigateDebugTester,
                                modifier = Modifier.testTag("settings_debug_tester_row"),
                            )
                        }
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.settings_version_footer,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.no_network_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
