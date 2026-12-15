package dev.premtechworks.noticue.core.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.data.preferences.AppPalette
import dev.premtechworks.noticue.data.preferences.ThemeMode

/**
 * Extended surface & hairline-border tokens supplied by [NotiCueTheme].
 * In standard Light/Dark themes borders are null and surfaces use default Material 3 tones;
 * in Pure Black (AMOLED) dark mode, subtle 1.dp borders separate cards, search bars,
 * navigation bars, floating controls, and bottom sheets from the #000000 canvas.
 */
@Immutable
data class NotiCueSurfaceTokens(
    val isAmoledActive: Boolean = false,
    val cardBorder: BorderStroke? = null,
    val overlayBorder: BorderStroke? = null,
    val cardDividerColor: Color = Color.Unspecified,
    val navBarContainerColor: Color = Color.Unspecified,
    val navBarTopDividerColor: Color? = null,
    val sheetContainerColor: Color = Color.Unspecified,
    val searchBarContainerColor: Color = Color.Unspecified,
    val searchBarBorderColor: Color = Color.Unspecified,
)

val LocalNotiCueSurfaceTokens = staticCompositionLocalOf { NotiCueSurfaceTokens() }

object NotiCueTheme {
    val surfaceTokens: NotiCueSurfaceTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalNotiCueSurfaceTokens.current
}

/**
 * Centralized Material 3 theme supporting System/Light/Dark mode, Android 12+ dynamic color,
 * WCAG AA fallback palettes, and Pure Black (AMOLED) dark mode (SPEC.md F-35, DESIGN.md §3.1).
 */
@Composable
fun NotiCueTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    palette: AppPalette = AppPalette.DEFAULT,
    isAmoledMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> fallbackColorScheme(palette = palette, darkTheme = darkTheme)
    }

    val amoledActive = darkTheme && isAmoledMode
    val colorScheme = if (amoledActive) baseScheme.toAmoledDark() else baseScheme

    val surfaceTokens = if (amoledActive) {
        NotiCueSurfaceTokens(
            isAmoledActive = true,
            cardBorder = BorderStroke(1.dp, AmoledCardBorder),
            overlayBorder = BorderStroke(1.dp, AmoledOverlayBorder),
            cardDividerColor = AmoledDivider,
            navBarContainerColor = AmoledBlack,
            navBarTopDividerColor = AmoledCardBorder,
            sheetContainerColor = AmoledSurfaceContainerHigh,
            searchBarContainerColor = AmoledSurfaceContainer,
            searchBarBorderColor = AmoledCardBorder,
        )
    } else {
        NotiCueSurfaceTokens(
            isAmoledActive = false,
            cardBorder = null,
            overlayBorder = null,
            cardDividerColor = colorScheme.outlineVariant.copy(alpha = 0.5f),
            navBarContainerColor = colorScheme.surfaceContainer,
            navBarTopDividerColor = null,
            sheetContainerColor = colorScheme.surfaceContainerLow,
            searchBarContainerColor = colorScheme.surfaceContainerLow,
            searchBarBorderColor = colorScheme.outlineVariant,
        )
    }

    CompositionLocalProvider(LocalNotiCueSurfaceTokens provides surfaceTokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NotiCueTypography,
            shapes = NotiCueShapes,
            content = content,
        )
    }
}
