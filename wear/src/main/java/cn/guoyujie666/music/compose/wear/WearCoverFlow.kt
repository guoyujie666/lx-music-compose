package cn.guoyujie666.music.compose.wear

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.runtime.saveable.rememberSaveable
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.RotarySnapLayoutInfoProvider
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Icon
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
    onPlay: (String, List<MusicInfo>, Int, WearTrack, WearCoverFlight?) -> Unit,
    onDetails: (String) -> Unit,
    resolveArtwork: suspend (MusicInfo) -> String? = { null },
    playbackQueue: List<WearTrack> = emptyList(),
    currentQueueIndex: Int? = null,
    currentOnlineSong: MusicInfo? = null,
    isPlaying: Boolean = false,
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
            val currentIndex = remember(songs, currentMediaId, playbackQueue, currentQueueIndex, currentOnlineSong) {
                coverFlowPlayingIndex(songs, currentMediaId, playbackQueue, currentQueueIndex, currentOnlineSong)
            }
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
                        initialIndex = currentIndex ?: 0,
                        currentIndex = currentIndex, isPlaying = isPlaying,
                        coverSize = minOf(maxWidth * .60f, maxHeight * .53f), top = maxHeight * .135f,
                        modifier = Modifier.fillMaxSize(), interactive = active, canOpen = canPlay,
                        onSelect = { index, chosen, display, flight ->
                            val latest = latestSongs
                            if (latest.getOrNull(index)?.toWearTrack() == chosen) {
                                onPlay(id, latest, index, display, flight)
                                true
                            } else false
                        },
                        onBrowse = { onDetails(id) },
                    )
                }
            }
        }
    }
}

/**
 * The center pager position is just browsing. Resolve the real playing row
 * separately, and never mark all copies of a duplicate media ID.
 */
internal fun coverFlowPlayingIndex(
    songs: List<MusicInfo>,
    currentMediaId: String?,
    playbackQueue: List<WearTrack>,
    currentQueueIndex: Int?,
    currentOnlineSong: MusicInfo?,
): Int? {
    val id = currentMediaId ?: return null
    val matchingSource = currentOnlineSong?.takeIf { it.id == id }?.source
    val matches = songs.indices.filter { i ->
        songs[i].id == id && (matchingSource == null || songs[i].source == matchingSource)
    }
    if (matches.size <= 1) return matches.singleOrNull()

    // buildWearQueue drops local rows lacking a playable path. Compare the
    // actual queue order before using its index to identify a duplicate.
    val playableRows = songs.indices.filter { i ->
        val song = songs[i]
        !song.isLocal || !(song.meta as? MusicInfoMetaLocal)?.filePath.isNullOrBlank()
    }
    if (playableRows.size != playbackQueue.size ||
        playableRows.indices.any { i -> songs[playableRows[i]].id != playbackQueue[i].mediaId }) return null
    val queueIndex = currentQueueIndex ?: return null
    if (playbackQueue.getOrNull(queueIndex)?.mediaId != id) return null
    return playableRows.getOrNull(queueIndex)?.takeIf { it in matches }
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
    currentIndex: Int?, isPlaying: Boolean,
    onSelect: (Int, WearTrack, WearTrack, WearCoverFlight?) -> Boolean, onBrowse: () -> Unit,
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
    // Tap dispatch is synchronous; the root owns the single visual flight so
    // neither URL resolution nor service connection can block navigation.
    var committed by remember { mutableStateOf(false) }
    val accepting = interactive && !committed
    LaunchedEffect(interactive) { if (!interactive) committed = false }
    LaunchedEffect(songs, pager.settledPage, accepting) {
        if (accepting) artworkLookup.resolveNear(songs, pager.settledPage)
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
            val centered = index == selected
            val label = stringResource(R.string.cover_flow_open, cover.title)
            // Offset is sampled in the GPU layer, not by decomposing the whole playlist every frame.
            val reference = artworkLookup.reference(songs.getOrNull(index), cover.coverRef())
            var bitmap by remember(reference) { mutableStateOf<ImageBitmap?>(null) }
            // Keep immutable metadata/geometry from the visible card, never re-decode it for the flight.
            val bounds = remember { arrayOf(Rect.Zero) }
            val readyBitmap = bitmap
            if (index == selected && readyBitmap != null) {
                LaunchedEffect(reference, readyBitmap) { prewarmWearCoverBackdrop(reference, readyBitmap) }
            }
            WearTrackCover(reference, size = coverSize, imageSizePx = 288,
                onArtworkReady = { bitmap = it },
                modifier = Modifier.zIndex(-abs(index - selected).toFloat())
                    .graphicsLayer {
                        val offset = (index - pager.currentPage) - pager.currentPageOffsetFraction
                        val distance = abs(offset).coerceIn(0f, 1f)
                        rotationY = -58f * offset.coerceIn(-1f, 1f)
                        cameraDistance = 12f * density
                        scaleX = 1f - .16f * distance
                        scaleY = scaleX
                        alpha = 1f - .29f * distance
                    }
                    .onGloballyPositioned { bounds[0] = it.boundsInRoot() }
                    .testTag("wear-flow-card-$index").semantics { contentDescription = label; this.selected = centered }
                    .clickable(enabled = accepting && canOpen, role = Role.Button) {
                        if (index != pager.settledPage || pager.isScrollInProgress) moveTo(index)
                        else if (latestQueue.getOrNull(index) == cover) {
                            committed = true
                            val display = cover.copy(artworkUri = reference)
                            val flight = bitmap?.takeIf { bounds[0].width > 0f && bounds[0].height > 0f }
                                ?.let { WearCoverFlight(it, bounds[0]) }
                            if (!latestSelect(index, cover, display, flight)) committed = false
                        }
                    },
            )
        }
        // Each line is keyed by what it displays, not by the selected row
        // identity. Two consecutive tracks by one artist leave the artist
        // absolutely still. Selection and the playing marker stay tied to the
        // pager's actual occurrence, including duplicate IDs/titles.
        val animateCaption = accepting && !wearCoverReduceMotion()
        Column(Modifier.align(Alignment.TopCenter).offset(y = top + coverSize + 3.dp).fillMaxWidth(.73f),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val current = selected == currentIndex
            val status = stringResource(if (isPlaying) R.string.track_status_playing else R.string.track_status_paused)
            Row(
                modifier = Modifier.fillMaxWidth().testTag("wear-flow-title")
                    .semantics(mergeDescendants = true) { if (current) stateDescription = status },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                // Reserve the marker's tiny slot even when hidden so marker
                // state changes never shift an unchanged title's position.
                Box(Modifier.width(17.dp), contentAlignment = Alignment.CenterStart) {
                    if (current) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp).testTag("wear-flow-play-marker"),
                        )
                    }
                }
                CoverFlowCaptionLine(track.title, animateCaption, "title", Modifier.weight(1f)) { text, modifier ->
                    Text(text, modifier = modifier.scrollLongTitle(), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(17.dp))
            }
            CoverFlowCaptionLine(track.artist, animateCaption, "artist", Modifier.fillMaxWidth()) { text, modifier ->
                Text(text, modifier = modifier, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            FlowDetailsButton(accepting, onBrowse)
        }
    }
}


/** Each line changes independently, using the same fade/scale language as
 * PlayingTrackInfo, with a shorter transition for fast crown scrolling. */
@Composable
private fun CoverFlowCaptionLine(
    value: String, animate: Boolean, line: String, modifier: Modifier,
    text: @Composable (String, Modifier) -> Unit,
) {
    Box(modifier.testTag("wear-flow-caption-$line"), contentAlignment = Alignment.Center) {
        if (animate) {
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    (fadeIn(tween(125, delayMillis = 45)) +
                        scaleIn(tween(170), initialScale = .94f)) togetherWith fadeOut(tween(95))
                },
                contentAlignment = Alignment.Center,
                label = "coverFlow-$line",
            ) { shown ->
                val semantic = if (shown == value) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }
                text(shown, semantic)
            }
        } else text(value, Modifier)
    }
}
