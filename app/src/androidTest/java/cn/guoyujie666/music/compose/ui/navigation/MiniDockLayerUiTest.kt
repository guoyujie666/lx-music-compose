package cn.guoyujie666.music.compose.ui.navigation

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCoverImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MiniDockLayerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun predictiveDockNeverPaintsOverOutgoingPageAndCancellationHidesIt() {
        if (Build.VERSION.SDK_INT < 26) return
        val progress = mutableStateOf(0f)
        val fromRight = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(160.dp, 80.dp).background(Color.Blue).testTag("viewport")) {
                Box(Modifier.fillMaxSize()
                    .clipMiniDockBand(progress.value, fromRight.value, revealed = true)
                    .background(Color.Red))
            }
        }
        fun assertSide(left: Color, right: Color) {
            val image = compose.onNodeWithTag("viewport").captureToImage().toPixelMap()
            assertEquals(left, image[image.width / 8, image.height / 2])
            assertEquals(right, image[image.width * 7 / 8, image.height / 2])
        }
        assertSide(Color.Blue, Color.Blue)
        compose.runOnIdle { progress.value = .3f }
        assertSide(Color.Red, Color.Blue)
        compose.runOnIdle { progress.value = 0f }
        assertSide(Color.Blue, Color.Blue)
        compose.runOnIdle { fromRight.value = true; progress.value = .3f }
        assertSide(Color.Blue, Color.Red)
        compose.runOnIdle { progress.value = 0f }
        assertSide(Color.Blue, Color.Blue)
    }

    @Test fun desktopLyricsUsesOriginSpecificPaddingEvenWhileBothPagesAreComposed() {
        val showingPlayerChild = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalMiniPlayerBottomPadding provides 54.dp) {
                Column {
                    if (showingPlayerChild.value) {
                        SettingsMiniDockPadding(SettingsDetailRoute("desktopLyric", fromPlayer = true)) {
                            Box(Modifier.size(width = 60.dp, height = 24.dp + LocalMiniPlayerBottomPadding.current)
                                .testTag("playerChildSpacer"))
                        }
                    }
                    SettingsMiniDockPadding(SettingsDetailRoute("desktopLyric")) {
                        Box(Modifier.size(width = 60.dp, height = 24.dp + LocalMiniPlayerBottomPadding.current)
                            .testTag("settingsSpacer"))
                    }
                }
            }
        }
        compose.onNodeWithTag("playerChildSpacer").assertHeightIsEqualTo(24.dp)
        compose.onNodeWithTag("settingsSpacer").assertHeightIsEqualTo(78.dp)
        compose.runOnIdle { showingPlayerChild.value = false }
        compose.onNodeWithTag("settingsSpacer").assertHeightIsEqualTo(78.dp)
    }

    @Test fun staleMiniAnchorCannotShrinkPlayerArtworkOnUnrelatedReturn() {
        if (Build.VERSION.SDK_INT < 26) return
        val transitionEnabled = mutableStateOf(false)
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        compose.setContent {
            val cover = remember { PlayerCoverImage("synthetic", ColorPainter(Color.Red)) }
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner, LocalPlayerCover provides cover,
            ) {
                val motion = remember { BackGestureDecorator<String>() }
                val scene = rememberSceneState(
                    entries = listOf(NavEntry("player") {
                        Box(Modifier.fillMaxSize()) {
                            PlayerCover(Modifier.align(AbsoluteAlignment.TopLeft).size(120.dp), expanded = true)
                        }
                    }),
                    sceneStrategies = listOf(SinglePaneSceneStrategy()),
                    sceneDecoratorStrategies = listOf(motion),
                    onBack = {},
                )
                val display = rememberBackGestureState(
                    SceneInfo(scene.currentScene), emptyList(), false, true, onBack = {},
                )
                Box(Modifier.size(160.dp).background(Color.Blue).testTag("coverViewport")) {
                    // Simulate a fully settled back event from an unrelated
                    // child screen with both artwork anchors still mounted.
                    PlayerCoverHost(flip = false, backProgress = { 1f },
                        transitionEnabled = transitionEnabled.value) {
                        NavDisplay(sceneState = scene, navigationEventState = display)
                        PlayerCoverScene(Modifier.fillMaxSize()) {
                            PlayerCover(Modifier.align(AbsoluteAlignment.TopLeft).size(44.dp))
                        }
                    }
                }
            }
        }
        fun colorAt(xDp: Float): Color {
            val image = compose.onNodeWithTag("coverViewport").captureToImage().toPixelMap()
            val density = compose.density.density
            return image[(xDp * density).toInt(), (22f * density).toInt()]
        }
        assertEquals(Color.Red, colorAt(100f))
        compose.runOnIdle { transitionEnabled.value = true }
        assertEquals(Color.Blue, colorAt(100f))
        assertEquals(Color.Red, colorAt(22f))
        compose.runOnIdle { transitionEnabled.value = false }
        assertEquals(Color.Red, colorAt(100f))
    }
}
