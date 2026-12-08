@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.common

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.launch

@Composable
internal fun OnlineSongRow(
    song: MusicInfo,
    index: Int,
    count: Int,
    current: Boolean,
    showAlbum: Boolean,
    showDuration: Boolean,
    onPlay: () -> Unit,
    onPlayLater: () -> Unit,
    onAdd: () -> Unit,
    leading: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val album = song.meta.albumName.takeIf { showAlbum && it.isNotBlank() }
    val details = listOfNotNull(song.singer.takeIf(String::isNotBlank), album).joinToString(" · ")
    val quality = song.highestQualityType()
    val currentLabel = t("library_current_song")
    val currentContentColor = if (current) scheme.onPrimaryContainer else Color.Unspecified
    SegmentedListItem(
        onClick = onPlay,
        modifier = Modifier.fillMaxWidth().semantics { if (current) stateDescription = currentLabel },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = if (current) scheme.primaryContainer else scheme.surfaceContainer,
        ),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            if (current) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = currentContentColor)
                }
            } else {
                leading()
            }
        },
        supportingContent = if (details.isNotEmpty() || quality.isNotEmpty()) ({
            // Different baselines in this slot are interpreted as multiple lines by Material3.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (quality.isNotEmpty()) QualityBadge(quality, Modifier.alignByBaseline(), currentContentColor)
                if (details.isNotEmpty()) {
                    Text(details, Modifier.alignByBaseline(), color = currentContentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }) else null,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showDuration) song.interval?.let {
                    Text(it, color = currentContentColor, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OnlineSongActions(song, onPlay, onPlayLater, onAdd)
            }
        },
    ) {
        Text(song.name, color = currentContentColor, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (current) FontWeight.SemiBold else null)
    }
}

@Composable
private fun OnlineSongActions(song: MusicInfo, onPlay: () -> Unit, onPlayLater: () -> Unit, onAdd: () -> Unit) {
    var expanded by remember(song) { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, t("library_song_actions", "name" to song.name))
        }
        MusicActionMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            onPlay = { expanded = false; onPlay() },
            onPlayLater = { expanded = false; onPlayLater() },
            onAddTo = { expanded = false; onAdd() },
            onCopyName = {
                expanded = false
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(song.name, "${song.name} - ${song.singer}"))) }
            },
            onSourceDetail = null,
            onDislike = null,
            expressive = true,
        )
    }
}
