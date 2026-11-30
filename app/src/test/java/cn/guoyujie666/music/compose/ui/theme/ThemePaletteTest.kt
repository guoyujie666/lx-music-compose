package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import cn.guoyujie666.music.compose.core.model.ThemeColorSource
import cn.guoyujie666.music.compose.core.model.ThemeColorSpec
import cn.guoyujie666.music.compose.core.model.ThemeColorStyle
import cn.guoyujie666.music.compose.ui.common.readableSwitchIcon
import cn.guoyujie666.music.compose.ui.playdetail.components.artworkSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {
    @Test
    fun artworkUsesOpaqueSwatchesAndFallsBackForNeutralArt() {
        val red = 0xFFB33041.toInt()
        assertEquals(red, artworkSeed(IntArray(256) { if (it < 200) 0x007CDC98 else red }))
        assertNull(artworkSeed(IntArray(16) { 0x00666F80 }))
        assertNull(artworkSeed(IntArray(16) { 0xFF777777.toInt() }))
    }

    @Test
    fun standardChangesRolesAndKeepsLegacyOnlyStylesValid() {
        val seed = requireNotNull(ThemeColorSource.Coral.seedArgb)
        for (style in ThemeColorStyle.entries) {
            val older = materialColorScheme(seed, true, style, ThemeColorSpec.SPEC_2021)
            val current = materialColorScheme(seed, true, style, ThemeColorSpec.SPEC_2025)
            if (style.supportsSpec2025) assertNotEquals(older.surface, current.surface)
            else assertEquals(older.primary, current.primary)
        }
    }

    @Test
    fun playerForegroundRolesRemainReadableInLightAndDark() {
        val seed = requireNotNull(ThemeColorSource.Indigo.seedArgb)
        for (style in ThemeColorStyle.entries) {
            for (spec in ThemeColorSpec.entries) {
                for (dark in listOf(false, true)) {
                    val colors = materialColorScheme(seed, dark, style, spec)
                    assertTrue("$style $spec onPrimary dark=$dark", contrast(colors.onPrimary, colors.primary) >= 4.5f)
                    assertTrue("$style $spec onSurface dark=$dark", contrast(colors.onSurface, colors.surface) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun switchIconsContrastWithTheirThumbsAcrossStylesAndStandards() {
        val seeds = ThemeColorSource.entries.mapNotNull { it.seedArgb }
        for (seed in seeds) for (style in ThemeColorStyle.entries) for (spec in ThemeColorSpec.entries) {
            for (dark in listOf(false, true)) {
                val colors = materialColorScheme(seed, dark, style, spec)
                val check = readableSwitchIcon(colors.onPrimary, colors.primary)
                val close = readableSwitchIcon(colors.outline, colors.surfaceContainerHighest)
                val variant = "$style $spec dark=$dark"
                assertTrue("$variant check", contrast(check, colors.onPrimary) >= 4.5f)
                assertTrue("$variant close", contrast(close, colors.outline) >= 4.5f)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val first = a.luminance()
        val second = b.luminance()
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
}
