package cn.guoyujie666.music.compose.ui.playdetail.components

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
    glow: Shadow?,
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
            val halo = if (glow != null && glow.blurRadius > 0f && layout != null && highlights.isNotEmpty()) {
                WordLyricHalo(layout, glow)
            } else null
            onDrawWithContent {
                if (layout == null || highlights.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val elapsed = currentTime() - line.timeMs
                halo?.draw(this, elapsed) {
                    drawHighlights(layout, highlights, completedMask, elapsed, highlightStyle, Color.White)
                }
                drawContent()
                drawHighlights(layout, highlights, completedMask, elapsed, highlightStyle, activeColor)
            }
        }
    )
}

private fun DrawScope.drawHighlights(
    layout: TextLayoutResult,
    highlights: List<HighlightWord>,
    completedMask: Path,
    elapsed: Long,
    highlightStyle: String,
    color: Color,
): Boolean {
    val sweep = highlightStyle == LyricWordHighlightStyles.SWEEP
    completedMask.reset()
    var hasPartial = false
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
                                    drawText(layout, color = color, shadow = Shadow.None)
                                }
                            }
                            hasPartial = true
                        }
                        break
                    }
                }
            }
            else -> {
                clipPath(word.path) {
                    drawText(layout, color = color.copy(alpha = color.alpha * fraction), shadow = Shadow.None)
                }
                hasPartial = true
            }
        }
    }
    if (completedMask.isEmpty) return hasPartial
    clipPath(completedMask) { drawText(layout, color = color, shadow = Shadow.None) }
    return true
}

/** Blur the highlighted glyphs after masking, letting the halo feather beyond word and sweep edges. */
private class WordLyricHalo(layout: TextLayoutResult, glow: Shadow) {
    private val rasterScale = 0.5f
    private val mask = Bitmap.createBitmap(
        ((layout.size.width + 1) / 2).coerceAtLeast(1),
        ((layout.size.height + 1) / 2).coerceAtLeast(1),
        Bitmap.Config.ALPHA_8,
    )
    private val canvas = Canvas(mask.asImageBitmap())
    private val drawScope = CanvasDrawScope()
    private val rasterSize = Size(mask.width.toFloat(), mask.height.toFloat())
    private val upperInk = Path().apply {
        repeat(layout.lineCount) { index ->
            val top = layout.getLineTop(index)
            val baseline = layout.getLineBaseline(index)
            addRect(Rect(0f, top, layout.size.width.toFloat(), top + (baseline - top) * 0.77f))
        }
    }
    private val blur = Paint().apply {
        maskFilter = BlurMaskFilter(glow.blurRadius * rasterScale, BlurMaskFilter.Blur.NORMAL)
    }
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = glow.color.toArgb() }
    private val offset = IntArray(2)
    private val destination = android.graphics.RectF()
    private val shift = glow.offset - Offset(0f, glow.blurRadius * 0.6f)
    private var blurred: Bitmap? = null
    private var lastElapsed: Long? = null

    fun draw(scope: DrawScope, elapsed: Long, drawGlyphs: DrawScope.() -> Boolean) {
        if (lastElapsed != elapsed) {
            lastElapsed = elapsed
            mask.eraseColor(android.graphics.Color.TRANSPARENT)
            var hasInk = false
            drawScope.draw(scope, scope.layoutDirection, canvas, rasterSize) {
                scale(rasterScale, rasterScale, pivot = Offset.Zero) {
                    clipPath(upperInk) { hasInk = drawGlyphs() }
                }
            }
            blurred = if (hasInk) mask.extractAlpha(blur, offset) else null
            blurred?.let { image ->
                val left = offset[0] / rasterScale + shift.x
                val top = offset[1] / rasterScale + shift.y
                destination.set(left, top, left + image.width / rasterScale, top + image.height / rasterScale)
            }
        }
        blurred?.let { image ->
            scope.drawIntoCanvas { it.nativeCanvas.drawBitmap(image, null, destination, tint) }
        }
    }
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
