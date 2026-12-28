package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles

/**
 * One layout per line instead of one Text and animation per syllable. Playback
 * time is read only by onDrawWithContent, so a tick never remeasures the text or
 * recomposes the list. Inactive lines use one ordinary, entirely static Text.
 */
@Composable
internal fun WordLyricLine(
    line: LyricLine,
    currentTime: () -> Long,
    isActive: Boolean,
    isPast: Boolean,
    highlightStyle: String,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    dimColor: Color,
    activeColor: Color,
    textAlign: TextAlign,
    nextLineStartMs: Long? = null,
) {
    val words = line.words.orEmpty()
    val text = remember(words) { words.joinToString("") { it.text } }
    // The inherited Material line height is a fixed 24sp, but playback can
    // enlarge the lyric to 28.8sp. Never compress the font's vertical cell.
    val baseStyle = LocalTextStyle.current
    val minimumLineHeight = fontSize * 1.3f
    val lineHeight = baseStyle.lineHeight.takeIf {
        it.type == TextUnitType.Sp && it.value >= minimumLineHeight.value
    } ?: minimumLineHeight
    if (!isActive || words.isEmpty()) {
        Text(
            text = text.ifEmpty { line.text },
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = FontWeight.Normal,
            color = if (isPast) activeColor else dimColor,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth()
        )
        return
    }

    var textLayout by remember(text, fontSize, fontWeight, textAlign) {
        mutableStateOf<TextLayoutResult?>(null)
    }
    Text(
        text = text,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        color = dimColor,
        style = LocalTextStyle.current.copy(shadow = Shadow.None),
        textAlign = textAlign,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth().graphicsLayer().drawWithCache {
            // Layout/selection paths are rebuilt only when text, font or width
            // changes. Neither the clock nor its value is read in this block.
            val layout = textLayout
            val highlights = layout?.let { prepareHighlights(it, words, line.timeMs, nextLineStartMs) }.orEmpty()
            val completed = CompletedHighlightMask(highlights)
            val featherPx = minOf(10.dp.toPx(), fontSize.toPx() * 0.5f)
            onDrawWithContent {
                if (layout == null || highlights.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val elapsed = currentTime() - line.timeMs
                drawContent()
                drawHighlights(layout, highlights, completed, elapsed, highlightStyle, activeColor, featherPx)
            }
        }
    )
}

/** The completed selection path changes only as words finish (or after a seek). */
private class CompletedHighlightMask(private val words: List<HighlightWord>) {
    private val complete = BooleanArray(words.size)
    val path = Path()

    fun update(elapsed: Long, sweep: Boolean) {
        var changed = false
        for (i in words.indices) {
            val word = words[i]
            val isComplete = if (sweep) {
                LyricHighlightTiming.fractionAt(elapsed, word.sweepStartTime, word.duration) >= 1f
            } else {
                LyricHighlightTiming.fractionAt(elapsed, word.startTime, word.fadeDuration) >= 1f
            }
            if (complete[i] != isComplete) {
                complete[i] = isComplete
                changed = true
            }
        }
        if (changed) {
            path.reset()
            for (i in words.indices) if (complete[i]) path.addPath(words[i].path)
        }
    }

    fun contains(index: Int): Boolean = complete[index]
}

private fun DrawScope.drawHighlights(
    layout: TextLayoutResult,
    highlights: List<HighlightWord>,
    completed: CompletedHighlightMask,
    elapsed: Long,
    highlightStyle: String,
    activeColor: Color,
    featherPx: Float,
) {
    val sweep = highlightStyle == LyricWordHighlightStyles.SWEEP
    completed.update(elapsed, sweep)
    if (!completed.path.isEmpty) clipPath(completed.path) {
        drawText(layout, color = activeColor, shadow = Shadow.None)
    }
    for (i in highlights.indices) {
        if (completed.contains(i)) continue
        val word = highlights[i]
        val fraction = if (sweep) {
            LyricHighlightTiming.fractionAt(elapsed, word.sweepStartTime, word.duration)
        } else {
            LyricHighlightTiming.fractionAt(elapsed, word.startTime, word.fadeDuration)
        }
        if (fraction <= 0f) continue
        if (!sweep) {
            clipPath(word.path) {
                drawText(layout, color = activeColor.copy(alpha = activeColor.alpha * fraction), shadow = Shadow.None)
            }
            continue
        }
        // Consume wrapped fragments in logical order. Fade only the advancing edge,
        // compositing the adaptive active color over the already-drawn dim glyphs.
        var remainingWidth = word.width * fraction
        for (fragment in word.fragments) {
            if (remainingWidth <= 0f) break
            val bounds = fragment.bounds
            val consumed = minOf(remainingWidth, bounds.width)
            val start = if (fragment.rtl) bounds.right else bounds.left
            val direction = if (fragment.rtl) -1f else 1f
            val edge = start + consumed * direction
            clipPath(fragment.path) {
                if (consumed >= bounds.width) {
                    drawText(layout, color = activeColor, shadow = Shadow.None)
                } else {
                    // Keep the sung area fully active all the way to the true
                    // musical frontier. Only the leading edge softens into the
                    // unsung glyphs; a trailing fade made short words look late.
                    // Taper at fragment ends so 0% and 100% converge exactly.
                    val feather = minOf(featherPx, consumed, bounds.width - consumed)
                    val featherEnd = edge + feather * direction
                    clipRect(minOf(start, featherEnd), bounds.top, maxOf(start, featherEnd), bounds.bottom) {
                        if (feather > 0.01f) {
                            val brush = Brush.linearGradient(
                                colors = listOf(activeColor, activeColor.copy(alpha = 0f)),
                                start = Offset(edge, 0f),
                                end = Offset(featherEnd, 0f),
                            )
                            drawText(layout, brush = brush, shadow = Shadow.None)
                        } else {
                            drawText(layout, color = activeColor, shadow = Shadow.None)
                        }
                    }
                }
            }
            remainingWidth -= consumed
        }
    }
}

private data class HighlightFragment(val path: Path, val bounds: Rect, val rtl: Boolean)

private data class HighlightWord(
    val startTime: Long,
    val sweepStartTime: Long,
    val duration: Long,
    val fadeDuration: Long,
    val path: Path,
    val fragments: List<HighlightFragment>,
    val width: Float
)

private fun prepareHighlights(
    layout: TextLayoutResult,
    words: List<LyricWord>,
    lineStartMs: Long,
    nextLineStartMs: Long?,
): List<HighlightWord> {
    var offset = 0
    return buildList {
        for (word in words) {
            val start = offset
            offset += word.text.length
            val end = offset.coerceAtMost(layout.layoutInput.text.length)
            if (start >= end) continue
            val fragments = buildList {
                val firstLine = layout.getLineForOffset(start)
                val lastLine = layout.getLineForOffset(end - 1)
                for (lineIndex in firstLine..lastLine) {
                    val fragmentStart = maxOf(start, layout.getLineStart(lineIndex))
                    val fragmentEnd = minOf(end, layout.getLineEnd(lineIndex, visibleEnd = true))
                    if (fragmentStart >= fragmentEnd) continue
                    val path = layout.highlightRowPath(fragmentStart, fragmentEnd, lineIndex)
                    val bounds = path.getBounds()
                    if (bounds.width > 0f && bounds.height > 0f) {
                        add(HighlightFragment(path, bounds, layout.getBidiRunDirection(fragmentStart) == ResolvedTextDirection.Rtl))
                    }
                }
            }
            add(
                HighlightWord(
                    startTime = word.startTime,
                    sweepStartTime = LyricHighlightTiming.renderStartBeforeLineBoundary(
                        word.startTime, lineStartMs, nextLineStartMs,
                    ),
                    duration = LyricHighlightTiming.sweepDurationBeforeLineBoundary(
                        word.startTime, word.duration, lineStartMs, nextLineStartMs,
                    ),
                    fadeDuration = LyricHighlightTiming.fadeDurationBeforeLineBoundary(
                        word.startTime, word.duration, lineStartMs, nextLineStartMs,
                    ),
                    path = Path().apply { fragments.forEach { addPath(it.path) } },
                    fragments = fragments,
                    width = fragments.sumOf { it.bounds.width.toDouble() }.toFloat()
                )
            )
        }
    }
}

/** Selection paths describe caret/selection geometry, not the full ink height.
 * Keep their exact horizontal and bidi geometry, but cover the complete text
 * layout cell in Y. Expanding only inside the current row avoids colouring the
 * next wrapped row's glyphs; first/last rows also include layout padding.
 */
private fun TextLayoutResult.highlightRowPath(start: Int, end: Int, row: Int): Path {
    val path = getPathForRange(start, end)
    val bounds = path.getBounds()
    if (bounds.isEmpty) return path
    val top = if (row == 0) 0f else getLineTop(row)
    val bottom = if (row == lineCount - 1) size.height.toFloat() else getLineBottom(row)
    if (bottom <= top) return path
    // Scale around selection top, then shift to the row top. X never changes.
    if (bounds.top != top || bounds.bottom != bottom) {
        path.translate(Offset(0f, -bounds.top))
        path.transform(Matrix().apply { scale(1f, (bottom - top) / bounds.height) })
        path.translate(Offset(0f, top))
    }
    return path
}
