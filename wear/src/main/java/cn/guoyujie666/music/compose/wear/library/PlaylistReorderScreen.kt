package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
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
import cn.guoyujie666.music.compose.wear.R

@Composable
internal fun PlaylistReorderScreen(
    songs: List<MusicInfo>,
    initialSelectedIndex: Int? = null,
    onSaveOrder: (List<MusicInfo>) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var workingSongs by remember(songs) { mutableStateOf(songs) }
    var selectedIndex by remember(songs, initialSelectedIndex) {
        mutableStateOf(initialSelectedIndex?.takeIf { it in songs.indices })
    }
    val crownFocus = remember { FocusRequester() }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex != null) {
            runCatching { crownFocus.requestFocus() }
        }
    }

    fun applyMove(action: (List<MusicInfo>, Int) -> Pair<List<MusicInfo>, Int>) {
        val current = selectedIndex ?: return
        val (updated, nextIdx) = action(workingSongs, current)
        workingSongs = updated
        selectedIndex = nextIdx
    }

    ScreenScaffold(
        modifier = Modifier
            .testTag("wear-playlist-reorder")
            .onRotaryScrollEvent { event ->
                val current = selectedIndex ?: return@onRotaryScrollEvent false
                val delta = when {
                    event.verticalScrollPixels > 0f -> 1
                    event.verticalScrollPixels < 0f -> -1
                    else -> 0
                }
                if (delta != 0) {
                    val (updated, nextIdx) = moveSongStep(workingSongs, current, delta)
                    workingSongs = updated
                    selectedIndex = nextIdx
                    true
                } else false
            }
            .focusRequester(crownFocus)
            .focusable(),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            EdgeButton(
                onClick = { onSaveOrder(workingSongs) },
                buttonSize = EdgeButtonSize.Medium,
            ) {
                Text(stringResource(R.string.reorder_save), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                ) { Text(stringResource(R.string.playlist_reorder_title)) }
            }
            if (selectedIndex == null) {
                item {
                    Text(
                        text = stringResource(R.string.playlist_reorder_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
            } else {
                val idx = selectedIndex!!
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = { applyMove(::moveSongToTop) },
                            enabled = idx > 0,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Rounded.VerticalAlignTop, contentDescription = stringResource(R.string.reorder_top))
                        }
                        FilledTonalIconButton(
                            onClick = { applyMove { list, i -> moveSongStep(list, i, -1) } },
                            enabled = idx > 0,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.reorder_up))
                        }
                        FilledTonalIconButton(
                            onClick = { applyMove { list, i -> moveSongStep(list, i, 1) } },
                            enabled = idx < workingSongs.lastIndex,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.reorder_down))
                        }
                        FilledTonalIconButton(
                            onClick = { applyMove(::moveSongToBottom) },
                            enabled = idx < workingSongs.lastIndex,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Rounded.VerticalAlignBottom, contentDescription = stringResource(R.string.reorder_bottom))
                        }
                    }
                }
            }

            itemsIndexed(workingSongs, key = { index, song -> "${song.id}_$index" }) { index, song ->
                val isSelected = selectedIndex == index
                FilledTonalButton(
                    onClick = { selectedIndex = if (isSelected) null else index },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = if (isSelected) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                            secondaryContentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                            iconColor = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    icon = {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else null,
                        )
                    },
                    label = {
                        Text(
                            text = song.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isSelected) FontWeight.SemiBold else null,
                        )
                    },
                    secondaryLabel = song.singer.takeIf(String::isNotBlank)?.let { artist ->
                        { Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
                )
            }
        }
    }
}
