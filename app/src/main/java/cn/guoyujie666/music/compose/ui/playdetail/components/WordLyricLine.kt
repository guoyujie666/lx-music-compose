package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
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
    textAlign: TextAlign
) {
    val words = line.words.orEmpty()
    val text = remember(words) { words.joinToString("") { it.text } }
    val highlightColor = MaterialTheme.colorScheme.primary
    if (!isActive || words.isEmpty()) {
        Text(
            text = text.ifEmpty { line.text },
            fontSize = fontSize,
            fontWeight = FontWeight.Normal,
            color = if (isPast) highlightColor else dimColor,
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
        textAlign = textAlign,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth().drawWithCache {
            // Layout/selection paths are rebuilt only when text, font or width
            // changes. Neither the clock nor its value is read in this block.
            val layout = textLayout
            val highlights = layout?.let { prepareHighlights(it, words) }.orEmpty()
            val completedMask = Path()
            onDrawWithContent {
                drawContent()
                if (layout != null && highlights.isNotEmpty()) {
                    val elapsed = currentTime() - line.timeMs
                    completedMask.reset()
                    var hasCompletedMask = false
                    for (word in highlights) {
                        val fraction = if (highlightStyle == LyricWordHighlightStyles.SWEEP) {
                            LyricHighlightTiming.fractionAt(elapsed, word.startTime, word.duration)
                        } else {
                            LyricHighlightTiming.fadeFractionAt(elapsed, word.startTime, word.duration)
                        }
                        if (fraction >= 1f) {
                            completedMask.addPath(word.path)
                            hasCompletedMask = true
                        } else if (fraction > 0f) {
                            if (highlightStyle == LyricWordHighlightStyles.SWEEP) {
                                // Consume visual line fragments in reading order,
                                // so a wrapped word does not reveal both rows at once.
                                var remainingWidth = word.width * fraction
                                for (fragment in word.fragments) {
                                    if (remainingWidth >= fragment.bounds.width) {
                                        completedMask.addPath(fragment.path)
                                        hasCompletedMask = true
                                        remainingWidth -= fragment.bounds.width
                                    } else {
                                        if (remainingWidth > 0f) {
                                            clipPath(fragment.path) {
                                                clipRect(
                                                    left = fragment.bounds.left,
                                                    top = fragment.bounds.top,
                                                    right = fragment.bounds.left + remainingWidth,
                                                    bottom = fragment.bounds.bottom
                                                ) {
                                                    drawText(layout, color = highlightColor)
                                                }
                                            }
                                        }
                                        break
                                    }
                                }
                            } else {
                                // Original effect: the whole syllable changes
                                // color together, without an Animatable per word.
                                clipPath(word.path) {
                                    drawText(layout, color = highlightColor.copy(alpha = highlightColor.alpha * fraction))
                                }
                            }
                        }
                    }
                    if (hasCompletedMask) {
                        clipPath(completedMask) { drawText(layout, color = highlightColor) }
                    }
                }
            }
        }
    )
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
