package cn.guoyujie666.music.compose.ui.playdetail.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var listHeight by remember { mutableStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragIndex by remember(lyrics) { mutableIntStateOf(0) }
    val dragTime = lyrics.getOrNull(dragIndex)?.timeMs ?: 0L
    val listIsDragged by listState.interactionSource.collectIsDraggedAsState()
    var browsedAtIndex by remember(lyrics) { mutableIntStateOf(-1) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var hideJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // Keep the 1 Hz progress bar independent from the drawing-only lyric clock.
    // Reading the clock in a derived state only recomposes when the line changes.
    val clock = remember { mutableLongStateOf(currentTime) }
    val lyricTime = remember(clock) { { clock.longValue } }
    val latestPositionProvider = rememberUpdatedState(positionProvider)
    val latestCurrentTime = rememberUpdatedState(currentTime)
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeLineIndex by remember(lyrics) {
        derivedStateOf { LyricHighlightTiming.lineIndexAt(lyrics, clock.longValue) }
    }
    val latestActiveLineIndex by rememberUpdatedState(activeLineIndex)
    LaunchedEffect(listIsDragged, activeLineIndex, allowSeek, lyrics) {
        if (listIsDragged && !allowSeek) browsedAtIndex = activeLineIndex
        else if (allowSeek || browsedAtIndex != activeLineIndex) browsedAtIndex = -1
    }
    val readingManually = !allowSeek && (listIsDragged || browsedAtIndex == activeLineIndex)
    val focusIndex = if (isDragging && allowSeek) dragIndex else activeLineIndex
    val hasActiveWords = showWordHighlight && !lyrics.getOrNull(activeLineIndex)?.words.isNullOrEmpty()
    LaunchedEffect(currentTime, isPlaying, isVisible, lyrics) {
        clock.longValue = latestPositionProvider.value?.invoke() ?: currentTime
    }
    LaunchedEffect(lifecycleOwner, isPlaying, isVisible, isDragging, hasActiveWords, lyrics) {
        if (isPlaying && isVisible && !isDragging && lyrics.isNotEmpty()) {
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
    val spacerCount = 9

    // Auto-scroll to center active line during playback (not when dragging)
    LaunchedEffect(activeLineIndex, listHeight, isDragging) {
        if (!isDragging && !listIsDragged && listHeight > 0 && lyrics.isNotEmpty()) {
            val targetIdx = spacerCount + activeLineIndex
            listState.animateScrollToItem(
                index = targetIdx,
                scrollOffset = -(listHeight / 2)
            )
        }
    }

    // Track the row, not its timestamp: several lines can share the same timestamp.
    LaunchedEffect(dragIndex, isDragging, listHeight, lyrics) {
        if (isDragging && listHeight > 0 && lyrics.isNotEmpty()) {
            listState.scrollToItem(spacerCount + dragIndex, scrollOffset = -(listHeight / 2))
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

    val density = LocalDensity.current
    // Reuse at most five effects for every visible row; the lyric clock never recreates them.
    val focusEffects = remember(density) {
        LyricFocusTier.entries.map { tier ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && tier.blurDp > 0f) {
                val radius = with(density) { tier.blurDp.dp.toPx() }
                BlurEffect(radiusX = radius, radiusY = radius, edgeTreatment = TileMode.Decal)
            } else null // Older Android uses the same opacity tiers without software blur.
        }
    }
    val hasBgImage = MaterialTheme.colorScheme.background.alpha < 1f

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().onSizeChanged { listHeight = it.height }
                .then(if (hasBgImage) Modifier.graphicsLayer { alpha = 0.99f }.drawWithContent {
                    drawContent()
                    // Top fade mask
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.06f to Color.Black
                        ),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                    )
                    // Bottom fade mask
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.94f to Color.Black,
                            1f to Color.Transparent
                        ),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                    )
                } else Modifier),
            userScrollEnabled = !isDragging && !allowSeek
        ) {
            // Dynamic spacers: fill half the screen so first lyric can reach center
            items(spacerCount) { Box(Modifier.fillMaxWidth().height(48.dp)) }

            itemsIndexed(lyrics, key = { index, line -> "lyric:$index:${line.timeMs}" }, contentType = { _, _ -> "lyric" }) { index, line ->
                val isActive = index == activeLineIndex && !isDragging
                val color by animateColorAsState(
                    targetValue = if (isActive) MaterialTheme.colorScheme.primary
                                  else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(300)
                )
                val fontSize = if (isActive) lyricFontSize * 1.2f else lyricFontSize
                val fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal

                // Translation highlight: in word mode, fade in over 0.5s,
                // starting 0.5s before the last word of the line finishes.
                // In line mode, highlight with the main lyric line.
                val lastWord = line.words?.lastOrNull()
                val lastWordEnd = lastWord?.let { line.timeMs + it.startTime + it.duration } ?: Long.MAX_VALUE
                val translationHighlighted by remember(line, isActive, showWordHighlight) {
                    derivedStateOf {
                        if (showWordHighlight && lastWord != null) lyricTime() >= lastWordEnd - 500
                        else isActive
                    }
                }
                val transTarget = if (translationHighlighted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                val transColor by animateColorAsState(
                    targetValue = transTarget,
                    animationSpec = tween(500)
                )
                val romaColor = when {
                    isActive -> MaterialTheme.colorScheme.primary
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
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> color
                }

                val tier = lyricFocusTier(index, focusIndex, browsing = readingManually)
                val focusModifier = if (tier == LyricFocusTier.CURRENT) Modifier else Modifier.graphicsLayer {
                    alpha = tier.opacity
                    renderEffect = focusEffects[tier.ordinal]
                }
                Column(Modifier.fillMaxWidth().then(focusModifier).padding(horizontal = 24.dp, vertical = 6.dp)) {
                    if (showWordHighlight && !line.words.isNullOrEmpty()) {
                        WordLyricLine(
                            line = line, currentTime = lyricTime, isActive = isActive,
                            isPast = index < activeLineIndex,
                            highlightStyle = wordHighlightStyle,
                            fontSize = fontSize, fontWeight = fontWeight,
                            dimColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        Text(line.translation!!, fontSize = transFontSize, color = transColor, textAlign = textAlign, modifier = Modifier.fillMaxWidth())
                    if (showRomaji && line.romaji != null)
                        Text(line.romaji!!, fontSize = transFontSize, color = romaColor, textAlign = textAlign, modifier = Modifier.fillMaxWidth())
                }
            }

            // Bottom spacers: allow the last lyric to scroll to center
            items(spacerCount) { Box(Modifier.fillMaxWidth().height(48.dp)) }
        }

        // Transparent drag overlay — rendered on top of LazyColumn to intercept vertical drags
        if (allowSeek) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .pointerInput(lyrics) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                hideJob?.cancel()
                                if (!isDragging) {
                                    dragIndex = latestActiveLineIndex
                                    dragProgress = lyricPreviewProgress(dragIndex, lyrics.size)
                                }
                                isDragging = true
                            },
                            onDragEnd = {
                                // Keep indicator visible for 5s after release
                                hideJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    isDragging = false
                                }
                            },
                            onDragCancel = { isDragging = false },
                            onVerticalDrag = { _, amount ->
                                // Negate: swipe up → later time, swipe down → earlier time
                                if (listHeight > 0) {
                                    dragProgress = (dragProgress - amount / listHeight).coerceIn(0f, 1f)
                                    dragIndex = lyricPreviewIndex(dragProgress, lyrics.size)
                                }
                            }
                        )
                    }
            )
        }

        // Top/bottom fade: gradient overlay for non-bg-image themes
        if (!hasBgImage) {
            val bgColor = MaterialTheme.colorScheme.background
            Box(
                modifier = Modifier.fillMaxWidth().height(48.dp).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(bgColor, Color.Transparent)))
            )
            Box(
                modifier = Modifier.fillMaxWidth().height(48.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, bgColor)))
            )
        }

        // Drag indicator: dashed line + time + play button
        if (isDragging && allowSeek) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) {
                // Dashed line
                Box(
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                        .drawWithContent {
                            drawLine(Color.Gray.copy(alpha = 0.5f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
                        }
                )
                // Time + play button on the right
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTime(dragTime),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = { onSeekToLine(dragTime); isDragging = false },
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val m = totalSeconds / 60; val s = totalSeconds % 60
    return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
}
