package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearSwipeToReveal
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearEdgeButton
import cn.guoyujie666.music.compose.wear.WearTrackRow
import cn.guoyujie666.music.compose.wear.WearPlaylistArtworkLookup
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistDetailScreen(
    playlist: WearPlaylistSummary,
    songs: List<MusicInfo>,
    currentMediaId: String?,
    isPlaying: Boolean,
    canPlay: Boolean,
    onPlaySongs: (songs: List<MusicInfo>, index: Int, single: Boolean) -> Boolean,
    onRemoveSong: (String) -> Unit,
    onOpenSongDetail: (MusicInfo) -> Unit,
    onOpenManage: () -> Unit,
    onOpenBackup: () -> Unit,
    initialFilter: String = "",
    resolveArtwork: suspend (MusicInfo) -> String? = { null },
) {
    var filterQuery by remember(playlist.id, initialFilter) { mutableStateOf(initialFilter) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var unplayableHintVisible by remember { mutableStateOf(false) }

    val visibleSongs = remember(songs, filterQuery) {
        filterPlaylistSongs(songs, filterQuery)
    }

    if (songs.isEmpty()) {
        ScreenScaffold(modifier = Modifier.testTag("wear-playlist-detail")) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(start = 24.dp, end = 24.dp, bottom = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    imageVector = Icons.Rounded.LibraryMusic,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primaryDim,
                )
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.playlist_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            WearEdgeButton(
                onClick = onOpenBackup,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Text(stringResource(R.string.backup_import_short), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }

    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    val artworkLookup = remember(playlist.id, resolveArtwork) { WearPlaylistArtworkLookup(resolveArtwork) }
    // Inspect the actual rendered lazy row keys, not a full playlist scan. Stop
    // pending requests on scroll, then resolve the newly visible rows in order.
    LaunchedEffect(state, visibleSongs, artworkLookup) {
        snapshotFlow {
            if (state.isScrollInProgress) emptyList()
            else state.layoutInfo.visibleItems.mapNotNull { info ->
                val key = info.key as? String ?: return@mapNotNull null
                val index = key.substringAfterLast('_').toIntOrNull() ?: return@mapNotNull null
                visibleSongs.getOrNull(index)?.takeIf { key == "${it.id}_$index" }
            }.take(8)
        }.collectLatest { rows -> artworkLookup.resolveVisible(rows) }
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-detail"),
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
                ) {
                    Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val ok = onPlaySongs(visibleSongs, 0, false)
                            unplayableHintVisible = !ok
                        },
                        enabled = canPlay && visibleSongs.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        label = {
                            Text(
                                pluralStringResource(R.plurals.queue_count, visibleSongs.size, visibleSongs.size),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    FilledTonalIconButton(
                        onClick = { showSearchDialog = true },
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.playlist_search))
                    }
                    FilledTonalIconButton(
                        onClick = onOpenManage,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.playlist_manage))
                    }
                }
            }
            if (filterQuery.isNotBlank()) {
                item {
                    FilledTonalButton(
                        onClick = { filterQuery = "" },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.playlist_clear_filter)) },
                        label = {
                            Text(
                                stringResource(R.string.playlist_filter_active, filterQuery),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            if (unplayableHintVisible) {
                item {
                    Text(
                        text = stringResource(R.string.playlist_online_source_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
            if (visibleSongs.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.playlist_no_matches),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                }
            } else {
                itemsIndexed(visibleSongs, key = { index, song -> "${song.id}_$index" }) { index, song ->
                    val revealState = rememberRevealState()
                    val isCurrent = currentMediaId != null && currentMediaId == song.id
                    val triggerRemove: () -> Unit = {
                        onRemoveSong(song.id)
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    val triggerDetail: () -> Unit = {
                        onOpenSongDetail(song)
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    WearSwipeToReveal(
                        primaryAction = {
                            PrimaryActionButton(
                                onClick = triggerRemove,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.playlist_remove_song),
                                    )
                                },
                                text = { Text(stringResource(R.string.playlist_remove_song), maxLines = 1) },
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        secondaryAction = {
                            SecondaryActionButton(
                                onClick = triggerDetail,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = stringResource(R.string.song_detail_title),
                                    )
                                },
                            )
                        },
                        onSwipePrimaryAction = triggerRemove,
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    ) {
                        val track = song.toWearTrack()
                        WearTrackRow(
                            track = track.copy(artworkUri = artworkLookup.reference(song, track.artworkUri)),
                            onClick = {
                                val ok = onPlaySongs(visibleSongs, index, true)
                                unplayableHintVisible = !ok
                            },
                            enabled = canPlay,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            transformation = SurfaceTransformation(spec),
                        )
                    }
                }
            }
        }
    }

    WearTextInputDialog(
        visible = showSearchDialog,
        title = stringResource(R.string.playlist_search),
        placeholder = stringResource(R.string.playlist_search_hint),
        initialText = filterQuery,
        allowBlank = true,
        onDismiss = { showSearchDialog = false },
        onConfirm = { query ->
            showSearchDialog = false
            filterQuery = query
        },
    )
}

@Composable
internal fun PlaylistActionsScreen(
    playlist: WearPlaylistSummary,
    onOpenSort: () -> Unit,
    onOpenReorder: () -> Unit,
    onOpenMultiSelect: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onExportSingleList: () -> Unit,
    onRenamePlaylist: (String) -> Unit,
    onDeletePlaylist: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-actions"),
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
                ) { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSort,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlist_sort_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenReorder,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlist_reorder_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenMultiSelect,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.CheckBox, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlist_multiselect_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenDuplicates,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.FilterNone, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlist_duplicates_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onExportSingleList,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                    label = { Text(stringResource(R.string.backup_export_single_list), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (!playlist.isBuiltIn) {
                item {
                    FilledTonalButton(
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        label = { Text(stringResource(R.string.playlist_rename), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            iconColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                        label = { Text(stringResource(R.string.playlist_delete), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }

    WearTextInputDialog(
        visible = showRenameDialog,
        title = stringResource(R.string.playlist_rename),
        placeholder = stringResource(R.string.playlist_name_hint),
        initialText = playlist.name,
        onDismiss = { showRenameDialog = false },
        onConfirm = { newName ->
            showRenameDialog = false
            onRenamePlaylist(newName)
        },
    )

    WearConfirmDialog(
        visible = showDeleteConfirm,
        title = stringResource(R.string.playlist_delete),
        body = stringResource(R.string.playlist_delete_confirm, playlist.name),
        onDismiss = { showDeleteConfirm = false },
        onConfirm = {
            showDeleteConfirm = false
            onDeletePlaylist()
        },
    )
}
