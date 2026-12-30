package cn.guoyujie666.music.compose.ui.navigation

import android.app.Application
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import androidx.navigation3.ui.defaultTransitionSpec
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.guoyujie666.music.compose.ui.animation.MiuixPredictiveBackAnimation
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h873dp-notround-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationBackButtonUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun sharedBackgroundButtonPopSlidesBothPagesBackToHome() = checkButtonReturn(shared = true)
    @Test fun opaqueBackgroundButtonPopUsesAnimatedPageReturn() = checkButtonReturn(shared = false)

    private fun checkButtonReturn(shared: Boolean) {
        val detail = SettingsDetailRoute("theme")
        val stack = mutableStateListOf<NavKey>(HomeRoute)
        val nav = Navigator(stack)
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        lateinit var detailBack: () -> Unit

        ui.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                    val handler = remember { MiuixPredictiveBackAnimation() }
                    val motion = remember { BackGestureDecorator<NavKey>() }
                    val scene = rememberSceneState(
                        entries = stack.map { key ->
                            NavEntry(key, contentKey = key.toString(), metadata = if (key == HomeRoute)
                                mapOf(PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.HOME)
                            else mapOf(MIUIX_PAGE_SLIDE to true, PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.MINI_DETAIL)) {
                                Box(Modifier.fillMaxSize()
                                    .background(if (key == HomeRoute) Color.Blue else Color.Red)
                                    .testTag(if (key == HomeRoute) "home" else "detail")
                                ) {
                                    if (key == detail) {
                                        val back: () -> Unit = {
                                            if (nav.acceptsEntryBack(key, motion.activeBackProgress() != null)) nav.pop()
                                        }
                                        SideEffect { detailBack = back }
                                        AppBarBackButton(onClick = back)
                                    }
                                }
                            }
                        },
                        sceneStrategies = listOf(SinglePaneSceneStrategy()),
                        sceneDecoratorStrategies = listOf(motion),
                        onBack = nav::pop,
                    )
                    val display = rememberBackGestureState(
                        SceneInfo(scene.currentScene), scene.previousScenes.map { SceneInfo(it) },
                        canGoBack = stack.size > 1, predictiveBackEnabled = true,
                        onGestureStarted = { motion.beginGesture() },
                        onGestureCommitted = motion::holdExit,
                        onBack = nav::pop,
                    )
                    SideEffect { motion.display = display; motion.shared = shared }
                    Box(Modifier.fillMaxSize().testTag("viewport")) {
                        NavDisplay(
                            sceneState = scene,
                            navigationEventState = display,
                            transitionEffects = NavDisplayTransitionEffects(dimAmount = 0f, blockInputDuringTransition = true),
                            transitionSpec = {
                                if (shared) slidePages(-1, true) else defaultTransitionSpec<NavKey>().invoke(this)
                            },
                            popTransitionSpec = {
                                appPopTransitionSpec(shared, motion.hasCommittedGestureExit(initialState.key), true, handler)
                            },
                            predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                        )
                    }
                }
            }
        }
        ui.runOnIdle { nav.push(detail) }
        ui.onNodeWithTag("detail").assertExists()
        val origin = ui.onNodeWithTag("viewport").fetchSemanticsNode().positionInRoot.x
        val viewportWidth = ui.onNodeWithTag("viewport").fetchSemanticsNode().size.width.toFloat()
        assertEquals(origin, ui.onNodeWithTag("detail").fetchSemanticsNode().positionInRoot.x, 1f)

        ui.mainClock.autoAdvance = false
        // This is the production top-bar arrow, rather than synthetic swipe events.
        ui.onNodeWithContentDescription(Strings.get("back")).performClick()
        repeat(5) { ui.mainClock.advanceTimeByFrame() }
        ui.onNodeWithTag("detail").assertExists()
        ui.onNodeWithTag("home").assertExists()
        val detailOffset = ui.onNodeWithTag("detail").fetchSemanticsNode().positionInRoot.x - origin
        assertTrue("Departing page should visibly move right, got $detailOffset", detailOffset > 0f && detailOffset < viewportWidth)
        if (shared) {
            val homeOffset = ui.onNodeWithTag("home").fetchSemanticsNode().positionInRoot.x - origin
            assertTrue("Shared-background pages must meet at a moving edge", homeOffset < 0f)
            assertEquals(viewportWidth, detailOffset - homeOffset, 2f)
        }
        ui.runOnIdle {
            detailBack() // stale outgoing button event
            assertEquals(listOf(HomeRoute), stack.toList())
        }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        ui.onNodeWithTag("detail").assertDoesNotExist()
        assertEquals(origin, ui.onNodeWithTag("home").fetchSemanticsNode().positionInRoot.x, 1f)
    }
}
