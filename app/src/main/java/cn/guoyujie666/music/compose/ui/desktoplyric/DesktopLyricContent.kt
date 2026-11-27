package cn.guoyujie666.music.compose.ui.desktoplyric

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

/** A WindowManager overlay does not need a Compose lifecycle or an activity to draw text. */
internal class DesktopLyricContent(context: Context, private val frameChanged: (Boolean) -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val primary = TextView(context)
    private val translation = TextView(context)
    private val upcoming = mutableListOf<TextView>()
    private var wordColors = emptyList<WordColor>()
    private var positionMs = 0L
    private val panel = GradientDrawable().apply { cornerRadius = dp(8).toFloat() }
    private var lastStyle: DesktopLyricStyle? = null
    private var lastCaption: DesktopLyricCaption? = null
    private val visibleArea = Rect()

    init {
        orientation = VERTICAL
        minimumHeight = dp(42)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = panel
        addView(primary, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(translation, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        translation.visibility = View.GONE
    }

    fun render(caption: DesktopLyricCaption, style: DesktopLyricStyle) {
        val old = lastCaption
        if (old == caption && lastStyle == style) return
        val changedText = old != null && old.text != caption.text
        val color = if (caption.playing) parseColor(style.playingColor, 0xFF4CAF50.toInt())
            else parseColor(style.idleColor, Color.WHITE)
        val shadow = parseColor(style.shadowColor, Color.BLACK)
        val idleColor = parseColor(style.idleColor, Color.WHITE)
        val highlight = parseColor(style.playingColor, 0xFF4CAF50.toInt())
        if (lastStyle?.backgroundOpacity != style.backgroundOpacity) {
            panel.setColor(ColorUtils.setAlphaComponent(0xFF161616.toInt(), (style.backgroundOpacity * 255).roundToInt()))
        }
        val alignment = when (style.alignment) {
            "left" -> Gravity.LEFT
            "right" -> Gravity.RIGHT
            else -> Gravity.CENTER_HORIZONTAL
        }
        val marquee = style.singleLine && caption.playing
        primary.apply {
            if (lastStyle?.singleLine != style.singleLine) setSingleLine(style.singleLine)
            maxLines = if (style.singleLine) 1 else style.maxLines
            ellipsize = if (marquee) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
            marqueeRepeatLimit = -1
            isSelected = marquee
            gravity = alignment
            textSize = style.fontSize.toFloat()
            setTypeface(Typeface.DEFAULT, if (caption.playing) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(color)
            setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), shadow)
            val words = caption.words.takeIf { style.wordHighlight }
            if (old?.text != caption.text || old?.words != words || lastStyle?.wordHighlight != style.wordHighlight ||
                lastStyle?.idleColor != style.idleColor || lastStyle?.playingColor != style.playingColor
            ) {
                if (words == null) {
                    wordColors = emptyList()
                    text = caption.text
                } else {
                    val timedText = SpannableString(caption.text)
                    // The default text paint is the unplayed color; only spans update on position ticks.
                    wordColors = words.spans.map { span ->
                        WordColor(span, idleColor, highlight).also {
                            timedText.setSpan(it, span.from, span.to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                    setText(timedText, TextView.BufferType.SPANNABLE)
                }
            }
            if (words != null) setTextColor(idleColor)
        }
        val translated = caption.translation
        if (style.singleLine || translated == null) translation.visibility = View.GONE
        else translation.apply {
            visibility = View.VISIBLE
            gravity = alignment
            textSize = style.fontSize * 0.75f
            maxLines = style.maxLines
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(color)
            setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), shadow)
            if (text != translated) text = translated
        }
        updateUpcoming(if (style.singleLine) emptyList() else caption.upcoming, style, alignment, idleColor, shadow)
        primary.animate().cancel()
        if (changedText && style.animate && caption.playing) {
            primary.alpha = 0.65f
            primary.translationY = dp(3).toFloat()
            primary.animate().alpha(1f).translationY(0f).setDuration(160).start()
        } else {
            primary.alpha = 1f
            primary.translationY = 0f
        }
        lastCaption = caption
        lastStyle = style
        setPlaybackPosition(positionMs)
    }

    private fun updateUpcoming(lines: List<String>, style: DesktopLyricStyle, alignment: Int, color: Int, shadow: Int) {
        lines.forEachIndexed { index, line ->
            val row = upcoming.getOrNull(index) ?: TextView(context).also {
                it.setSingleLine(true)
                it.ellipsize = TextUtils.TruncateAt.END
                upcoming.add(it)
                addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
            row.visibility = View.VISIBLE
            row.gravity = alignment
            row.textSize = style.fontSize * 0.87f
            row.setTextColor(ColorUtils.setAlphaComponent(color, (Color.alpha(color) * 0.75).roundToInt()))
            row.setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), shadow)
            if (row.text != line) row.text = line
        }
        for (index in lines.size until upcoming.size) upcoming[index].visibility = View.GONE
    }

    fun setPlaybackPosition(position: Long) {
        positionMs = position
        val line = lastCaption?.words ?: return
        var changed = false
        for (span in wordColors) {
            val color = ColorUtils.blendARGB(span.idle, span.highlight, line.progressAt(span.timing, position))
            if (color != span.color) {
                span.color = color
                changed = true
            }
        }
        if (changed) primary.invalidate()
    }

    private class WordColor(val timing: DesktopLyricWordSpan, val idle: Int, val highlight: Int) :
        CharacterStyle(), UpdateAppearance {
        var color = idle
        override fun updateDrawState(paint: TextPaint) { paint.color = color }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (isAttachedToWindow && windowVisibility == View.VISIBLE && isShown && getLocalVisibleRect(visibleArea)) {
            frameChanged(true)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE && isAttachedToWindow) frameChanged(false)
    }

    private fun dp(value: Int): Int = (value * density).roundToInt()

    private fun parseColor(value: String, fallback: Int): Int =
        runCatching { Color.parseColor(value) }.getOrDefault(fallback)
}
