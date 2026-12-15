package dev.premtechworks.noticue.core.ui.theme

import androidx.compose.ui.graphics.Color
import dev.premtechworks.noticue.data.preferences.AppPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AmoledColorSchemeTest {

    @Test
    fun toAmoledDark_overridesNeutralSurfacesAndTextToTrueOledTokens() {
        for (palette in AppPalette.entries) {
            val baseDark = fallbackColorScheme(palette, darkTheme = true)
            val amoled = baseDark.toAmoledDark()

            // Pitch-black #000000 canvas
            assertEquals(Color(0xFF000000), amoled.background)
            assertEquals(Color(0xFF000000), amoled.surface)
            assertEquals(Color(0xFF000000), amoled.surfaceContainerLowest)

            // Layered near-black dark surfaces
            assertEquals(Color(0xFF0A0A0A), amoled.surfaceContainerLow)
            assertEquals(Color(0xFF0E0E0E), amoled.surfaceContainer)
            assertEquals(Color(0xFF141414), amoled.surfaceContainerHigh)
            assertEquals(Color(0xFF1C1C1C), amoled.surfaceContainerHighest)

            // Typography & divider contrast tokens
            assertEquals(Color(0xFFF2F2F2), amoled.onBackground)
            assertEquals(Color(0xFFF2F2F2), amoled.onSurface)
            assertEquals(Color(0xFF9E9E9E), amoled.onSurfaceVariant)
            assertEquals(Color(0xFF1E1E1E), amoled.outlineVariant)
        }
    }

    @Test
    fun toAmoledDark_preservesActiveAccentPaletteColors() {
        for (palette in AppPalette.entries) {
            val baseDark = fallbackColorScheme(palette, darkTheme = true)
            val amoled = baseDark.toAmoledDark()

            assertEquals(baseDark.primary, amoled.primary)
            assertEquals(baseDark.onPrimary, amoled.onPrimary)
            assertEquals(baseDark.primaryContainer, amoled.primaryContainer)
            assertEquals(baseDark.onPrimaryContainer, amoled.onPrimaryContainer)
            assertEquals(baseDark.secondary, amoled.secondary)
            assertEquals(baseDark.secondaryContainer, amoled.secondaryContainer)
            assertEquals(baseDark.tertiary, amoled.tertiary)
            assertEquals(baseDark.tertiaryContainer, amoled.tertiaryContainer)
            assertEquals(baseDark.error, amoled.error)
            assertEquals(baseDark.errorContainer, amoled.errorContainer)

            // Sanity check that the base dark scheme is NOT already pitch black
            assertNotEquals(Color(0xFF000000), baseDark.background)
        }
    }
}
