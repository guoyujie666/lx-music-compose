package cn.guoyujie666.music.compose.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackQualityOrderTest {
    @Test fun descendingFromEverySetting() {
        val ascending = listOf("128k", "192k", "320k", "flac", "flac24bit")
        ascending.forEachIndexed { index, tier ->
            assertEquals(ascending.take(index + 1).reversed(), playbackFallbackQualities(tier))
        }
    }

    @Test fun onlyTryAdvertisedQualitiesAtOrBelowThePreference() {
        assertEquals(listOf("320k", "128k"),
            playbackFallbackQualities("flac", listOf("128k", "320k", "flac24bit")))
        assertEquals(emptyList<String>(),
            playbackFallbackQualities("128k", listOf("320k", "flac")))
        assertEquals(listOf("192k", "128k"), playbackFallbackQualities("192k", emptyList()))
    }
}
