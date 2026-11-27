package cn.guoyujie666.music.compose.ui.desktoplyric

import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.AppSetting
import kotlin.math.roundToInt

internal data class DesktopLyricStyle(
    val enabled: Boolean,
    val locked: Boolean,
    val widthDp: Int,
    val maxLines: Int,
    val singleLine: Boolean,
    val animate: Boolean,
    val fontSize: Int,
    val opacity: Float,
    val backgroundOpacity: Float,
    val wordHighlight: Boolean,
    val idleColor: String,
    val playingColor: String,
    val shadowColor: String,
    val alignment: String,
    val showTranslation: Boolean
) {
    companion object {
        fun from(settings: AppSetting) = DesktopLyricStyle(
            enabled = settings.desktopLyricEnable,
            locked = settings.desktopLyricIsLock,
            widthDp = settings.desktopLyricWidth.coerceIn(100, 800),
            maxLines = settings.desktopLyricMaxLineNum.coerceIn(1, 15),
            singleLine = settings.desktopLyricIsSingleLine,
            animate = settings.desktopLyricShowToggleAnima,
            fontSize = settings.desktopLyricFontSize.coerceIn(12, 48),
            opacity = settings.desktopLyricOpacity.takeIf(Float::isFinite)?.coerceIn(0.1f, 1f) ?: 1f,
            backgroundOpacity = settings.desktopLyricBackgroundOpacity.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: (189f / 255f),
            wordHighlight = settings.desktopLyricWordHighlight,
            idleColor = settings.desktopLyricUnplayColor,
            playingColor = settings.desktopLyricPlayedColor,
            shadowColor = settings.desktopLyricShadowColor,
            alignment = settings.desktopLyricTextPositionX,
            showTranslation = settings.isShowLyricTranslation
        )
    }
}

internal data class DesktopLyricWordSpan(val from: Int, val to: Int, val startMs: Long, val durationMs: Long)
internal data class DesktopLyricWordLine(val startMs: Long, val spans: List<DesktopLyricWordSpan>) {
    fun progressAt(span: DesktopLyricWordSpan, positionMs: Long): Float =
        LyricHighlightTiming.fractionAt(positionMs - startMs, span.startMs, span.durationMs)
}

internal data class DesktopLyricCaption(
    val text: String,
    val translation: String? = null,
    val playing: Boolean = false,
    val upcoming: List<String> = emptyList(),
    val words: DesktopLyricWordLine? = null
)

internal data class DesktopLyricPresentation(val maxLines: Int, val showTranslation: Boolean, val wordHighlight: Boolean)

internal fun DesktopLyricStyle.presentation() = DesktopLyricPresentation(
    maxLines = if (singleLine) 1 else maxLines,
    showTranslation = !singleLine && showTranslation,
    wordHighlight = wordHighlight
)

internal fun desktopLyricLineIndex(lines: List<LyricLine>, positionMs: Long): Int =
    if (lines.isEmpty() || positionMs < lines.first().timeMs) -1 else LyricHighlightTiming.lineIndexAt(lines, positionMs)

internal fun desktopLyricCaption(
    lines: List<LyricLine>, positionMs: Long, fallback: String, playing: Boolean, showTranslation: Boolean
): DesktopLyricCaption = desktopLyricFrame(lines, desktopLyricLineIndex(lines, positionMs), fallback, playing,
    DesktopLyricPresentation(maxLines = 1, showTranslation = showTranslation, wordHighlight = false))

internal fun desktopLyricFrame(
    lines: List<LyricLine>, index: Int, fallback: String, playing: Boolean, presentation: DesktopLyricPresentation
): DesktopLyricCaption {
    val line = lines.getOrNull(index)
    val text = line?.text?.takeIf(String::isNotBlank)
    val upcoming = if (presentation.maxLines > 1) buildList {
        for (i in index + 1 until lines.size) {
            if (lines[i].timeMs == lines.getOrNull(i + 1)?.timeMs) continue
            val next = lines[i].text.takeIf(String::isNotBlank) ?: continue
            add(next)
            if (size == presentation.maxLines - 1) break
        }
    } else emptyList()
    val wordLine = if (presentation.wordHighlight && text != null) wordRanges(line.timeMs, text, line.words.orEmpty()) else null
    return DesktopLyricCaption(text ?: fallback,
        if (text != null && presentation.showTranslation) line.translation?.takeIf(String::isNotBlank) else null,
        playing && text != null, upcoming, wordLine)
}

private fun wordRanges(startMs: Long, text: String, words: List<LyricWord>): DesktopLyricWordLine? {
    var cursor = 0
    val spans = buildList {
        for (word in words) {
            if (word.text.isBlank()) continue
            // Match in order so differences in formatting, repeated words and surrogate pairs keep valid ranges.
            val from = text.indexOf(word.text, cursor)
            if (from < 0) return null
            cursor = from + word.text.length
            add(DesktopLyricWordSpan(from, cursor, word.startTime, word.duration))
        }
    }
    return spans.takeIf { it.isNotEmpty() }?.let { DesktopLyricWordLine(startMs, it) }
}

internal data class DesktopLyricPlacement(val width: Int, val x: Int, val y: Int)

internal fun desktopLyricPlacement(
    widthDp: Int, xPx: Int, yPx: Int, overlayHeight: Int, areaWidth: Int, areaHeight: Int, density: Float
): DesktopLyricPlacement {
    val width = (widthDp * density).roundToInt().coerceIn(1, areaWidth.coerceAtLeast(1))
    return DesktopLyricPlacement(width, xPx.coerceIn(0, (areaWidth - width).coerceAtLeast(0)),
        yPx.coerceIn(0, (areaHeight - overlayHeight.coerceAtLeast(1)).coerceAtLeast(0)))
}

internal fun desktopLyricWindowAlpha(opacity: Float, locked: Boolean, maximumObscuringOpacity: Float): Float =
    if (locked) minOf(opacity, maximumObscuringOpacity) else opacity
