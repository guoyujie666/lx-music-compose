package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val FALLBACK_SCROLL_MS = 4_000L

/** Boundaries are measured glyph positions, not character counts. Hold the last edge during rests. */
internal fun marqueeOffset(
    elapsedMs: Long,
    viewport: Int,
    textWidth: Int,
    words: List<LyricWord>,
    edges: FloatArray,
): Float {
    val overflow = textWidth - viewport
    if (viewport <= 0 || overflow <= 0 || elapsedMs < 0) return 0f
    if (words.isEmpty() || edges.size != words.size + 1) {
        return overflow * LyricHighlightTiming.fractionAt(elapsedMs, 0L, FALLBACK_SCROLL_MS)
    }
    var x = edges[0]
    for (i in words.indices) {
        val word = words[i]
        if (elapsedMs < word.startTime) break
        val fraction = LyricHighlightTiming.fractionAt(elapsedMs, word.startTime, word.duration)
        x = edges[i] + (edges[i + 1] - edges[i]) * fraction
        if (fraction < 1f) break
    }
    return (x - viewport / 2f).coerceIn(0f, overflow.toFloat())
}

@Composable
internal fun MiniLyricMarquee(
    lines: List<LyricLine>,
    positionMs: Long,
    isPlaying: Boolean,
    positionProvider: () -> Long,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val position by rememberUpdatedState(positionProvider)
    val clock = remember(lines) { mutableLongStateOf(positionMs) }
    val line by remember(lines) {
        derivedStateOf {
            val now = clock.longValue
            lines.getOrNull(LyricHighlightTiming.lineIndexAt(lines, now))?.takeIf { it.timeMs <= now }
        }
    }
    val current = line
    val words = remember(current) {
        current?.words.orEmpty().takeIf { list ->
            list.any { it.duration > 0L } && list.zipWithNext().all { (a, b) -> a.startTime <= b.startTime }
        }.orEmpty()
    }
    val text = remember(current) { words.joinToString("") { it.text }.ifBlank { current?.text.orEmpty() } }
    var width by remember { mutableIntStateOf(0) }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val measured = layout
    val textWidth = measured?.size?.width ?: 0
    val overflow = width > 0 && textWidth > width
    val edges = remember(measured, words, overflow) {
        if (!overflow || measured == null || words.isEmpty()) return@remember FloatArray(0)
        var end = 0
        FloatArray(words.size + 1) { i ->
            if (i > 0) end += words[i - 1].text.length
            measured.getHorizontalPosition(end, usePrimaryDirection = true)
        }
    }

    // Use the media clock so pauses, playback speed and seeks also control the marquee.
    LaunchedEffect(clock, positionMs, isPlaying) { clock.longValue = position() }
    LaunchedEffect(clock, lifecycle, isPlaying, overflow) {
        if (!isPlaying || lines.isEmpty()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                clock.longValue = position()
                delay(if (overflow) 32L else 100L)
            }
        }
    }
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        minLines = 1, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
        modifier = Modifier.fillMaxWidth().clipToBounds().onSizeChanged { width = it.width }
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .graphicsLayer {
                translationX = if (overflow && current != null) {
                    -marqueeOffset(clock.longValue - current.timeMs, width, textWidth, words, edges)
                } else 0f
            },
        onTextLayout = { layout = it },
    )
}
