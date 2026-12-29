package cn.guoyujie666.music.compose.wear

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import cn.guoyujie666.music.compose.wear.library.SongDetailScreen
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import kotlinx.coroutines.launch
import kotlin.math.abs

internal data class WearCurrentSongDetailActions(
    val toggleLove: (() -> Unit)? = null,
    val playNext: (() -> Unit)? = null,
    val addToPlaylist: (() -> Unit)? = null,
    val comments: (() -> Unit)? = null,
    val sourceSwitch: (() -> Unit)? = null,
    val download: (() -> Unit)? = null,
    val quality: (() -> Unit)? = null,
)

// Side lists may fling/overscroll vertically, but their unconsumed Y has no
// page to go to. Keep X untouched for the Wear pager and swipe dismissal.
private object LowerRowScrollBoundary : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(0f, available.y)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(0f, available.y)
}

/** Detail is above the player. Its list owns vertical scrolling; an upward
 * gesture returns to the player only after the list reaches the end.
 * Page 1 is the *whole* lower row (including its horizontal indicator).
 * Each pager can be turned off by the perpendicular axis but never by its own
 * moving offset, child fling, or currentPage crossing 0.5 during a snap. */
@Composable
internal fun WearCurrentSongPages(
    playback: WearPlaybackState,
    appearance: WearPlayerAppearance,
    song: MusicInfo?,
    isPhoneRemote: Boolean,
    isLoved: Boolean,
    active: Boolean,
    horizontalAtCenter: Boolean,
    resetToPlayer: Boolean,
    onPageVisible: (Boolean) -> Unit,
    actions: WearCurrentSongDetailActions = WearCurrentSongDetailActions(),
    lowerRow: @Composable (rowAtRest: Boolean) -> Unit,
) {
    val pages = rememberPagerState(initialPage = 1) { 2 }
    val scope = rememberCoroutineScope()
    val reduced = wearCoverReduceMotion()
    val track = playback.currentTrack
    val detailState = key(track?.mediaId) { rememberTransformingLazyColumnState() }
    val canOpen = track != null
    val detailVisible = active && (pages.currentPage == 0 || pages.targetPage == 0)
    val latestVisible by rememberUpdatedState(onPageVisible)
    LaunchedEffect(active, detailVisible) { latestVisible(detailVisible) }
    DisposableEffect(Unit) { onDispose { latestVisible(false) } }
    LaunchedEffect(canOpen, resetToPlayer) {
        if (!canOpen || resetToPlayer) pages.scrollToPage(1)
    }
    fun returnPlayer() {
        scope.launch {
            if (reduced) pages.scrollToPage(1)
            else pages.animateScrollToPage(1, animationSpec = tween(210))
        }
    }
    val detailsLabel = stringResource(R.string.song_detail_title)
    val playerLabel = stringResource(R.string.now_playing)
    BackHandler(enabled = active && canOpen && (pages.currentPage == 0 || pages.targetPage == 0)) { returnPlayer() }
    val atCenter by rememberUpdatedState(horizontalAtCenter)
    var touching by remember { mutableStateOf(false) }
    // The visible anchor is the relevant ownership boundary, not whether a
    // native fling coroutine still has bookkeeping frames to finish. Only
    // unlock near the lower row's own target, never near the upper detail.
    fun atLowerAnchor() = pages.currentPage == 1 && pages.targetPage == 1 &&
        pages.layoutInfo.pageSize > 0 &&
        abs(pages.currentPageOffsetFraction * pages.layoutInfo.pageSize) <= 1f
    val rowAtRest by remember(pages) { derivedStateOf { atLowerAnchor() } }
    LaunchedEffect(pages) {
        snapshotFlow { !touching && atLowerAnchor() && pages.isScrollInProgress }
            .collect { arrived ->
                if (arrived && !touching && atLowerAnchor() && pages.isScrollInProgress) {
                    // End the visually finished vertical gesture now so its
                    // scrollable cannot claim the next perpendicular down.
                    pages.requestScrollToPage(1)
                }
            }
    }
    fun idleBetweenPages() = !touching && !detailState.isScrollInProgress && !pages.isScrollInProgress &&
        pages.currentPageOffsetFraction != 0f
    LaunchedEffect(pages, detailState) {
        // Nested focus/bring-into-view and interrupted flings can leave a few
        // pixels even after scroll ends. Never correct while a finger or fling
        // owns the pager; recheck on the next frame, then use its native anchor.
        snapshotFlow { idleBetweenPages() }
            .collect { betweenPages ->
                if (betweenPages) {
                    withFrameNanos { }
                    if (idleBetweenPages())
                        pages.scrollToPage(if (atCenter) pages.currentPage else 1)
                }
            }
    }
    VerticalPager(
        state = pages, userScrollEnabled = active && canOpen && horizontalAtCenter,
        // The default spring keeps isScrollInProgress true long after a short
        // pull has returned to the same visible pixels. During that tail the
        // horizontal pager is disabled and the vertical pager can seize a new
        // gesture. Use a bounded native snap, not a permissive axis lock that
        // would let the detail page swipe sideways or leave residual offsets.
        flingBehavior = PagerDefaults.flingBehavior(
            state = pages,
            snapAnimationSpec = tween(durationMillis = if (reduced) 0 else 200),
        ),
        modifier = Modifier.fillMaxSize().testTag("wear-current-song-pages")
            .pointerInput(Unit) {
                // Nested-list deltas may move the pager via dispatchRawDelta even
                // while isScrollInProgress is false. Observe (never consume) the
                // contact so the fallback cannot snap away a live boundary drag.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touching = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        touching = false
                    }
                }
            }
            .semantics {
                customActions = when {
                    !active || !canOpen || !horizontalAtCenter -> emptyList()
                    pages.settledPage == 1 -> listOf(CustomAccessibilityAction(detailsLabel) {
                        scope.launch { if (reduced) pages.scrollToPage(0) else pages.animateScrollToPage(0, animationSpec = tween(200)) }
                        true
                    })
                    else -> listOf(CustomAccessibilityAction(playerLabel) { returnPlayer(); true })
                }
            },
    ) { page ->
        if (page == 1) {
            // Wear HorizontalPager internally latches allowPaging=false when
            // userScrollEnabled is toggled off. Re-enabling needs another down
            // to update that latch, too late for Foundation's drag detector.
            // Keep the native pager mounted and enabled, and block horizontal
            // movement at the lower-row boundary only while it is off anchor.
            val allowHorizontal by rememberUpdatedState(rowAtRest)
            Box(Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        // Latch the vertical transition at down. A gesture that
                        // starts before return finishes must not turn sideways
                        // as the last animation frame lands.
                        val startedOffAnchor = !allowHorizontal
                        var total = Offset.Zero
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            for (change in event.changes) {
                                if (!change.pressed) continue
                                total += change.positionChange()
                                if ((startedOffAnchor || !allowHorizontal) && abs(total.x) > abs(total.y)) {
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .then(if (horizontalAtCenter) Modifier else Modifier.nestedScroll(LowerRowScrollBoundary))
            ) { lowerRow(rowAtRest) }
        } else if (track != null) {
            MaterialTheme(colorScheme = appearance.colors) {
                Box(Modifier.fillMaxSize().testTag("wear-current-song-overview")) {
                    if (song != null) {
                        if (LocalWearBackdrop.current == null) WearPlayerBackdrop(appearance, Modifier.matchParentSize())
                        HierarchicalFocusCoordinator(requiresFocus = {
                            active && pages.settledPage == 0 && !pages.isScrollInProgress
                        }) {
                            SongDetailScreen(
                                song = song,
                                isLoved = isLoved,
                                canPlayNext = actions.playNext != null,
                                onToggleLove = actions.toggleLove,
                                onPlayNext = { actions.playNext?.invoke(); returnPlayer() },
                                onAddToPlaylist = actions.addToPlaylist,
                                onOpenComments = actions.comments,
                                onOpenSourceSwitch = actions.sourceSwitch,
                                onDownloadSong = actions.download,
                                currentQuality = playback.currentQuality,
                                durationMs = playback.durationMs,
                                onOpenQuality = actions.quality,
                                onReturnToPlayer = ::returnPlayer,
                                state = detailState,
                            )
                        }
                    } else WearCurrentSongOverview(playback, appearance, track, isPhoneRemote, ::returnPlayer)
                }
            }
        }
    }
}

@Composable
private fun WearCurrentSongOverview(
    playback: WearPlaybackState,
    appearance: WearPlayerAppearance,
    track: WearTrack,
    remote: Boolean,
    onReturnToPlayer: () -> Unit,
) {
    MaterialTheme(colorScheme = appearance.colors) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (LocalWearBackdrop.current == null) WearPlayerBackdrop(appearance, Modifier.matchParentSize())
            val small = maxHeight < 210.dp
            Column(Modifier.align(Alignment.Center).fillMaxWidth(.79f)
                .padding(top = maxHeight * .065f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (small) 1.dp else 3.dp)) {
                WearTrackCover(track.artworkUri ?: track.mediaId?.takeIf(::isLocalAudioReference),
                    size = if (small) 30.dp else 40.dp)
                Text(track.title, Modifier.fillMaxWidth().scrollLongTitle(), style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(track.artist, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                val source = if (remote) stringResource(R.string.mode_phone_remote) else null
                val quality = playback.currentQuality?.takeIf { it in setOf(KnownQualities._128K, KnownQualities._192K,
                    KnownQualities._320K, KnownQualities.FLAC, KnownQualities.FLAC_24BIT) }
                    ?.let { stringResource(qualityLabelRes(it)) }
                val duration = playback.durationMs.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) }
                val meta = listOfNotNull(source, quality, duration).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                FilledTonalIconButton(onClick = onReturnToPlayer,
                    modifier = Modifier.size(44.dp).testTag("wear-detail-back-player")) {
                    Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.now_playing))
                }
            }
        }
    }
}
