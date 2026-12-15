package dev.premtechworks.noticue.feature.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.core.ui.SectionHeader
import dev.premtechworks.noticue.core.ui.SwitchSettingRow
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.core.ui.theme.palettePreviewSwatches
import dev.premtechworks.noticue.data.preferences.AppPalette
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.data.preferences.UserSettings

/**
 * Appearance settings screen (SPEC.md F-35, DESIGN.md D-15).
 * Supports System/Light/Dark, Pure Black (AMOLED) dark mode, Android 12+ dynamic color,
 * and 4 original WCAG AA fallback palettes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(
    settings: UserSettings,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectPalette: (AppPalette) -> Unit,
    onToggleAmoledMode: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val isDarkEffective = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palettesEnabled = !supportsDynamicColor || !settings.dynamicColor

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.appearance_title)) },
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                item {
                    SectionHeader(text = stringResource(R.string.appearance_preview_header))
                    PreviewNotificationCard()
                }

                item {
                    SectionHeader(text = stringResource(R.string.appearance_theme_mode))
                    val modes = listOf(
                        ThemeMode.SYSTEM to stringResource(R.string.theme_mode_system),
                        ThemeMode.LIGHT to stringResource(R.string.theme_mode_light),
                        ThemeMode.DARK to stringResource(R.string.theme_mode_dark),
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("appearance_theme_mode_selector"),
                    ) {
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { onSelectThemeMode(mode) },
                                icon = {},
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = modes.size,
                                ),
                                modifier = Modifier
                                    .semantics { contentDescription = label }
                                    .testTag("theme_mode_${mode.name.lowercase()}"),
                            ) {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    val amoledDescription = when {
                        isDarkEffective -> stringResource(R.string.appearance_amoled_desc)
                        settings.themeMode == ThemeMode.LIGHT -> stringResource(R.string.appearance_amoled_disabled_light)
                        else -> stringResource(R.string.appearance_amoled_disabled_system_light)
                    }
                    GroupedCard(
                        modifier = Modifier.alpha(if (isDarkEffective) 1f else 0.55f),
                    ) {
                        SwitchSettingRow(
                            icon = Icons.Outlined.Contrast,
                            title = stringResource(R.string.appearance_amoled_title),
                            description = amoledDescription,
                            checked = settings.isAmoledMode,
                            enabled = isDarkEffective,
                            onCheckedChange = onToggleAmoledMode,
                            modifier = Modifier.testTag("appearance_amoled_switch"),
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                    GroupedCard {
                        if (supportsDynamicColor) {
                            SwitchSettingRow(
                                icon = Icons.Outlined.ColorLens,
                                title = stringResource(R.string.appearance_dynamic_color),
                                description = stringResource(R.string.appearance_dynamic_color_desc),
                                checked = settings.dynamicColor,
                                onCheckedChange = onToggleDynamicColor,
                                modifier = Modifier.testTag("appearance_dynamic_color_switch"),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.appearance_dynamic_unsupported),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                item {
                    SectionHeader(text = stringResource(R.string.appearance_palette_header))
                    if (!palettesEnabled) {
                        Text(
                            text = stringResource(R.string.appearance_palette_disabled_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                        )
                    }
                    GroupedCard(
                        modifier = Modifier
                            .alpha(if (palettesEnabled) 1f else 0.55f)
                            .selectableGroup(),
                    ) {
                        val palettes = listOf(
                            AppPalette.DEFAULT to stringResource(R.string.palette_default),
                            AppPalette.SLATE to stringResource(R.string.palette_slate),
                            AppPalette.MOSS to stringResource(R.string.palette_moss),
                            AppPalette.CLAY to stringResource(R.string.palette_clay),
                        )
                        palettes.forEachIndexed { index, (palette, name) ->
                            val selected = settings.palette == palette
                            val swatches = palettePreviewSwatches(palette, isDarkEffective)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .selectable(
                                        selected = selected,
                                        enabled = palettesEnabled,
                                        role = Role.RadioButton,
                                        onClick = { onSelectPalette(palette) },
                                    )
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("palette_${palette.name.lowercase()}")
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = null,
                                    enabled = palettesEnabled,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    swatches.forEach { swatch ->
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(swatch),
                                        )
                                    }
                                }
                                if (selected && palettesEnabled) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            if (index < palettes.lastIndex) {
                                CardRowDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewNotificationCard() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Card(
            modifier = Modifier.weight(1f),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            border = NotiCueTheme.surfaceTokens.cardBorder,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.appearance_preview_app),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.appearance_preview_time),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.appearance_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.appearance_preview_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
