package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.songlist.UserSongList
import cn.guoyujie666.music.compose.ui.i18n.t


/**
 * Shared "Add to playlist" dialog used by Search, Leaderboard and playlist detail.
 * Destinations are segmented list items, matching the library's move/add dialog.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddToPlaylistDialog(
    song: MusicInfo,
    userLists: List<UserSongList>,
    songCounts: Map<String, Int>,
    onDismiss: () -> Unit,
    onAddToList: (listId: String) -> Unit,
    onCreateList: (name: String) -> Unit,
    excludeListId: String? = null,
    alreadyAddedListIds: Set<String> = emptySet(),
    showSongName: Boolean = false,
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = t("new_playlist"),
            confirmLabel = t("create"),
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreateList(name)
                showCreateDialog = false
            }
        )
        return
    }

    val destinations = (listOf(
        UserSongList("default", t("trial_list")),
        UserSongList("love", t("my_favorites")),
    ) + userLists).filter { it.id != excludeListId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            if (showSongName) {
                androidx.compose.foundation.layout.Column {
                    Text(t("now_playing_add_to_playlist"))
                    Text(
                        song.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else Text(t("add_to_playlist"))
        },
        text = {
            val rowCount = destinations.size + 1
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(destinations, key = { _, list -> list.id }) { index, list ->
                    val added = list.id in alreadyAddedListIds
                    SegmentedListItem(
                        onClick = { if (!added) onAddToList(list.id) },
                        enabled = !added,
                        shapes = ListItemDefaults.segmentedShapes(index, rowCount),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        leadingContent = {
                            Icon(if (list.id == "love") Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.QueueMusic, null)
                        },
                        supportingContent = {
                            Text(if (added) t("playlist_already_added") else t("songs_count", "n" to "${songCounts[list.id] ?: 0}"))
                        },
                        trailingContent = if (added) {
                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                        } else null,
                    ) { Text(list.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                item(key = "create-playlist") {
                    SegmentedListItem(
                        onClick = { showCreateDialog = true },
                        shapes = ListItemDefaults.segmentedShapes(destinations.size, rowCount),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        leadingContent = { Icon(Icons.Rounded.Add, null) },
                    ) { Text(t("new_playlist")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlaylistNameDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    initialName: String = "",
    maxLength: Int? = null,
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) onConfirm(trimmed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            ExpressiveFormField(
                value = name,
                onValueChange = { if (maxLength == null || it.length <= maxLength) name = it },
                label = t("playlist_name"),
                placeholder = "—",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        },
        confirmButton = {
            Button(onClick = ::submit, enabled = name.isNotBlank(), shapes = ButtonDefaults.shapes()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
    )
}
