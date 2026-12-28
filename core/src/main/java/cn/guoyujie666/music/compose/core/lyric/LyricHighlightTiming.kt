package cn.guoyujie666.music.compose.core.lyric

/** Stateless timing calculations for lyric drawing, without per-call allocations. */
object LyricHighlightTiming {
    /** Only completed lines stay lit in word mode. The current line draws its own word progress. */
    fun isSungLine(index: Int, activeIndex: Int, wordHighlight: Boolean): Boolean =
        wordHighlight && index in 0 until activeIndex

    /**
     * Returns the last line at or before [timeMs] from lines sorted by timeMs.
     * Empty input and times before the first line return 0, matching the lyric UI.
     */
    fun lineIndexAt(lines: List<LyricLine>, timeMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val middle = low + (high - low) / 2
            if (lines[middle].timeMs <= timeMs) {
                low = middle + 1
            } else {
                high = middle
            }
        }
        return if (low == 0) 0 else low - 1
    }

    /**
     * Returns progress through a word; both times may be negative and relative to a line.
     * Nonpositive durations complete immediately at [startMs].
     */
    fun fractionAt(elapsedMs: Long, startMs: Long, durationMs: Long): Float {
        if (elapsedMs < startMs) return 0f
        if (durationMs <= 0L) return 1f

        val passedMs = elapsedMs - startMs
        // A negative difference here overflowed and exceeds every positive Long duration.
        if (passedMs < 0L || passedMs >= durationMs) return 1f
        return passedMs.toFloat() / durationMs.toFloat()
    }

    /**
     * Keep each word's original onset, but cap its highlight end at the next
     * main lyric row. Otherwise a long final word can never finish highlighting
     * before lineIndexAt() selects the next row.
     */
    fun wordDurationBeforeLineBoundary(
        wordStartMs: Long, durationMs: Long, lineStartMs: Long, nextLineStartMs: Long?,
    ): Long {
        if (nextLineStartMs == null || durationMs <= 0) return durationMs
        val relativeBoundary = subtractSaturating(nextLineStartMs, lineStartMs)
        val available = subtractSaturating(relativeBoundary, wordStartMs).coerceAtLeast(0L)
        return minOf(durationMs, available)
    }

    fun fadeDurationBeforeLineBoundary(
        wordStartMs: Long, durationMs: Long, lineStartMs: Long, nextLineStartMs: Long?,
    ): Long = wordDurationBeforeLineBoundary(
        wordStartMs, if (durationMs > 0L) durationMs.coerceIn(100L, 500L) else durationMs,
        lineStartMs, nextLineStartMs,
    )

    private fun subtractSaturating(a: Long, b: Long): Long {
        val result = a - b
        if (((a xor b) and (a xor result)) < 0L) return if (a < 0L) Long.MIN_VALUE else Long.MAX_VALUE
        return result
    }

    /** Fades a whole word over 100..500 ms, or immediately for a nonpositive duration. */
    fun fadeFractionAt(elapsedMs: Long, startMs: Long, durationMs: Long): Float {
        val fadeDurationMs = if (durationMs > 0L) durationMs.coerceIn(100L, 500L) else durationMs
        return fractionAt(elapsedMs, startMs, fadeDurationMs)
    }
}
