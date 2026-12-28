package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCoverImage
import cn.guoyujie666.music.compose.ui.playdetail.PlayerMediaSwitcher
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class InterruptedCoverGestureUiTest {
    @get:Rule val ui = createComposeRule()
    @org.junit.Before fun requirePixelCapture() = org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 26)
    private val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    private val system = object : NavigationEventInput() {
        fun start(edge: Int, progress: Float) {
            dispatchOnBackStarted(NavigationEvent(swipeEdge = edge))
            dispatchOnBackProgressed(NavigationEvent(swipeEdge = edge, progress = progress))
        }
        fun cancel() = dispatchOnBackCancelled()
        fun complete() = dispatchOnBackCompleted()
    }
    private val player = PlayDetailRoute(fromMiniPlayer = true)
    private val routes = mutableStateListOf<NavKey>(HomeRoute, player)

    private var previewSeen = false
    private var incomingProgressAtPop: Float? = null
    private var outgoingProgressAtPop: Float? = null
    private fun mount() {
        ui.setContent {
            val motion = remember { BackGestureDecorator<NavKey>() }
            var coverSettled by remember { mutableStateOf(true) }
            var requested by remember { mutableStateOf(true) }
            val back = {
                requested = isMiniCoverReturn(routes.last(), routes.getOrNull(routes.lastIndex - 1), coverSettled)
                if (routes.size > 1) routes.removeAt(routes.lastIndex)
                Unit
            }
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner,
                LocalPlayerCover provides remember { PlayerCoverImage("synthetic", ColorPainter(Color.Red)) }) {
                val scene = rememberSceneState(
                    entries = routes.map { key -> NavEntry(key) {
                        when (key) {
                            player -> {
                                val pager = rememberPagerState { 2 }
                                val scope = rememberCoroutineScope()
                                val settled = pager.settledPage == 0 && !pager.isScrollInProgress
                                SideEffect { coverSettled = settled }
                                Box(Modifier.fillMaxSize().testTag("player"), contentAlignment = Alignment.Center) {
                                    PlayerMediaSwitcher(pager, { scope.launch { pager.animateScrollToPage(it) } },
                                        Modifier.fillMaxWidth().height(200.dp)) { page ->
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            if (page == 0) PlayerCover(Modifier.size(120.dp).testTag("art")
                                                .clickable { scope.launch { pager.animateScrollToPage(1) } },
                                                expanded = true, shared = settled)
                                            else Box(Modifier.fillMaxSize().testTag("lyrics"))
                                        }
                                    }
                                }
                            }
                            HomeRoute -> Box(Modifier.fillMaxSize().testTag("home"))
                            else -> Box(Modifier.fillMaxSize().testTag("child"))
                        }
                    } },
                    sceneStrategies = listOf(SinglePaneSceneStrategy()),
                    sceneDecoratorStrategies = listOf(motion), onBack = back,
                )
                val display = rememberBackGestureState(SceneInfo(scene.currentScene),
                    scene.previousScenes.map { SceneInfo(it) }, routes.size > 1, true,
                    onGestureStarted = { requested = false },
                    onGestureCommitted = { edge ->
                        motion.holdExit(edge)
                        incomingProgressAtPop = motion.backProgress(motion.display?.backInfo?.lastOrNull()?.scene?.key)
                        outgoingProgressAtPop = motion.backProgress(motion.display?.currentInfo?.scene?.key)
                    }, onBack = back)
                val active = motion.activeBackProgress()
                SideEffect {
                    motion.display = display
                    if (active != null && active > 0f) previewSeen = true
                }
                val allow = requested || (motion.activeBackProgress() != null &&
                    isMiniCoverReturn(routes.last(), routes.getOrNull(routes.lastIndex - 1), coverSettled))
                Box(Modifier.size(280.dp, 320.dp).background(Color.Blue).testTag("frame")
                    .horizontalBackGesture(owner.navigationEventDispatcher, routes.size > 1, routes.last())) {
                    PlayerCoverHost(false, backProgress = motion::backProgress, transitionEnabled = allow && coverSettled,
                        sceneAnimationEnabled = requested) {
                        NavDisplay(sceneState = scene, navigationEventState = display,
                            transitionEffects = NavDisplayTransitionEffects(dimAmount = 0f, blockInputDuringTransition = true),
                            transitionSpec = { playerCoverSceneTransform(opening = true) },
                            popTransitionSpec = { playerCoverSceneTransform(opening = false) },
                            predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None })
                        PlayerCoverScene(Modifier.fillMaxSize().graphicsLayer {
                            alpha = if (routes.last() == HomeRoute) 1f else 0f
                        }) {
                            PlayerCover(Modifier.align(Alignment.BottomStart).size(44.dp))
                        }
                    }
                }
            }
        }
        ui.runOnIdle { owner.navigationEventDispatcher.addInput(system) }
        ui.mainClock.autoAdvance = false
    }

    private fun ticks(count: Int) {
        repeat(count) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
    }
    private fun shortRightDrag(yFraction: Float) {
        ui.onNodeWithTag("frame").performTouchInput {
            down(Offset(width * .45f, height * yFraction))
            moveTo(Offset(width * .54f, height * yFraction))
            moveTo(Offset(width * .61f, height * yFraction))
        }
        ticks(2)
        ui.onNodeWithTag("frame").performTouchInput { up() }
    }
    private fun assertFullCover() {
        ui.runOnIdle { assertEquals("Player route changed unexpectedly", player, routes.last()) }
        val frame = ui.onNodeWithTag("frame").captureToImage().toPixelMap()
        assertEquals("Center of full artwork is empty (miniature got stuck)", Color.Red,
            frame[frame.width / 2, frame.height / 2])
        val edge = (54 * ui.density.density).toInt()
        assertEquals(Color.Red, frame[frame.width / 2 - edge, frame.height / 2])
        assertEquals(Color.Red, frame[frame.width / 2 + edge, frame.height / 2])
        assertEquals("Miniature artwork leaked over controls", Color.Blue,
            frame[(22 * ui.density.density).toInt(), frame.height - (22 * ui.density.density).toInt()])
    }

    @Test fun cancelSystemBackThenImmediatelySwipeCoverRight() = checkCancellation(systemBack = true)
    @Test fun cancelInAppBackThenImmediatelySwipeCoverRight() = checkCancellation(systemBack = false)

    @Test fun committedChildExitDoesNotShrinkTheIncomingPlayerOnImmediateRightDrag() {
        routes.add(CommentRoute)
        mount()
        ui.runOnIdle { system.start(NavigationEvent.EDGE_LEFT, .3f) }
        ticks(3)
        ui.runOnIdle { system.complete() }
        repeat(24) { if (routes.last() == CommentRoute) ticks(1) }
        // Drag on the first player frame, before waiting for child disposal.
        shortRightDrag(.5f)
        ticks(40)
        assertFullCover()
        assertEquals("Keep the committed child fully offscreen", 1f, outgoingProgressAtPop)
        assertNull("The incoming player must not inherit the child’s completed progress",
            incomingProgressAtPop)
    }

    private fun checkCancellation(systemBack: Boolean) {
        mount()
        if (systemBack) {
            ui.runOnIdle { system.start(NavigationEvent.EDGE_RIGHT, .3f) }
            ticks(4)
            ui.runOnIdle { system.cancel() }
        } else {
            shortRightDrag(.12f) // Outside the pager's clickable artwork.
        }
        assertTrue("First drag must actually enter preview", previewSeen)
        ticks(1) // Do not wait for the rollback animation.
        shortRightDrag(.5f)
        ticks(40)
        assertFullCover()
        ui.onNodeWithTag("art").performTouchInput { click() }
        ticks(60)
        ui.onNodeWithTag("lyrics").assertIsDisplayed()
        ui.onNodeWithTag("frame").performTouchInput { swipeRight() }
        ticks(60)
        assertFullCover()
    }
}
