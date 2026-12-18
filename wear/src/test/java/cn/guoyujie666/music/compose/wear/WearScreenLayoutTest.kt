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
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsSelected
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
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState
import org.junit.Assert.assertEquals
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
class WearScreenLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun screenTypeDefaultsToAutoAndSurvivesRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val cache = WearPlaybackCacheManager(context)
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
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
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
