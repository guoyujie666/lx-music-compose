package cn.guoyujie666.music.compose.wear.lyrics

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles

private data class WordFragment(val path: Path, val bounds: Rect, val rtl: Boolean)

/** Keep geometry cached across ticks. Only the active line observes the playback clock. */
@Composable
internal fun WearWordLyricLine(
    line: LyricLine,
    clock: LongState,
    fontSize: WearLyricFontSize,
    dimColor: Color,
    activeColor: Color,
    style: String,
    nextLineStartMs: Long? = null,
) {
    val words = line.words.orEmpty()
    val text = remember(words) { words.joinToString("") { it.text }.ifEmpty { line.text } }
    var textLayout by remember(text, fontSize) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        fontSize = fontSize.mainSp.sp,
        lineHeight = (fontSize.mainSp + 4f).sp,
        fontWeight = FontWeight.SemiBold,
        color = dimColor,
        textAlign = TextAlign.Center,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth().graphicsLayer { }.drawWithCache {
            val layout = textLayout
            var end = 0
            val sweep = style == LyricWordHighlightStyles.SWEEP
            val masks = layout?.let { result ->
                words.map { word ->
                    val start = end
                    end = (end + word.text.length).coerceAtMost(result.layoutInput.text.length)
                    if (end <= start) return@map emptyList<WordFragment>()
                    // A syllable may straddle several rows on a round display.
                    buildList {
                        for (row in result.getLineForOffset(start)..result.getLineForOffset(end - 1)) {
                            val from = maxOf(start, result.getLineStart(row))
                            val to = minOf(end, result.getLineEnd(row, visibleEnd = true))
                            if (from >= to) continue
                            val path = result.highlightRowPath(from, to, row)
                            val bounds = path.getBounds()
                            if (bounds.width > 0f) add(WordFragment(path, bounds, result.getBidiRunDirection(from) == ResolvedTextDirection.Rtl))
                        }
                    }
                }
            }.orEmpty()
            val widths = FloatArray(masks.size) { i -> masks[i].sumOf { it.bounds.width.toDouble() }.toFloat() }
            // Most frames advance within one word. Retain the union of completed
            // fragments until it actually changes (including when seeking backwards).
            val completed = Path()
            val completedFragments = Array(masks.size) { BooleanArray(masks[it].size) }
            val featherWidth = 8.dp.toPx()
            val transparentActive = activeColor.copy(alpha = 0f)
            onDrawWithContent {
                drawContent()
                if (layout == null) return@onDrawWithContent
                val position = clock.longValue
                var completedDirty = false
                for (i in masks.indices) {
                    val fraction = words[i].highlightAt(position, line.timeMs, style, nextLineStartMs)
                    var remaining = widths[i] * fraction
                    for ((partIndex, part) in masks[i].withIndex()) {
                        val bounds = part.bounds
                        val full = fraction >= 1f || (sweep && remaining >= bounds.width)
                        if (completedFragments[i][partIndex] != full) {
                            completedFragments[i][partIndex] = full
                            completedDirty = true
                        }
                        if (full) {
                            remaining -= bounds.width
                        } else if (sweep) {
                            if (remaining > 0f) {
                                val width = sweepFeatherWidth(remaining, bounds.width, featherWidth)
                                val rtl = part.rtl
                                val front = if (rtl) bounds.right - remaining else bounds.left + remaining
                                // Keep the active colour solid through the true playhead.
                                // Only the upcoming region blends toward the dim colour.
                                // A centred feather would make full brightness trail playback.
                                clipPath(part.path) {
                                    if (rtl) {
                                        clipRect(front - width, bounds.top, bounds.right, bounds.bottom) {
                                            if (width > 0f) drawText(layout, brush = Brush.horizontalGradient(
                                                listOf(transparentActive, activeColor),
                                                startX = front - width, endX = front,
                                            )) else drawText(layout, color = activeColor)
                                        }
                                    } else {
                                        clipRect(bounds.left, bounds.top, front + width, bounds.bottom) {
                                            if (width > 0f) drawText(layout, brush = Brush.horizontalGradient(
                                                listOf(activeColor, transparentActive),
                                                startX = front, endX = front + width,
                                            )) else drawText(layout, color = activeColor)
                                        }
                                    }
                                }
                            }
                            remaining = 0f
                        } else if (fraction > 0f) {
                            clipPath(part.path) {
                                drawText(layout, color = activeColor, alpha = fraction)
                            }
                        }
                    }
                }
                if (completedDirty) {
                    completed.reset()
                    for (i in masks.indices) {
                        for ((partIndex, part) in masks[i].withIndex()) {
                            if (completedFragments[i][partIndex]) completed.addPath(part.path)
                        }
                    }
                }
                if (!completed.isEmpty) {
                    clipPath(completed) { drawText(layout, color = activeColor) }
                }
            }
        },
    )
}

/** Extend the selection clip vertically to the real row cell, never into a
 * neighbouring wrapped row. Keep exact x geometry (including bidi runs). */
private fun TextLayoutResult.highlightRowPath(start: Int, end: Int, row: Int): Path {
    val path = getPathForRange(start, end)
    val bounds = path.getBounds()
    if (bounds.isEmpty) return path
    val top = if (row == 0) 0f else getLineTop(row)
    val bottom = if (row == lineCount - 1) size.height.toFloat() else getLineBottom(row)
    if (bottom > top && (bounds.top != top || bounds.bottom != bottom)) {
        path.translate(Offset(0f, -bounds.top))
        path.transform(Matrix().apply { scale(1f, (bottom - top) / bounds.height) })
        path.translate(Offset(0f, top))
    }
    return path
}
