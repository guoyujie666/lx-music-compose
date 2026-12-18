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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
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
    textAlign: TextAlign
) {
    val words = line.words.orEmpty()
    val text = remember(words) { words.joinToString("") { it.text } }
    if (!isActive || words.isEmpty()) {
        Text(
            text = text.ifEmpty { line.text },
            fontSize = fontSize,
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
        fontWeight = fontWeight,
        color = dimColor,
        style = LocalTextStyle.current.copy(shadow = Shadow.None),
        textAlign = textAlign,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth().drawWithCache {
            // Layout/selection paths are rebuilt only when text, font or width
            // changes. Neither the clock nor its value is read in this block.
            val layout = textLayout
            val highlights = layout?.let { prepareHighlights(it, words) }.orEmpty()
            val completedMask = Path()
            onDrawWithContent {
                if (layout == null || highlights.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val elapsed = currentTime() - line.timeMs
                drawContent()
                drawHighlights(highlights, completedMask, elapsed, highlightStyle) { alpha ->
                    drawText(layout, color = activeColor.copy(alpha = activeColor.alpha * alpha), shadow = Shadow.None)
                }
            }
        }
    )
}

private inline fun DrawScope.drawHighlights(
    highlights: List<HighlightWord>,
    completedMask: Path,
    elapsed: Long,
    highlightStyle: String,
    draw: DrawScope.(Float) -> Unit,
) {
    val sweep = highlightStyle == LyricWordHighlightStyles.SWEEP
    completedMask.reset()
    for (word in highlights) {
        val fraction = if (sweep) {
            LyricHighlightTiming.fractionAt(elapsed, word.startTime, word.duration)
        } else {
            LyricHighlightTiming.fadeFractionAt(elapsed, word.startTime, word.duration)
        }
        when {
            fraction >= 1f -> completedMask.addPath(word.path)
            fraction <= 0f -> Unit
            sweep -> {
                // Consume wrapped fragments in reading order before revealing the next row.
                var remainingWidth = word.width * fraction
                for (fragment in word.fragments) {
                    val bounds = fragment.bounds
                    if (remainingWidth >= bounds.width) {
                        completedMask.addPath(fragment.path)
                        remainingWidth -= bounds.width
                    } else {
                        if (remainingWidth > 0f) {
                            clipPath(fragment.path) {
                                clipRect(bounds.left, bounds.top, bounds.left + remainingWidth, bounds.bottom) {
                                    draw(1f)
                                }
                            }
                        }
                        break
                    }
                }
            }
            else -> {
                clipPath(word.path) {
                    draw(fraction)
                }
            }
        }
    }
    if (!completedMask.isEmpty) clipPath(completedMask) { draw(1f) }
}

private data class HighlightFragment(val path: Path, val bounds: Rect)

private data class HighlightWord(
    val startTime: Long,
    val duration: Long,
    val path: Path,
    val fragments: List<HighlightFragment>,
    val width: Float
)

private fun prepareHighlights(layout: TextLayoutResult, words: List<LyricWord>): List<HighlightWord> {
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
                    val path = layout.getPathForRange(fragmentStart, fragmentEnd)
                    val bounds = path.getBounds()
                    if (bounds.width > 0f && bounds.height > 0f) {
                        add(HighlightFragment(path, bounds))
                    }
                }
            }
            add(
                HighlightWord(
                    startTime = word.startTime,
                    duration = word.duration,
                    path = layout.getPathForRange(start, end),
                    fragments = fragments,
                    width = fragments.sumOf { it.bounds.width.toDouble() }.toFloat()
                )
            )
        }
    }
}
