package dev.premtechworks.noticue.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.premtechworks.noticue.data.preferences.AppPalette

/**
 * Original Material 3 fallback color schemes for NotiCue (DESIGN.md §3.1, §D-15, SPEC.md F-35).
 * Designed for calm legibility and WCAG AA contrast in both light and dark modes.
 */

// 1. Default — Desaturated Teal-Grey
private val DefaultLightScheme = lightColorScheme(
    primary = Color(0xFF1F6466),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA8ECEE),
    onPrimaryContainer = Color(0xFF002021),
    secondary = Color(0xFF4A6364),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E8),
    onSecondaryContainer = Color(0xFF051F20),
    tertiary = Color(0xFF4E5F7D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD6E3FF),
    onTertiaryContainer = Color(0xFF091B36),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FAFA),
    onBackground = Color(0xFF171D1D),
    surface = Color(0xFFF5FAFA),
    onSurface = Color(0xFF171D1D),
    surfaceVariant = Color(0xFFDAE4E4),
    onSurfaceVariant = Color(0xFF3F4949),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5F5),
    surfaceContainer = Color(0xFFE9EFEF),
    surfaceContainerHigh = Color(0xFFE3E9E9),
    surfaceContainerHighest = Color(0xFFDDE4E4),
    outline = Color(0xFF6F7979),
    outlineVariant = Color(0xFFBEC8C8),
)

private val DefaultDarkScheme = darkColorScheme(
    primary = Color(0xFF8CD0D2),
    onPrimary = Color(0xFF003738),
    primaryContainer = Color(0xFF004F51),
    onPrimaryContainer = Color(0xFFA8ECEE),
    secondary = Color(0xFFB0CCCC),
    onSecondary = Color(0xFF1B3435),
    secondaryContainer = Color(0xFF324B4C),
    onSecondaryContainer = Color(0xFFCCE8E8),
    tertiary = Color(0xFFB6C7E9),
    onTertiary = Color(0xFF20304C),
    tertiaryContainer = Color(0xFF374764),
    onTertiaryContainer = Color(0xFFD6E3FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1415),
    onBackground = Color(0xFFDFE4E4),
    surface = Color(0xFF0F1415),
    onSurface = Color(0xFFDFE4E4),
    surfaceVariant = Color(0xFF3F4949),
    onSurfaceVariant = Color(0xFFBEC8C8),
    surfaceContainerLowest = Color(0xFF0A0F0F),
    surfaceContainerLow = Color(0xFF171D1D),
    surfaceContainer = Color(0xFF1B2121),
    surfaceContainerHigh = Color(0xFF252B2B),
    surfaceContainerHighest = Color(0xFF303636),
    outline = Color(0xFF899393),
    outlineVariant = Color(0xFF3F4949),
)

// 2. Slate — Cool Ink Blue-Grey
private val SlateLightScheme = lightColorScheme(
    primary = Color(0xFF355E82),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD0E4FF),
    onPrimaryContainer = Color(0xFF001D35),
    secondary = Color(0xFF526070),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E4F7),
    onSecondaryContainer = Color(0xFF0F1D2A),
    tertiary = Color(0xFF695779),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF0DBFF),
    onTertiaryContainer = Color(0xFF241532),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF181C20),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF181C20),
    surfaceVariant = Color(0xFFDFE3EB),
    onSurfaceVariant = Color(0xFF42474E),
    surfaceContainerLow = Color(0xFFF1F4F8),
    surfaceContainer = Color(0xFFEBEEF3),
    surfaceContainerHigh = Color(0xFFE5E8ED),
    outline = Color(0xFF73777F),
    outlineVariant = Color(0xFFC2C7CF),
)

private val SlateDarkScheme = darkColorScheme(
    primary = Color(0xFFA0CAEF),
    onPrimary = Color(0xFF003255),
    primaryContainer = Color(0xFF1A4669),
    onPrimaryContainer = Color(0xFFD0E4FF),
    secondary = Color(0xFFBAC8DB),
    onSecondary = Color(0xFF243240),
    secondaryContainer = Color(0xFF3B4857),
    onSecondaryContainer = Color(0xFFD5E4F7),
    tertiary = Color(0xFFD4BEE5),
    onTertiary = Color(0xFF392A48),
    tertiaryContainer = Color(0xFF514060),
    onTertiaryContainer = Color(0xFFF0DBFF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE0E2E8),
    surface = Color(0xFF101418),
    onSurface = Color(0xFFE0E2E8),
    surfaceVariant = Color(0xFF42474E),
    onSurfaceVariant = Color(0xFFC2C7CF),
    surfaceContainerLow = Color(0xFF181C20),
    surfaceContainer = Color(0xFF1C2024),
    surfaceContainerHigh = Color(0xFF272A2F),
    outline = Color(0xFF8C9199),
    outlineVariant = Color(0xFF42474E),
)

// 3. Moss — Quiet Botanical Sage
private val MossLightScheme = lightColorScheme(
    primary = Color(0xFF3B6644),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBDEDC2),
    onPrimaryContainer = Color(0xFF00210C),
    secondary = Color(0xFF526353),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E8D4),
    onSecondaryContainer = Color(0xFF101F13),
    tertiary = Color(0xFF3A646F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBEEAF6),
    onTertiaryContainer = Color(0xFF001F26),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6FAF5),
    onBackground = Color(0xFF181D18),
    surface = Color(0xFFF6FAF5),
    onSurface = Color(0xFF181D18),
    surfaceVariant = Color(0xFFDEE5DC),
    onSurfaceVariant = Color(0xFF424942),
    surfaceContainerLow = Color(0xFFF0F5EE),
    surfaceContainer = Color(0xFFEAEFE8),
    surfaceContainerHigh = Color(0xFFE4EAE3),
    outline = Color(0xFF727971),
    outlineVariant = Color(0xFFC2C9C0),
)

private val MossDarkScheme = darkColorScheme(
    primary = Color(0xFFA1D1A7),
    onPrimary = Color(0xFF09381A),
    primaryContainer = Color(0xFF234E2E),
    onPrimaryContainer = Color(0xFFBDEDC2),
    secondary = Color(0xFFB9CCB8),
    onSecondary = Color(0xFF253427),
    secondaryContainer = Color(0xFF3B4B3C),
    onSecondaryContainer = Color(0xFFD5E8D4),
    tertiary = Color(0xFFA2CED9),
    onTertiary = Color(0xFF02363F),
    tertiaryContainer = Color(0xFF204C57),
    onTertiaryContainer = Color(0xFFBEEAF6),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101510),
    onBackground = Color(0xFFE0E4DE),
    surface = Color(0xFF101510),
    onSurface = Color(0xFFE0E4DE),
    surfaceVariant = Color(0xFF424942),
    onSurfaceVariant = Color(0xFFC2C9C0),
    surfaceContainerLow = Color(0xFF181D18),
    surfaceContainer = Color(0xFF1C211C),
    surfaceContainerHigh = Color(0xFF262B26),
    outline = Color(0xFF8C938B),
    outlineVariant = Color(0xFF424942),
)

// 4. Clay — Warm Muted Terracotta
private val ClayLightScheme = lightColorScheme(
    primary = Color(0xFF864E3E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF351005),
    secondary = Color(0xFF76574E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBD0),
    onSecondaryContainer = Color(0xFF2B160F),
    tertiary = Color(0xFF6B5D2F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF5E1A7),
    onTertiaryContainer = Color(0xFF231B00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F6),
    onBackground = Color(0xFF221A17),
    surface = Color(0xFFFFF8F6),
    onSurface = Color(0xFF221A17),
    surfaceVariant = Color(0xFFF4DED7),
    onSurfaceVariant = Color(0xFF52443F),
    surfaceContainerLow = Color(0xFFFCF1ED),
    surfaceContainer = Color(0xFFF6EBE7),
    surfaceContainerHigh = Color(0xFFF0E5E1),
    outline = Color(0xFF84746E),
    outlineVariant = Color(0xFFD7C2BB),
)

private val ClayDarkScheme = darkColorScheme(
    primary = Color(0xFFFAB5A0),
    onPrimary = Color(0xFF502214),
    primaryContainer = Color(0xFF6A3829),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFFE6BEB2),
    onSecondary = Color(0xFF432A23),
    secondaryContainer = Color(0xFF5C4038),
    onSecondaryContainer = Color(0xFFFFDBD0),
    tertiary = Color(0xFFD8C58D),
    onTertiary = Color(0xFF3A3005),
    tertiaryContainer = Color(0xFF52461A),
    onTertiaryContainer = Color(0xFFF5E1A7),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF191210),
    onBackground = Color(0xFFEFE0DB),
    surface = Color(0xFF191210),
    onSurface = Color(0xFFEFE0DB),
    surfaceVariant = Color(0xFF52443F),
    onSurfaceVariant = Color(0xFFD7C2BB),
    surfaceContainerLow = Color(0xFF221A17),
    surfaceContainer = Color(0xFF261E1B),
    surfaceContainerHigh = Color(0xFF312825),
    outline = Color(0xFFA08D86),
    outlineVariant = Color(0xFF52443F),
)

// True AMOLED (Pure Black) surface & contrast tokens
val AmoledBlack = Color(0xFF000000)
val AmoledSurfaceContainerLow = Color(0xFF0A0A0A)
val AmoledSurfaceContainer = Color(0xFF0E0E0E)
val AmoledSurfaceContainerHigh = Color(0xFF141414)
val AmoledSurfaceContainerHighest = Color(0xFF1C1C1C)
val AmoledOnSurface = Color(0xFFF2F2F2)
val AmoledOnSurfaceVariant = Color(0xFF9E9E9E)
val AmoledDivider = Color(0xFF1A1A1A)
val AmoledCardBorder = Color(0xFF1E1E1E)
val AmoledOverlayBorder = Color(0xFF262626)

/**
 * Overrides dark-mode neutral surfaces, text, and dividers for pitch-black OLED screens while
 * preserving the active Dynamic Colour or Fallback Palette accent roles (primary, secondary,
 * tertiary, error, and their containers).
 */
fun ColorScheme.toAmoledDark(): ColorScheme = copy(
    background = AmoledBlack,
    onBackground = AmoledOnSurface,
    surface = AmoledBlack,
    onSurface = AmoledOnSurface,
    surfaceVariant = AmoledSurfaceContainerHigh,
    onSurfaceVariant = AmoledOnSurfaceVariant,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = AmoledSurfaceContainerLow,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceContainerHigh,
    surfaceContainerHighest = AmoledSurfaceContainerHighest,
    outlineVariant = AmoledCardBorder,
    scrim = AmoledBlack,
)

fun fallbackColorScheme(palette: AppPalette, darkTheme: Boolean): ColorScheme {
    return when (palette) {
        AppPalette.DEFAULT -> if (darkTheme) DefaultDarkScheme else DefaultLightScheme
        AppPalette.SLATE -> if (darkTheme) SlateDarkScheme else SlateLightScheme
        AppPalette.MOSS -> if (darkTheme) MossDarkScheme else MossLightScheme
        AppPalette.CLAY -> if (darkTheme) ClayDarkScheme else ClayLightScheme
    }
}

fun palettePreviewSwatches(palette: AppPalette, darkTheme: Boolean): List<Color> {
    val scheme = fallbackColorScheme(palette, darkTheme)
    return listOf(scheme.primary, scheme.secondaryContainer, scheme.tertiaryContainer)
}
