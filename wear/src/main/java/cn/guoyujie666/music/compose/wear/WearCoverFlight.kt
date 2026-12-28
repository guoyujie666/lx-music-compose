package cn.guoyujie666.music.compose.wear

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

internal data class WearCoverFlight(val bitmap: ImageBitmap, val from: Rect)

internal data class WearCoverFlightFrame(
    val translation: Offset, val scale: Float, val rotationY: Float, val alpha: Float,
)

internal fun wearCoverFlightFrame(from: Rect, origin: Offset, width: Float, height: Float, fraction: Float): WearCoverFlightFrame {
    val t = fraction.coerceIn(0f, 1f)
    val center = from.center - origin
    return WearCoverFlightFrame(
        translation = Offset(lerp(center.x, width * .5f, t) - from.width * .5f,
            lerp(center.y, height * .5f, t) - from.height * .5f),
        scale = lerp(1f, maxOf(width / from.width, height / from.height), t),
        rotationY = wearCoverFlip(t),
        alpha = 1f - ((t - .55f) / .45f).coerceIn(0f, 1f),
    )
}

/** The real Now Playing page is immediately underneath this one short-lived layer.
 * Horologist's player has a full-window artwork backdrop, not a small cover target.
 * Animate directly from the selected card to that window, revealing its cached blur. */
@Composable
internal fun WearCoverFlightLayer(flight: WearCoverFlight, onFinish: () -> Unit) {
    val progress = remember(flight) { Animatable(0f) }
    val latestFinish by rememberUpdatedState(onFinish)
    val reduced = wearCoverReduceMotion()
    var windowOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(flight) {
        if (!reduced) progress.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        latestFinish()
    }
    if (reduced) return
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { windowOrigin = it.positionInRoot() }) {
        val density = LocalDensity.current
        val from = flight.from
        val sourceWidth = with(density) { from.width.toDp() }
        val sourceHeight = with(density) { from.height.toDp() }
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        Image(flight.bitmap, null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(sourceWidth, sourceHeight).testTag("wear-cover-flight").graphicsLayer {
                val t = progress.value
                val frame = wearCoverFlightFrame(from, windowOrigin, width, height, t)
                translationX = frame.translation.x
                translationY = frame.translation.y
                rotationY = frame.rotationY
                cameraDistance = 12f * this.density
                // On rectangular screens fill the backdrop with uniform cover scaling, no stretch.
                scaleX = frame.scale
                scaleY = frame.scale
                alpha = frame.alpha
                shape = RoundedCornerShape(10.dp * (1f - t))
                clip = true
            })
    }
}
