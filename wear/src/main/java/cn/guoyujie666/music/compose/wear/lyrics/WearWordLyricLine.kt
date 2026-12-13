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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles

private data class WordFragment(val path: Path, val bounds: Rect)

/** Keep geometry cached across ticks. Only the active line observes the playback clock. */
@Composable
internal fun WearWordLyricLine(
    line: LyricLine,
    clock: LongState,
    fontSize: WearLyricFontSize,
    dimColor: Color,
    activeColor: Color,
    style: String,
    glow: Shadow,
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
        modifier = Modifier.fillMaxWidth().drawWithCache {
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
                            val path = result.getPathForRange(from, to)
                            val bounds = path.getBounds()
                            if (bounds.width > 0f) add(WordFragment(path, bounds))
                        }
                    }
                }
            }.orEmpty()
            val widths = FloatArray(masks.size) { i -> masks[i].sumOf { it.bounds.width.toDouble() }.toFloat() }
            val completed = Path()
            onDrawWithContent {
                drawContent()
                if (layout == null) return@onDrawWithContent
                val position = clock.longValue
                completed.reset()
                for (i in masks.indices) {
                    val fraction = words[i].highlightAt(position, line.timeMs, style)
                    if (fraction <= 0f) continue
                    var remaining = widths[i] * fraction
                    for (part in masks[i]) {
                        val bounds = part.bounds
                        if (fraction >= 1f || (sweep && remaining >= bounds.width)) {
                            completed.addPath(part.path)
                            remaining -= bounds.width
                        } else if (sweep) {
                            if (remaining > 0f) clipPath(part.path) {
                                clipRect(bounds.left, bounds.top, bounds.left + remaining, bounds.bottom) {
                                    drawText(layout, color = activeColor, shadow = glow)
                                }
                            }
                            break
                        } else {
                            clipPath(part.path) {
                                drawText(layout, color = activeColor, alpha = fraction, shadow = glow)
                            }
                        }
                    }
                }
                if (!completed.isEmpty) {
                    clipPath(completed) { drawText(layout, color = activeColor, shadow = glow) }
                }
            }
        },
    )
}
