package cn.guoyujie666.music.compose.ui.playdetail.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import cn.guoyujie666.music.compose.playerappearance.createPlayerArtwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class PlayerArtworkBackdropUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun playerRevealsMoreArtworkWhileMissingCoverUsesThemeSurface() {
        val source = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLUE)
        }
        val artwork = createPlayerArtwork(source)
        source.recycle()
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme(surface = Color.Black)) {
                Column {
                    PlayerArtworkBackdrop(artwork, Modifier.size(80.dp).testTag("normal"))
                    PlayerArtworkBackdrop(artwork, Modifier.size(80.dp).testTag("player"), PLAYER_PAGE_SCRIM_STRENGTH)
                    PlayerArtworkBackdrop(null, Modifier.size(80.dp).testTag("fallback"), PLAYER_PAGE_SCRIM_STRENGTH)
                }
            }
        }
        fun center(tag: String): Color {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        assertTrue(center("player").blue > center("normal").blue + 0.05f)
        assertEquals(Color.Black, center("fallback"))
    }
}
