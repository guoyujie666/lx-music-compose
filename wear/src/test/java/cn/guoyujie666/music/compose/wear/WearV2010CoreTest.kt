package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WearV2010CoreTest {

    @Test
    fun coldStartUsesPersistedThemeSeedUntilPlaybackReady() {
        val persisted = 0xFFCC6633.toInt()
        assertEquals(
            persisted,
            resolveStableThemeSeed(
                extractedSeed = null,
                persistedSeed = persisted,
                isPlaybackReady = false,
                hasCurrentTrack = false,
                coverColorsEnabled = true,
            ),
        )
    }

    @Test
    fun readyEmptyQueueFallsBackToDefaultTheme() {
        val persisted = 0xFFCC6633.toInt()
        assertNull(
            resolveStableThemeSeed(
                extractedSeed = null,
                persistedSeed = persisted,
                isPlaybackReady = true,
                hasCurrentTrack = false,
                coverColorsEnabled = true,
            ),
        )
    }

    @Test
    fun extractedSeedOverridesPersistedAndCoverColorsOffDisablesSeed() {
        val persisted = 0xFFCC6633.toInt()
        val extracted = 0xFF3388EE.toInt()
        assertEquals(
            extracted,
            resolveStableThemeSeed(
                extractedSeed = extracted,
                persistedSeed = persisted,
                isPlaybackReady = true,
                hasCurrentTrack = true,
                coverColorsEnabled = true,
            ),
        )
        assertNull(
            resolveStableThemeSeed(
                extractedSeed = extracted,
                persistedSeed = persisted,
                isPlaybackReady = true,
                hasCurrentTrack = true,
                coverColorsEnabled = false,
            ),
        )
    }

    @Test
    fun persistedCoverSeedRoundTripsThroughSharedPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val seed = 0xFF42A5F5.toInt()
        savePersistedCoverSeed(context, seed)
        assertEquals(seed, readPersistedCoverSeed(context))
    }
}
