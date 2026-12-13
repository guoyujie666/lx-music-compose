package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.navigation.sharedPlayerCover
import cn.guoyujie666.music.compose.ui.playdetail.components.PlaybackSeekTrack
import cn.guoyujie666.music.compose.ui.playdetail.components.formatSeekTime
import cn.guoyujie666.music.compose.ui.playdetail.components.playbackSeekThumbSize
import cn.guoyujie666.music.compose.ui.playdetail.components.playerButton
import cn.guoyujie666.music.compose.ui.playdetail.components.seekPositionMs
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MiniPlayer(
    song: MusicInfo?,
    albumArt: String?,
    progress: PlaybackProgress,
    isPlaying: Boolean,
    lyricLines: List<LyricLine>,
    positionProvider: () -> Long,
    allowSeek: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val title = song?.let { listOf(it.name, it.singer).filter(String::isNotBlank).joinToString(" - ") }
        ?.takeIf(String::isNotBlank) ?: t("not_playing")
    val cover = song?.let { albumArt?.takeIf(String::isNotBlank) ?: it.meta.picUrl?.takeIf(String::isNotBlank) }
    val openLabel = t("play_detail")
    // Draw the floating background without adding the pointer-blocking layer of a Surface.
    Column(
        modifier.fillMaxWidth()
            .shadow(3.dp, shapes.largeIncreased, clip = false)
            .background(colors.surfaceContainerHigh, shapes.largeIncreased)
            .padding(vertical = 4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).sizeIn(minHeight = 52.dp).clip(shapes.large)
                    .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
                    .padding(start = 2.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).sharedPlayerCover().background(colors.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.onSecondaryContainer)
                    if (cover != null) {
                        AsyncImage(cover, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MiniLyricMarquee(lyricLines, progress.nowPlayTime, isPlaying, positionProvider)
                }
            }
            MiniPlayerButtonGroup(isPlaying, onPlayPause, onNext)
        }
        if (song != null && progress.maxPlayTime > 0L) {
            MiniPlayerTimeline(progress, allowSeek, isPlaying, onSeek)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MiniPlayerButtonGroup(isPlaying: Boolean, onPlayPause: () -> Unit, onNext: () -> Unit) {
    val playLabel = t(if (isPlaying) "pause" else "play")
    val nextLabel = t("next_track")
    val playIcon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow

    ButtonGroup(
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
        modifier = Modifier.width(108.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        playerButton(playLabel, onPlayPause, transport = true, prominent = true, height = 48.dp) {
            Icon(playIcon, playLabel)
        }
        playerButton(nextLabel, onNext, transport = true, height = 48.dp) {
            Icon(Icons.Rounded.SkipNext, nextLabel)
        }
    }
}

@Composable
private fun MiniPlayerTimeline(progress: PlaybackProgress, allowSeek: Boolean, isPlaying: Boolean, onSeek: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = t("playback_position")
    var pending by remember(allowSeek) { mutableStateOf<Float?>(null) }
    val fraction = pending ?: progress.progress.coerceIn(0f, 1f)
    val sliderState = remember { SliderState(fraction) }
    sliderState.value = fraction
    val time = pending?.let { formatSeekTime(seekPositionMs(it, progress.maxPlayTime)) } ?: progress.nowPlayTimeStr
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val timeline = Modifier.weight(1f).height(24.dp).semantics { contentDescription = label }
        if (allowSeek) {
            // Keep the 24dp visual row but give the draggable slider a 48dp touch target.
            Slider(
                state = sliderState,
                onValueChange = { value ->
                    pending = value
                    sliderState.value = value
                },
                onValueChangeFinished = {
                    pending?.let { onSeek(seekPositionMs(it, progress.maxPlayTime)) }
                    pending = null
                },
                modifier = Modifier.weight(1f).expandedTouchHeight(visual = 24.dp, touch = 48.dp)
                    .semantics { contentDescription = label },
                thumb = { Spacer(Modifier.size(playbackSeekThumbSize)) },
                track = { state ->
                    PlaybackSeekTrack({ state.coercedValueAsFraction }, isPlaying, colors.primary, colors.outlineVariant)
                },
            )
        } else {
            Box(timeline.progressSemantics(fraction), contentAlignment = Alignment.Center) {
                PlaybackSeekTrack(
                    fraction = { fraction },
                    isPlaying = isPlaying,
                    activeColor = colors.primary,
                    trackColor = colors.outlineVariant,
                    modifier = Modifier.padding(horizontal = playbackSeekThumbSize / 2),
                )
            }
        }
        Text(
            "$time / ${progress.maxPlayTimeStr}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 116.dp),
        )
    }
}

/** Lays the child out at [touch] height for hit testing while occupying only [visual] height. */
private fun Modifier.expandedTouchHeight(visual: Dp, touch: Dp) = layout { measurable, constraints ->
    val touchPx = touch.roundToPx()
    val visualPx = visual.roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = touchPx, maxHeight = touchPx))
    layout(placeable.width, visualPx) { placeable.place(0, (visualPx - touchPx) / 2) }
}
