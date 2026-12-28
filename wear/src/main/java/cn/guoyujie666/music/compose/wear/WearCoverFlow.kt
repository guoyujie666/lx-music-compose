package cn.guoyujie666.music.compose.wear

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Flip edge-on to the same, unmirrored image as the phone's shared cover.
internal fun wearCoverFlip(progress: Float): Float =
    if (progress < .5f) progress * 180f else (progress - 1f) * 180f

/** Accumulate partial crown detents and discard outward overscroll at either end. */
internal class CoverCrownSteps {
    private var remainder = 0f
    fun reset() { remainder = 0f }
    fun advance(pixels: Float, threshold: Float, from: Int, last: Int): Int {
        if (!pixels.isFinite() || threshold <= 0f || last < 0) return from
        if (from == 0 && pixels < 0 || from == last && pixels > 0) {
            reset()
            return from
        }
        if (pixels * remainder < 0) reset()
        val total = remainder + pixels
        val steps = (total / threshold).toInt()
        remainder = total % threshold
        return (from.toLong() + steps).coerceIn(0L, last.toLong()).toInt()
    }
}

/** The gallery and top-level player pager are siblings, never nested horizontal scrollers. */
@Composable
internal fun WearCoverFlowHost(
    playback: WearPlaybackState,
    onAction: ((WearPlaybackAction) -> Unit)?,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
    routeVisible: Boolean,
    playerVisible: Boolean,
    onShowPlayer: () -> Unit,
    onBrowse: () -> Unit,
    player: @Composable () -> Unit,
) {
    val queue = playback.queue
    if (queue.isEmpty()) { player(); return }
    val initialIndex = playback.currentQueueIndex?.coerceIn(queue.indices) ?: 0
    val currentTrack = queue[initialIndex]
    var flying by remember { mutableStateOf<WearTrack?>(null) }
    var bypassFlip by remember { mutableStateOf(false) }
    val noMotion = wearCoverReduceMotion()
    val transition = updateTransition(expanded, label = "cover-flow detail")
    val progress = transition.animateFloat(
        transitionSpec = { tween(if (noMotion || bypassFlip) 0 else 320, easing = FastOutSlowInEasing) },
        label = "cover flip",
    ) { if (it) 1f else 0f }
    val moving = transition.currentState != transition.targetState || transition.isRunning
    BackHandler(enabled = expanded && playerVisible && routeVisible) {
        flying = currentTrack
        bypassFlip = false
        setExpanded(false)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val coverSize = minOf(maxWidth * .60f, maxHeight * .53f)
        val top = maxHeight * .135f
        if (expanded || moving) Box(Modifier.fillMaxSize().testTag("wear-flow-detail")) { player() }
        if (!expanded || moving) {
            WearCoverGallery(
                queue = queue, initialIndex = initialIndex, coverSize = coverSize, top = top,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress.value },
                interactive = !expanded && !moving && routeVisible,
                canOpen = onAction != null, hideCentre = moving && flying != null,
                onSelect = { index, track ->
                    // An incoming queue update must never play a different row.
                    if (!expanded && !moving && queue.getOrNull(index) == track && onAction != null) {
                        flying = track
                        bypassFlip = false
                        // Opening the currently playing/paused song must not seek it back to zero.
                        if (index != playback.currentQueueIndex) onAction(WearPlaybackAction.PlayQueueItem(index))
                        setExpanded(true)
                        onShowPlayer()
                    }
                },
                onBrowse = {
                    flying = null
                    bypassFlip = true
                    setExpanded(true)
                    onBrowse()
                },
            )
        }
        val track = flying
        if (moving) {
            if (track != null && !noMotion && !bypassFlip) {
                WearTrackCover(
                    artworkUri = track.coverRef(), size = coverSize, imageSizePx = 288,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = top).graphicsLayer {
                        val t = progress.value
                        rotationY = wearCoverFlip(t)
                        cameraDistance = 14f * density
                        val endScale = maxOf(constraints.maxWidth, constraints.maxHeight) / size.width.coerceAtLeast(1f)
                        scaleX = 1f + (endScale - 1f) * t
                        scaleY = scaleX
                        translationY = (constraints.maxHeight / 2f - top.toPx() - size.height / 2f) * t
                        // Reveal the already-composed original blurred playback surface.
                        alpha = ((1f - t) / .35f).coerceIn(0f, 1f)
                    },
                )
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            })
        }
    }
}

private fun WearTrack.coverRef() = artworkUri ?: mediaId?.takeIf(::isLocalAudioReference)

@Composable
private fun WearCoverGallery(
    queue: List<WearTrack>, initialIndex: Int, coverSize: androidx.compose.ui.unit.Dp,
    top: androidx.compose.ui.unit.Dp, modifier: Modifier, interactive: Boolean, canOpen: Boolean,
    hideCentre: Boolean, onSelect: (Int, WearTrack) -> Unit, onBrowse: () -> Unit,
) {
    // Bundle-saveable stable keys keep the centered song when the queue is edited.
    // Duplicates remain distinct; keys are built on queue changes, never on scroll frames.
    val keys = remember(queue) {
        val occurrences = HashMap<String, Int>()
        queue.map { track ->
            val id = track.mediaId ?: "${track.title.length}:${track.title}${track.artist}"
            val ordinal = occurrences[id] ?: 0
            occurrences[id] = ordinal + 1
            "${id.length}:$id:$ordinal"
        }
    }
    val pager = rememberPagerState(initialPage = initialIndex) { queue.size }
    val scope = rememberCoroutineScope()
    val crown = remember { CoverCrownSteps() }
    val focus = remember { FocusRequester() }
    val threshold = with(LocalDensity.current) { 26.dp.toPx() }
    var jump by remember { mutableStateOf<Job?>(null) }
    var crownTarget by remember { mutableIntStateOf(initialIndex) }
    fun moveTo(index: Int) {
        jump?.cancel()
        crownTarget = index
        jump = scope.launch { pager.animateScrollToPage(index) }
    }
    val selected = pager.currentPage.coerceIn(queue.indices)
    val track = queue[selected]
    val latestQueue by rememberUpdatedState(queue)
    val latestSelect by rememberUpdatedState(onSelect)
    LaunchedEffect(interactive) {
        if (interactive) focus.requestFocus() else { jump?.cancel(); crown.reset() }
    }
    val input = if (interactive) Modifier.onRotaryScrollEvent { event ->
        val base = if (jump?.isActive == true) crownTarget.coerceIn(queue.indices) else selected
        val next = crown.advance(event.verticalScrollPixels, threshold, base, queue.lastIndex)
        if (next != base) moveTo(next)
        true
    }.focusRequester(focus).focusable() else Modifier
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.background).then(input).testTag("wear-flow-gallery")) {
        val sidePadding = (maxWidth - coverSize) / 2
        HorizontalPager(
            state = pager, key = { keys[it] }, pageSize = PageSize.Fixed(coverSize), pageSpacing = -coverSize * .38f,
            contentPadding = PaddingValues(horizontal = sidePadding), beyondViewportPageCount = 1,
            userScrollEnabled = interactive,
            modifier = Modifier.fillMaxWidth().offset(y = top).height(coverSize).testTag("wear-flow-covers"),
        ) { index ->
            val cover = queue[index]
            val label = stringResource(R.string.cover_flow_open, cover.title)
            // Offset is sampled in the GPU layer, not by decomposing the whole playlist every frame.
            WearTrackCover(cover.coverRef(), size = coverSize, imageSizePx = 288,
                modifier = Modifier.zIndex(-abs(index - selected).toFloat())
                    .graphicsLayer {
                        val offset = (index - pager.currentPage) - pager.currentPageOffsetFraction
                        val distance = abs(offset).coerceIn(0f, 1f)
                        rotationY = -58f * offset.coerceIn(-1f, 1f)
                        cameraDistance = 12f * density
                        scaleX = 1f - .16f * distance
                        scaleY = scaleX
                        alpha = if (hideCentre && index == selected) 0f else 1f - .29f * distance
                    }
                    .testTag("wear-flow-card-$index").semantics { contentDescription = label }
                    .clickable(enabled = interactive && canOpen, role = Role.Button) {
                        if (index != pager.settledPage || pager.isScrollInProgress) moveTo(index)
                        else if (latestQueue.getOrNull(index) == cover) latestSelect(index, cover)
                    },
            )
        }
        Column(Modifier.align(Alignment.TopCenter).offset(y = top + coverSize + 3.dp).fillMaxWidth(.73f),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.align(Alignment.BottomCenter).heightIn(min = 40.dp)
            .clickable(enabled = interactive, role = Role.Button, onClick = onBrowse)
            .padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.cover_flow_browse), style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                    .padding(horizontal = 13.dp, vertical = 2.dp))
        }
    }
}
