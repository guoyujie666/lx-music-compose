package cn.guoyujie666.music.compose.ui.playdetail.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.ui.i18n.t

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
) {
    val listState = rememberLazyListState()
    var listHeight by remember { mutableIntStateOf(0) }
    val scrubbing = scrubTimeMs != null
    var seekPreview by remember(lyrics, allowSeek, isVisible, scrubbing) { mutableStateOf(false) }
    val listIsDragged by listState.interactionSource.collectIsDraggedAsState()
    val previewVisible = isVisible && !scrubbing && allowSeek && (listIsDragged || seekPreview)
    var browsedAtIndex by remember(lyrics) { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val preview = remember(lyrics) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val y = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
            var before: LyricGuideAnchor? = null
            var after: LyricGuideAnchor? = null
            for (item in layout.visibleItemsInfo) {
                val index = item.index - 1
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

    // Keep the 1 Hz progress bar independent from the drawing-only lyric clock.
    // Reading the clock in a derived state only recomposes when the line changes.
    // On release discard the pre-drag tick, including when paused or seeking inside one line.
    val clock = remember(lyrics, scrubbing) { mutableLongStateOf(scrubTimeMs ?: positionProvider?.invoke() ?: currentTime) }
    val latestScrub = rememberUpdatedState(scrubTimeMs)
    val lyricTime = remember(clock) { { latestScrub.value ?: clock.longValue } }
    val latestPositionProvider = rememberUpdatedState(positionProvider)
    val latestCurrentTime = rememberUpdatedState(currentTime)
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeLineIndex by remember(lyrics, lyricTime) {
        derivedStateOf { LyricHighlightTiming.lineIndexAt(lyrics, lyricTime()) }
    }
    LaunchedEffect(listIsDragged, activeLineIndex, allowSeek, lyrics) {
        if (listIsDragged && !allowSeek) browsedAtIndex = activeLineIndex
        else if (allowSeek || browsedAtIndex != activeLineIndex) browsedAtIndex = -1
    }
    val readingManually = !allowSeek && (listIsDragged || browsedAtIndex == activeLineIndex)
    val focusIndex = if (previewVisible) previewFocusIndex ?: activeLineIndex else activeLineIndex
    val hasActiveWords = showWordHighlight && !lyrics.getOrNull(activeLineIndex)?.words.isNullOrEmpty()
    LaunchedEffect(clock, currentTime, isPlaying, isVisible, previewVisible, lyrics) {
        if (!previewVisible && !scrubbing) clock.longValue = latestPositionProvider.value?.invoke() ?: currentTime
    }
    LaunchedEffect(clock, lifecycleOwner, isPlaying, isVisible, previewVisible, hasActiveWords, lyrics) {
        if (!scrubbing && isPlaying && isVisible && !previewVisible && lyrics.isNotEmpty()) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    clock.longValue = latestPositionProvider.value?.invoke() ?: latestCurrentTime.value
                    // At most 30 redraws/s, for the active line only. Ordinary
                    // line lyrics need only a low-frequency line-boundary check.
                    delay(if (hasActiveWords) 34L else 100L)
                }
            }
        }
    }
    // Snap the first render of a fresh lyric sheet to the playback line. Animate normal line changes.
    var centeredLyrics by remember { mutableStateOf<List<LyricLine>?>(null) }
    LaunchedEffect(lyrics, activeLineIndex, listHeight, previewVisible, listIsDragged, scrubbing) {
        if (!previewVisible && !listIsDragged && listHeight > 0 && lyrics.isNotEmpty()) {
            val targetIdx = 1 + activeLineIndex
            val midpoint = listHeight / 2f
            val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
            when {
                scrubbing || centeredLyrics !== lyrics || row == null -> {
                    listState.scrollToItem(targetIdx, scrollOffset = -(listHeight / 2))
                    val height = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }?.size ?: 0
                    if (height > 0) listState.scrollToItem(targetIdx, scrollOffset = (height - listHeight) / 2)
                }
                else -> listState.animateScrollBy(row.offset + row.size / 2f - midpoint)
            }
            if (centeredLyrics !== lyrics) {
                centeredLyrics = lyrics
            }
        }
    }

    LaunchedEffect(allowSeek, isVisible, lyrics, scrubbing) {
        if (isVisible && allowSeek && !scrubbing) {
            listState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) seekPreview = true
            }
        }
    }
    val listIsScrolling = listState.isScrollInProgress
    LaunchedEffect(seekPreview, listIsDragged, listIsScrolling, lyrics) {
        if (seekPreview && !listIsDragged && !listIsScrolling) {
            delay(5_000)
            seekPreview = false
        }
    }

    val textAlign = when (lyricAlign) {
        "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center
    }

    if (lyrics.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(t("no_lyrics"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    // Reuse five blur effects and a single active-line shadow across lyric rows.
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
    val glowColor = colors.primary.copy(alpha = if (colors.surface.luminance() < 0.5f) 0.74f else 0.40f)
    val glow = remember(density, glowColor) {
        Shadow(color = glowColor, blurRadius = with(density) { 7.dp.toPx() })
    }

    val edgeSpace = with(density) { (listHeight / 2).toDp() }
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().onSizeChanged { listHeight = it.height }.lyricEdgeFade(),
            userScrollEnabled = isVisible,
        ) {
            item(key = "lyric-leading-space") { Spacer(Modifier.height(edgeSpace)) }

            itemsIndexed(lyrics, key = { index, line -> "lyric:$index:${line.timeMs}" }, contentType = { _, _ -> "lyric" }) { index, line ->
                val isPlaybackLine = index == activeLineIndex
                val isActive = isPlaybackLine && !previewVisible
                val color by animateColorAsState(
                    targetValue = if (isActive) activeColor
                                  else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                )
                val fontSize = if (isPlaybackLine) lyricFontSize * 1.2f else lyricFontSize
                val fontWeight = if (isPlaybackLine) FontWeight.Bold else FontWeight.Normal

                // Translation highlight: in word mode, fade in over 0.5s,
                // starting 0.5s before the last word of the line finishes.
                // In line mode, highlight with the main lyric line.
                val lastWord = line.words?.lastOrNull()
                val lastWordEnd = lastWord?.let { line.timeMs + it.startTime + it.duration } ?: Long.MAX_VALUE
                val translationHighlighted by remember(line, isActive, showWordHighlight, lyricTime) {
                    derivedStateOf {
                        if (showWordHighlight && lastWord != null) lyricTime() >= lastWordEnd - 500
                        else isActive
                    }
                }
                val transTarget = if (translationHighlighted) activeColor
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                val transColor by animateColorAsState(
                    targetValue = transTarget,
                    animationSpec = MaterialTheme.motionScheme.slowEffectsSpec()
                )
                val romaColor = when {
                    isActive -> activeColor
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
                val textStyle = LocalTextStyle.current
                val lyricStyle = if (isActive && !wordTimed) textStyle.copy(shadow = glow) else textStyle
                val focusModifier = if (tier == LyricFocusTier.CURRENT) Modifier else Modifier.graphicsLayer {
                    alpha = tier.opacity
                    renderEffect = focusEffects[tier.ordinal]
                }
                Column(Modifier.fillMaxWidth().then(focusModifier).padding(horizontal = 24.dp, vertical = 6.dp)) {
                    if (wordTimed) {
                        WordLyricLine(
                            line = line, currentTime = lyricTime, isActive = isActive,
                            isPast = index < activeLineIndex,
                            highlightStyle = wordHighlightStyle,
                            fontSize = fontSize, fontWeight = fontWeight,
                            dimColor = colors.onSurfaceVariant,
                            activeColor = activeColor,
                            glow = if (isActive) glow else null,
                            textAlign = when (roleArrangement) {
                                Arrangement.Start -> TextAlign.Start
                                Arrangement.End -> TextAlign.End
                                else -> TextAlign.Center
                            }
                        )
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = roleArrangement) {
                            Text(text = line.text, fontSize = fontSize, fontWeight = fontWeight,
                                color = roleColor, style = lyricStyle)
                        }
                    }
                    if (showTranslation && line.translation != null)
                        Text(
                            line.translation!!,
                            fontSize = transFontSize,
                            color = transColor,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth(),
                            style = if (translationHighlighted) lyricStyle else textStyle,
                        )
                    if (showRomaji && line.romaji != null)
                        Text(line.romaji!!, fontSize = transFontSize, color = romaColor, textAlign = textAlign, modifier = Modifier.fillMaxWidth())
                }
            }

            item(key = "lyric-trailing-space") { Spacer(Modifier.height(edgeSpace)) }
        }

        if (previewVisible) {
            LyricSeekGuide(
                preview = preview,
                onSeek = { time ->
                    onSeekToLine(time)
                    clock.longValue = time
                    seekPreview = false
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
