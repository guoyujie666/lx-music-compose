package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w440dp-h450dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearSwipeToRevealTest {
    @get:Rule val ui = createComposeRule()
    private val tracks = (1..3).map { WearTrack("Song $it", "Band", null, mediaId = "track$it") }

    // Semantics alone can't detect a fully transparent icon over a visible button.
    private fun visibleIcon(label: Int): SemanticsNodeInteraction {
        val description = ApplicationProvider.getApplicationContext<Context>().getString(label)
        val icon = ui.onNodeWithContentDescription(description, useUnmergedTree = true)
        val pixels = icon.assertIsDisplayed().captureToImage().toPixelMap()
        var low = 1f
        var high = 0f
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val brightness = pixels[x, y].luminance()
            low = minOf(low, brightness)
            high = maxOf(high, brightness)
        }
        assertTrue("Invisible icon: $description ($low..$high)", high - low > 0.15f)
        return icon
    }

    private fun swipeFirstRow(distance: Float) {
        ui.onNodeWithText("Song 1").performTouchInput {
            down(centerRight)
            repeat(12) { step ->
                moveTo(centerRight.copy(x = width * (1f - distance * (step + 1) / 12f)), 32L)
            }
            // Stop at the reveal anchor instead of flinging through to the primary action.
            advanceEventTime(200)
            up()
        }
        ui.mainClock.advanceTimeBy(650)
    }

    @Test fun queueActionIsVisibleAndRemovesTheRightTrack() {
        var action: WearPlaybackAction? = null
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                PlaybackQueueScreen(WearPlaybackState(queue = tracks), onAction = { action = it })
            }
        }
        // Long press opens confirmation dialog so horizontal swipes cleanly switch pager pages.
        ui.onNodeWithText("Song 1").performTouchInput { longClick() }
        ui.waitForIdle()
        val confirmLabel = ApplicationProvider.getApplicationContext<Context>().getString(R.string.action_confirm)
        ui.onNodeWithContentDescription(confirmLabel, useUnmergedTree = true).performClick()
        ui.runOnIdle { assertEquals(WearPlaybackAction.RemoveQueueItem(0), action) }
    }

    @Test fun wideWatchShowsBothLibraryActions() = verifyLibraryActions(isWatch = true)
    @Test fun shortFlickOpensActionsWithoutQueueingTheTrack() = verifyLibraryActions(isWatch = true, flick = true)
    @Test fun narrowPreviewOnAWideDeviceShowsBothLibraryActions() = verifyLibraryActions(isWatch = false)

    @Test
    @Config(qualifiers = "w192dp-h240dp-notround-xhdpi")
    fun smallWatchShowsBothLibraryActions() = verifyLibraryActions(isWatch = true)

    private fun verifyLibraryActions(isWatch: Boolean, flick: Boolean = false) {
        val songs = tracks.map { WearLocalTrack(Uri.parse("content://media/${it.mediaId}"), it) }
        var detail: WearLocalTrack? = null
        var queued: WearLocalTrack? = null
        ui.setContent {
            WearMusicScaffold(isWatch = isWatch) {
                LocalLibraryScreen(
                    library = WearLocalLibraryState.Loaded(songs), canPlay = true,
                    onRequestAccess = {}, onRefresh = {}, onPlayTracks = { _, _, _ -> },
                    onOpenTrackDetail = { detail = it },
                    onPlayNext = { queued = it; true },
                )
            }
        }
        if (flick) {
            ui.onNodeWithText("Song 1").performTouchInput {
                swipe(centerRight, centerRight.copy(x = width * 0.62f), durationMillis = 300)
            }
            ui.mainClock.advanceTimeBy(650)
        } else {
            swipeFirstRow(0.55f)
        }
        ui.runOnIdle { assertEquals(null, queued) }
        visibleIcon(R.string.play_next)
        visibleIcon(R.string.song_detail_title).performTouchInput { click() }
        ui.runOnIdle { assertEquals(songs.first(), detail) }
    }
}
