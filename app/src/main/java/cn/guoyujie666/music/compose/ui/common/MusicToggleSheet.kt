@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.ui.theme.AppModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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

@Composable
internal fun MusicToggleSheet(
    song: MusicInfo,
    allSongs: List<MusicInfo>,
    onDismiss: () -> Unit,
    onReplace: (oldSong: MusicInfo, newSong: MusicInfo) -> Unit,
    searchMusic: suspend (name: String, singer: String) -> Result<List<Pair<String, List<MusicInfo>>>>,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val existingIds = remember(allSongs, song.id) { allSongs.mapTo(mutableSetOf(song.id)) { it.id } }
    var request by remember(song.id) { mutableIntStateOf(0) }
    var searchResult by remember(song.id) { mutableStateOf<Result<List<Pair<String, List<MusicInfo>>>>?>(null) }
    var selectedSource by remember(song.id) { mutableStateOf<String?>(null) }
    var candidate by remember(song.id) { mutableStateOf<MusicInfo?>(null) }
    var replacing by remember(song.id) { mutableStateOf(false) }

    LaunchedEffect(song.id, request) {
        val result = searchMusic(song.name, song.singer)
        selectedSource = result.getOrNull()?.firstOrNull()?.first
        searchResult = result
    }
    val result = searchResult
    val sources = result?.getOrNull().orEmpty()
    val selection = candidate?.takeUnless { it.id in existingIds }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainerLow,
    ) {
        Text(
            t("toggle_source"),
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmallEmphasized,
        )
        SegmentedListItem(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = ListItemDefaults.segmentedColors(
                containerColor = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                supportingContentColor = colors.onSecondaryContainer,
                leadingContentColor = colors.onSecondaryContainer,
            ),
            leadingContent = { Icon(Icons.Rounded.MusicNote, contentDescription = null) },
            supportingContent = {
                Text(
                    listOfNotNull(song.singer.takeIf(String::isNotBlank), sourceLabel(song.source), song.interval)
                        .joinToString(" · "),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        ) { Text(song.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }

        if (sources.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sources, key = { it.first }) { (source, _) ->
                    val selected = source == selectedSource
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!selected) {
                                selectedSource = source
                                candidate = null
                            }
                        },
                        label = { Text(sourceLabel(source), maxLines = 1) },
                        leadingIcon = if (selected) ({
                            Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize))
                        }) else null,
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                }
            }
            val results = remember(sources, selectedSource) {
                sources.firstOrNull { it.first == selectedSource }?.second.orEmpty().distinctBy { it.id }
            }
            key(selectedSource) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    itemsIndexed(results, key = { _, item -> item.id }) { index, item ->
                        val selected = selection?.id == item.id
                        SourceCandidateRow(item, index, results.size, selected, item.id in existingIds) {
                            candidate = if (selected) null else item
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 136.dp)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    result == null -> AppLoadingIndicator()
                    result.isFailure -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t("list_error"), color = colors.onSurfaceVariant)
                        FilledTonalButton(onClick = {
                            searchResult = null
                            request++
                        }) { Text(t("retry")) }
                    }
                    else -> Text(t("no_item"), color = colors.onSurfaceVariant)
                }
            }
        }

        if (selection != null) {
            Text(
                "${t("selected")} · ${selection.name}",
                modifier = Modifier.padding(start = 24.dp, top = 8.dp, end = 24.dp),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilledTonalButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(t("cancel")) }
            Button(
                onClick = {
                    if (selection != null && !replacing) {
                        replacing = true
                        onReplace(song, selection)
                        onDismiss()
                    }
                },
                enabled = selection != null && !replacing,
                shapes = ButtonDefaults.shapes(),
            ) { Text(t("music_toggle__confirm")) }
        }
    }
}

@Composable
private fun SourceCandidateRow(
    song: MusicInfo,
    index: Int,
    count: Int,
    selected: Boolean,
    duplicate: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val details = listOf(song.singer, song.meta.albumName).filter(String::isNotBlank).joinToString(" · ")
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        enabled = !duplicate,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = colors.surfaceContainer,
            selectedContainerColor = colors.primaryContainer,
            selectedContentColor = colors.onPrimaryContainer,
            selectedSupportingContentColor = colors.onPrimaryContainer,
            selectedTrailingContentColor = colors.onPrimaryContainer,
        ),
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = if (details.isNotEmpty() || duplicate) ({
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (details.isNotEmpty()) Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (duplicate) Text(t("music_toggle__duplicate_tip"), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall)
            }
        }) else null,
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                song.interval?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                RadioButton(selected = selected, onClick = null, enabled = !duplicate)
            }
        },
    ) { Text(song.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun sourceLabel(source: String): String {
    val key = if (globalSourceNameType == "real") "src_$source" else "source_alias_$source"
    return t(key).let { if (it == key) source.uppercase() else it }
}
