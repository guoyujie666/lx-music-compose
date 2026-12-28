package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import android.text.format.DateUtils
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearTrackCover
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.wearSourceName

@Composable
internal fun SongDetailScreen(
    song: MusicInfo,
    isLoved: Boolean,
    canPlayNext: Boolean,
    onToggleLove: (() -> Unit)?,
    onPlayNext: () -> Unit,
    onAddToPlaylist: (() -> Unit)?,
    onOpenComments: (() -> Unit)? = null,
    onOpenSourceSwitch: (() -> Unit)? = null,
    onDownloadSong: (() -> Unit)? = null,
    onOpenQuality: (() -> Unit)? = null,
    currentQuality: Quality? = null,
    durationMs: Long? = null,
    onReturnToPlayer: (() -> Unit)? = null,
    state: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
) {
    val spec = rememberTransformationSpec()
    val sourceText = wearSourceName(song.source)
    val unknown = stringResource(R.string.unknown_group)

    ScreenScaffold(
        modifier = Modifier.testTag("wear-song-detail"),
        scrollState = state,
        scrollIndicator = {
            // The default translucent track disappears over many album covers. Keep
            // native arc / rectangular metrics but give this artwork page an opaque track.
            CaptureAwareScrollIndicator(state, colors = ScrollIndicatorDefaults.colors(
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 1f),
                indicatorColor = MaterialTheme.colorScheme.onSurface,
            ), modifier = Modifier.testTag("wear-song-detail-scroll-indicator"))
        },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    if (onReturnToPlayer == null) Text(stringResource(R.string.song_detail_title))
                    else Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.song_detail_title), maxLines = 1)
                        FilledTonalIconButton(onClick = onReturnToPlayer,
                            modifier = Modifier.size(36.dp).testTag("wear-detail-back-player")) {
                            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.now_playing))
                        }
                    }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WearTrackCover(artworkUri = song.artworkUriOrNull(), size = 48.dp)
                    Text(
                        text = song.name,
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.scrollLongTitle(),
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(R.string.song_meta_artist, song.singer.ifBlank { unknown }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (song.meta.albumName.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.song_meta_album, song.meta.albumName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val metaLine = buildList {
                        (durationMs?.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) }
                            ?: song.interval?.takeIf(String::isNotBlank))?.let(::add)
                        add(sourceText)
                        currentQuality?.let { add(stringResource(qualityLabelRes(it))) }
                    }.joinToString(" · ")
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onToggleLove != null) item {
                FilledTonalButton(
                    onClick = onToggleLove,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = if (isLoved) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                            iconColor = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    icon = {
                        Icon(
                            imageVector = if (isLoved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                        )
                    },
                    label = {
                        Text(
                            stringResource(if (isLoved) R.string.song_unlike else R.string.song_like),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            if (canPlayNext) {
                item {
                    FilledTonalButton(
                        onClick = onPlayNext,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        label = { Text(stringResource(R.string.play_next), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            if (onAddToPlaylist != null) item {
                FilledTonalButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                    label = { Text(stringResource(R.string.song_add_to_playlist), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (onOpenQuality != null && !song.isLocal) {
                item {
                    FilledTonalButton(
                        onClick = onOpenQuality,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.HighQuality, contentDescription = null) },
                        label = { Text(stringResource(R.string.switch_quality), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(stringResource(currentQuality?.let(::qualityLabelRes) ?: R.string.quality_unknown))
                        },
                    )
                }
            }
            if (onDownloadSong != null && !song.isLocal) {
                item {
                    FilledTonalButton(
                        onClick = onDownloadSong,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        label = { Text(stringResource(R.string.download_song), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            if (onOpenComments != null && !song.isLocal) {
                item {
                    FilledTonalButton(
                        onClick = onOpenComments,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.Comment, contentDescription = null) },
                        label = { Text(stringResource(R.string.comments_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            if (onOpenSourceSwitch != null && !song.isLocal) {
                item {
                    FilledTonalButton(
                        onClick = onOpenSourceSwitch,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                        label = { Text(stringResource(R.string.source_switch_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun PickPlaylistScreen(
    title: String,
    playlists: List<WearPlaylistSummary>,
    excludeListId: String? = null,
    onSelectPlaylist: (String) -> Unit,
    onCreateAndSelect: (String) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showCreateDialog by remember { mutableStateOf(false) }
    val candidates = remember(playlists, excludeListId) {
        playlists.filter { it.id != excludeListId }
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-pick-playlist"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            item {
                FilledTonalButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlist_new), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            items(candidates, key = { it.id }) { playlist ->
                FilledTonalButton(
                    onClick = { onSelectPlaylist(playlist.id) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = {
                        val icon = when (playlist.id) {
                            ListIds.DEFAULT -> Icons.AutoMirrored.Rounded.QueueMusic
                            ListIds.LOVE -> Icons.Rounded.Favorite
                            else -> Icons.Rounded.LibraryMusic
                        }
                        Icon(icon, contentDescription = null)
                    },
                    label = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            pluralStringResource(R.plurals.queue_count, playlist.songCount, playlist.songCount),
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }

    WearTextInputDialog(
        visible = showCreateDialog,
        title = stringResource(R.string.playlist_new),
        placeholder = stringResource(R.string.playlist_name_hint),
        onDismiss = { showCreateDialog = false },
        onConfirm = { name ->
            showCreateDialog = false
            onCreateAndSelect(name)
        },
    )
}
