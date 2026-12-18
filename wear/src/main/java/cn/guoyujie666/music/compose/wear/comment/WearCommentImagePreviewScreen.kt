package cn.guoyujie666.music.compose.wear.comment

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.GestureInclusion
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.wear.LocalWearArtworkOverride
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearHorizontalPager
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

/**
 * Fullscreen image gallery preview for comment attachments.
 * Supports HorizontalPager swiping between images, double-tap zoom, pinch/pan gestures, and
 * rotary crown zoom while capping image decode size to 512px for watch RAM safety.
 */
@Composable
internal fun WearCommentImagePreviewScreen(
    images: List<String>,
    initialIndex: Int = 0,
    initialScale: Float = 1f,
) {
    if (images.isEmpty()) return
    if (images.size == 1) {
        ZoomableImagePage(images.first(), 1, 1, initialScale)
        return
    }
    val clampedStart = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = clampedStart, pageCount = { images.size })

    WearHorizontalPager(pagerState, PreviewGestures) { page ->
        ZoomableImagePage(
            imageUrl = images[page],
            pageNumber = page + 1,
            totalPages = images.size,
            initialScale = initialScale,
        )
    }
}

// Unlike a regular pager, a gallery may open directly on any image.
private object PreviewGestures : GestureInclusion {
    fun startsAtEdge(x: Float, width: Int) = x <= width * PagerDefaults.LeftEdgeZoneFraction

    override fun ignoreGestureStart(offset: Offset, layoutCoordinates: LayoutCoordinates): Boolean =
        startsAtEdge(offset.x, layoutCoordinates.size.width)
}

@Composable
private fun ZoomableImagePage(
    imageUrl: String,
    pageNumber: Int,
    totalPages: Int,
    initialScale: Float,
) {
    val context = LocalContext.current
    val overrideBmp = LocalWearArtworkOverride.current(imageUrl)
    var scale by remember(imageUrl, initialScale) { mutableFloatStateOf(initialScale.coerceIn(1f, 4f)) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    val focusRequester = remember { FocusRequester() }
    var edgeGesture by remember { mutableStateOf(false) }
    val transform = rememberTransformableState { _, zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 4f)
        val limit = 160f * (scale - 1f)
        offset = if (scale > 1.02f) {
            Offset(
                x = (offset.x + pan.x).coerceIn(-limit, limit),
                y = (offset.y + pan.y).coerceIn(-limit, limit),
            )
        } else Offset.Zero
    }

    LaunchedEffect(imageUrl) {
        runCatching { focusRequester.requestFocus() }
    }

    ScreenScaffold(modifier = Modifier.testTag("wear-comment-image-preview")) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onRotaryScrollEvent { event ->
                    val step = when {
                        event.verticalScrollPixels > 0f -> 0.25f
                        event.verticalScrollPixels < 0f -> -0.25f
                        else -> 0f
                    }
                    if (step != 0f) {
                        val next = (scale + step).coerceIn(1f, 4f)
                        scale = next
                        if (next <= 1.02f) offset = Offset.Zero
                        true
                    } else false
                }
                .focusRequester(focusRequester)
                .focusable()
                .pointerInput(imageUrl) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.4f
                            }
                        },
                    )
                }
                .pointerInput(imageUrl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        edgeGesture = PreviewGestures.startsAtEdge(down.position.x, size.width)
                    }
                }
                // Let the pager and the navigation host own ordinary one-finger drags.
                .transformable(state = transform, canPan = { !edgeGesture && scale > 1.02f }),
            contentAlignment = Alignment.Center,
        ) {
            val imageModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }

            if (overrideBmp != null) {
                Image(
                    bitmap = overrideBmp,
                    contentDescription = stringResource(R.string.comment_image_preview),
                    contentScale = ContentScale.Fit,
                    modifier = imageModifier,
                )
            } else {
                AsyncImage(
                    model = remember(context, imageUrl) {
                        ImageRequest.Builder(context)
                            .data(imageUrl)
                            .size(512)
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = stringResource(R.string.comment_image_preview),
                    contentScale = ContentScale.Fit,
                    modifier = imageModifier,
                )
            }

            // Compact top/bottom overlay pill showing page count or zoom reset
            if (totalPages > 1 || scale > 1.05f) {
                val badgeText = if (scale > 1.05f) {
                    "%.1fx".format(scale)
                } else {
                    "$pageNumber / $totalPages"
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable {
                            scale = 1f
                            offset = Offset.Zero
                        }
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
