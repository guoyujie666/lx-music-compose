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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import kotlin.math.PI
import kotlin.math.sin

private data class CharTiming(
    val startOffset: Int,
    val endOffset: Int,
    val startMs: Float,
    val durationMs: Float,
)

private data class CharGlyphMask(
    val path: Path,
    val bounds: Rect,
    val startMs: Float,
    val durationMs: Float,
)

private fun charVisualWeight(c: Char): Float = when {
    c.isWhitespace() -> 0.42f
    c.code in 0x4E00..0x9FFF || c.code in 0x3040..0x30FF || c.code in 0xAC00..0xD7AF -> 1.55f
    c.isLetterOrDigit() -> 1.0f
    else -> 0.55f
}

/**
 * Builds per-character (per-letter / per-Hanzi) timing slices from either explicit word timestamps
 * (TTML / YRC / QRC / Enhanced LRC) or proportional line-duration synthesis for standard timed LRC.
 */
private fun buildCharTimings(line: LyricLine, nextLineTimeMs: Long?): Pair<String, List<CharTiming>> {
    val words = line.words
    if (!words.isNullOrEmpty()) {
        val text = words.joinToString("") { it.text }.ifEmpty { line.text }
        val slices = ArrayList<CharTiming>(text.length)
        var cursor = 0
        for (word in words) {
            val wText = word.text
            val wLen = wText.length
            if (wLen == 0) continue
            val wordStart = word.startTime.toFloat()
            val wordDur = word.duration.coerceAtLeast(60L).toFloat()
            var totalWeight = 0f
            for (k in 0 until wLen) totalWeight += charVisualWeight(wText[k])
            if (totalWeight <= 0f) totalWeight = wLen.toFloat()
            var acc = 0f
            var k = 0
            while (k < wLen) {
                val charCount = if (Character.isHighSurrogate(wText[k]) && k + 1 < wLen) 2 else 1
                val weight = charVisualWeight(wText[k])
                val cStart = wordStart + (acc / totalWeight) * wordDur
                val cDur = ((weight / totalWeight) * wordDur).coerceAtLeast(45f)
                if (!wText[k].isWhitespace()) {
                    slices.add(CharTiming(cursor + k, cursor + k + charCount, cStart, cDur))
                }
                acc += weight
                k += charCount
            }
            cursor += wLen
        }
        return text to slices
    }

    val text = line.text
    if (text.isBlank()) return text to emptyList()
    val rawLineDur = nextLineTimeMs?.let { it - line.timeMs } ?: 4_000L
    val activeSpan = (rawLineDur.coerceIn(900L, 11_000L) * 0.88f)
    var totalWeight = 0f
    for (c in text) totalWeight += charVisualWeight(c)
    if (totalWeight <= 0f) return text to emptyList()

    val slices = ArrayList<CharTiming>(text.length)
    var acc = 0f
    var i = 0
    while (i < text.length) {
        val charCount = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) 2 else 1
        val weight = charVisualWeight(text[i])
        val cStart = (acc / totalWeight) * activeSpan
        val cDur = ((weight / totalWeight) * activeSpan).coerceAtLeast(55f)
        if (!text[i].isWhitespace()) {
            slices.add(CharTiming(i, i + charCount, cStart, cDur))
        }
        acc += weight
        i += charCount
    }
    return text to slices
}

/**
 * Flicker-free, ghosting-free character-by-character (逐字母 / 逐汉字) lyric renderer.
 * Draws the base Text as transparent for exact layout/accessibility, then renders upcoming, active,
 * settling, and completed glyphs in one allocation-free pass with zero offscreen blur/shadow boxes.
 */
@Composable
internal fun WearWordLyricLine(
    line: LyricLine,
    nextLineTimeMs: Long?,
    clock: LongState,
    fontSize: WearLyricFontSize,
    dimColor: Color,
    activeColor: Color,
    style: String,
) {
    val (text, timings) = remember(line, nextLineTimeMs) { buildCharTimings(line, nextLineTimeMs) }
    var textLayout by remember(text, fontSize) { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = text,
        fontSize = fontSize.mainSp.sp,
        lineHeight = (fontSize.mainSp + 5f).sp,
        fontWeight = FontWeight.Bold,
        color = Color.Transparent,
        textAlign = TextAlign.Center,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth().drawWithCache {
            val layout = textLayout
            val sweep = style == LyricWordHighlightStyles.SWEEP
            val maxBouncePx = 2.2.dp.toPx()
            val settleBouncePx = 0.55.dp.toPx()
            val settleTailMs = 240f
            // Per-character luminance hierarchy:
            // - upcoming glyphs stay gently recessed
            // - completed glyphs glow warmly in activeColor
            // - the currently active singing character brightens crisply above both, then settles smoothly
            val upcomingColor = dimColor.copy(alpha = (dimColor.alpha * 0.78f).coerceIn(0.38f, 0.62f))
            val sungColor = lerp(activeColor, Color.White, 0.08f).copy(alpha = 0.86f)

            val masks: List<CharGlyphMask> = layout?.let { result ->
                val maxLen = result.layoutInput.text.length
                timings.mapNotNull { slice ->
                    val from = slice.startOffset.coerceIn(0, maxLen)
                    val to = slice.endOffset.coerceIn(from, maxLen)
                    if (from >= to) return@mapNotNull null
                    val path = result.getPathForRange(from, to)
                    val bounds = path.getBounds()
                    if (bounds.width <= 0f || bounds.height <= 0f) return@mapNotNull null
                    CharGlyphMask(path, bounds, slice.startMs, slice.durationMs)
                }
            }.orEmpty()

            val upcoming = Path()
            val completed = Path()
            onDrawWithContent {
                if (layout == null) return@onDrawWithContent
                if (masks.isEmpty()) {
                    drawText(layout, color = sungColor)
                    return@onDrawWithContent
                }
                val relMs = (clock.longValue - line.timeMs).toFloat()
                if (relMs < -40f) {
                    drawText(layout, color = upcomingColor)
                    return@onDrawWithContent
                }

                upcoming.reset()
                completed.reset()
                for (i in masks.indices) {
                    val glyph = masks[i]
                    val progress = ((relMs - glyph.startMs) / glyph.durationMs).coerceIn(0f, 1f)
                    if (progress <= 0f) {
                        upcoming.addPath(glyph.path)
                        continue
                    }

                    if (progress >= 1f) {
                        val overMs = relMs - (glyph.startMs + glyph.durationMs)
                        if (overMs >= settleTailMs) {
                            completed.addPath(glyph.path)
                        } else {
                            // Soft cushioned settle from bright active peak back to completed luminance
                            val t = 1f - (overMs / settleTailMs).coerceIn(0f, 1f)
                            val ease = t * t
                            val settleTint = lerp(sungColor, Color.White, 0.34f * ease)
                            val cx = glyph.bounds.center.x
                            val cy = glyph.bounds.center.y
                            translate(top = -ease * settleBouncePx) {
                                scale(scale = 1f + ease * 0.026f, pivot = Offset(cx, cy)) {
                                    clipPath(glyph.path) {
                                        drawText(layout, color = settleTint)
                                    }
                                }
                            }
                        }
                        continue
                    }

                    // Active singing character: visibly brighter than surrounding sung/unsung glyphs
                    // with a subtle luminous halo and buoyant lift (zero offscreen blur box).
                    val wave = sin(progress * PI).toFloat()
                    val liftY = -wave * maxBouncePx
                    val popScale = 1f + wave * 0.072f
                    val brightnessBoost = (0.48f + 0.38f * wave).coerceIn(0f, 0.86f)
                    val activeTint = lerp(activeColor, Color.White, brightnessBoost)
                    val haloAlpha = 0.20f * wave
                    val cx = glyph.bounds.center.x
                    val cy = glyph.bounds.center.y

                    translate(top = liftY) {
                        scale(scale = popScale, pivot = Offset(cx, cy)) {
                            if (haloAlpha > 0.01f) {
                                scale(scale = 1.035f, pivot = Offset(cx, cy)) {
                                    clipPath(glyph.path) {
                                        drawText(layout, color = Color.White.copy(alpha = haloAlpha))
                                    }
                                }
                            }
                            clipPath(glyph.path) {
                                if (sweep) {
                                    val sweepRight = glyph.bounds.left + glyph.bounds.width * progress
                                    clipRect(
                                        left = glyph.bounds.left - 2f,
                                        top = glyph.bounds.top - 4f,
                                        right = sweepRight,
                                        bottom = glyph.bounds.bottom + 4f,
                                    ) {
                                        drawText(layout, color = activeTint)
                                    }
                                    clipRect(
                                        left = sweepRight,
                                        top = glyph.bounds.top - 4f,
                                        right = glyph.bounds.right + 2f,
                                        bottom = glyph.bounds.bottom + 4f,
                                    ) {
                                        drawText(layout, color = upcomingColor)
                                    }
                                } else {
                                    drawText(layout, color = lerp(upcomingColor, activeTint, progress))
                                }
                            }
                        }
                    }
                }

                if (!upcoming.isEmpty) {
                    clipPath(upcoming) {
                        drawText(layout, color = upcomingColor)
                    }
                }
                if (!completed.isEmpty) {
                    clipPath(completed) {
                        drawText(layout, color = sungColor)
                    }
                }
            }
        },
    )
}
