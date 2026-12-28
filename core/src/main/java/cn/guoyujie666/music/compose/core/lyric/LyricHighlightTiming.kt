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
     * A word ending exactly at the next row has no final *visible* active-row
     * frame: lineIndexAt() switches on equality. Reserve up to one 20 Hz display
     * interval before that boundary, shrinking the reserve for very short rows.
     * This is render-only: the true lyric row boundaries are unchanged.
     */
    private fun renderDeadline(lineStartMs: Long, nextLineStartMs: Long?): Long? {
        if (nextLineStartMs == null) return null
        val available = subtractSaturating(nextLineStartMs, lineStartMs).coerceAtLeast(0L)
        return available - minOf(50L, available / 4L)
    }

    /** For an impossible onset at/after its row's rendering deadline, finish there. */
    fun renderStartBeforeLineBoundary(wordStartMs: Long, lineStartMs: Long, nextLineStartMs: Long?): Long =
        renderDeadline(lineStartMs, nextLineStartMs)?.let { minOf(wordStartMs, it) } ?: wordStartMs

    /**
     * Preserve the original word onset and duration unless a final visible
     * fully-highlighted frame would otherwise be lost to the next row.
     */
    fun sweepDurationBeforeLineBoundary(
        wordStartMs: Long, durationMs: Long, lineStartMs: Long, nextLineStartMs: Long?,
    ): Long {
        if (durationMs <= 0) return durationMs
        val deadline = renderDeadline(lineStartMs, nextLineStartMs) ?: return durationMs
        val onset = minOf(wordStartMs, deadline)
        val available = subtractSaturating(deadline, onset).coerceAtLeast(0L)
        return minOf(durationMs, available)
    }

    /** Original duration clamp used by the fade style and translation timing. */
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
