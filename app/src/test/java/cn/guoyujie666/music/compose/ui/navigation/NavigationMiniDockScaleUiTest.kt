package cn.guoyujie666.music.compose.ui.navigation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.home.tabs.AppAppearanceSizeSettings
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h873dp-notround-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationMiniDockScaleUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun dockKeepsViewportGuttersAndSafeBottomWhileScaleChangesInSettings() {
        val song = MusicInfo.local("fixture", "Fixture song", "Fixture artist")
        val player = mockk<PlayerViewModel>(relaxed = true)
        every { player.currentMusicInfo } returns MutableStateFlow<PlayMusicInfo?>(PlayMusicInfo(song, "fixture"))
        every { player.isPlaying } returns MutableStateFlow(false)
        every { player.isLoading } returns MutableStateFlow(false)
        every { player.progress } returns MutableStateFlow(PlaybackProgress(maxPlayTime = 120_000L, progress = .3f))
        every { player.lyricLines } returns MutableStateFlow(emptyList<LyricLine>())
        every { player.lyricPlaybackPosition() } returns 0L

        val scale = mutableStateOf(100)
        val detail = SettingsDetailRoute("theme")
        val backStack = androidx.compose.runtime.mutableStateListOf<NavKey>(HomeRoute)
        val navigator = Navigator(backStack)
        val gesture = mutableStateOf<Float?>(null)
        val dock = MiniDockMeasurements()
        var opened = 0
        ui.setContent {
            LxMusicTheme(false, appFontSize = AppFontSize.Normal, uiScalePercent = scale.value) {
                val route = navigator.current()
                Box(Modifier.fillMaxSize().testTag("dockViewport")) {
                    CompositionLocalProvider(LocalMiniPlayerBottomPadding provides dock.heightDp(LocalDensity.current)) {
                        if (route == HomeRoute) {
                            Column(Modifier.fillMaxSize().onSizeChanged { dock.measureHome(it.width, 80.dp) }) {
                                TextButton(onClick = { navigator.push(detail) }) { Text("Open appearance settings") }
                            }
                        } else {
                            SettingsMiniDockPadding(detail) {
                                Column {
                                    TextButton(onClick = navigator::pop) { Text("Back to home") }
                                    AppAppearanceSizeSettings(AppFontSize.Normal, scale.value, {}, { scale.value = it })
                                    Box(Modifier.fillMaxWidth().height(LocalMiniPlayerBottomPadding.current).testTag("dockSpacer"))
                                }
                            }
                        }
                    }
                    NavigationMiniDock(
                        route = route, previousRoute = backStack.getOrNull(backStack.lastIndex - 1),
                        measurements = dock, player = player, hidden = false, allowSeek = true,
                        backProgress = { gesture.value }, backFromRight = { true },
                        sharedBackground = false, openingFromMini = false, onOpen = { opened++ },
                    )
                }
            }
        }

        fun bounds(tag: String) = ui.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        fun assertAligned(percent: Int) {
            val viewport = bounds("dockViewport")
            val card = bounds("navigationMiniDock")
            val left = card.left - viewport.left
            val right = viewport.right - card.right
            val expected = 12f * ui.density.density * percent / 100f
            assertEquals("left gutter at $percent%", expected, left, 2f)
            assertEquals("right gutter at $percent%", expected, right, 2f)
            assertEquals("dock is centered at $percent%", left, right, 1f)
        }

        assertAligned(100)
        val homeBottom = bounds("navigationMiniDock").bottom
        ui.onNodeWithText("Open appearance settings").performClick()
        assertAligned(100)
        val detailBottom = bounds("navigationMiniDock").bottom
        assertTrue("the detail dock moves down below the home nav bar", detailBottom > homeBottom)

        val slider = ui.onNodeWithContentDescription(Strings.get("app_ui_scale"))
        for (percent in listOf(93, 110)) {
            // Use the actual accessibility/slider commit path, not a fixed
            // density override or a freshly mounted dock.
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(percent.toFloat()) }
            ui.runOnIdle { assertEquals(percent, scale.value) }
            assertAligned(percent)
            val spacer = bounds("dockSpacer")
            ui.runOnIdle { assertEquals(dock.heightPx.toFloat(), spacer.height, 1f) }
            assertEquals("safe bottom remains fixed apart from the scaled 6dp card margin",
                detailBottom - 6f * ui.density.density * (percent - 100) / 100f,
                bounds("navigationMiniDock").bottom, 2f)
            // A cancelled predictive return must not leave the anchor halfway
            // back to the Home navigation bar.
            ui.runOnIdle { gesture.value = .5f }
            assertAligned(percent)
            assertTrue(bounds("navigationMiniDock").bottom < detailBottom - 20f)
            ui.runOnIdle { gesture.value = null }
            assertAligned(percent)
        }
        ui.onNodeWithText("Fixture song - Fixture artist").performClick()
        ui.runOnIdle { assertEquals(1, opened) }
        ui.onNodeWithText("Back to home").performClick()
        assertAligned(110)
        assertTrue(bounds("navigationMiniDock").bottom < detailBottom - 50f)
    }
}
