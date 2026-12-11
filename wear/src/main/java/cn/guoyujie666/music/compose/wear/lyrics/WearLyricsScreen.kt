package cn.guoyujie666.music.compose.wear.lyrics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearPlaybackAction
import cn.guoyujie666.music.compose.wear.WearPlaybackState

@Composable
internal fun WearLyricsScreen(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenComments: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
) {
    val lines = lyricsState.parsed?.lines.orEmpty()
    val settings = lyricsState.settings

    if (playback.currentTrack == null) {
        ScreenScaffold(modifier = Modifier.testTag("wear-lyrics-page")) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.primaryDim,
                )
                Text(
                    text = stringResource(R.string.lyrics_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.lyrics_no_track),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val offset = lyricsState.parsed?.offset ?: 0L
    val effectivePos = (playback.positionMs + offset).coerceAtLeast(0L)
    val activeLineIndex = remember(lines, effectivePos) {
        if (lines.isEmpty()) -1 else LyricHighlightTiming.lineIndexAt(lines, effectivePos)
    }

    // Header occupies 2 items (title + quick actions), so lyric index maps to activeLineIndex + 2
    LaunchedEffect(activeLineIndex, lines.size) {
        if (activeLineIndex >= 0 && activeLineIndex < lines.size) {
            runCatching {
                listState.animateScrollToItem(activeLineIndex + 2)
            }
        }
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-lyrics-page"),
        scrollState = listState,
        scrollIndicator = { CaptureAwareScrollIndicator(listState) },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    Text(
                        text = playback.currentTrack.title.ifBlank { stringResource(R.string.lyrics_title) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp)
                        .transformedHeight(this, spec)
                        .graphicsLayer { with(spec) { applyContainerTransformation(scrollProgress) } },
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = onOpenComments,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Comment,
                            contentDescription = stringResource(R.string.comments_title),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onOpenLyricsSettings,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.lyrics_settings_title),
                        )
                    }
                }
            }
            when {
                lyricsState.isLoading -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Text(
                                text = stringResource(R.string.lyrics_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                lines.isEmpty() -> {
                    item {
                        Text(
                            text = stringResource(R.string.lyrics_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                        )
                    }
                }
                else -> {
                    itemsIndexed(lines, key = { idx, line -> "${line.timeMs}_$idx" }) { index, line ->
                        val isActive = index == activeLineIndex
                        WearLyricLineItem(
                            line = line,
                            isActive = isActive,
                            elapsedInLineMs = (effectivePos - line.timeMs).coerceAtLeast(0L),
                            settings = settings,
                            onTap = if (settings.tapToSeek && onPlaybackAction != null) {
                                { onPlaybackAction(WearPlaybackAction.SeekTo(line.timeMs)) }
                            } else null,
                            modifier = Modifier
                                .transformedHeight(this, spec)
                                .graphicsLayer { with(spec) { applyContentTransformation(scrollProgress) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WearLyricLineItem(
    line: LyricLine,
    isActive: Boolean,
    elapsedInLineMs: Long,
    settings: WearLyricsSettings,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
    val subColor = if (isActive) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.50f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(horizontal = 16.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (isActive && settings.wordHighlight && !line.words.isNullOrEmpty()) {
            val annotated = buildAnnotatedString {
                for (word in line.words!!) {
                    val frac = LyricHighlightTiming.fadeFractionAt(elapsedInLineMs, word.startTime, word.duration)
                    val color = lerp(inactiveColor, activeColor, frac)
                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) {
                        append(word.text)
                    }
                }
            }
            Text(
                text = annotated,
                fontSize = settings.fontSize.mainSp.sp,
                lineHeight = (settings.fontSize.mainSp + 4f).sp,
                textAlign = TextAlign.Center,
            )
        } else {
            Text(
                text = line.text,
                fontSize = settings.fontSize.mainSp.sp,
                lineHeight = (settings.fontSize.mainSp + 4f).sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isActive) activeColor else inactiveColor,
                textAlign = TextAlign.Center,
            )
        }

        if (settings.showTranslation && !line.translation.isNullOrBlank()) {
            Text(
                text = line.translation!!,
                fontSize = settings.fontSize.subSp.sp,
                lineHeight = (settings.fontSize.subSp + 3f).sp,
                color = subColor,
                textAlign = TextAlign.Center,
            )
        }

        if (settings.showRomaji && !line.romaji.isNullOrBlank()) {
            Text(
                text = line.romaji!!,
                fontSize = settings.fontSize.subSp.sp,
                lineHeight = (settings.fontSize.subSp + 3f).sp,
                color = subColor.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun WearLyricsSettingsScreen(
    settings: WearLyricsSettings,
    onUpdateSettings: ((WearLyricsSettings) -> WearLyricsSettings) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-lyrics-settings"),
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
                ) { Text(stringResource(R.string.lyrics_settings_title)) }
            }
            item {
                SwitchButton(
                    checked = settings.wordHighlight,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wordHighlight = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_word_highlight), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = settings.showTranslation,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showTranslation = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_translation), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = settings.showRomaji,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showRomaji = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_romaji), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = settings.tapToSeek,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(tapToSeek = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_tap_seek), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.lyrics_font_size)) }
            }
            itemsIndexed(WearLyricFontSize.entries, key = { _, f -> f.name }) { _, option ->
                val labelRes = when (option) {
                    WearLyricFontSize.Small -> R.string.font_small
                    WearLyricFontSize.Medium -> R.string.font_medium
                    WearLyricFontSize.Large -> R.string.font_large
                }
                RadioButton(
                    selected = settings.fontSize == option,
                    onSelect = { onUpdateSettings { it.copy(fontSize = option) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(labelRes), maxLines = 1) },
                )
            }
        }
    }
}
