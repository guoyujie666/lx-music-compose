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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.lyric.LyricLine

/** The phone's fade renderer without a bitmap halo. Only the active line observes ticks in draw. */
@Composable
internal fun WearWordLyricLine(
    line: LyricLine,
    clock: LongState,
    fontSize: WearLyricFontSize,
    dimColor: Color,
    activeColor: Color,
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
            val masks = layout?.let {
                words.map { word ->
                    val start = end
                    end += word.text.length
                    it.getPathForRange(start, end)
                }
            }.orEmpty()
            val completed = Path()
            onDrawWithContent {
                drawContent()
                if (layout == null) return@onDrawWithContent
                val position = clock.longValue
                completed.reset()
                for (i in masks.indices) {
                    val fraction = words[i].wearFadeAt(position, line.timeMs)
                    if (fraction >= 1f) {
                        completed.addPath(masks[i])
                    } else if (fraction > 0f) {
                        clipPath(masks[i]) {
                            drawText(layout, color = activeColor.copy(alpha = activeColor.alpha * fraction), shadow = Shadow.None)
                        }
                    }
                }
                if (!completed.isEmpty) {
                    clipPath(completed) { drawText(layout, color = activeColor, shadow = Shadow.None) }
                }
            }
        },
    )
}
