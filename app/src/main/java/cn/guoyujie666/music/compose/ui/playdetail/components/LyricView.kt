package cn.guoyujie666.music.compose.ui.playdetail.components

import android.os.Build
import android.util.Log
import cn.guoyujie666.music.compose.BuildConfig
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.theme.WithSystemTextDensity

@Composable
fun LyricView(
    lyrics: List<LyricLine>,
    currentTime: Long,
    lyricFontSize: androidx.compose.ui.unit.TextUnit = MaterialTheme.typography.bodyLarge.fontSize,
    transFontSize: androidx.compose.ui.unit.TextUnit = MaterialTheme.typography.bodySmall.fontSize,
    lyricAlign: String = "center",
    allowSeek: Boolean = true,
    showTranslation: Boolean = false,
    showRomaji: Boolean = false,
    showWordHighlight: Boolean = false,
    showDuetLyric: Boolean = false,
    wordHighlightStyle: String = LyricWordHighlightStyles.FADE,
    isPlaying: Boolean = false,
    isVisible: Boolean = true,
    positionProvider: (() -> Long)? = null,
    onSeekToLine: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    scrubTimeMs: Long? = null,
    holdPlayback: Boolean = false,
    seekRevision: Long = 0L,
    playbackSpeedProvider: (() -> Float)? = null,
    diagnosticQualityProvider: (() -> String?)? = null,
) = WithSystemTextDensity {
    val scrubbing = scrubTimeMs != null || holdPlayback
    // The player remains the source of truth. A word-timed drag holds this clock until release.
    // A quick tap may never compose the dragging state. Drop any old preview and
    // in-flight centering animation when the player commits a new position.
    val clock = remember(lyrics, seekRevision) { mutableLongStateOf(positionProvider?.invoke() ?: currentTime) }
    val latestScrub = rememberUpdatedState(scrubTimeMs)
    val lyricTime = remember(clock) { { latestScrub.value ?: clock.longValue } }
    val activeLineIndex by remember(lyrics, lyricTime) {
        derivedStateOf { LyricHighlightTiming.lineIndexAt(lyrics, lyricTime()) }
    }
    // Never restore a stale pager scroll offset: first layout starts on the playing line.
    val listState = remember(clock) { LazyListState(firstVisibleItemIndex = activeLineIndex) }
    var browsing by remember(listState, isVisible, scrubbing) { mutableStateOf(false) }
    val listIsDragged by listState.interactionSource.collectIsDraggedAsState()
    val manualScroll = isVisible && !scrubbing && (listIsDragged || browsing)
    val previewVisible = allowSeek && manualScroll
    val density = LocalDensity.current
    val preview = remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val y = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
            var before: LyricGuideAnchor? = null
            var after: LyricGuideAnchor? = null
            for (item in layout.visibleItemsInfo) {
                val index = item.index
                val line = lyrics.getOrNull(index) ?: continue
                val center = item.offset + item.size / 2f
                if (center <= y) before = LyricGuideAnchor(index, center, line.timeMs)
                if (center >= y) {
                    after = LyricGuideAnchor(index, center, line.timeMs)
                    break
                }
            }
            lyricSeekPreview(y, before, after)
        }
    }
    val previewFocusIndex by remember(preview) { derivedStateOf { preview.value?.focusIndex } }

    val latestPositionProvider = rememberUpdatedState(positionProvider)
    val latestCurrentTime = rememberUpdatedState(currentTime)
    val latestPlaybackSpeedProvider = rememberUpdatedState(playbackSpeedProvider)
    val latestDiagnosticQuality = rememberUpdatedState(diagnosticQualityProvider)
    val lifecycleOwner = LocalLifecycleOwner.current
    val readingManually = !allowSeek && manualScroll
    val focusIndex = if (previewVisible) previewFocusIndex ?: activeLineIndex else activeLineIndex
    val hasActiveWords = showWordHighlight && !lyrics.getOrNull(activeLineIndex)?.words.isNullOrEmpty()
    LaunchedEffect(clock, currentTime, isPlaying, isVisible, previewVisible, scrubbing) {
        if (!previewVisible && !scrubbing && (!isPlaying || !isVisible)) {
            clock.longValue = latestPositionProvider.value?.invoke() ?: currentTime
        }
    }
    LaunchedEffect(clock, lifecycleOwner, isPlaying, isVisible, previewVisible, hasActiveWords, scrubbing) {
        if (!scrubbing && isPlaying && isVisible && !previewVisible && lyrics.isNotEmpty()) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val displayClock = LyricDisplayClock()
                // Debug-only and opt-in (adb shell setprop log.tag.LxLyricClock DEBUG).
                // Do not log song identifiers, media URLs, or lyric text.
                val diagnostics = if (BuildConfig.DEBUG && Log.isLoggable(LYRIC_CLOCK_TAG, Log.DEBUG)) {
                    LyricClockDiagnostics()
                } else null
                while (isActive) {
                    if (hasActiveWords) {
                        withFrameNanos { frame ->
                            val speed = latestPlaybackSpeedProvider.value?.invoke() ?: 1f
                            val sample = if (displayClock.shouldSample(frame, speed)) {
                                latestPositionProvider.value?.invoke() ?: latestCurrentTime.value
                            } else null
                            clock.longValue = displayClock.advance(frame, speed, sample)
                            diagnostics?.record(frame, speed, sample, clock.longValue)?.let { report ->
                                Log.d(LYRIC_CLOCK_TAG, "quality=${latestDiagnosticQuality.value?.invoke() ?: "unknown"} $report")
                            }
                        }
                    } else {
                        delay(100L)
                        clock.longValue = latestPositionProvider.value?.invoke() ?: latestCurrentTime.value
                    }
                }
            }
        }
    }
    // Symmetric content padding puts the viewport center at list offset zero, even at both ends.
    var centered by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState, activeLineIndex, manualScroll, isVisible, scrubbing) {
        if (!manualScroll && !holdPlayback && lyrics.isNotEmpty()) {
            val target = activeLineIndex
            fun targetRow() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            val row = targetRow()
            if (!centered || !isVisible || scrubbing || row == null) {
                if (row == null) listState.scrollToItem(target)
                val height = targetRow()?.size ?: return@LaunchedEffect
                listState.scrollToItem(target, height / 2)
            } else {
                listState.animateScrollBy(row.offset + row.size / 2f)
            }
            centered = true
        }
    }

    LaunchedEffect(isVisible, listState, scrubbing) {
        if (isVisible && !scrubbing) {
            listState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) browsing = true
            }
        }
    }
    // A new drag or fling restarts the delay. Playback line changes must not reset it.
    val listIsScrolling = browsing && listState.isScrollInProgress
    LaunchedEffect(browsing, listIsDragged, listIsScrolling, listState, isVisible, scrubbing) {
        if (browsing && !listIsDragged && !listIsScrolling) {
            delay(3_000L)
            clock.longValue = latestPositionProvider.value?.invoke() ?: latestCurrentTime.value
            browsing = false
        }
    }

    val textAlign = when (lyricAlign) {
        "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center
    }

    if (lyrics.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(t("no_lyrics"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return@WithSystemTextDensity
    }

    // Reuse the blur effects across lyric rows.
    val focusEffects = remember(density) {
        LyricFocusTier.entries.map { tier ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && tier.blurDp > 0f) {
                val radius = with(density) { tier.blurDp.dp.toPx() }
                BlurEffect(radiusX = radius, radiusY = radius, edgeTreatment = TileMode.Decal)
            } else null // Older Android uses the same opacity tiers without software blur.
        }
    }
    val colors = MaterialTheme.colorScheme
    val activeColor = colors.onSurface
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().lyricEdgeFade(),
            contentPadding = PaddingValues(vertical = maxHeight / 2),
            userScrollEnabled = isVisible,
        ) {
            itemsIndexed(lyrics, key = { index, line -> "lyric:$index:${line.timeMs}" }, contentType = { _, _ -> "lyric" }) { index, line ->
                val isPlaybackLine = index == activeLineIndex
                val isActive = isPlaybackLine && !previewVisible
                val isSung = LyricHighlightTiming.isSungLine(index, activeLineIndex, showWordHighlight)
                val highlighted = isActive || isSung
                val color by animateColorAsState(
                    targetValue = if (highlighted) activeColor
                                  else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                )
                val fontSize = if (isPlaybackLine) lyricFontSize * 1.2f else lyricFontSize
                val fontWeight = if (isPlaybackLine) FontWeight.Bold else FontWeight.Normal

                // Translation highlight: in word mode, fade in over 0.5s,
                // starting 0.5s before the last word of the line finishes.
                // In line mode, highlight with the main lyric line.
                val nextLineStartMs = lyrics.getOrNull(index + 1)?.timeMs
                val lastWord = line.words?.lastOrNull()
                val lastWordEnd = lastWord?.let {
                    line.timeMs + it.startTime + LyricHighlightTiming.wordDurationBeforeLineBoundary(
                        it.startTime, it.duration, line.timeMs, nextLineStartMs,
                    )
                } ?: Long.MAX_VALUE
                val translationHighlighted by remember(line, highlighted, isSung, isPlaybackLine, showWordHighlight, showTranslation, lyricTime, lastWordEnd) {
                    derivedStateOf {
                        when {
                            isSung -> true
                            showWordHighlight && lastWord != null -> isPlaybackLine && showTranslation && lyricTime() >= lastWordEnd - 500
                            else -> highlighted
                        }
                    }
                }
                val transTarget = if (translationHighlighted) activeColor
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                val transColor by animateColorAsState(
                    targetValue = transTarget,
                    animationSpec = MaterialTheme.motionScheme.slowEffectsSpec()
                )
                val romaColor = when {
                    highlighted -> activeColor
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                }

                // Singer role styling for duet lyrics (only when enabled)
                val roleArrangement = if (showDuetLyric) when (line.singerRole) {
                    cn.guoyujie666.music.compose.core.lyric.SingerRole.Male -> Arrangement.Start
                    cn.guoyujie666.music.compose.core.lyric.SingerRole.Female -> Arrangement.End
                    cn.guoyujie666.music.compose.core.lyric.SingerRole.Chorus -> Arrangement.Center
                    else -> when (textAlign) {
                        TextAlign.Start -> Arrangement.Start
                        TextAlign.End -> Arrangement.End
                        else -> Arrangement.Center
                    }
                } else when (textAlign) {
                    TextAlign.Start -> Arrangement.Start
                    TextAlign.End -> Arrangement.End
                    else -> Arrangement.Center
                }
                val roleColor = when {
                    isActive -> activeColor
                    else -> color
                }

                val tier = lyricFocusTier(index, focusIndex, browsing = readingManually)
                val wordTimed = showWordHighlight && !line.words.isNullOrEmpty()
                val focusModifier = if (tier == LyricFocusTier.CURRENT) Modifier else Modifier.graphicsLayer {
                    alpha = tier.opacity
                    renderEffect = focusEffects[tier.ordinal]
                }
                Column(Modifier.fillMaxWidth().then(focusModifier).padding(horizontal = 24.dp, vertical = 6.dp)) {
                    if (wordTimed) {
                        WordLyricLine(
                            line = line, currentTime = lyricTime, isActive = isActive,
                            isPast = isSung,
                            highlightStyle = wordHighlightStyle,
                            fontSize = fontSize, fontWeight = fontWeight,
                            dimColor = colors.onSurfaceVariant,
                            activeColor = activeColor,
                            nextLineStartMs = nextLineStartMs,
                            textAlign = when (roleArrangement) {
                                Arrangement.Start -> TextAlign.Start
                                Arrangement.End -> TextAlign.End
                                else -> TextAlign.Center
                            }
                        )
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = roleArrangement) {
                            Text(text = line.text, fontSize = fontSize, fontWeight = fontWeight,
                                color = roleColor)
                        }
                    }
                    if (showTranslation && line.translation != null)
                        Text(
                            line.translation!!,
                            fontSize = transFontSize,
                            color = transColor,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    if (showRomaji && line.romaji != null)
                        Text(line.romaji!!, fontSize = transFontSize, color = romaColor, textAlign = textAlign, modifier = Modifier.fillMaxWidth())
                }
            }

        }

        if (previewVisible) {
            LyricSeekGuide(
                preview = preview,
                onSeek = { time ->
                    onSeekToLine(time)
                    clock.longValue = time
                    browsing = false
                },
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().height(48.dp),
            )
        }
    }
}

private fun Modifier.lyricEdgeFade(): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val fade = minOf(36.dp.toPx(), size.height / 4f)
    val mask = if (size.height > 0f) Brush.verticalGradient(
        0f to Color.Transparent,
        fade / size.height to Color.Black,
        1f - fade / size.height to Color.Black,
        1f to Color.Transparent,
        endY = size.height,
    ) else null
    onDrawWithContent {
        drawContent()
        if (mask != null) drawRect(mask, blendMode = BlendMode.DstIn)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LyricSeekGuide(preview: State<LyricSeekPreview?>, onSeek: (Long) -> Unit, modifier: Modifier) {
    val seconds by remember(preview) { derivedStateOf { preview.value?.timeMs?.div(1000) } }
    val timeSeconds = seconds ?: return
    val colors = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 76.dp).height(2.dp).drawWithContent {
                val centerY = size.height / 2
                drawLine(
                    colors.primary.copy(alpha = 0.35f), Offset(0f, centerY), Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
            },
        )
        Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(formatSeekTime(timeSeconds * 1000), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Spacer(Modifier.width(6.dp))
            FilledIconButton(
                onClick = { preview.value?.let { onSeek(it.timeMs) } },
                modifier = Modifier.size(width = 64.dp, height = 48.dp),
                shapes = IconButtonDefaults.shapes(shape = CircleShape, pressedShape = MaterialTheme.shapes.medium),
            ) {
                Icon(painterResource(R.drawable.ic_play_arrow_rounded), t("play"), Modifier.size(28.dp))
            }
        }
    }
}
