package cn.guoyujie666.music.compose.wear

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class WearCoverFlightTest {
    @Test fun firstFrameMatchesCardAndLastFrameCoversTheRealBackdropWithoutMirroring() {
        val origin = Offset(12f, 24f)
        val card = Rect(92f, 84f, 212f, 204f)
        val first = wearCoverFlightFrame(card, origin, 280f, 330f, 0f)
        assertEquals(card.topLeft - origin, first.translation)
        assertEquals(1f, first.scale, 0f)
        assertEquals(1f, first.alpha, 0f)
        val last = wearCoverFlightFrame(card, origin, 280f, 330f, 1f)
        assertEquals(140f, last.translation.x + card.width / 2, .001f)
        assertEquals(165f, last.translation.y + card.height / 2, .001f)
        assertEquals(330f, card.height * last.scale, .001f)
        assertTrue(last.scale * card.width >= 280f)
        assertEquals(0f, last.alpha, .001f)
        assertEquals(0f, last.rotationY, .001f)
        assertTrue(wearCoverFlightFrame(card, origin, 280f, 330f, .49f).rotationY > 85f)
    }
}
