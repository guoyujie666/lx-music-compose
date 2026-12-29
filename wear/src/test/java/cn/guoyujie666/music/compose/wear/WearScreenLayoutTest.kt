package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w192dp-h240dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearScreenLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun newWatchDefaultsToDarkAndExplicitSystemAndLightSurviveRecreation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        assertEquals(AppearanceMode.Dark, settings.getSettings().appearanceMode)
        for (mode in listOf(AppearanceMode.System, AppearanceMode.Light, AppearanceMode.Dark)) {
            settings.updateAppearanceMode(mode)
            val restored = SettingsManager(context)
            assertEquals(mode, restored.appearanceModeFlow.first())
            assertEquals(mode, restored.getSettings().appearanceMode)
        }
    }

    @Test
    fun explicitModeOverridesDeviceAndSystemTracksNightModeWithoutArtwork() {
        val night = mutableStateOf(false)
        val mode = mutableStateOf(AppearanceMode.Dark)
        var background = Color.Unspecified
        var text = Color.Unspecified
        composeRule.setContent {
            val config = Configuration(LocalConfiguration.current).apply {
                uiMode = if (night.value) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                WearMusicScaffold(
                    playback = WearPlaybackState(), coverColorsEnabled = false,
                    isWatch = true, appearanceMode = mode.value,
                ) {
                    background = MaterialTheme.colorScheme.background
                    text = MaterialTheme.colorScheme.onBackground
                }
            }
        }
        fun assertDark(expected: Boolean) {
            composeRule.waitForIdle()
            assertEquals(expected, background.luminance() < text.luminance())
        }
        assertDark(true)
        mode.value = AppearanceMode.System
        assertDark(false)
        night.value = true
        assertDark(true)
        mode.value = AppearanceMode.Light
        assertDark(false)
    }

    @Test
    fun brightArtworkStaysDarkOnPlayerAndLyricsEvenWithoutWatchFeature() {
        val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
            for (x in 0..7) for (y in 0 until height) setPixel(x, y, android.graphics.Color.YELLOW)
        }.asImageBitmap()
        val playback = WearPlaybackState(currentTrack = WearTrack("One", "Band", "https://example.com/cover"))
        val shared = mutableStateOf(false)
        val mode = mutableStateOf(AppearanceMode.Dark)
        composeRule.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { cover }) {
                WearMusicScaffold(playback = playback, isWatch = false, appearanceMode = mode.value, shareBackground = shared.value) {
                    val appearance = rememberWearPlayerAppearance(playback)
                    if (shared.value) WearPageBackground {} else WearPlayerBackdrop(appearance, Modifier.fillMaxSize())
                }
            }
        }
        fun peakBrightness(): Float {
            val pixels = composeRule.onRoot().captureToImage().toPixelMap()
            val x = pixels.width * 2 / 3
            return (0 until pixels.height).maxOf { y -> pixels[x, y].luminance() }
        }
        var reference: Float? = null
        for (share in listOf(false, true)) {
            shared.value = share
            val peak = peakBrightness()
            reference?.let { assertEquals(it, peak, .002f) }; reference = peak
            assertTrue("Peak background luminance: $peak", peak <= 0.08f)
        }
        mode.value = AppearanceMode.Light
        assertTrue(peakBrightness() > 0.7f)
    }

    @Test
    fun artworkUsesNeutralScrimInBothThemesAndMissingArtworkKeepsThemeFallback() {
        val image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.CYAN)
            for (x in 0..12) for (y in 0 until height) setPixel(x, y, android.graphics.Color.MAGENTA)
        }.asImageBitmap()
        val hasArt = mutableStateOf(true)
        val dark = mutableStateOf(true)
        var appearance: WearPlayerAppearance? = null
        composeRule.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { if (hasArt.value) image else null }) {
                val a = rememberWearPlayerAppearance(WearPlaybackState(), darkTheme = dark.value)
                appearance = a
                WearPlayerBackdrop(a, Modifier.fillMaxSize())
            }
        }
        for (night in listOf(true, false)) {
            dark.value = night
            composeRule.runOnIdle { assertEquals(if (night) Color.Black else Color.White, appearance!!.backdropSurface) }
            val frame = composeRule.onRoot().captureToImage().toPixelMap()
            val left = frame[frame.width / 4, frame.height / 2]
            val right = frame[frame.width * 3 / 4, frame.height / 2]
            assertTrue("Preserve magenta/cyan cover regions: $left, $right", left.red > left.green && right.green > right.red)
        }
        hasArt.value = false
        composeRule.runOnIdle {
            assertNull(appearance!!.artwork)
            assertEquals(appearance!!.colors.background, appearance!!.backdropSurface)
        }
    }

    @Test
    fun screenTypeDefaultsToAutoAndSurvivesRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val cache = WearPlaybackCacheManager(context, settings)
        fun controller() = WearSettingsController(context, settings, cache)
        val initial = controller()
        assertEquals(WearScreenType.Auto, initial.uiState.value.screenType)
        assertEquals(WearScreenType.Auto, WearScreenType.fromKey("unknown"))
        initial.setScreenType(WearScreenType.Square)
        assertEquals(WearScreenType.Square, initial.uiState.value.screenType)
        assertEquals(WearScreenType.Square, controller().uiState.value.screenType)
    }

    @Test
    fun overridingScreenShapePreservesSystemConfiguration() {
        val round = Configuration().apply {
            screenLayout = Configuration.SCREENLAYOUT_ROUND_YES or Configuration.SCREENLAYOUT_SIZE_SMALL
        }
        val square = round.forScreenType(WearScreenType.Square)
        assertFalse(square.isScreenRound)
        assertEquals(Configuration.SCREENLAYOUT_SIZE_SMALL, square.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK)
        assertTrue(round.forScreenType(WearScreenType.Auto).isScreenRound)
        assertTrue(square.forScreenType(WearScreenType.Round).isScreenRound)
        assertFalse(square.forScreenType(WearScreenType.Auto).isScreenRound)
    }

    @Test
    fun appearanceSettingsSelectShapeWithoutLeavingTheList() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val type = mutableStateOf(WearScreenType.Auto)
        composeRule.setContent {
            WearMusicScaffold(isWatch = true, screenType = type.value) {
                WearAppearanceSettingsScreen(
                    uiState = WearSettingsUiState(screenType = type.value),
                    onToggleCoverColors = {},
                    onSelectScreenType = { type.value = it },
                    onSelectAppearanceMode = {},
                    onSelectLanguage = {},
                )
            }
        }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(7)
        composeRule.onNodeWithText(context.getString(R.string.screen_type_auto)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.screen_type_round)).performClick().assertIsSelected()
        assertEquals(WearScreenType.Round, type.value)
        composeRule.onNodeWithText(context.getString(R.string.screen_type_square)).performClick().assertIsSelected()
        assertEquals(WearScreenType.Square, type.value)
        // The selected radio used to retain its background while the other rows lost theirs.
        val pixels = composeRule.onNodeWithText(context.getString(R.string.screen_type_auto))
            .captureToImage().toPixelMap()
        assertTrue(pixels[pixels.width / 2, pixels.height / 2] != Color.Black)
    }

    @Test
    fun sharedCoverIsIndependentFromTintAndRestoresWithoutReloadingTheTrack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val controller = WearSettingsController(context, settings, WearPlaybackCacheManager(context, settings))
        val share = mutableStateOf(false)
        val enabled = mutableStateOf(false)
        val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.RED)
        }.asImageBitmap()
        var background: WearPlayerAppearance? = null
        val playback = WearPlaybackState(currentTrack = WearTrack("One", "Band", "https://example.com/cover"))
        composeRule.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { cover }) {
                WearMusicScaffold(
                    playback = playback, isWatch = true,
                    shareBackground = share.value, coverColorsEnabled = enabled.value,
                ) {
                    background = LocalWearBackdrop.current
                    WearPageBackground {
                        WearAppearanceSettingsScreen(
                            uiState = WearSettingsUiState(shareBackground = share.value, coverColorsEnabled = enabled.value),
                            onToggleCoverColors = { enabled.value = it },
                            onSelectScreenType = {}, onSelectAppearanceMode = {}, onSelectLanguage = {},
                            onToggleShareBackground = {
                                share.value = it
                                controller.setShareBackground(it)
                            },
                        )
                    }
                }
            }
        }
        val toggle = composeRule.onNodeWithText(context.getString(R.string.setting_share_background))
        toggle.assertIsOff()
        assertEquals(null, background)
        toggle.performClick().assertIsOn()
        composeRule.waitUntil(5000) { controller.uiState.value.shareBackground }
        assertTrue(runBlocking { SettingsManager(context).getSettings().themeColors.shareBackground })
        val artwork = requireNotNull(background?.artwork)
        composeRule.onNodeWithText(context.getString(R.string.setting_cover_colors)).performClick().assertIsOn()
        assertTrue(artwork === background?.artwork)
        toggle.performClick().assertIsOff()
        assertEquals(null, background)
        composeRule.waitUntil(5000) { !controller.uiState.value.shareBackground }
    }

    @Test
    fun coverColorsApplyOutsidePlayerAndCanBeDisabled() {
        val enabled = mutableStateOf(false)
        val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.RED)
        }.asImageBitmap()
        val playback = WearPlaybackState(currentTrack = WearTrack("One", "Band", "https://example.com/cover"))
        var primary = Color.Unspecified
        composeRule.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { cover }) {
                WearMusicScaffold(playback = playback, coverColorsEnabled = enabled.value, isWatch = true) {
                    primary = MaterialTheme.colorScheme.primary
                }
            }
        }
        composeRule.waitForIdle()
        val original = primary
        enabled.value = true
        composeRule.waitForIdle()
        assertTrue(primary != original)
        enabled.value = false
        composeRule.waitForIdle()
        assertEquals(original, primary)
    }

    @Test
    fun rectangularPagerFillsCornersAndSwitchesShapeInPlace() {
        val type = mutableStateOf(WearScreenType.Auto)
        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                WearMusicScaffold(isWatch = true, screenType = type.value) {
                    val round = LocalConfiguration.current.isScreenRound
                    check(LocalReduceMotion.current == !round)
                    WearHorizontalPager(rememberPagerState(pageCount = { 3 })) {
                        Box(Modifier.fillMaxSize().background(Color.Red))
                    }
                }
            }
        }
        fun assertCornersFilled(filled: Boolean) {
            val pixels = composeRule.onRoot().captureToImage().toPixelMap()
            for (x in listOf(1, pixels.width - 2)) {
                for (y in listOf(1, pixels.height - 2)) {
                    assertEquals(filled, pixels[x, y] == Color.Red)
                }
            }
        }
        assertCornersFilled(true)
        type.value = WearScreenType.Round
        assertCornersFilled(false)
        type.value = WearScreenType.Auto
        assertCornersFilled(true)
    }
}
