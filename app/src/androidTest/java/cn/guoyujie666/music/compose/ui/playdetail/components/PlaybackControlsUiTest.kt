package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.filters.SdkSuppress
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.i18n.Strings
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaybackControlsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tapsOnSeekBarCenterLyricsInBothDirectionsWithoutDragging() {
        val lines = List(120) { LyricLine(timeMs = 1_000L * it, text = "Line $it") }
        val scrub = mutableStateOf<Float?>(null)
        var progress by mutableStateOf(PlaybackProgress(maxPlayTime = 120_000))
        compose.setContent {
            MaterialTheme {
                Column {
                    LyricView(
                        lines, currentTime = progress.nowPlayTime, seekRevision = progress.seekRevision,
                        positionProvider = { progress.nowPlayTime }, holdPlayback = scrub.value != null,
                        modifier = Modifier.weight(1f).testTag("lyrics"),
                    )
                    PlaybackSeekBar(
                        progress, isPlaying = false, scrubFraction = scrub,
                        onSeek = { position ->
                            progress = progress.copy(
                                nowPlayTime = position, progress = position / 120_000f,
                                seekRevision = progress.seekRevision + 1,
                            )
                        },
                    )
                }
            }
        }
        for (fraction in listOf(0.8f, 0.15f)) {
            compose.onNodeWithContentDescription(Strings.get("playback_position")).performTouchInput {
                click(Offset(width * fraction, center.y))
            }
            val line = compose.runOnIdle { progress.nowPlayTime / 1_000 }
            assertTrue(abs(line - fraction * 120) < 5)
            val bounds = compose.onNodeWithTag("lyrics").fetchSemanticsNode().boundsInRoot
            val row = compose.onNodeWithText("Line $line").fetchSemanticsNode().boundsInRoot
            assertEquals(bounds.center.y, row.center.y, 2f)
        }
    }

    @Test fun transportActionsRemainAvailableAndSeekWorksWhenPaused() {
        var playing by mutableStateOf(false)
        var previous = 0
        var next = 0
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MaterialTheme {
                Column {
                    PlaybackSeekBar(
                        progress = PlaybackProgress(maxPlayTime = 120_000, progress = 0.1f),
                        isPlaying = playing,
                        onSeek = { seeks += it },
                    )
                    PlaybackButtonGroup(playing, { previous++ }, { playing = !playing }, { next++ })
                }
            }
        }
        val widths = listOf("previous_track", "play", "next_track").map { label ->
            compose.onNodeWithContentDescription(Strings.get(label)).fetchSemanticsNode().boundsInRoot.width
        }
        assertTrue(widths.max() - widths.min() <= 1f)
        compose.onNodeWithContentDescription(Strings.get("previous_track")).performClick()
        compose.onNodeWithContentDescription(Strings.get("play")).performClick()
        compose.onNodeWithContentDescription(Strings.get("pause")).performClick()
        compose.onNodeWithContentDescription(Strings.get("next_track")).performClick()
        compose.onNodeWithContentDescription(Strings.get("playback_position"))
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(0.75f) }
        compose.runOnIdle {
            assertEquals(1, previous)
            assertEquals(1, next)
            assertEquals(listOf(90_000L), seeks)
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test fun recreatedPlayingSliderKeepsWaveAndPausedThumbSharesRailCenter() {
        var playing by mutableStateOf(true)
        var screenInstance by mutableStateOf(0)
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color.Red, outlineVariant = Color.Blue)) {
                key(screenInstance) {
                    PlaybackSeekBar(
                        progress = PlaybackProgress(maxPlayTime = 120_000, progress = 0.5f),
                        isPlaying = playing,
                        onSeek = {},
                        waveMotionEnabled = false,
                    )
                }
            }
        }
        val slider = compose.onNodeWithContentDescription(Strings.get("playback_position"))
        fun redCentersAt(columns: IntRange, step: Int = 1): List<Float> {
            val pixels = slider.captureToImage().toPixelMap()
            return (columns step step).map { x ->
                val rows = (0 until pixels.height).filter { row ->
                    val color = pixels[x, row]
                    color.red > 0.85f && color.green < 0.2f && color.blue < 0.2f
                }
                (rows.first() + rows.last()) / 2f
            }
        }
        val width = slider.captureToImage().width
        fun waveHeight(): Float = redCentersAt(width / 8..width / 3, step = 3).let { it.max() - it.min() }
        assertTrue(waveHeight() >= 2f)
        compose.runOnIdle { screenInstance++ }
        assertTrue(waveHeight() >= 2f)
        compose.runOnIdle { playing = false }
        compose.mainClock.advanceTimeBy(260)
        val (railCenter, thumbCenter) = redCentersAt(width / 4..width / 2, step = width / 2 - width / 4)
        assertTrue(abs(railCenter - thumbCenter) <= 0.5f)
    }
}
