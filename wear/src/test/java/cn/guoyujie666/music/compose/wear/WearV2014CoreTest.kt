package cn.guoyujie666.music.compose.wear

import androidx.media3.common.Player
import cn.guoyujie666.music.compose.playerappearance.LxColorVariant
import cn.guoyujie666.music.compose.playerappearance.artworkSeed
import cn.guoyujie666.music.compose.playerappearance.lxAdaptiveColorVariant
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearV2014CoreTest {

    @Test
    fun queueReclickPreservesCurrentProgressUnlessEndedOrDifferentTrack() {
        assertTrue(shouldPreserveCurrentPositionOnQueueSelect(2, 2, Player.STATE_READY))
        assertTrue(shouldPreserveCurrentPositionOnQueueSelect(2, 2, Player.STATE_BUFFERING))
        assertFalse(shouldPreserveCurrentPositionOnQueueSelect(2, 2, Player.STATE_ENDED))
        assertFalse(shouldPreserveCurrentPositionOnQueueSelect(3, 2, Player.STATE_READY))
    }

    @Test
    fun sameQueueDetectionSkipsRedundantSetMediaItems() {
        val ids = listOf("a", "b", "c")
        assertTrue(isSameQueueAndTrack(ids, 1, listOf("a", "b", "c"), 1, shuffle = false))
        assertFalse(isSameQueueAndTrack(ids, 1, listOf("a", "b", "c"), 2, shuffle = false))
        assertFalse(isSameQueueAndTrack(ids, 1, listOf("a", "b", "c"), 1, shuffle = true))
        assertFalse(isSameQueueAndTrack(ids, 1, listOf("a", "b", "d"), 1, shuffle = false))
    }

    @Test
    fun adaptiveColorVariantMatchesCoverChromaElegantly() {
        // Pure monochrome gray -> Neutral (no artificial purple tint)
        assertEquals(LxColorVariant.Neutral, lxAdaptiveColorVariant(0xFF7A7A7A.toInt()))
        // Vivid emerald / crimson -> Fidelity (true to cover hue)
        assertEquals(LxColorVariant.Fidelity, lxAdaptiveColorVariant(0xFFD93829.toInt()))
        assertEquals(LxColorVariant.Fidelity, lxAdaptiveColorVariant(0xFF149E63.toInt()))
        // Soft dusty warm brown/mauve -> Content (preserves subtle hue without flattening)
        assertEquals(LxColorVariant.Content, lxAdaptiveColorVariant(0xFF8C6D62.toInt()))
        // Balanced medium-chroma teal/slate -> TonalSpot (rich multi-role Material 3 harmony)
        assertEquals(LxColorVariant.TonalSpot, lxAdaptiveColorVariant(0xFF4F8A9B.toInt()))
    }

    @Test
    fun artworkSeedHandlesMoodyAndGrayscaleCoversWithoutReturningNull() {
        val moodyWarm = IntArray(64 * 64) { 0xFF4A342B.toInt() }
        val warmSeed = artworkSeed(moodyWarm)
        assertNotNull(warmSeed)

        val grayscale = IntArray(64 * 64) { 0xFF666666.toInt() }
        val graySeed = artworkSeed(grayscale)
        assertNotNull(graySeed)
        assertEquals(LxColorVariant.Neutral, lxAdaptiveColorVariant(graySeed!!))

        // Warm gold cover should stay bright and clean rather than muddy brown
        val warmGold = IntArray(64 * 64) { 0xFFE3B23C.toInt() }
        val goldSeed = artworkSeed(warmGold)
        assertNotNull(goldSeed)
        assertTrue("Gold seed should keep luminous HCT tone", Hct.fromInt(goldSeed!!).tone >= 54.0)
    }

    @Test
    fun darkContainerElevationGuaranteesSeparationFromOledBackground() {
        // Very dark burgundy surfaceContainer (similar to dark album covers)
        val darkBurgundy = 0xFF1A1012.toInt()
        val elevated = elevateWearDarkContainer(darkBurgundy, minTone = 20.0, maxChroma = 13.0, alpha = 0.90f)
        val elevatedHct = Hct.fromInt(elevated.copy(alpha = 1f).toArgb())
        assertTrue("Elevated container tone (${elevatedHct.tone}) should stay >= 19", elevatedHct.tone >= 19.0)
        assertTrue("Elevated container chroma (${elevatedHct.chroma}) should stay <= 14", elevatedHct.chroma <= 14.0)
    }
}
