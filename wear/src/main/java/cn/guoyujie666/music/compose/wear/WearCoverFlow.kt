package cn.guoyujie666.music.compose.wear

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.runtime.saveable.rememberSaveable
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.RotarySnapLayoutInfoProvider
import androidx.wear.compose.foundation.rotary.rotaryScrollable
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

/**
 * Two local pages owned by My playlists. Opening a list is explicit, while
 * dragging down in the gallery goes back with the finger. The catalogue's
 * scroll state lives in the pager's saveable state, not in the player route.
 */
@Composable
internal fun WearPlaylistFlowPages(
    library: WearLibraryUiState, currentMediaId: String?, canPlay: Boolean, routeVisible: Boolean,
    onPlay: (String, List<MusicInfo>, Int) -> Unit,
    onDetails: (String) -> Unit,
    resolveArtwork: suspend (MusicInfo) -> String? = { null },
    lists: @Composable ((String) -> Unit) -> Unit,
) {
    val artworkLookup = remember(resolveArtwork) { WearPlaylistArtworkLookup(resolveArtwork) }
    var listId by rememberSaveable { mutableStateOf<String?>(null) }
    val pages = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val reduceMotion = wearCoverReduceMotion()
    fun go(page: Int) { scope.launch {
        if (reduceMotion) pages.scrollToPage(page)
        else pages.animateScrollToPage(page, animationSpec = tween(210))
    } }
    val id = listId
    val exists = id != null && library.summaryOf(id) != null
    LaunchedEffect(exists) { if (!exists && pages.currentPage != 0) pages.scrollToPage(0) }
    BackHandler(enabled = routeVisible && (pages.currentPage == 1 || pages.targetPage == 1)) { go(0) }
    VerticalPager(
        state = pages,
        userScrollEnabled = exists && pages.settledPage == 1,
        modifier = Modifier.fillMaxSize().testTag("wear-playlist-pages"),
    ) { page ->
        if (page == 0) lists { chosen -> listId = chosen; go(1) }
        else if (id != null && exists) key(id) {
            val songs = library.songsOf(id)
            val tracks = remember(songs) { songs.map { it.toWearTrack() } }
            val latestSongs by rememberUpdatedState(songs)
            val active = routeVisible && pages.settledPage == 1 && !pages.isScrollInProgress
            if (tracks.isEmpty()) {
                Column(Modifier.fillMaxSize().testTag("wear-flow-empty"),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.playlist_empty))
                    FlowDetailsButton(active) { onDetails(id) }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    WearCoverGallery(queue = tracks, songs = songs, artworkLookup = artworkLookup,
                        initialIndex = tracks.indexOfFirst { it.mediaId == currentMediaId }.coerceAtLeast(0),
                        coverSize = minOf(maxWidth * .60f, maxHeight * .53f), top = maxHeight * .135f,
                        modifier = Modifier.fillMaxSize(), interactive = active, canOpen = canPlay,
                        onSelect = { index, chosen ->
                            // Never dispatch a stale index if the playlist changed during the flip.
                            if (latestSongs.getOrNull(index)?.toWearTrack() == chosen)
                                onPlay(id, latestSongs, index)
                        },
                        onBrowse = { onDetails(id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FlowDetailsButton(enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 38.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.cover_flow_details), style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                .padding(horizontal = 12.dp, vertical = 2.dp))
    }
}

private fun WearTrack.coverRef() = artworkUri ?: mediaId?.takeIf(::isLocalAudioReference)

@Composable
private fun WearCoverGallery(
    queue: List<WearTrack>, songs: List<MusicInfo>, artworkLookup: WearPlaylistArtworkLookup, initialIndex: Int, coverSize: androidx.compose.ui.unit.Dp,
    top: androidx.compose.ui.unit.Dp, modifier: Modifier, interactive: Boolean, canOpen: Boolean,
    onSelect: (Int, WearTrack) -> Unit, onBrowse: () -> Unit,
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
    val focus = remember { FocusRequester() }
    var jump by remember { mutableStateOf<Job?>(null) }
    fun moveTo(index: Int) {
        jump?.cancel()
        jump = scope.launch { pager.animateScrollToPage(index) }
    }
    val selected = pager.currentPage.coerceIn(queue.indices)
    val track = queue[selected]
    val latestQueue by rememberUpdatedState(queue)
    val latestSelect by rememberUpdatedState(onSelect)
    // Reuse the same decoded bitmap and GPU layer throughout the short flip.
    // No full-screen crossfade, second flying cover, or concurrent player composition.
    val flip = remember { Animatable(0f) }
    var pending by remember { mutableStateOf<Pair<Int, WearTrack>?>(null) }
    val reduceMotion = wearCoverReduceMotion()
    val accepting = interactive && pending == null
    val liveCanOpen by rememberUpdatedState(canOpen)
    // Metadata lookup runs only for the settled cover and its immediate neighbours,
    // never across the whole playlist or as part of starting playback.
    LaunchedEffect(songs, pager.settledPage, accepting) {
        if (accepting) artworkLookup.resolveNear(songs, pager.settledPage)
    }
    LaunchedEffect(pending, interactive) {
        val picked = pending
        if (picked != null && interactive) {
            if (!reduceMotion) flip.animateTo(1f, tween(185, easing = FastOutSlowInEasing))
            if (liveCanOpen && latestQueue.getOrNull(picked.first) == picked.second)
                latestSelect(picked.first, picked.second)
        }
        pending = null
        flip.snapTo(0f)
    }
    // A foundation (not Wear) Pager permits fixed overlapping pages. Adapt its
    // *actual stride*, including overlap, to Wear Compose's native snapping
    // and rotary haptic feedback. No vibrator calls, touch haptics or double ticks.
    val snapInfo = remember(pager) {
        object : RotarySnapLayoutInfoProvider {
            override val averageItemSize: Float get() = with(pager.layoutInfo) { (pageSize + pageSpacing).coerceAtLeast(1).toFloat() }
            override val currentItemIndex: Int get() = pager.currentPage
            override val currentItemOffset: Float get() = pager.currentPageOffsetFraction * averageItemSize
            override val totalItemCount: Int get() = pager.pageCount
        }
    }
    val rotary = RotaryScrollableDefaults.snapBehavior(pager, snapInfo,
        hapticFeedbackEnabled = true, snapSensitivity = RotaryScrollableDefaults.HighSnapSensitivity)
    val input = if (accepting) Modifier.rotaryScrollable(rotary, focus) else Modifier
    LaunchedEffect(accepting) {
        if (accepting) focus.requestFocus() else jump?.cancel()
    }
    BoxWithConstraints(modifier.then(if (LocalWearBackdrop.current == null) Modifier.background(MaterialTheme.colorScheme.background) else Modifier).then(input).testTag("wear-flow-gallery")) {
        val sidePadding = (maxWidth - coverSize) / 2
        HorizontalPager(
            state = pager, key = { keys[it] }, pageSize = PageSize.Fixed(coverSize), pageSpacing = -coverSize * .38f,
            contentPadding = PaddingValues(horizontal = sidePadding), beyondViewportPageCount = 1,
            userScrollEnabled = accepting,
            modifier = Modifier.fillMaxWidth().offset(y = top - coverSize * .07f).height(coverSize * 1.14f).testTag("wear-flow-covers"),
            verticalAlignment = Alignment.CenterVertically,
        ) { index ->
            val cover = queue[index]
            val label = stringResource(R.string.cover_flow_open, cover.title)
            // Offset is sampled in the GPU layer, not by decomposing the whole playlist every frame.
            WearTrackCover(artworkLookup.reference(songs.getOrNull(index), cover.coverRef()), size = coverSize, imageSizePx = 288,
                modifier = Modifier.zIndex(-abs(index - selected).toFloat())
                    .graphicsLayer {
                        val offset = (index - pager.currentPage) - pager.currentPageOffsetFraction
                        val distance = abs(offset).coerceIn(0f, 1f)
                        val t = if (pending?.first == index) flip.value else 0f
                        rotationY = wearCoverFlip(t) - 58f * offset.coerceIn(-1f, 1f)
                        cameraDistance = 12f * density
                        scaleX = 1f - .16f * distance + .14f * t
                        scaleY = scaleX
                        alpha = 1f - .29f * distance
                    }
                    .testTag("wear-flow-card-$index").semantics { contentDescription = label }
                    .clickable(enabled = accepting && canOpen, role = Role.Button) {
                        if (index != pager.settledPage || pager.isScrollInProgress) moveTo(index)
                        else if (latestQueue.getOrNull(index) == cover) pending = index to cover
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
        Box(Modifier.align(Alignment.BottomCenter)) {
            FlowDetailsButton(accepting, onBrowse)
        }
    }
}
