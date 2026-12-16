package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.NavigationEventTransitionState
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
    // NavDisplay remembers observers of its initial state. Keep that object for its entire lifetime
    // and send progress to a separate handler when predictive animation is disabled.
    val preview = rememberNavigationEventState(currentInfo, backInfo)
    val completion = rememberNavigationEventState(currentInfo, backInfo)
    NavigationBackHandler(preview, isBackEnabled = canGoBack && predictiveBackEnabled, onBackCompleted = onBack)
    NavigationBackHandler(completion, isBackEnabled = canGoBack && !predictiveBackEnabled, onBackCompleted = onBack)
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
        // Keep NavDisplay seeking until it has drawn the exact origin. Ending the
        // gesture at a non-zero fraction can seed the next slide with a stale offset.
        rollback = scope.launch {
            try {
                animate(event.progress, 0f, animationSpec = tween(120, easing = LinearOutSlowInEasing)) { value, _ ->
                    dispatchOnBackProgressed(
                        NavigationEvent(
                            swipeEdge = NavigationEvent.EDGE_NONE,
                            progress = value,
                            touchX = event.touchX,
                            touchY = event.touchY,
                        )
                    )
                }
                withFrameNanos { }
            } finally {
                cancel()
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
