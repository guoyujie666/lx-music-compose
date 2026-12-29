package cn.guoyujie666.music.compose.ui.navigation

import android.os.Build
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import androidx.navigation3.ui.defaultTransitionSpec
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationEventState
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCover
import cn.guoyujie666.music.compose.ui.common.PlayerCoverImage
import cn.guoyujie666.music.compose.ui.common.swapEntrance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HorizontalBackGestureUiTest {
    @get:Rule val compose = createComposeRule()

    private val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }

    @Test
    fun swipeCanStartOverAClickableInTheMiddleAndSwitchAppliesOnSamePage() {
        var enabled by mutableStateOf(false)
        var pops = 0
        var taps = 0
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                rememberBackGestureState(NavigationEventInfo.None, emptyList(), true, false) { pops++ }
                Box(Modifier.fillMaxSize().testTag("page").horizontalBackGesture(owner.navigationEventDispatcher, enabled, null)) {
                    Box(Modifier.fillMaxSize().clickable { taps++ })
                }
            }
        }
        fun swipePage(right: Boolean) = compose.onNodeWithTag("page").performTouchInput {
            swipe(
                start = Offset(width * if (right) 0.30f else 0.70f, center.y),
                end = Offset(width * if (right) 0.70f else 0.30f, center.y),
            )
        }
        swipePage(right = true)
        compose.runOnIdle {
            assertEquals(0, pops)
            enabled = true
        }
        swipePage(right = false)
        // Only the next swipe belongs to the back gesture.
        val tapsBeforeBack = compose.runOnIdle {
            assertEquals(0, pops)
            taps
        }
        swipePage(right = true)
        compose.runOnIdle {
            assertEquals(1, pops)
            assertEquals(tapsBeforeBack, taps)
            enabled = false
        }
        swipePage(right = true)
        compose.runOnIdle { assertEquals(1, pops) }
    }

    @Test
    fun shortRightwardDragTracksDistanceAndCancelsOnRelease() {
        var pops = 0
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                rememberBackGestureState(NavigationEventInfo.None, emptyList(), true, true) { pops++ }
                Box(Modifier.fillMaxSize().testTag("page").horizontalBackGesture(owner.navigationEventDispatcher, true, null))
            }
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput {
            down(Offset(width * .4f, center.y))
            moveTo(Offset(width * .5f, center.y))
            moveTo(Offset(width * .6f, center.y))
        }
        compose.runOnIdle {
            val inProgress = owner.navigationEventDispatcher.transitionState.value as NavigationEventTransitionState.InProgress
            assertEquals(.20f, inProgress.latestEvent.progress, .01f)
            assertEquals(0, pops)
        }
        page.performTouchInput { up() }
        compose.runOnIdle { assertEquals(0, pops) }
    }

    @Test
    fun previewRestoresContentInPlaceButChangingListStillAnimates() {
        var visible by mutableStateOf(false)
        var playlist by mutableStateOf("default")
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("frame")) {
                if (visible) {
                    Box(Modifier.fillMaxSize().swapEntrance(playlist)) {
                        Box(Modifier.size(24.dp).testTag("row"))
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        fun offset() = compose.onNodeWithTag("row").fetchSemanticsNode().positionInRoot.y -
            compose.onNodeWithTag("frame").fetchSemanticsNode().positionInRoot.y
        fun render(change: () -> Unit) {
            compose.runOnIdle {
                change()
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            }
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
        }
        repeat(2) {
            render { visible = true }
            assertEquals(0f, offset(), 0f)
            render { visible = false }
            compose.onNodeWithTag("row").assertDoesNotExist()
        }
        render { visible = true }
        render { playlist = "love" }
        assertTrue(offset() > 0f)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0f, offset(), 0f)
    }

    @Test
    fun dragsSettleFlushWithTheViewport() = checkPageBounds(shared = false)

    @Test
    fun dragsSettleFlushWithSharedBackground() = checkPageBounds(shared = true)

    @Test
    fun systemRightCancelThenHorizontalDragSettlesFlush() =
        checkPageBounds(shared = true, systemEdge = NavigationEvent.EDGE_RIGHT)

    @Test
    fun systemLeftCancelThenHorizontalDragSettlesFlush() =
        checkPageBounds(shared = false, systemEdge = NavigationEvent.EDGE_LEFT)

    @Test
    fun horizontalDragDuringSystemRollbackDoesNotKeepAnOffset() =
        checkPageBounds(shared = true, systemEdge = NavigationEvent.EDGE_RIGHT, waitAfterCancel = 32L)

    @Test
    fun systemRightCancelThenHorizontalDragOnOpaquePage() =
        checkPageBounds(shared = false, systemEdge = NavigationEvent.EDGE_RIGHT)

    @Test
    fun rightEdgeBackCannotRecenterThePlayerWhileTheCoverIsLeaving() =
        checkPageBounds(shared = false, systemEdge = NavigationEvent.EDGE_RIGHT, commitSystem = true)

    @Test
    fun leftEdgeBackKeepsSharedBackgroundPagesMovingUntilRemoval() =
        checkPageBounds(shared = true, systemEdge = NavigationEvent.EDGE_LEFT, commitSystem = true)

    private fun checkPageBounds(
        shared: Boolean, systemEdge: Int? = null, waitAfterCancel: Long = 800L, commitSystem: Boolean = false,
    ) {
        val stack = mutableStateListOf("home")
        val cover = PlayerCoverImage("test", ColorPainter(Color.Red))
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                CompositionLocalProvider(LocalPlayerCover provides cover) {
                    Box(Modifier.fillMaxSize().testTag("viewport").horizontalBackGesture(
                        owner.navigationEventDispatcher, stack.size > 1, null,
                    )) {
                        val back: () -> Unit = { stack.removeAt(stack.lastIndex) }
                        val motion = remember { BackGestureDecorator<String>() }
                        val scene = rememberSceneState(
                            entries = stack.map { key ->
                                NavEntry(key) {
                                    Box(Modifier.fillMaxSize().testTag(key)) {
                                        if (systemEdge != null) {
                                            val expanded = key != "home"
                                            PlayerCover(
                                                Modifier.align(AbsoluteAlignment.TopLeft).size(if (expanded) 220.dp else 44.dp),
                                                expanded = expanded,
                                            )
                                        }
                                    }
                                }
                            },
                            sceneStrategies = listOf(SinglePaneSceneStrategy()),
                            sceneDecoratorStrategies = listOf(motion),
                            onBack = back,
                        )
                        val display = rememberBackGestureState(
                            SceneInfo(scene.currentScene), scene.previousScenes.map { SceneInfo(it) },
                            canGoBack = stack.size > 1, predictiveBackEnabled = true,
                            onGestureCommitted = motion::holdExit, onBack = back,
                        )
                        SideEffect {
                            motion.display = display
                            motion.shared = shared
                        }
                        PlayerCoverHost(flip = false, backProgress = motion::backProgress) {
                            NavDisplay(
                                sceneState = scene, navigationEventState = display,
                                transitionEffects = NavDisplayTransitionEffects(dimAmount = 0f, blockInputDuringTransition = true),
                                transitionSpec = {
                                    if (shared) slidePages(-1, true) else defaultTransitionSpec<String>().invoke(this)
                                },
                                popTransitionSpec = {
                                    if (commitSystem && !shared) playerCoverSceneTransform(opening = false)
                                    else EnterTransition.None togetherWith ExitTransition.None
                                },
                                predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                            )
                        }
                    }
                }
            }
        }
        compose.runOnIdle { stack.add("theme") }
        val viewport = compose.onNodeWithTag("viewport")
        // Check the actual pixels. The page anchors keep their layout size even while hidden.
        fun assertCoverWidth(widthDp: Float) {
            if (Build.VERSION.SDK_INT < 26) return
            val pixels = viewport.captureToImage().toPixelMap()
            val density = compose.density.density
            val y = (22 * density).toInt()
            fun isCover(x: Float) = pixels[(x * density).toInt(), y] == Color.Red
            assertTrue("Cover disappeared or moved with the page", isCover(22f) && isCover(widthDp - 5f))
            assertFalse("Full-size artwork remained visible", isCover(widthDp + 5f))
        }
        fun assertAligned(tag: String) {
            val expected = viewport.fetchSemanticsNode().boundsInRoot
            val actual = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertEquals(expected.left, actual.left, 0f)
            assertEquals(expected.right, actual.right, 0f)
        }
        fun drag(fraction: Float) {
            viewport.performTouchInput {
                down(Offset(width * .2f, center.y))
                moveTo(Offset(width * (.2f + fraction), center.y))
            }
            repeat(5) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
            if (systemEdge != null && fraction == .20f) assertCoverWidth(220f - (220f - 44f) * fraction)
            viewport.performTouchInput { up() }
            compose.waitForIdle()
        }
        assertAligned("theme")
        compose.mainClock.autoAdvance = false
        if (systemEdge != null) {
            val system = TestBackInput()
            compose.runOnIdle {
                owner.navigationEventDispatcher.addInput(system)
                system.start(systemEdge)
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            }
            repeat(6) { compose.mainClock.advanceTimeByFrame() }
            assertTrue(compose.onNodeWithTag("theme").fetchSemanticsNode().positionInRoot.x != 0f)
            compose.onNodeWithTag("home").assertExists()
            assertCoverWidth(220f - (220f - 44f) * .30f)
            if (commitSystem) {
                val direction = if (systemEdge == NavigationEvent.EDGE_RIGHT) -1f else 1f
                val origin = viewport.fetchSemanticsNode().positionInRoot.x
                var distance = direction * (compose.onNodeWithTag("theme").fetchSemanticsNode().positionInRoot.x - origin)
                compose.runOnIdle { system.complete() }
                // Observe every frame until Navigation3 actually releases the outgoing scene.
                for (frame in 1..80) {
                    compose.mainClock.advanceTimeByFrame()
                    val node = compose.onAllNodesWithTag("theme").fetchSemanticsNodes().singleOrNull() ?: break
                    val next = direction * (node.positionInRoot.x - origin)
                    assertTrue("Exit reversed from $distance to $next at frame $frame", next >= distance - 1f)
                    distance = next
                }
                compose.onNodeWithTag("theme").assertDoesNotExist()
                assertAligned("home")
                assertCoverWidth(44f)
                compose.mainClock.autoAdvance = true
                compose.runOnIdle {
                    owner.navigationEventDispatcher.removeInput(system)
                    assertEquals(listOf("home"), stack.toList())
                    stack.add("theme")
                }
                assertAligned("theme")
                return
            }
            compose.runOnIdle {
                system.cancel()
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            }
            if (waitAfterCancel >= 120L) {
                compose.mainClock.advanceTimeBy(64)
                val page = compose.onNodeWithTag("theme").fetchSemanticsNode()
                val root = viewport.fetchSemanticsNode()
                val remaining = kotlin.math.abs(page.positionInRoot.x - root.positionInRoot.x) / root.size.width
                assertCoverWidth(220f - (220f - 44f) * remaining)
                compose.mainClock.advanceTimeBy(waitAfterCancel - 64L)
                assertCoverWidth(220f)
            } else {
                compose.mainClock.advanceTimeBy(waitAfterCancel)
            }
            repeat(6) {
                drag(.14f)
                compose.mainClock.advanceTimeBy(800)
                assertAligned("theme")
            }
            compose.runOnIdle { owner.navigationEventDispatcher.removeInput(system) }
        }
        drag(.20f)
        val theme = compose.onNodeWithTag("theme")
        val origin = viewport.fetchSemanticsNode().positionInRoot.x
        var previous = theme.fetchSemanticsNode().positionInRoot.x - origin
        assertTrue("The preview should follow the drag", previous > 0f)
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            val offset = theme.fetchSemanticsNode().positionInRoot.x - origin
            assertTrue("Cancel moved from $previous to $offset", offset in 0f..previous)
            previous = offset
        }
        compose.mainClock.advanceTimeBy(800)
        assertAligned("theme")
        // A second drag during rollback must not inherit the first drag's offset.
        drag(.10f)
        compose.mainClock.advanceTimeByFrame()
        drag(.18f)
        compose.mainClock.advanceTimeBy(800)
        assertAligned("theme")
        drag(.42f)
        compose.mainClock.advanceTimeBy(800)
        assertAligned("home")
        compose.runOnIdle { assertEquals(listOf("home"), stack.toList()) }
    }

    @Test fun interruptedDetailRightEdgeCancelsWithoutLayerCrossing() =
        checkInterruptedDetail(shared = false, edge = NavigationEvent.EDGE_RIGHT, commit = false)

    @Test fun interruptedDetailRightEdgeCommitsWithoutLayerCrossing() =
        checkInterruptedDetail(shared = false, edge = NavigationEvent.EDGE_RIGHT, commit = true)

    @Test fun interruptedSharedDetailRightEdgeNeverExposesGap() =
        checkInterruptedDetail(shared = true, edge = NavigationEvent.EDGE_RIGHT, commit = false)

    @Test fun interruptedSharedDetailLeftEdgeStillCancelsNormally() =
        checkInterruptedDetail(shared = true, edge = NavigationEvent.EDGE_LEFT, commit = false)

    private fun checkInterruptedDetail(shared: Boolean, edge: Int, commit: Boolean) {
        val stack = mutableStateListOf("home")
        val system = TestBackInput()
        lateinit var motion: BackGestureDecorator<String>
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                motion = remember { BackGestureDecorator<String>() }
                val back: () -> Unit = { stack.removeAt(stack.lastIndex) }
                val scene = rememberSceneState(
                    entries = stack.map { key -> NavEntry(key) {
                        Box(Modifier.fillMaxSize()
                            .background(if (key == "home") Color.Blue else Color.Red)
                            .testTag(key)
                            .then(if (key == "home") Modifier.clickable { stack.add("other") } else Modifier))
                    } },
                    sceneStrategies = listOf(SinglePaneSceneStrategy()),
                    sceneDecoratorStrategies = listOf(motion),
                    onBack = back,
                )
                val display = rememberBackGestureState(
                    SceneInfo(scene.currentScene), scene.previousScenes.map { SceneInfo(it) },
                    canGoBack = stack.size > 1, predictiveBackEnabled = true,
                    onGestureStarted = { motion.beginGesture() },
                    onGestureCommitted = motion::holdExit,
                    onBack = back,
                )
                SideEffect { motion.display = display; motion.shared = shared }
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("viewport")) {
                    NavDisplay(
                        sceneState = scene, navigationEventState = display,
                        transitionEffects = NavDisplayTransitionEffects(dimAmount = 0f, blockInputDuringTransition = true),
                        transitionSpec = {
                            if (shared) slidePages(-1, true) else defaultTransitionSpec<String>().invoke(this)
                        },
                        popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                        predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                    )
                }
            }
        }
        compose.runOnIdle { owner.navigationEventDispatcher.addInput(system) }
        compose.mainClock.autoAdvance = false
        val viewport = compose.onNodeWithTag("viewport")
        fun frame(count: Int = 1) {
            repeat(count) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
        }
        fun redFraction(leadingRight: Boolean = true): Float {
            val image = viewport.captureToImage().toPixelMap()
            val row = (0 until image.width).map { image[it, image.height / 2] }
            assertTrue("Unpainted gap or mixed layers", row.all { it == Color.Blue || it == Color.Red })
            val split = if (leadingRight) row.dropWhile { it == Color.Blue }
                else row.dropWhile { it == Color.Red }
            assertTrue("The two scenes intersect or swap layer order",
                split.all { it == if (leadingRight) Color.Red else Color.Blue })
            return row.count { it == Color.Red }.toFloat() / row.size
        }
        fun pushPartial() {
            compose.onNodeWithTag("home").performClick()
            frame(4)
            val fraction = redFraction()
            assertTrue("Must interrupt actual partial entry, not a settled detail: $fraction", fraction in .01f.. .99f)
        }
        fun start(progress: Float) {
            compose.runOnIdle { system.start(edge, progress) }
            frame(4)
        }
        pushPartial()
        val before = redFraction()
        start(.25f)
        val during = redFraction()
        // A right-edge swipe must not drag over the forward scene a second time.
        // Interruption reverses the active entry direction instead.
        assertTrue("Animation did not move back toward home: before=$before during=$during", during <= before + .12f)
        assertEquals("Dock travel uses actual visible fraction of native entry", 1f - during,
            motion.visibleBackProgress()!!, .08f)
        compose.runOnIdle { system.progress(edge, .65f) }
        frame(5)
        assertTrue(redFraction() < during)
        if (commit) {
            compose.runOnIdle { system.complete() }
            frame(45)
            assertEquals(0f, redFraction(), .002f)
            compose.runOnIdle { assertEquals(listOf("home"), stack.toList()) }
        } else {
            compose.runOnIdle { system.cancel() }
            frame(4) // Cancel rollback itself is interrupted by another swipe.
            start(.40f)
            redFraction()
            compose.runOnIdle { system.cancel() }
            frame(45)
            assertEquals(1f, redFraction(), .002f)
            compose.runOnIdle { assertEquals(listOf("home", "other"), stack.toList()) }
            // Once settled, right-edge back must still reveal Home at the right.
            start(.40f)
            val ordinary = redFraction(leadingRight = edge != NavigationEvent.EDGE_RIGHT)
            assertEquals(.60f, ordinary, .03f)
            compose.runOnIdle { system.complete() }
            frame(45)
            assertEquals(0f, redFraction(), .002f)
            compose.runOnIdle { assertEquals(listOf("home"), stack.toList()) }
        }
        compose.runOnIdle { owner.navigationEventDispatcher.removeInput(system) }
    }

    @Test
    fun horizontalChildKeepsItsDragAndVerticalSwipeDoesNotPop() {
        var pops = 0
        var distance = 0f
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                rememberBackGestureState(NavigationEventInfo.None, emptyList(), true, true) { pops++ }
                Box(Modifier.fillMaxSize().testTag("page").horizontalBackGesture(owner.navigationEventDispatcher, true, null)) {
                    Box(Modifier.fillMaxSize().draggable(rememberDraggableState { distance += it }, Orientation.Horizontal))
                }
            }
        }
        compose.onNodeWithTag("page").performTouchInput {
            swipe(Offset(width * .25f, center.y), Offset(width * .75f, center.y))
            swipe(Offset(center.x, height * .25f), Offset(center.x, height * .75f))
        }
        compose.runOnIdle {
            assertTrue(distance > 0f)
            assertEquals(0, pops)
        }
    }

    @Test
    fun predictiveSwitchKeepsDisplayStateAndSystemBackCompletion() {
        var predictive by mutableStateOf(true)
        var pops = 0
        lateinit var display: NavigationEventState<NavigationEventInfo.None>
        val system = TestBackInput()
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                val state = rememberBackGestureState(NavigationEventInfo.None, emptyList(), true, predictive) { pops++ }
                SideEffect { display = state }
            }
        }
        val original = compose.runOnIdle {
            owner.navigationEventDispatcher.addInput(system)
            system.start()
            assertTrue(display.transitionState is NavigationEventTransitionState.InProgress)
            system.cancel()
            predictive = false
            display
        }
        compose.runOnIdle {
            assertSame(original, display)
            system.start()
            assertFalse(display.transitionState is NavigationEventTransitionState.InProgress)
            system.complete()
            assertEquals(1, pops)
            predictive = true
        }
        compose.runOnIdle {
            system.start()
            assertTrue(display.transitionState is NavigationEventTransitionState.InProgress)
            system.complete()
        }
        compose.runOnIdle {
            assertEquals(2, pops)
            owner.navigationEventDispatcher.removeInput(system)
        }
    }

    private class TestBackInput : NavigationEventInput() {
        fun start(edge: Int = NavigationEvent.EDGE_LEFT, progress: Float = .3f) {
            dispatchOnBackStarted(NavigationEvent(swipeEdge = edge))
            progress(edge, progress)
        }

        fun progress(edge: Int, fraction: Float) {
            dispatchOnBackProgressed(NavigationEvent(progress = fraction, swipeEdge = edge))
        }

        fun cancel() = dispatchOnBackCancelled()
        fun complete() = dispatchOnBackCompleted()
    }
}
