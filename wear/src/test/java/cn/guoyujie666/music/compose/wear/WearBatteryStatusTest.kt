package cn.guoyujie666.music.compose.wear

import android.app.Application
import android.content.Intent
import android.os.BatteryManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.TimeSource
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w192dp-h240dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearBatteryStatusTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private fun battery(level: Int, scale: Int = 100) = Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(BatteryManager.EXTRA_LEVEL, level).putExtra(BatteryManager.EXTRA_SCALE, scale)

    private val clock = object : TimeSource {
        @Composable override fun currentTime(): String = "10:10"
    }

    @Suppress("DEPRECATION")
    @Test fun stickySampleAndBroadcastUpdatesAppearWhileEnabledOnWatchAndPhone() {
        val enabled = mutableStateOf(false)
        val watch = mutableStateOf(true)
        application.sendStickyBroadcast(battery(75))
        val shadow = shadowOf(application)
        ui.setContent {
            WearMusicScaffold(isWatch = watch.value, timeSource = clock,
                showBatteryPercent = enabled.value, screenType = WearScreenType.Square) {}
        }
        val baseline = shadow.getReceiversForIntent(battery(0)).size
        ui.onNodeWithText("10:10").assertIsDisplayed()
        ui.onNodeWithTag("wear-time-battery").assertDoesNotExist()
        ui.runOnIdle { enabled.value = true }
        ui.onNodeWithText("10:10 · 75%").assertIsDisplayed()
        assertEquals(baseline + 1, shadow.getReceiversForIntent(battery(0)).size)
        ui.runOnIdle { application.sendStickyBroadcast(battery(33, 50)) }
        ui.onNodeWithText("10:10 · 66%").assertIsDisplayed()
        ui.runOnIdle { application.sendStickyBroadcast(battery(-1, 0)) }
        ui.onNodeWithText("10:10 · 66%").assertIsDisplayed() // malformed update is ignored
        ui.runOnIdle { enabled.value = false }
        ui.onNodeWithTag("wear-time-battery").assertDoesNotExist()
        assertEquals(baseline, shadow.getReceiversForIntent(battery(0)).size)
        ui.runOnIdle { application.sendStickyBroadcast(battery(100)); watch.value = false; enabled.value = true }
        ui.onNodeWithText("10:10 · 100%").assertIsDisplayed()
        ui.onNodeWithTag("wear-time-battery").assertIsDisplayed()
        assertEquals(baseline + 1, shadow.getReceiversForIntent(battery(0)).size)
        ui.runOnIdle { application.sendStickyBroadcast(battery(48)) }
        ui.onNodeWithText("10:10 · 48%").assertIsDisplayed()
        ui.runOnIdle { enabled.value = false }
        ui.onNodeWithTag("wear-time-battery").assertDoesNotExist()
        assertEquals(baseline, shadow.getReceiversForIntent(battery(0)).size)
    }

    @Suppress("DEPRECATION")
    @Test @Config(qualifiers = "en-rUS-w393dp-h852dp-notround-xhdpi")
    fun ordinaryPhoneUsesLocalCapacityFallbackAndKeepsUpdatingWithNoWatchFeature() {
        application.sendStickyBroadcast(battery(-1, 0))
        val manager = application.getSystemService(BatteryManager::class.java)
        shadowOf(manager).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 82)
        ui.setContent {
            WearMusicScaffold(isWatch = false, timeSource = clock, showBatteryPercent = true,
                screenType = WearScreenType.Auto) {}
        }
        ui.onNodeWithText("10:10 · 82%").assertIsDisplayed()
        ui.runOnIdle { application.sendStickyBroadcast(battery(76)) }
        ui.onNodeWithText("10:10 · 76%").assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test @Config(qualifiers = "en-rUS-w393dp-h852dp-notround-xhdpi")
    fun ordinaryPhoneForcingRoundWatchPreviewStillRendersLocalBattery() {
        application.sendStickyBroadcast(battery(53))
        ui.setContent {
            WearMusicScaffold(isWatch = false, timeSource = clock,
                showBatteryPercent = true, screenType = WearScreenType.Round) {}
        }
        ui.onNodeWithTag("wear-time-battery").assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test @Config(qualifiers = "zh-rCN-w192dp-h192dp-round-xhdpi")
    fun roundClockWithLargeAccessibilityFontStillRendersFullBatteryIndicator() {
        application.sendStickyBroadcast(battery(100))
        ui.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                WearMusicScaffold(isWatch = true, timeSource = clock, showBatteryPercent = true,
                    screenType = WearScreenType.Round) {}
            }
        }
        ui.onNodeWithTag("wear-time-battery").assertIsDisplayed()
    }

    @Test fun preferenceDefaultsOffAndPersistsBothChoicesThroughAppearanceSettings() {
        val settings = SettingsManager(application)
        val cache = WearPlaybackCacheManager(application, settings)
        fun controller() = WearSettingsController(application, settings, cache)
        val live = controller()
        assertFalse(live.uiState.value.showBatteryPercent)
        ui.setContent {
            val state by live.uiState.collectAsState()
            WearMusicScaffold(isWatch = true) {
                WearAppearanceSettingsScreen(
                    state, onToggleCoverColors = {}, onSelectScreenType = {},
                    onSelectAppearanceMode = {}, onSelectLanguage = {},
                    onToggleBatteryPercent = live::setShowBatteryPercent,
                )
            }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("wear-battery-percent-setting"))
        val toggle = ui.onNodeWithTag("wear-battery-percent-setting")
        toggle.assertIsOff().performClick().assertIsOn()
        assertTrue(controller().uiState.value.showBatteryPercent)
        toggle.performClick().assertIsOff()
        assertFalse(controller().uiState.value.showBatteryPercent)
    }

    @Test fun normalizationAndLocalizedPercentTextAreSafe() {
        assertEquals(66, readWatchBatteryPercent(battery(33, 50)))
        assertEquals(0, readWatchBatteryPercent(battery(0)))
        assertEquals(100, readWatchBatteryPercent(battery(100)))
        assertNull(readWatchBatteryPercent(null))
        assertNull(readWatchBatteryPercent(battery(101)))
        assertNull(readWatchBatteryPercent(battery(-1)))
        assertNull(readWatchBatteryPercent(battery(0, 0)))
        assertEquals("100%", localizedWatchBatteryPercent(100, Locale.SIMPLIFIED_CHINESE))
        assertEquals("75%", localizedWatchBatteryPercent(75, Locale.US))
    }
}
