package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.core.player.AudioStreamInfo
import cn.guoyujie666.music.compose.core.player.ProbedStream
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SongQualityMenuTest {
    @get:Rule val ui = createComposeRule()

    @Test fun longTitleLeavesBothActionsAccessibleAndMenuOnlyProbesOnOpen() {
        val title = "很长的歌名 ".repeat(10) + "Live"
        var quality by mutableStateOf("128k")
        var addClicks = 0
        val probes = mutableListOf<String>()
        var selected: String? = null
        val url = "https://audio.test/lossless"
        ui.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    PlayDetailHeader(title, "Artist", {}, { addClicks++ }) {
                        SongQualityMenu(quality, probe = {
                            probes += it
                            if (it == "flac") ProbedStream(url, AudioStreamInfo(bytes = 12500000, bits = 24, sampleRate = 96000)) else null
                        }, onSelect = { tier, stream ->
                            quality = tier
                            selected = stream
                            true
                        })
                    }
                }
            }
        }
        val button = ui.onNodeWithContentDescription(Strings.get("switch_quality"))
        val add = ui.onNodeWithContentDescription(Strings.get("now_playing_add_to_playlist"))
        val titleBounds = ui.onNodeWithText(title).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val qualityBounds = button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(titleBounds.right <= qualityBounds.left)
        assertTrue(qualityBounds.right <= add.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left)
        add.performClick()
        ui.runOnIdle { assertTrue(probes.isEmpty()); assertEquals(1, addClicks) }
        button.performClick()
        ui.onNodeWithText("24 bit · 96 kHz · 12.5 MB").assertIsDisplayed()
        ui.onNodeWithText("FLAC", substring = true).assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertEquals(url, selected)
            assertEquals(listOf("128k", "192k", "320k", "flac", "flac24bit"), probes)
        }
        ui.onNodeWithText("FLAC").assertIsDisplayed()
    }

    @Test fun changingTrackClosesTheMenuAndCancelsProbes() {
        var song by mutableStateOf("A")
        var cancelled = false
        ui.setContent {
            MaterialTheme {
                key(song) {
                    SongQualityMenu("320k", probe = {
                        try { awaitCancellation() } finally { cancelled = true }
                    }, onSelect = { _, _ -> false })
                }
            }
        }
        ui.onNodeWithContentDescription(Strings.get("switch_quality")).performClick()
        ui.onNodeWithText(Strings.get("checking_quality")).assertIsDisplayed()
        ui.runOnIdle { song = "B" }
        ui.onNodeWithText(Strings.get("checking_quality")).assertDoesNotExist()
        ui.runOnIdle { assertTrue(cancelled) }
    }
}
