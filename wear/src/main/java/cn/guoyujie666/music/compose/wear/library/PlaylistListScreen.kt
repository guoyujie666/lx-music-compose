package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearSwipeToReveal
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearTrackCover
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistListScreen(
    playlists: List<WearPlaylistSummary>,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onOpenBackup: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<WearPlaylistSummary?>(null) }

    val builtInLists = remember(playlists) { playlists.filter { it.isBuiltIn } }
    val customLists = remember(playlists) { playlists.filter { !it.isBuiltIn } }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-list"),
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
                ) { Text(stringResource(R.string.playlists_title)) }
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
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        label = { Text(stringResource(R.string.playlist_new), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                    FilledTonalIconButton(
                        onClick = onOpenBackup,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Backup,
                            contentDescription = stringResource(R.string.backup_title),
                        )
                    }
                }
            }
            items(builtInLists, key = { it.id }) { playlist ->
                PlaylistSummaryButton(
                    playlist = playlist,
                    onClick = { onOpenPlaylist(playlist.id) },
                    transformation = SurfaceTransformation(spec),
                    modifier = Modifier
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                )
            }
            if (customLists.isNotEmpty()) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.playlist_custom_section)) }
                }
                items(customLists, key = { it.id }) { playlist ->
                    val revealState = rememberRevealState()
                    val requestDelete: () -> Unit = {
                        pendingDelete = playlist
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    WearSwipeToReveal(
                        primaryAction = {
                            PrimaryActionButton(
                                onClick = requestDelete,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.playlist_delete),
                                    )
                                },
                                text = { Text(stringResource(R.string.playlist_delete), maxLines = 1) },
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        onSwipePrimaryAction = requestDelete,
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    ) {
                        PlaylistSummaryButton(
                            playlist = playlist,
                            onClick = { onOpenPlaylist(playlist.id) },
                            transformation = SurfaceTransformation(spec),
                        )
                    }
                }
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
            onCreatePlaylist(name)
        },
    )

    WearDialog(target = pendingDelete, onDismissRequest = { pendingDelete = null }) { target ->
        WearConfirmDialogContent(
            title = stringResource(R.string.playlist_delete),
            body = stringResource(R.string.playlist_delete_confirm, target.name),
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                onDeletePlaylist(target.id)
            },
        )
    }
}

@Composable
private fun PlaylistSummaryButton(
    playlist: WearPlaylistSummary,
    onClick: () -> Unit,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier,
) {
    val hasCover = !playlist.coverUri.isNullOrBlank()
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        transformation = transformation,
        contentPadding = if (hasCover) {
            PaddingValues(start = 8.dp, top = 6.dp, end = 14.dp, bottom = 6.dp)
        } else {
            ButtonDefaults.ContentPadding
        },
        icon = {
            if (hasCover) {
                WearTrackCover(artworkUri = playlist.coverUri, size = 34.dp)
            } else {
                val icon = when (playlist.id) {
                    ListIds.DEFAULT -> Icons.AutoMirrored.Rounded.QueueMusic
                    ListIds.LOVE -> Icons.Rounded.Favorite
                    else -> Icons.Rounded.LibraryMusic
                }
                Icon(icon, contentDescription = null)
            }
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
