package cn.guoyujie666.music.compose.wear.lyrics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.library.WearTextInputDialog

@Composable
internal fun WearLyricSourceScreen(
    trackTitle: String,
    trackArtist: String,
    trackDurationMs: Long,
    lyricsState: WearLyricsUiState,
    onSearch: (customKeyword: String?) -> Unit,
    onSelectCandidate: (WearLyricCandidate) -> Unit,
    onResetDefault: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val search = lyricsState.sourceSearch
    var showSearchDialog by remember { mutableStateOf(false) }

    LaunchedEffect(trackTitle, trackArtist) {
        if (search.candidates.isEmpty() && !search.isSearching && trackTitle.isNotBlank()) {
            onSearch(null)
        }
    }

    ScreenScaffold(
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
                ) { Text(stringResource(R.string.lyric_source_title)) }
            }

            item {
                val subtitle = buildString {
                    append(lyricsState.activeSourceLabel ?: stringResource(R.string.lyric_source_default))
                    append(" · ")
                    append(stringResource(R.string.lyric_source_sync_hint))
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }

            item {
                FilledTonalButton(
                    onClick = { showSearchDialog = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.lyric_source_custom_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = search.query.takeIf { it.isNotBlank() }?.let { q ->
                        { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
                )
            }

            if (lyricsState.hasCustomOverride) {
                item {
                    FilledTonalButton(
                        onClick = onResetDefault,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        icon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null) },
                        label = { Text(stringResource(R.string.lyric_source_reset_default), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }

            if (search.isSearching) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                search.statusMessage?.let { msg ->
                    item {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                if (search.candidates.isEmpty()) {
                    item {
                        FilledTonalButton(
                            onClick = { onSearch(search.query.ifBlank { null }) },
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            label = { Text(stringResource(R.string.retry), maxLines = 1) },
                        )
                    }
                } else {
                    items(search.candidates, key = { it.id }) { candidate ->
                        val isApplying = search.applyingCandidateId == candidate.id
                        val sub = buildString {
                            append(candidate.provider.displayName)
                            if (candidate.artist.isNotBlank()) {
                                append(" · ")
                                append(candidate.artist)
                            }
                            if (candidate.durationMs > 0L) {
                                val sec = candidate.durationMs / 1000L
                                append(" · %d:%02d".format(sec / 60L, sec % 60L))
                            }
                        }
                        FilledTonalButton(
                            onClick = { onSelectCandidate(candidate) },
                            enabled = search.applyingCandidateId == null,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = {
                                if (isApplying) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                } else {
                                    Icon(Icons.Rounded.Lyrics, contentDescription = null)
                                }
                            },
                            label = {
                                Text(
                                    text = candidate.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            secondaryLabel = {
                                Text(
                                    text = sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    WearTextInputDialog(
        visible = showSearchDialog,
        title = stringResource(R.string.lyric_source_custom_search),
        placeholder = stringResource(R.string.lyric_source_search_hint),
        initialText = search.query.ifBlank {
            listOf(trackTitle, trackArtist).filter { it.isNotBlank() }.joinToString(" ")
        },
        onDismiss = { showSearchDialog = false },
        onConfirm = { query ->
            showSearchDialog = false
            onSearch(query)
        },
    )
}
