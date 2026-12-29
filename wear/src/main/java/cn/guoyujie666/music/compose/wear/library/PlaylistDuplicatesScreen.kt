package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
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
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearEdgeButton
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.wearSourceName

@Composable
internal fun PlaylistDuplicatesScreen(
    songs: List<MusicInfo>,
    onCleanIndices: (Set<Int>) -> Unit,
) {
    val groups = remember(songs) { findDuplicateSongs(songs) }
    val defaultRemovable = remember(groups) {
        groups.flatMap { g -> g.entries.filter { !it.keepByDefault }.map { it.indexInList } }.toSet()
    }
    var checkedIndices by remember(groups) { mutableStateOf(defaultRemovable) }

    if (groups.isEmpty()) {
        ScreenScaffold(modifier = Modifier.testTag("wear-playlist-duplicates")) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.playlist_duplicates_title),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.duplicates_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-duplicates"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            WearEdgeButton(
                onClick = { onCleanIndices(checkedIndices) },
                enabled = checkedIndices.isNotEmpty(),
            ) {
                Text(
                    stringResource(R.string.duplicates_clean, checkedIndices.size),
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
                ) { Text(stringResource(R.string.playlist_duplicates_title)) }
            }
            item {
                Text(
                    text = stringResource(R.string.duplicates_found, defaultRemovable.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            groups.forEach { group ->
                item(key = "hdr_${group.key}") {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text(group.displayTitle, modifier = Modifier.scrollLongTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                items(group.entries, key = { "dup_${it.indexInList}_${it.song.id}" }) { entry ->
                    val checked = entry.indexInList in checkedIndices
                    val sourceLabel = wearSourceName(entry.song.source)
                    val sub = buildString {
                        append("#${entry.indexInList + 1} · $sourceLabel")
                        if (entry.keepByDefault) {
                            append(" · ")
                            append(stringResource(R.string.duplicates_keep))
                        }
                    }
                    CheckboxButton(
                        checked = checked,
                        onCheckedChange = { next ->
                            checkedIndices = if (next) {
                                checkedIndices + entry.indexInList
                            } else {
                                checkedIndices - entry.indexInList
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(entry.song.name, modifier = Modifier.scrollLongTitle(), maxLines = 1) },
                        secondaryLabel = { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}
