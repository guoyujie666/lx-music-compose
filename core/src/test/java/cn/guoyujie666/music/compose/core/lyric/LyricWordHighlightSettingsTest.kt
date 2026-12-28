package cn.guoyujie666.music.compose.core.lyric

import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricWordHighlightSettingsTest {
    // Backups include defaults, so the FADE value must also use the persisted key.
    private val json = Json { encodeDefaults = true }

    @Test
    fun emptySettingsJson_keepsFadeDefault() {
        val restored = json.decodeFromString(AppSetting.serializer(), "{}")

        assertEquals(LyricWordHighlightStyles.FADE, restored.wordHighlightStyle)
        assertTrue(restored.showWordHighlight)
    }

    @Test
    fun fadeSetting_roundTripsWithNamespacedJsonKey() {
        assertRoundTrip(LyricWordHighlightStyles.FADE)
    }

    @Test
    fun sweepSetting_roundTripsWithNamespacedJsonKey() {
        assertRoundTrip(LyricWordHighlightStyles.SWEEP)
    }

    @Test
    fun namespacedJsonKey_restoresSweepStyle() {
        val restored = json.decodeFromString(
            AppSetting.serializer(),
            """{"playDetail.wordHighlightStyle":"sweep"}"""
        )

        assertEquals(LyricWordHighlightStyles.SWEEP, restored.wordHighlightStyle)
    }

    @Test
    fun experimentalFeatheredStyle_normalizesToSweep() {
        assertEquals(LyricWordHighlightStyles.SWEEP, LyricWordHighlightStyles.normalize("feathered_sweep"))
    }

    @Test
    fun normalize_preservesSupportedStyles() {
        assertEquals(LyricWordHighlightStyles.FADE, LyricWordHighlightStyles.normalize(LyricWordHighlightStyles.FADE))
        assertEquals(LyricWordHighlightStyles.SWEEP, LyricWordHighlightStyles.normalize(LyricWordHighlightStyles.SWEEP))
    }

    @Test
    fun normalize_fallsBackToFadeForInvalidValues() {
        for (value in listOf("", "unknown", "FADE", "SWEEP", " fade ", "sweep ")) {
            assertEquals("Unexpected normalized style for '$value'", LyricWordHighlightStyles.FADE, LyricWordHighlightStyles.normalize(value))
        }
    }

    @Test
    fun invalidPersistedStyle_normalizesToFade() {
        val restored = json.decodeFromString(
            AppSetting.serializer(),
            """{"playDetail.wordHighlightStyle":"future-style"}"""
        )

        assertEquals(LyricWordHighlightStyles.FADE, LyricWordHighlightStyles.normalize(restored.wordHighlightStyle))
    }

    private fun assertRoundTrip(style: String) {
        val original = AppSetting(wordHighlightStyle = style)
        val encoded = json.encodeToString(AppSetting.serializer(), original)
        val payload = json.parseToJsonElement(encoded).jsonObject
        val restored = json.decodeFromString(AppSetting.serializer(), encoded)

        assertEquals(JsonPrimitive(style), payload["playDetail.wordHighlightStyle"])
        assertFalse(payload.containsKey("wordHighlightStyle"))
        assertEquals(style, restored.wordHighlightStyle)
        assertEquals(original, restored)
    }
}
