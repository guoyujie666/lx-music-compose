package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation3.runtime.NavKey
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

@Composable
internal fun <T : NavigationEventInfo> rememberBackGestureState(
    currentInfo: T,
    backInfo: List<T>,
    canGoBack: Boolean,
    predictiveBackEnabled: Boolean,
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
    val complete = rememberUpdatedState(onBack)
    val input = remember { HorizontalBackInput(owner.navigationEventDispatcher) }
    val handler = remember(parent) {
        object : NavigationEventHandler<T>(currentInfo, canGoBack) {
            override fun onBackStarted(event: NavigationEvent) {
                input.dispose()
                if (enabled.value) input.start(event)
            }

            override fun onBackProgressed(event: NavigationEvent) {
                if (input.active) input.progress(event)
            }

            override fun onBackCancelled() = input.cancelPreview(scope)

            override fun onBackCompleted() {
                if (input.active) input.commit() else complete.value()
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
                            if (progress >= returnFraction) input.commit()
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
                input.cancelPreview(scope)
            }
        }
    }
}

private class HorizontalBackInput(private val dispatcher: NavigationEventDispatcher) : NavigationEventInput() {
    private var lastEvent: NavigationEvent? = null
    val active: Boolean get() = lastEvent != null
    private var rollback: Job? = null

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

    fun cancelPreview(scope: CoroutineScope) {
        val event = lastEvent ?: return
        if (event.progress <= 0f) {
            cancel()
            return
        }
        // Keep NavDisplay seeking until it has drawn the exact origin. Ending the
        // gesture at a non-zero fraction can seed the next slide with a stale offset.
        rollback = scope.launch {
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

    private fun cancel() {
        if (!active) return
        lastEvent = null
        dispatchOnBackCancelled()
    }

    fun dispose() {
        rollback?.cancel()
        cancel()
    }
}
