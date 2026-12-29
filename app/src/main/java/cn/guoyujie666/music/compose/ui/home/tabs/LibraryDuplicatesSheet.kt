@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.ui.theme.AppModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.i18n.t

private val versionInParentheses = Regex("""(\(|（).+(\)|）)""")
private val nameSeparators = Regex("""\s|'|\.|,|，|&|"|、|\(|\)|（|）|`|~|-|<|>|\||/|]|\[""")
private val whitespace = Regex("""\s+""")

internal fun duplicateSongGroups(songs: List<MusicInfo>): Map<String, List<IndexedValue<MusicInfo>>> =
    songs.withIndex().groupBy { (_, song) ->
        val name = song.name.lowercase()
        name.replace(versionInParentheses, "").replace(nameSeparators, "").ifEmpty { name.replace(whitespace, "") }
    }.filterValues { it.size > 1 }.toSortedMap()

internal fun redundantSongIds(groups: Collection<List<IndexedValue<MusicInfo>>>): Set<String> {
    val kept = groups.mapTo(mutableSetOf()) { it.first().value.id }
    return groups.flatMap { group -> group.drop(1).map { it.value.id } }.toSet() - kept
}

@Composable
internal fun LibraryDuplicatesSheet(
    songs: List<MusicInfo>,
    currentSongId: String?,
    onDismiss: () -> Unit,
    onPlay: (Int) -> Unit,
    onRemove: (Set<String>) -> Unit,
) {
    val groups = remember(songs) { duplicateSongGroups(songs) }
    val duplicateIds = remember(groups) { groups.values.flatten().mapTo(mutableSetOf()) { it.value.id } }
    val redundantIds = remember(groups) { redundantSongIds(groups.values) }
    var checkedIds by remember { mutableStateOf(emptySet<String>()) }
    val checked = checkedIds intersect duplicateIds
    val allChecked = duplicateIds.isNotEmpty() && checked == duplicateIds
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    fun remove(ids: Set<String>) {
        checkedIds = checked - ids
        onRemove(ids)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = colors.surface) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("list_duplicate"), modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (duplicateIds.isNotEmpty()) {
                TextButton(onClick = { checkedIds = if (allChecked) emptySet() else duplicateIds }) {
                    Text(t(if (allChecked) "deselect_all" else "select_all"))
                }
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, t("close")) }
        }
        if (groups.isEmpty()) {
            Text(t("list_duplicate_none"), modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                groups.forEach { (name, tracks) ->
                    item(key = "group:$name") {
                        val count = t("songs_count", "n" to tracks.size.toString())
                        Text("${tracks.first().value.name} · $count",
                            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                    }
                    itemsIndexed(tracks, key = { _, track -> "duplicate:${track.index}:${track.value.id}" }) { segment, track ->
                        val song = track.value
                        val selected = song.id in checked
                        LibrarySongRow(
                            song = song,
                            index = track.index,
                            segmentIndex = segment,
                            segmentCount = tracks.size,
                            showAlbum = true,
                            showSource = true,
                            showDuration = true,
                            current = currentSongId == song.id,
                            checked = selected,
                            onClick = { checkedIds = if (selected) checked - song.id else checked + song.id },
                            actions = {
                                IconButton(onClick = { onPlay(track.index) }) { Icon(Icons.Rounded.PlayArrow, t("play")) }
                                IconButton(onClick = { remove(setOf(song.id)) }) {
                                    Icon(Icons.Rounded.DeleteOutline, t("delete"), tint = colors.error)
                                }
                            },
                        )
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = { remove(redundantIds) }, enabled = redundantIds.isNotEmpty()) {
                    Text(t("list_duplicate_remove_all"))
                }
                Button(
                    onClick = { remove(checked) }, enabled = checked.isNotEmpty(),
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) {
                    Text(t("list_duplicate_remove_selected", "count" to checked.size.toString()))
                }
            }
        }
    }
}
