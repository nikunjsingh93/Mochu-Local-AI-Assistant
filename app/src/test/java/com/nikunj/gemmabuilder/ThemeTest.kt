package com.nikunj.gemmabuilder

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemeTest {
    @Test
    fun savedKeyPicksTheThemeAndUnknownFallsBack() {
        ColorTheme.entries.forEach { assertEquals(it, ColorTheme.of(it.key)) }
        assertEquals(ColorTheme.Indigo, ColorTheme.of(null))
        assertEquals(ColorTheme.Indigo, ColorTheme.of("gone"))
    }

    @Test
    fun amoledIsPureBlackInEveryColorAndKeepsTheAccent() {
        ColorTheme.entries.forEach { theme ->
            val colors = brandColors(theme, dark = true).pureBlack()
            assertEquals(Color.Black, colors.background)
            assertEquals(Color.Black, colors.surface)
            assertNotEquals(Color.Black, colors.surfaceContainerLow)
            assertEquals(theme.dark.primary, colors.primary)
        }
    }

    @Test
    fun eachColorUsesItsOwnAccentInLight() {
        ColorTheme.entries.forEach { assertEquals(it.light.primary, brandColors(it, dark = false).primary) }
    }
}
