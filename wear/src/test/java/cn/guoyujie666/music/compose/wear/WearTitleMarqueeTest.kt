package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w192dp-h240dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearTitleMarqueeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyOverflowingTitlesMoveAfterInitialPause() {
        val longTitle = "A very long song title that cannot fit in the available width"
        val shortTitle = "Song"
        compose.mainClock.autoAdvance = false
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                Column {
                    WearTrackRow(WearTrack(longTitle, "Artist"), onClick = {})
                    WearTrackRow(WearTrack(shortTitle, "Artist"), onClick = {})
                }
            }
        }
        fun capture(title: String) = compose.onNodeWithText(title).captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(400)
        val longBefore = capture(longTitle)
        val shortBefore = capture(shortTitle)
        compose.mainClock.advanceTimeBy(400)
        assertTrue(longBefore.sameAs(capture(longTitle)))
        compose.mainClock.advanceTimeBy(1_600)
        assertFalse(longBefore.sameAs(capture(longTitle)))
        assertTrue(shortBefore.sameAs(capture(shortTitle)))
    }
}
