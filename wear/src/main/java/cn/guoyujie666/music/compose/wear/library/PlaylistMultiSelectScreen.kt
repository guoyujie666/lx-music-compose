package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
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
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.WearEdgeButton

@Composable
internal fun PlaylistMultiSelectScreen(
    songs: List<MusicInfo>,
    initialSelectedIds: Set<String> = emptySet(),
    onBatchAddToPlaylist: (List<MusicInfo>) -> Unit,
    onBatchMoveToPlaylist: (List<MusicInfo>) -> Unit,
    onBatchRemove: (Set<String>) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var selectedIds by remember(songs, initialSelectedIds) { mutableStateOf(initialSelectedIds) }
    var showActionMenu by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }

    val allSelected = songs.isNotEmpty() && selectedIds.size == songs.size
    val selectedSongs = remember(songs, selectedIds) { songs.filter { it.id in selectedIds } }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-multiselect"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            WearEdgeButton(
                onClick = { if (selectedIds.isNotEmpty()) showActionMenu = true },
                enabled = selectedIds.isNotEmpty(),
            ) {
                Text(
                    stringResource(R.string.multiselect_action, selectedIds.size),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
                ) { Text(stringResource(R.string.playlist_multiselect_title)) }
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
                            selectedIds = if (allSelected) emptySet() else songs.mapTo(mutableSetOf()) { it.id }
                        },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.SelectAll, contentDescription = null) },
                        label = {
                            Text(
                                stringResource(if (allSelected) R.string.deselect_all else R.string.select_all),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    FilledTonalIconButton(
                        onClick = {
                            selectedIds = songs.map { it.id }.filterNotTo(mutableSetOf()) { it in selectedIds }
                        },
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.Rounded.FlipToBack, contentDescription = stringResource(R.string.invert_selection))
                    }
                }
            }
            itemsIndexed(songs, key = { index, song -> "${song.id}_$index" }) { _, song ->
                val checked = song.id in selectedIds
                CheckboxButton(
                    checked = checked,
                    onCheckedChange = { next ->
                        selectedIds = if (next) selectedIds + song.id else selectedIds - song.id
                    },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(song.name, modifier = Modifier.scrollLongTitle(), maxLines = 1) },
                    secondaryLabel = song.singer.takeIf(String::isNotBlank)?.let { artist ->
                        { Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
                )
            }
        }
    }

    WearDialog(visible = showActionMenu, onDismissRequest = { showActionMenu = false }) {
        AlertDialogContent(
            title = {
                Text(
                    stringResource(R.string.multiselect_action, selectedSongs.size),
                    textAlign = TextAlign.Center,
                )
            },
        ) {
            item {
                FilledTonalButton(
                    onClick = {
                        showActionMenu = false
                        onBatchAddToPlaylist(selectedSongs)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                    label = { Text(stringResource(R.string.batch_add_to), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = {
                        showActionMenu = false
                        onBatchMoveToPlaylist(selectedSongs)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                    label = { Text(stringResource(R.string.batch_move_to), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = {
                        showActionMenu = false
                        showRemoveConfirm = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        iconColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                    label = { Text(stringResource(R.string.batch_remove), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }

    WearConfirmDialog(
        visible = showRemoveConfirm,
        title = stringResource(R.string.batch_remove),
        body = stringResource(R.string.batch_remove_confirm, selectedIds.size),
        onDismiss = { showRemoveConfirm = false },
        onConfirm = {
            showRemoveConfirm = false
            onBatchRemove(selectedIds)
        },
    )
}
