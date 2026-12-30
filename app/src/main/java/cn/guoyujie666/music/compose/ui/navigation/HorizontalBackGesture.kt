package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneDecoratorStrategy
import androidx.navigation3.scene.SceneDecoratorStrategyScope
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.NavigationEventState
import androidx.navigationevent.compose.rememberNavigationEventState
import cn.guoyujie666.music.compose.core.model.BackGestureSettings
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val LocalBackGestures = compositionLocalOf { BackGestureSettings() }

private const val returnFraction = 0.25f

private fun slideDirection(edge: Int) = if (edge == NavigationEvent.EDGE_RIGHT) -1f else 1f

// Navigation3 owns the two scenes and their lifecycle. Keep interactive translation out
// of AnimatedContent's lookahead placement so a cancelled gesture cannot rebase a slide.
internal class BackGestureDecorator<T : Any> : SceneDecoratorStrategy<T> {
    var display by mutableStateOf<NavigationEventState<SceneInfo<T>>?>(null)
    var shared by mutableStateOf(false)
    private data class Exit(val key: Any, val direction: Float)
    private var departure by mutableStateOf<Exit?>(null)
    // Keep the commit keyed to the departing scene through NavDisplay's pop.
    // An interrupted native entry commits without creating a custom exit.
    private var gestureExitKey by mutableStateOf<Any?>(null)

    fun hasCommittedGestureExit(key: Any): Boolean = gestureExitKey == key
    private val mounted = mutableStateSetOf<Any>()
    private var previewKey by mutableStateOf<Any?>(null)
    private val nativeTransitions = mutableMapOf<Any, Transition<EnterExitState>>()
    private val sceneOffsets = mutableMapOf<Any, Float>()
    private var nativeEntryOwner by mutableStateOf<Any?>(null)
    private var nativeEntryBackFraction by mutableFloatStateOf(1f)

    /**
     * Miuix Navigation3 reverses an unfinished enter transition itself. That
     * animation is not the ordinary settled-scene predictive pop, so applying
     * our full-width drag on top moves the pages twice (opposite directions
     * for a right-edge gesture). Latch the owner before NavDisplay retargets.
     */
    fun beginGesture(allowNativeEntry: Boolean = true) {
        val owner = display?.currentInfo?.scene?.key
        val target = display?.backInfo?.lastOrNull()?.scene?.key
        val entering = owner != null && (
            nativeTransitions[owner]?.currentState == EnterExitState.PreEnter ||
                (owner !in mounted && target != null && target in mounted)
            )
        nativeEntryOwner = owner.takeIf { allowNativeEntry && entering }
        if (nativeEntryOwner != null) nativeEntryBackFraction = nativeEntryOwner?.let(sceneOffsets::get) ?: 1f
    }

    private fun nativeEntryActive(): Boolean =
        nativeEntryOwner != null && nativeEntryOwner == display?.currentInfo?.scene?.key

    private fun recordSceneOffset(key: Any, coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached || coordinates.size.width == 0) return
        val reveal = (coordinates.positionInRoot().x / coordinates.size.width).coerceIn(0f, 1f)
        sceneOffsets[key] = reveal
        if (nativeEntryOwner == key) nativeEntryBackFraction = reveal
    }

    // A retained exit belongs to one mounted scene, not to the next cover/gesture.
    // The dispatcher may already have started the next drag before NavDisplay
    // removes the previous outgoing scene.
    fun backProgress(ownerKey: Any?): Float? {
        val state = display ?: return null
        val active = activeBackProgress()
        if (active != null) return active.takeIf { state.currentInfo.scene.key == ownerKey }
        return if (ownerKey != null && departure?.key == ownerKey) 1f else null
    }

    fun activeBackProgress(): Float? {
        val gesture = display?.transitionState as? NavigationEventTransitionState.InProgress
        return gesture?.latestEvent?.progress?.coerceIn(0f, 1f)
    }

    // The NavDisplay target mounts a frame after the gesture starts. The
    // outgoing page remains full width until it is ready for translation.
    fun visibleBackProgress(): Float? {
        val gesture = display?.transitionState as? NavigationEventTransitionState.InProgress ?: return null
        if (nativeEntryActive()) return nativeEntryBackFraction
        val target = display?.backInfo?.lastOrNull()?.scene?.key
        return if (target != null && target in mounted) gesture.latestEvent.progress.coerceIn(0f, 1f) else 0f
    }

    fun activeBackFromRight(): Boolean {
        val gesture = display?.transitionState as? NavigationEventTransitionState.InProgress
        return !nativeEntryActive() && gesture?.latestEvent?.swipeEdge == NavigationEvent.EDGE_RIGHT
    }

    fun holdExit(edge: Int) {
        // The dispatcher goes idle before NavDisplay disposes the outgoing scene.
        previewKey = null
        gestureExitKey = display?.currentInfo?.scene?.key
        departure = if (nativeEntryActive()) null
        else display?.currentInfo?.scene?.let { Exit(it.key, slideDirection(edge)) }
    }

    override fun SceneDecoratorStrategyScope<T>.decorateScene(scene: Scene<T>): Scene<T> =
        PreviewScene(scene, this@BackGestureDecorator)

    private data class PreviewScene<T : Any>(
        val page: Scene<T>,
        val motion: BackGestureDecorator<T>,
    ) : Scene<T> by page {
        override val content: @Composable () -> Unit = {
            val nativeTransition = LocalNavAnimatedContentScope.current.transition
            DisposableEffect(motion, key, nativeTransition) {
                motion.nativeTransitions[key] = nativeTransition
                motion.mounted.add(key)
                val state = motion.display
                if (state?.transitionState is NavigationEventTransitionState.InProgress &&
                    key == state.backInfo.lastOrNull()?.scene?.key
                ) motion.previewKey = key
                onDispose {
                    motion.mounted.remove(key)
                    motion.nativeTransitions.remove(key)
                    motion.sceneOffsets.remove(key)
                    if (motion.nativeEntryOwner == key) motion.nativeEntryOwner = null
                    if (motion.previewKey == key) motion.previewKey = null
                    if (motion.departure?.key == key) motion.departure = null
                    if (motion.gestureExitKey == key) motion.gestureExitKey = null
                }
            }
            PlayerCoverScene(Modifier.fillMaxSize().onGloballyPositioned {
                motion.recordSceneOffset(key, it)
            }.graphicsLayer {
                val state = motion.display
                val gesture = state?.transitionState as? NavigationEventTransitionState.InProgress
                val exit = motion.departure
                val target = state?.backInfo?.lastOrNull()?.scene?.key
                // A cancelled preview may survive briefly behind a transparent player.
                if (motion.shared && gesture == null && key == motion.previewKey && key == target) {
                    alpha = 0f
                }
                translationX = if (exit?.key == key) exit.direction * size.width
                // NavDisplay needs a frame to compose the destination and both cover anchors.
                else if (gesture == null || motion.nativeEntryActive() || target == null || target !in motion.mounted) 0f else {
                    val event = gesture.latestEvent
                    val progress = event.progress.coerceIn(0f, 1f)
                    val offset = when {
                        key == state.currentInfo.scene.key -> progress
                        motion.shared && key == target -> progress - 1f
                        else -> 0f
                    }
                    slideDirection(event.swipeEdge) * size.width * offset
                }
            }, sceneKey = key) {
                page.content()
            }
        }
    }
}

@Composable
internal fun <T : NavigationEventInfo> rememberBackGestureState(
    currentInfo: T,
    backInfo: List<T>,
    canGoBack: Boolean,
    predictiveBackEnabled: Boolean,
    allowScenePreview: Boolean = true,
    onGestureStarted: () -> Unit = {},
    onGestureCommitted: (Int) -> Unit = {},
    onBack: () -> Unit,
): NavigationEventState<T> {
    // The system can cancel at a nonzero fraction. Give NavDisplay its own input so
    // both system and app gestures can render the exact origin before going idle.
    val parent = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
    val owner = remember {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
    }
    val preview = rememberNavigationEventState(currentInfo, backInfo)
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
        NavigationBackHandler(preview, onBackCompleted = onBack)
    }
    val scope = rememberCoroutineScope()
    val enabled = rememberUpdatedState(predictiveBackEnabled)
    val previewAllowed = rememberUpdatedState(allowScenePreview)
    val started = rememberUpdatedState(onGestureStarted)
    val complete = rememberUpdatedState(onBack)
    val holdExit = rememberUpdatedState(onGestureCommitted)
    val input = remember { HorizontalBackInput(owner.navigationEventDispatcher) }
    val handler = remember(parent) {
        object : NavigationEventHandler<T>(currentInfo, canGoBack) {
            override fun onBackStarted(event: NavigationEvent) {
                input.dispose()
                if (previewAllowed.value && (enabled.value || event.swipeEdge == NavigationEvent.EDGE_NONE) && input.start(event)) {
                    started.value()
                }
            }

            override fun onBackProgressed(event: NavigationEvent) {
                if (input.active) input.progress(event)
            }

            override fun onBackCancelled() = input.cancelPreview(scope)

            override fun onBackCompleted() {
                if (input.active) input.finishSwipe(scope) { holdExit.value(it) } else complete.value()
            }
        }
    }
    SideEffect {
        handler.setInfo(currentInfo, backInfo)
        handler.isBackEnabled = canGoBack
    }
    DisposableEffect(parent, input) {
        owner.navigationEventDispatcher.addInput(input)
        parent.addHandler(handler)
        onDispose {
            handler.remove()
            input.dispose()
            owner.navigationEventDispatcher.removeInput(input)
        }
    }
    return preview
}

@Composable
internal fun Modifier.horizontalBackGesture(
    dispatcher: NavigationEventDispatcher,
    enabled: Boolean,
    route: NavKey?,
): Modifier {
    if (!enabled) return this
    val scope = rememberCoroutineScope()
    val input = remember(dispatcher, route) { HorizontalBackInput(dispatcher) }
    DisposableEffect(dispatcher, input) {
        dispatcher.addInput(input)
        onDispose {
            input.dispose()
            dispatcher.removeInput(input)
        }
    }

    return pointerInput(input) {
        awaitEachGesture {
            // Leave the down event alone, so taps and vertical scrolling still reach their targets.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // A new drag must not reuse a preview that is still returning to its origin.
            if (down.type != PointerType.Touch || input.active) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            try {
                while (true) {
                    // Let horizontal controls claim a drag first. Once we own it, continue even
                    // when the animated page stops accepting touches during predictive back.
                    val pass = if (input.active) PointerEventPass.Initial else PointerEventPass.Main
                    val event = awaitPointerEvent(pass)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.any { it.id != down.id && it.pressed }) break
                    // Clickable rows consume the down event. Only claimed moves or an up cancel us.
                    if (change.pressed && change.position == change.previousPosition) continue
                    if (change.isConsumed) break
                    val delta = change.position - down.position
                    // Measure against the page width, independently of the release threshold.
                    val progress = (delta.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    if (!change.pressed) {
                        if (input.active) {
                            change.consume()
                            if (progress >= returnFraction) input.finishSwipe(scope)
                        }
                        break
                    }
                    if (!input.active) {
                        val vertical = abs(delta.y)
                        if (delta.x < -slop || (vertical > slop && vertical >= delta.x)) break
                        if (delta.x <= slop || delta.x < vertical * 1.25f) continue
                        // This app gesture may start anywhere; Android's own events keep their edge.
                        if (!input.start(NavigationEvent(swipeEdge = NavigationEvent.EDGE_NONE, touchX = down.position.x, touchY = down.position.y))) break
                    }
                    change.consume()
                    input.progress(
                        NavigationEvent(
                            swipeEdge = NavigationEvent.EDGE_NONE,
                            progress = progress,
                            touchX = change.position.x,
                            touchY = change.position.y,
                            frameTimeMillis = change.uptimeMillis,
                        ),
                    )
                }
            } finally {
                if (!input.finishing) input.cancel()
            }
        }
    }
}

private class HorizontalBackInput(private val dispatcher: NavigationEventDispatcher) : NavigationEventInput() {
    private var lastEvent: NavigationEvent? = null
    val active: Boolean get() = lastEvent != null
    private var settleJob: Job? = null

    fun start(event: NavigationEvent): Boolean {
        if (!dispatcher.isEnabled || dispatcher.transitionState.value is NavigationEventTransitionState.InProgress) return false
        dispatchOnBackStarted(event)
        lastEvent = event
        return true
    }

    fun progress(event: NavigationEvent) {
        lastEvent = event
        dispatchOnBackProgressed(event)
    }

    fun commit() {
        lastEvent = null
        dispatchOnBackCompleted()
    }

    var finishing = false
        private set

    fun finishSwipe(scope: CoroutineScope, beforeCommit: (Int) -> Unit = {}) {
        val event = lastEvent ?: return
        // App drags have already settled in the parent dispatcher. System gestures
        // usually complete at a partial fraction and still need the remaining slide.
        if (event.progress >= 1f || event.progress <= 0f) {
            if (event.progress >= 1f) beforeCommit(event.swipeEdge)
            commit()
            return
        }
        finishing = true
        settleJob = scope.launch {
            try {
                animate(event.progress, 1f, animationSpec = tween(150, easing = LinearOutSlowInEasing)) { value, _ ->
                    dispatchOnBackProgressed(NavigationEvent(swipeEdge = event.swipeEdge, progress = value))
                }
                // Publish the fully settled preview before Navigation3 consumes the pop.
                withFrameNanos { }
                if (lastEvent === event) {
                    beforeCommit(event.swipeEdge)
                    commit()
                }
            } finally {
                finishing = false
                if (lastEvent === event) cancel()
            }
        }
    }

    fun cancelPreview(scope: CoroutineScope) {
        val event = lastEvent ?: return
        if (event.progress <= 0f) {
            cancel()
            return
        }
        // Both system and app cancellations settle here, with only one animation.
        settleJob = scope.launch {
            try {
                animate(event.progress, 0f, animationSpec = tween(120, easing = LinearOutSlowInEasing)) { value, _ ->
                    dispatchOnBackProgressed(
                        NavigationEvent(
                            swipeEdge = event.swipeEdge,
                            progress = value,
                            touchX = event.touchX,
                            touchY = event.touchY,
                        )
                    )
                }
                withFrameNanos { }
            } finally {
                // A second gesture may have replaced the one whose rollback was cancelled.
                if (lastEvent === event) cancel()
            }
        }
    }

    fun cancel() {
        if (!active) return
        lastEvent = null
        dispatchOnBackCancelled()
    }

    fun dispose() {
        settleJob?.cancel()
        cancel()
    }
}
