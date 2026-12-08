package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.navigation.LocalBackGestures
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ThumbnailCorner = 8.dp

// Identity is per displayed attachment, not per URL: the same image may occur in both tabs.
internal class CommentImageOrigin(val url: String) {
    var bounds by mutableStateOf<CommentImageBounds?>(null)
    var aspect by mutableFloatStateOf(0f)
    var thumbnail: BitmapPainter? = null
}

@Composable
internal fun CommentImages(
    images: List<String>, active: CommentImageOrigin?, onOpen: (CommentImageOrigin) -> Unit, onSave: (String) -> Unit
) {
    images.forEachIndexed { index, url ->
        key(index, url) {
            Spacer(Modifier.height(6.dp))
            CommentImageThumbnail(if (url.startsWith("//")) "https:$url" else url, active, onOpen, onSave)
        }
    }
}

@Composable
private fun CommentImageThumbnail(
    url: String, active: CommentImageOrigin?, onOpen: (CommentImageOrigin) -> Unit, onSave: (String) -> Unit
) {
    val origin = remember(url) { CommentImageOrigin(url) }
    val context = LocalContext.current
    val request = remember(context, url) { ImageRequest.Builder(context).data(url).crossfade(false).build() }
    var failed by remember(url) { mutableStateOf(false) }
    DisposableEffect(origin) { onDispose { origin.bounds = null } }

    val shape = RoundedCornerShape(ThumbnailCorner)
    val description = t("comment_image_preview")
    val thumbnailSize = if (origin.aspect > 0f) {
        Modifier.sizeIn(maxWidth = 192.dp, maxHeight = 148.dp).aspectRatio(origin.aspect.coerceIn(0.12f, 8f))
    } else Modifier.size(116.dp, 88.dp)
    Box(
        modifier = thumbnailSize
            .onGloballyPositioned { coordinates ->
                val full = Rect(coordinates.localToRoot(Offset.Zero), coordinates.size.toSize())
                val aspect = origin.aspect
                val image = if (aspect > 0f) fitCommentImage(full, aspect) else full
                val visible = coordinates.boundsInRoot().intersect(image)
                origin.bounds = if (visible.isEmpty) null else CommentImageBounds(image, visible)
            }
            .graphicsLayer { alpha = if (active === origin) 0f else 1f }
            .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClickLabel = description, enabled = active == null,
                onLongClickLabel = t("comment_image_save"), onLongClick = { onSave(url) },
                onClick = { onOpen(origin) }
            ),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = description,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                failed = false
                val image = state.result.image
                if (image.width > 0 && image.height > 0) {
                    origin.aspect = image.width.toFloat() / image.height
                }
                origin.thumbnail = (image as? BitmapImage)?.bitmap?.asImageBitmap()?.let { BitmapPainter(it) }
            },
            onError = { failed = true }
        )
        if (failed) Icon(Icons.Default.Image, contentDescription = null)
    }
}

/** Runs in the same layout as the list so both sides of the transition share its coordinate space. */
@Composable
internal fun CommentImagePreview(
    origin: CommentImageOrigin, onClosed: () -> Unit, onSave: (String) -> Unit, modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val closeCallback by rememberUpdatedState(onClosed)
    val saveCallback by rememberUpdatedState(onSave)
    val motion = remember(origin) { ImagePreviewMotion() }
    var zoom by remember(origin) { mutableStateOf(CommentImageZoom()) }
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    var attempt by remember(origin) { mutableIntStateOf(0) }
    val request = remember(context, origin, attempt) {
        ImageRequest.Builder(context).data(origin.url).size(2048, 2048).scale(Scale.FIT).crossfade(false).build()
    }
    val painter = key(attempt) { rememberAsyncImagePainter(request, contentScale = ContentScale.Fit) }
    val painterState by painter.state.collectAsState()
    val knownAspect = origin.aspect.takeIf { it > 0f }
        ?: painter.intrinsicSize.let { size ->
            if (size.isSpecified && size.width.isFinite() && size.height.isFinite() && size.width > 0f && size.height > 0f)
                size.width / size.height else 1f
        }
    val aspect by rememberUpdatedState(knownAspect)
    val thumb = origin.thumbnail
    val canDrawImage = thumb != null || painterState is AsyncImagePainter.State.Success

    fun settle(target: Float) {
        motion.animation?.cancel()
        motion.animation = scope.launch {
            val duration = if (target == 0f) 240 else 280
            animate(
                initialValue = motion.reveal, targetValue = target,
                animationSpec = tween((duration * kotlin.math.abs(target - motion.reveal)).roundToInt(), easing = FastOutSlowInEasing)
            ) { value, _ -> motion.reveal = value }
            if (target == 0f) closeCallback()
        }
    }

    fun close() {
        if (motion.closing) return
        motion.closing = true
        motion.dragging = false
        settle(0f)
    }

    LaunchedEffect(origin) { if (!motion.dragging && !motion.closing) settle(1f) }
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val predictiveBackEnabled by rememberUpdatedState(LocalBackGestures.current.predictiveBackEnabled)
    DisposableEffect(dispatcher, motion) {
        val handler = object : NavigationEventHandler<NavigationEventInfo>(
            NavigationEventInfo.None, isBackEnabled = true, isForwardEnabled = false
        ) {
            private var startReveal = 1f

            override fun onBackStarted(event: NavigationEvent) {
                if (!predictiveBackEnabled || motion.closing) return
                motion.animation?.cancel()
                motion.dragging = true
                startReveal = motion.reveal
            }

            override fun onBackProgressed(event: NavigationEvent) {
                if (motion.dragging) motion.reveal = predictiveImageReveal(startReveal, event.progress)
            }

            override fun onBackCancelled() {
                if (motion.dragging) {
                    motion.dragging = false
                    settle(1f)
                }
            }

            override fun onBackCompleted() = close()
        }
        // Keep the page's navigation handler out of this gesture, even when it was registered later.
        dispatcher?.addHandler(handler, NavigationEventDispatcher.PRIORITY_OVERLAY)
        onDispose { if (dispatcher != null) handler.remove() }
    }

    val description = t("comment_image_preview")
    val saveLabel = t("comment_image_save")
    Box(
        modifier = modifier.clipToBounds().onGloballyPositioned { viewportOrigin = it.localToRoot(Offset.Zero) }
            .semantics { paneTitle = description },
    ) {
        Canvas(
            Modifier.fillMaxSize().semantics {
                contentDescription = description
                onLongClick(label = saveLabel) { saveCallback(origin.url); true }
            }
                .pointerInput(origin) {
                    detectTransformGestures(panZoomLock = true) { centroid, pan, change, _ ->
                        if (!motion.dragging && !motion.closing && motion.reveal >= 0.98f) {
                            val viewport = size.toSize()
                            val fitted = fitCommentImage(Rect(Offset.Zero, viewport), aspect)
                            zoom = zoom.transform(fitted, viewport, centroid, change, pan)
                        }
                    }
                }
                .pointerInput(origin) {
                    detectTapGestures(onLongPress = { position ->
                        if (!motion.dragging && !motion.closing && motion.reveal >= 0.98f) {
                            val viewport = size.toSize()
                            val fitted = fitCommentImage(Rect(Offset.Zero, viewport), aspect)
                            if (zoom.rect(fitted, viewport).contains(position)) saveCallback(origin.url)
                        }
                    }, onDoubleTap = { position ->
                        if (!motion.dragging && !motion.closing && motion.reveal >= 0.98f) {
                            val viewport = size.toSize()
                            val fitted = fitCommentImage(Rect(Offset.Zero, viewport), aspect)
                            zoom = if (zoom.scale > 1.01f) CommentImageZoom() else
                                zoom.transform(fitted, viewport, position, 2.5f, Offset.Zero)
                        }
                    })
                }
        ) {
            val progress = motion.reveal
            drawRect(Color.Black.copy(alpha = 0.96f * progress))
            val viewport = Rect(Offset.Zero, size)
            val fitted = fitCommentImage(viewport, aspect)
            val source = origin.bounds?.relativeTo(viewportOrigin)
            val opened = zoom.rect(fitted, size)
            val frame = commentImageFrame(source, viewport, opened, progress)
            val displayPainter = if (painterState is AsyncImagePainter.State.Success) painter else thumb
            if (displayPainter != null && !frame.image.isEmpty && !frame.clip.isEmpty) {
                clipRect(frame.clip.left, frame.clip.top, frame.clip.right, frame.clip.bottom) {
                    val radius = ThumbnailCorner.toPx() * (1f - progress)
                    val drawImage: () -> Unit = {
                        translate(frame.image.left, frame.image.top) {
                            with(displayPainter) { draw(frame.image.size, alpha = frame.alpha) }
                        }
                    }
                    if (radius > 0f) {
                        val path = Path().apply { addRoundRect(RoundRect(frame.image, CornerRadius(radius))) }
                        clipPath(path) { drawImage() }
                    } else drawImage()
                }
            }
        }
        if (!canDrawImage && motion.reveal >= 0.98f) {
            if (painterState is AsyncImagePainter.State.Error) {
                TextButton(onClick = { attempt++ }, modifier = Modifier.align(Alignment.Center)) {
                    Text(t("retry"), color = Color.White)
                }
            } else AppLoadingIndicator(modifier = Modifier.align(Alignment.Center), color = Color.White)
        }
        IconButton(
            onClick = ::close,
            enabled = !motion.closing && !motion.dragging,
            modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
                .graphicsLayer { alpha = motion.reveal }.background(Color.Black.copy(alpha = 0.45f), CircleShape)
        ) {
            Icon(Icons.Default.Close, contentDescription = t("comment_image_close"), tint = Color.White)
        }
    }
}

private class ImagePreviewMotion {
    var reveal by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    var closing by mutableStateOf(false)
    var animation: Job? = null
}
