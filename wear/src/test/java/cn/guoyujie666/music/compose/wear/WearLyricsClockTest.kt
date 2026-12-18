package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsScreen
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsUiState
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearLyricsClockTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w192dp-h240dp-notround-xhdpi")
    fun squareClockStaysVisibleAcrossLines() = checkAutoScroll()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi")
    fun roundClockStaysVisibleAcrossLines() = checkAutoScroll()

    @Test
    @Config(qualifiers = "w192dp-h240dp-notround-xhdpi")
    fun pausedLivePositionWinsAfterForwardAndBackwardSeeks() {
        val playback = mutableStateOf(WearPlaybackState(currentTrack = WearTrack("Song", "Artist")))
        var actual = 12_000L
        val lyrics = WearLyricsUiState(
            parsed = LrcParser().parse((10..50).joinToString("\n") { "[00:$it.00]Line $it" }),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearLyricsScreen(playback.value, lyrics, onPlaybackAction = null, positionProvider = { actual })
            }
        }
        compose.mainClock.advanceTimeBy(600)
        for (line in listOf(43, 15)) {
            compose.runOnIdle {
                actual = line * 1_000L
                playback.value = playback.value.copy(seekRevision = playback.value.seekRevision + 1)
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(800)
            val center = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.y
            val row = compose.onNodeWithText("Line $line").fetchSemanticsNode().boundsInRoot
            assertEquals(center, row.center.y, 3f)
        }
    }

    private fun checkAutoScroll() {
        var position = 20_000L
        val playback = WearPlaybackState(
            currentTrack = WearTrack("Song", "Artist"),
            positionMs = position,
            isPlaying = true,
        )
        val lyrics = WearLyricsUiState(
            parsed = LrcParser().parse((10..30).joinToString("\n") { "[00:$it.00]Line $it" }),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            WearScreenLayout(WearScreenType.Auto, isWatch = true) {
                // A solid clock slot lets us detect a fully transparent layer as well as translation.
                AppScaffold(timeText = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.size(12.dp).background(Color.Magenta))
                    }
                }) {
                    val pager = rememberPagerState(initialPage = 1, pageCount = { 3 })
                    LaunchedEffect(pager) {
                        delay(200)
                        pager.scrollToPage(2)
                    }
                    WearHorizontalPager(pager) { page ->
                        if (page == 2) {
                            WearLyricsScreen(playback, lyrics, onPlaybackAction = null, positionProvider = { position })
                        }
                    }
                }
            }
        }
        fun assertClockVisible() {
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            assertEquals(Color.Magenta, pixels[pixels.width / 2, 8])
        }
        compose.mainClock.advanceTimeBy(3_000)
        assertClockVisible()
        for (line in 21..22) {
            val row = compose.onNodeWithText("Line $line")
            val before = row.fetchSemanticsNode().boundsInRoot.center.y
            position = line * 1_000L
            compose.mainClock.advanceTimeBy(200)
            assertClockVisible()
            compose.mainClock.advanceTimeBy(500)
            assertTrue(row.fetchSemanticsNode().boundsInRoot.center.y < before)
            assertClockVisible()
        }
    }
}
