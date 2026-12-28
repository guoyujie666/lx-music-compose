package cn.guoyujie666.music.compose.wear

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import kotlinx.coroutines.launch

/** Detail is ABOVE the player: drag the player's content down to reveal it;
 * drag the detail up to return. The overview deliberately has no scrolling list,
 * so its vertical gesture is never stolen by a nested list of actions.
 * Longer content/actions remain in the existing SongDetailScreen route. */
@Composable
internal fun WearCurrentSongPages(
    playback: WearPlaybackState,
    appearance: WearPlayerAppearance,
    song: MusicInfo?,
    isPhoneRemote: Boolean,
    isLoved: Boolean,
    active: Boolean,
    resetToPlayer: Boolean,
    onPageVisible: (Boolean) -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onOpenFullDetails: (() -> Unit)?,
    player: @Composable (Boolean) -> Unit,
) {
    val pages = rememberPagerState(initialPage = 1) { 2 }
    val scope = rememberCoroutineScope()
    val reduced = wearCoverReduceMotion()
    val track = playback.currentTrack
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
    VerticalPager(
        state = pages, userScrollEnabled = active && canOpen,
        modifier = Modifier.fillMaxSize().testTag("wear-current-song-pages")
            .semantics {
                customActions = when {
                    !active || !canOpen -> emptyList()
                    pages.settledPage == 1 -> listOf(CustomAccessibilityAction(detailsLabel) {
                        scope.launch { if (reduced) pages.scrollToPage(0) else pages.animateScrollToPage(0) }
                        true
                    })
                    else -> listOf(CustomAccessibilityAction(playerLabel) { returnPlayer(); true })
                }
            },
    ) { page ->
        if (page == 1) {
            player(active && pages.settledPage == 1 && !pages.isScrollInProgress)
        } else if (track != null) {
            WearCurrentSongOverview(playback, appearance, song, track, isPhoneRemote, isLoved, onToggleFavorite, onOpenFullDetails)
        }
    }
}

@Composable
private fun WearCurrentSongOverview(
    playback: WearPlaybackState,
    appearance: WearPlayerAppearance,
    song: MusicInfo?,
    track: WearTrack,
    remote: Boolean,
    loved: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onOpenFullDetails: (() -> Unit)?,
) {
    MaterialTheme(colorScheme = appearance.colors) {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("wear-current-song-overview")) {
            if (LocalWearBackdrop.current == null) WearPlayerBackdrop(appearance, Modifier.matchParentSize())
            val small = maxHeight < 210.dp
            Column(Modifier.align(Alignment.Center).fillMaxWidth(.79f)
                .padding(top = maxHeight * .065f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (small) 1.dp else 3.dp)) {
                WearTrackCover(track.artworkUri ?: track.mediaId?.takeIf(::isLocalAudioReference),
                    size = if (small) 30.dp else 40.dp)
                Text(track.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(track.artist, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                song?.meta?.albumName?.takeIf(String::isNotBlank)?.let {
                    Text(stringResource(R.string.song_meta_album, it),
                        Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val source = song?.source?.takeIf(String::isNotBlank)?.let { wearSourceName(it) }
                    ?: if (remote) stringResource(R.string.mode_phone_remote) else null
                val quality = playback.currentQuality?.takeIf { it in setOf(KnownQualities._128K, KnownQualities._192K,
                    KnownQualities._320K, KnownQualities.FLAC, KnownQualities.FLAC_24BIT) }
                    ?.let { stringResource(qualityLabelRes(it)) }
                val duration = playback.durationMs.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) }
                    ?: song?.interval?.takeIf(String::isNotBlank)
                val meta = listOfNotNull(source, quality, duration).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (onToggleFavorite != null || onOpenFullDetails != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        onToggleFavorite?.let { action ->
                            FilledTonalIconButton(onClick = action, modifier = Modifier.size(44.dp)) {
                                Icon(if (loved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    stringResource(if (loved) R.string.song_unlike else R.string.song_like))
                            }
                        }
                        onOpenFullDetails?.let { action ->
                            FilledTonalIconButton(onClick = action,
                                modifier = Modifier.size(44.dp).testTag("wear-current-song-actions")) {
                                Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.song_detail_title))
                            }
                        }
                    }
                }
            }
        }
    }
}
