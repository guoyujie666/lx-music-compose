package cn.guoyujie666.music.compose.wear.lyrics

import android.os.SystemClock
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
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
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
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
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearPlaybackAction
import cn.guoyujie666.music.compose.wear.WearPlaybackState
import cn.guoyujie666.music.compose.wear.WearPlayerAppearance
import cn.guoyujie666.music.compose.wear.WearFluidBackground
import cn.guoyujie666.music.compose.wear.WearPlaybackPageBackdrop
import cn.guoyujie666.music.compose.wear.rememberWearPlayerAppearance
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive

@Composable
internal fun WearLyricsScreen(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    positionProvider: (() -> Long?)? = null,
    isVisible: Boolean = true,
    appearance: WearPlayerAppearance = rememberWearPlayerAppearance(playback),
    fluid: WearFluidBackground? = null,
) {
    MaterialTheme(colorScheme = appearance.colors) {
        Box(Modifier.fillMaxSize()) {
            WearPlaybackPageBackdrop(appearance, fluid, Modifier.matchParentSize())
            WearLyricsContent(playback, lyricsState, onPlaybackAction, positionProvider, isVisible)
        }
    }
}

@Composable
private fun WearLyricsContent(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    positionProvider: (() -> Long?)?,
    isVisible: Boolean,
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

    val spec = rememberTransformationSpec()
    val clock = remember(playback.currentTrack.mediaId, playback.currentQueueIndex, lyricsState.songId, lines, playback.seekRevision) {
        mutableLongStateOf(if (isVisible) positionProvider?.invoke() ?: playback.positionMs else playback.positionMs)
    }
    // LrcParser already includes the file offset in line.timeMs, including seek targets.
    val isTimed = lyricsState.isTimed
    val density = LocalDensity.current
    val focusEffects = remember(density, settings.focusBlur) {
        WearLyricFocus.entries.map { tier ->
            if (settings.focusBlur && Build.VERSION.SDK_INT >= 31 && tier.blurDp > 0f) {
                val radius = with(density) { tier.blurDp.dp.toPx() }
                BlurEffect(radius, radius, TileMode.Decal)
            } else null
        }
    }
    val activeLineIndex by remember(clock, lines, isTimed) {
        derivedStateOf { if (isTimed) LyricHighlightTiming.lineIndexAt(lines, clock.longValue) else -1 }
    }
    // Discard old flings and saved offsets when switching timed lyrics or seeking.
    val listState = if (isTimed) {
        remember(clock) { TransformingLazyColumnState(initialAnchorItemIndex = activeLineIndex) }
    } else rememberTransformingLazyColumnState()
    val hasActiveWords = settings.wordHighlight && !lines.getOrNull(activeLineIndex)?.words.isNullOrEmpty()
    val latestProvider by rememberUpdatedState(positionProvider)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sampleTime = playback.remoteSampleTimeMs
    val advancing = playback.isPlaying && !playback.isBuffering && playback.playbackSpeed > 0f
    val anchor = remember(clock, playback.positionMs, advancing, playback.playbackSpeed, playback.durationMs, sampleTime) {
        WearLyricAnchor(
            playback.positionMs, sampleTime ?: SystemClock.elapsedRealtime(),
            if (advancing) playback.playbackSpeed else 0f, playback.durationMs, remote = sampleTime != null,
        )
    }
    val latestAnchor by rememberUpdatedState(anchor)
    val latestHasActiveWords by rememberUpdatedState(hasActiveWords)
    val interpolateWords = remember(lines, settings.wordHighlight) {
        settings.wordHighlight && lines.any { !it.words.isNullOrEmpty() }
    }
    val latestInterpolateWords by rememberUpdatedState(interpolateWords)
    val latestSpeed by rememberUpdatedState(playback.playbackSpeed)
    val latestDuration by rememberUpdatedState(playback.durationMs)
    val localClock = positionProvider != null && sampleTime == null
    // A local 500 ms UI poll must not restart the estimator or reset its phase.
    // Paused and remote states do need a fresh sample whenever their anchor changes.
    val anchorKey = if (localClock && advancing) null else anchor
    LaunchedEffect(clock, anchorKey, isTimed, isVisible, lifecycle, localClock, advancing) {
        if (!isVisible || !isTimed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val displayClock = WearLyricDisplayClock()
            fun updateLocal(now: Long) {
                val speed = if (advancing) latestSpeed else 0f
                val sample = if (displayClock.shouldSample(now, speed)) {
                    latestProvider?.invoke() ?: latestAnchor.positionMs
                } else null
                val displayPosition = displayClock.advance(now, speed, sample, interpolate = latestInterpolateWords)
                val duration = latestDuration
                clock.longValue = if (duration > 0L) displayPosition.coerceIn(0L, duration)
                    else displayPosition.coerceAtLeast(0L)
            }
            while (isActive) {
                if (localClock) {
                    if (!advancing) {
                        // A paused/buffering seek must land on the actual position.
                        clock.longValue = latestAnchor.positionAt(SystemClock.elapsedRealtime(), latestProvider?.invoke())
                        break
                    }
                    withFrameNanos { frame -> updateLocal(frame) }
                    if (!latestHasActiveWords) delay(100L)
                } else {
                    // Keep remote snapshots, resume and paused seeks aligned to the
                    // original bounded remote clock; no local phase estimator here.
                    clock.longValue = latestAnchor.positionAt(SystemClock.elapsedRealtime(), latestProvider?.invoke())
                    if (!advancing) break
                    if (latestHasActiveWords) withFrameNanos { } else delay(100L)
                }
            }
        }
    }

    var browsing by remember(clock, isVisible) { mutableStateOf(false) }
    var centering by remember(clock) { mutableStateOf(false) }
    // Crown scrolling can bypass nested scroll. Observe it independently of touch events.
    LaunchedEffect(clock, isVisible) {
        if (!isVisible || !isTimed) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress && !centering }.collect { manual ->
            if (manual) browsing = true
        }
    }
    val scrollObserver = remember(clock, isVisible) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isTimed && source == NestedScrollSource.UserInput && available.y != 0f) browsing = true
                return Offset.Zero
            }
        }
    }
    val scrolling = browsing && listState.isScrollInProgress
    LaunchedEffect(clock, browsing, scrolling) {
        if (!browsing || scrolling) return@LaunchedEffect
        delay(2_500L)
        browsing = false
    }
    val height by remember(listState) { derivedStateOf { listState.layoutInfo.viewportSize.height } }
    LaunchedEffect(clock, activeLineIndex, browsing, isVisible, lyricsState.isLoading, height, settings) {
        if (!isVisible || browsing || lyricsState.isLoading || height == 0 || activeLineIndex !in lines.indices) return@LaunchedEffect
        val target = activeLineIndex
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it == lines.size }
        centering = true
        try {
            val layout = listState.layoutInfo
            val row = layout.visibleItems.firstOrNull { it.index == target }
            if (row == null) {
                // A seek or a long manual scroll can put the target far outside the viewport.
                listState.scrollToItem(target)
            } else {
                val distance = lyricCenterDelta(row.offset, row.transformedHeight, layout.viewportSize.height)
                if (kotlin.math.abs(distance) > 1f) {
                    listState.animateScrollBy(distance, tween(280, easing = FastOutSlowInEasing))
                }
            }
        } finally {
            centering = false
        }
    }

    // Auto-centering should move the scroll indicator without scrolling the clock away.
    val allowClockScrollAway by rememberUpdatedState(!isTimed || browsing)
    val scrollInfo = remember(listState) {
        val listInfo = ScrollInfoProvider(listState)
        object : ScrollInfoProvider by listInfo {
            override val isScrollAwayValid: Boolean
                get() = allowClockScrollAway && listInfo.isScrollAwayValid
        }
    }
    ScreenScaffold(
        modifier = Modifier.testTag("wear-lyrics-page"),
        scrollInfoProvider = scrollInfo,
        scrollIndicator = { CaptureAwareScrollIndicator(listState) },
    ) { padding ->
        val edgeSpace = with(LocalDensity.current) { (height / 2f).toDp() - 10.dp }
        TransformingLazyColumn(
            state = listState,
            contentPadding = if (isTimed && height > 0) PaddingValues(
                top = maxOf(padding.calculateTopPadding(), edgeSpace),
                bottom = maxOf(padding.calculateBottomPadding(), edgeSpace),
            ) else padding,
            modifier = Modifier.fillMaxSize().nestedScroll(scrollObserver),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
                        val focus = lyricFocus(index, activeLineIndex, settings.focusBlur, browsing)
                        WearLyricLineItem(
                            line = line,
                            nextLineStartMs = lines.getOrNull(index + 1)?.timeMs,
                            isActive = isActive,
                            isSung = LyricHighlightTiming.isSungLine(index, activeLineIndex, settings.wordHighlight),
                            clock = clock,
                            settings = settings,
                            onTap = if (isTimed && settings.tapToSeek && onPlaybackAction != null) {
                                {
                                    browsing = false
                                    onPlaybackAction(WearPlaybackAction.SeekTo(line.timeMs.coerceAtLeast(0L)))
                                }
                            } else null,
                            modifier = Modifier.graphicsLayer {
                                with(spec) { applyContentTransformation(scrollProgress) }
                                alpha *= focus.opacity
                                renderEffect = focusEffects[focus.ordinal]
                            },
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
    nextLineStartMs: Long?,
    isActive: Boolean,
    isSung: Boolean,
    clock: LongState,
    settings: WearLyricsSettings,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.74f)
    val highlighted = isActive || isSung
    val subColor = if (highlighted) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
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
                style = settings.highlightStyle,
                nextLineStartMs = nextLineStartMs,
            )
        } else {
            Text(
                text = line.text,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = settings.fontSize.mainSp.sp,
                lineHeight = (settings.fontSize.mainSp + 4f).sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = if (highlighted) activeColor else inactiveColor,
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
            if (settings.wordHighlight) {
                itemsIndexed(listOf(LyricWordHighlightStyles.FADE, LyricWordHighlightStyles.SWEEP),
                    key = { _, style -> "word_$style" }) { _, style ->
                    val label = if (style == LyricWordHighlightStyles.SWEEP) R.string.lyrics_sweep else R.string.lyrics_fade
                    RadioButton(
                        selected = settings.highlightStyle == style,
                        onSelect = { onUpdateSettings { it.copy(highlightStyle = style) } },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            item {
                SwitchButton(
                    checked = settings.focusBlur,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(focusBlur = value) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_focus_blur)) },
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
