package cn.guoyujie666.music.compose.ui.playdetail.components

import cn.guoyujie666.music.compose.playerappearance.gaussianBlurArgb
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerArtworkBlurTest {
    @Test fun flatArtworkHasNoBlurredEdgesOrColorShift() {
        val pixels = IntArray(35) { 0xffd47c28.toInt() }
        assertArrayEquals(pixels, gaussianBlurArgb(pixels, 7, 5, sigma = 1.5f))
    }

    @Test fun gaussianSoftensAColorSpotSymmetricallyAlongBothAxes() {
        val side = 9
        val pixels = IntArray(side * side) { 0xff000000.toInt() }
        pixels[4 * side + 4] = -1
        val result = gaussianBlurArgb(pixels, side, side, sigma = 1f)
        fun red(x: Int, y: Int) = (result[y * side + x] ushr 16) and 255

        assertTrue(red(4, 4) in 1..254)
        assertTrue(red(4, 4) > red(3, 4))
        assertTrue(red(3, 4) > red(2, 4))
        assertEquals(red(3, 4), red(5, 4))
        assertEquals(red(3, 4), red(4, 5))
    }

    @Test fun invisiblePixelsDoNotBlackenTheEdgesOfAnOpaqueColor() {
        val result = gaussianBlurArgb(intArrayOf(0, 0xffff8000.toInt(), 0), 3, 1, sigma = 1f)
        assertTrue((result[0] ushr 24) in 1..254)
        assertEquals(0x00ff8000, result[0] and 0x00ffffff)
        assertEquals(result.first(), result.last())
    }
}
