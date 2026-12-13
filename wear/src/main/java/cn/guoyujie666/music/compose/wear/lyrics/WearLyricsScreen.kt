package cn.guoyujie666.music.compose.wear.lyrics

import android.os.SystemClock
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
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun WearLyricsScreen(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenComments: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
    positionProvider: (() -> Long?)? = null,
    isVisible: Boolean = true,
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
    val clock = remember(playback.currentTrack.mediaId, lyricsState.songId, lines) {
        mutableLongStateOf(playback.positionMs)
    }
    // LrcParser already includes the file offset in line.timeMs, including seek targets.
    val activeLineIndex by remember(clock, lines) {
        derivedStateOf { if (lines.isEmpty()) -1 else LyricHighlightTiming.lineIndexAt(lines, clock.longValue) }
    }
    val hasActiveWords = settings.wordHighlight && !lines.getOrNull(activeLineIndex)?.words.isNullOrEmpty()
    val latestProvider by rememberUpdatedState(positionProvider)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val anchor = remember(clock, playback.positionMs, playback.isPlaying, playback.playbackSpeed, playback.durationMs) {
        WearLyricAnchor(playback.positionMs, SystemClock.elapsedRealtime(), playback.playbackSpeed, playback.durationMs)
    }
    LaunchedEffect(clock, anchor, playback.isPlaying, isVisible, lifecycle, hasActiveWords) {
        if (!isVisible || lines.isEmpty()) return@LaunchedEffect
        if (!playback.isPlaying) {
            clock.longValue = anchor.positionMs
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                clock.longValue = anchor.positionAt(SystemClock.elapsedRealtime(), latestProvider?.invoke())
                delay(if (hasActiveWords) 34L else 100L)
            }
        }
    }

    // Only user input suspends following. Programmatic centering must not start its own timeout.
    var browsing by remember(clock) { mutableStateOf(false) }
    val scrollObserver = remember(clock) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) browsing = true
                return Offset.Zero
            }
        }
    }
    if (browsing) {
        val scrolling = listState.isScrollInProgress
        LaunchedEffect(clock, scrolling) {
            if (!scrolling) {
                delay(5_000L)
                browsing = false
            }
        }
    }
    LaunchedEffect(clock, activeLineIndex, browsing, isVisible) {
        if (isVisible && !browsing && activeLineIndex >= 0) {
            // The title and quick actions precede the lyrics.
            listState.animateScrollToItem(activeLineIndex + 2)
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
            modifier = Modifier.fillMaxSize().nestedScroll(scrollObserver),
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
                            clock = clock,
                            settings = settings,
                            onTap = if (settings.tapToSeek && onPlaybackAction != null) {
                                {
                                    browsing = false
                                    onPlaybackAction(WearPlaybackAction.SeekTo(line.timeMs.coerceAtLeast(0L)))
                                }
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
    clock: LongState,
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
            WearWordLyricLine(
                line = line,
                clock = clock,
                fontSize = settings.fontSize,
                dimColor = inactiveColor,
                activeColor = activeColor,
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
