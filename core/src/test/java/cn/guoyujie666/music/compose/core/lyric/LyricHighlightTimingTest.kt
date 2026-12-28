package cn.guoyujie666.music.compose.core.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricHighlightTimingTest {
    @Test
    fun finalHighlightCompletesOnAFrameBeforeLineSwitchAtVariousRates() {
        val t = LyricHighlightTiming
        val line = 10_000L
        val next = 11_000L
        // Sweep: last word has a nominal duration beyond the next line,
        // including broken source data whose onset is itself after the next line.
        for (rate in listOf(20, 30, 60, 120)) {
            for (phase in 0L until 50L) {
                val lastFrame = generateSequence(phase.toDouble()) { it + 1000.0 / rate }
                    .takeWhile { it < 1000.0 }.last().toLong()
                for (originalStart in listOf(800L, 970L, 1100L)) {
                    val start = t.renderStartBeforeLineBoundary(originalStart, line, next)
                    val sweep = t.sweepDurationBeforeLineBoundary(originalStart, 600, line, next)
                    assertEquals(1f, t.fractionAt(lastFrame, start, sweep), 0f)
                }
            }
        }
        assertEquals(800L, t.renderStartBeforeLineBoundary(800L, line, next))
        assertEquals(950L, t.renderStartBeforeLineBoundary(1100L, line, next))
        assertEquals(800L, t.renderStartBeforeLineBoundary(800L, line, null))
        // Very short rows reserve 1/4 of their duration rather than erasing them.
        assertEquals(15L, t.renderStartBeforeLineBoundary(25, line, line + 20))
    }

    @Test
    fun highlightEndRespectsNextLineBoundaryWithoutMovingOnsets() {
        val t = LyricHighlightTiming
        for (offset in listOf(-2500L, 0L, 1800L)) {
            val lineStart = 10_000 + offset
            val nextStart = 11_000 + offset
            val duration = t.wordDurationBeforeLineBoundary(750, 600, lineStart, nextStart)
            assertEquals(250L, duration)
            assertEquals(0f, t.fractionAt(749, 750, duration), 0f)
            assertEquals(1f, t.fractionAt(1000, 750, duration), 0f)
            assertEquals(1, t.lineIndexAt(linesAt(lineStart, nextStart), nextStart))
            assertEquals(50L, t.fadeDurationBeforeLineBoundary(950, 600, lineStart, nextStart))
        }
        assertEquals(0L, t.wordDurationBeforeLineBoundary(1100, 500, 10000, 11000))
        assertEquals(300L, t.wordDurationBeforeLineBoundary(100, 300, 10000, 11000))
        assertEquals(500L, t.wordDurationBeforeLineBoundary(100, 500, 10000, null))
        assertEquals(0L, t.wordDurationBeforeLineBoundary(100, 0, 10000, 11000))
        assertEquals(500L, t.wordDurationBeforeLineBoundary(200, 500, Long.MIN_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun sungLinesFollowWordModeAndRewindWithThePlayhead() {
        val lines = linesAt(1_000L, 3_000L, 5_000L)
        fun sung(time: Long, enabled: Boolean = true): List<Int> {
            val active = LyricHighlightTiming.lineIndexAt(lines, time)
            return lines.indices.filter { LyricHighlightTiming.isSungLine(it, active, enabled) }
        }
        assertEquals(emptyList<Int>(), sung(0))
        assertEquals(listOf(0), sung(3_000))
        assertEquals(listOf(0, 1), sung(5_000))
        assertEquals(emptyList<Int>(), sung(5_000, enabled = false))
        assertEquals(emptyList<Int>(), sung(2_999))
        assertEquals(false, LyricHighlightTiming.isSungLine(0, -1, true))
    }

    @Test
    fun lineIndexAt_selectsTheLastStartedLineAcrossBoundariesAndGaps() {
        val lines = linesAt(1_000L, 3_000L, 5_000L)

        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, -1L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, 999L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, 1_000L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, 2_999L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, 3_000L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, 4_999L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 5_000L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 10_000L))
    }

    @Test
    fun lineIndexAt_selectsTheLastOfSimultaneousLines() {
        val lines = linesAt(1_000L, 1_000L, 2_000L, 3_000L, 3_000L, 3_000L)

        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, 999L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, 1_000L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, 1_999L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 2_000L))
        assertEquals(5, LyricHighlightTiming.lineIndexAt(lines, 3_000L))
        assertEquals(5, LyricHighlightTiming.lineIndexAt(lines, Long.MAX_VALUE))
    }

    @Test
    fun lineIndexAt_returnsZeroForEmptyAndSingleLineInput() {
        val singleLine = linesAt(1_000L)

        assertEquals(0, LyricHighlightTiming.lineIndexAt(emptyList(), Long.MIN_VALUE))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(emptyList(), 0L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(emptyList(), Long.MAX_VALUE))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(singleLine, 999L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(singleLine, 1_000L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(singleLine, 1_001L))
    }

    @Test
    fun lineIndexAt_recomputesAfterBackwardSeeks() {
        val lines = linesAt(1_000L, 3_000L, 5_000L)

        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 6_000L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, 3_500L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, 1_000L))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, -500L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 5_000L))
    }

    @Test
    fun lineIndexAt_comparesLongExtremesWithoutOverflow() {
        val lines = linesAt(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE, Long.MAX_VALUE)

        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, Long.MIN_VALUE))
        assertEquals(0, LyricHighlightTiming.lineIndexAt(lines, Long.MIN_VALUE + 1L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(lines, -1L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, 0L))
        assertEquals(2, LyricHighlightTiming.lineIndexAt(lines, Long.MAX_VALUE - 1L))
        assertEquals(4, LyricHighlightTiming.lineIndexAt(lines, Long.MAX_VALUE))
    }

    @Test
    fun fractionAt_clampsBeforeStartAndAfterEnd() {
        assertFraction(0f, LyricHighlightTiming.fractionAt(-500L, 100L, 400L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(99L, 100L, 400L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(100L, 100L, 400L))
        assertFraction(0.25f, LyricHighlightTiming.fractionAt(200L, 100L, 400L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(300L, 100L, 400L))
        assertFraction(0.9975f, LyricHighlightTiming.fractionAt(499L, 100L, 400L))
        assertFraction(1f, LyricHighlightTiming.fractionAt(500L, 100L, 400L))
        assertFraction(1f, LyricHighlightTiming.fractionAt(1_000L, 100L, 400L))
    }

    @Test
    fun fractionAt_keepsFinishedWordsHighlightedDuringBlankGaps() {
        assertFraction(1f, LyricHighlightTiming.fractionAt(750L, 0L, 100L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(750L, 1_000L, 200L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(1_000L, 1_000L, 200L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(1_100L, 1_000L, 200L))
    }

    @Test
    fun fractionAt_supportsNegativeRelativeTimes() {
        assertFraction(0f, LyricHighlightTiming.fractionAt(-301L, -300L, 200L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(-300L, -300L, 200L))
        assertFraction(0.25f, LyricHighlightTiming.fractionAt(-250L, -300L, 200L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(-200L, -300L, 200L))
        assertFraction(1f, LyricHighlightTiming.fractionAt(-100L, -300L, 200L))
        assertFraction(1f, LyricHighlightTiming.fractionAt(0L, -300L, 200L))
    }

    @Test
    fun fractionAt_recomputesAfterBackwardSeeks() {
        assertFraction(1f, LyricHighlightTiming.fractionAt(700L, 100L, 400L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(300L, 100L, 400L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(50L, 100L, 400L))
        assertFraction(0.25f, LyricHighlightTiming.fractionAt(200L, 100L, 400L))
        assertFraction(0f, LyricHighlightTiming.fractionAt(100L, 100L, 400L))
    }

    @Test
    fun fractionAt_nonpositiveDurationsCompleteExactlyAtStart() {
        for (durationMs in longArrayOf(0L, -1L, Long.MIN_VALUE)) {
            assertFraction(0f, LyricHighlightTiming.fractionAt(-101L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fractionAt(-100L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fractionAt(-99L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fractionAt(Long.MIN_VALUE, Long.MIN_VALUE, durationMs))
        }
    }

    @Test
    fun fractionAt_usesTheEntireLongWordDuration() {
        assertFraction(0.05f, LyricHighlightTiming.fractionAt(1_250L, 1_000L, 5_000L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(3_500L, 1_000L, 5_000L))
        assertFraction(1f, LyricHighlightTiming.fractionAt(6_000L, 1_000L, 5_000L))
    }

    @Test
    fun fractionAt_handlesElapsedDifferenceOverflow() {
        assertFraction(0f, LyricHighlightTiming.fractionAt(Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE))
        assertFraction(0f, LyricHighlightTiming.fractionAt(Long.MIN_VALUE, Long.MIN_VALUE, Long.MAX_VALUE))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(Long.MIN_VALUE / 2L, Long.MIN_VALUE, Long.MAX_VALUE))
        assertFraction(1f, LyricHighlightTiming.fractionAt(-1L, Long.MIN_VALUE, Long.MAX_VALUE))
        assertFraction(1f, LyricHighlightTiming.fractionAt(0L, Long.MIN_VALUE, Long.MAX_VALUE))
        assertFraction(1f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE, -1L, Long.MAX_VALUE))
        assertFraction(1f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun fractionAt_preservesSmallDifferencesNearLongLimits() {
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(Long.MIN_VALUE + 1L, Long.MIN_VALUE, 2L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE - 1L, Long.MAX_VALUE - 2L, 2L))
        assertFraction(0.25f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE - 50L, Long.MAX_VALUE - 100L, 200L))
        assertFraction(0.5f, LyricHighlightTiming.fractionAt(Long.MAX_VALUE, Long.MAX_VALUE - 100L, 200L))
    }

    @Test
    fun fadeFractionAt_extendsShortPositiveDurationsTo100Ms() {
        for (durationMs in longArrayOf(1L, 50L, 99L)) {
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(99L, 100L, durationMs))
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(100L, 100L, durationMs))
            assertFraction(0.5f, LyricHighlightTiming.fadeFractionAt(150L, 100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(200L, 100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(250L, 100L, durationMs))
        }
    }

    @Test
    fun fadeFractionAt_usesDurationsWithin100To500Ms() {
        for (durationMs in longArrayOf(100L, 300L, 500L)) {
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(100L, 100L, durationMs))
            assertFraction(0.5f, LyricHighlightTiming.fadeFractionAt(100L + durationMs / 2L, 100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(100L + durationMs, 100L, durationMs))
        }
    }

    @Test
    fun fadeFractionAt_capsLongWordFadesAt500Ms() {
        for (durationMs in longArrayOf(501L, 5_000L, Long.MAX_VALUE)) {
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(999L, 1_000L, durationMs))
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(1_000L, 1_000L, durationMs))
            assertFraction(0.5f, LyricHighlightTiming.fadeFractionAt(1_250L, 1_000L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(1_500L, 1_000L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(6_000L, 1_000L, durationMs))
        }
    }

    @Test
    fun fadeFractionAt_nonpositiveDurationsCompleteExactlyAtStart() {
        for (durationMs in longArrayOf(0L, -1L, Long.MIN_VALUE)) {
            assertFraction(0f, LyricHighlightTiming.fadeFractionAt(-101L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(-100L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(-99L, -100L, durationMs))
            assertFraction(1f, LyricHighlightTiming.fadeFractionAt(Long.MIN_VALUE, Long.MIN_VALUE, durationMs))
        }
    }

    @Test
    fun fadeFractionAt_supportsNegativeTimesAndBackwardSeeks() {
        assertFraction(0.5f, LyricHighlightTiming.fadeFractionAt(-100L, -200L, 200L))
        assertFraction(1f, LyricHighlightTiming.fadeFractionAt(0L, -200L, 200L))
        assertFraction(0f, LyricHighlightTiming.fadeFractionAt(-250L, -200L, 200L))
        assertFraction(0f, LyricHighlightTiming.fadeFractionAt(-200L, -200L, 200L))
        assertFraction(0.25f, LyricHighlightTiming.fadeFractionAt(-150L, -200L, 200L))
    }

    @Test
    fun fadeFractionAt_handlesLongLimitsWithoutOverflow() {
        assertFraction(0f, LyricHighlightTiming.fadeFractionAt(Long.MIN_VALUE, Long.MAX_VALUE, 1L))
        assertFraction(0.1f, LyricHighlightTiming.fadeFractionAt(Long.MIN_VALUE + 50L, Long.MIN_VALUE, Long.MAX_VALUE))
        assertFraction(0.1f, LyricHighlightTiming.fadeFractionAt(Long.MAX_VALUE, Long.MAX_VALUE - 50L, Long.MAX_VALUE))
        assertFraction(1f, LyricHighlightTiming.fadeFractionAt(Long.MAX_VALUE, Long.MIN_VALUE, 1L))
    }

    private fun linesAt(vararg timesMs: Long): List<LyricLine> =
        timesMs.mapIndexed { index, timeMs -> LyricLine(timeMs = timeMs, text = "line $index") }

    private fun assertFraction(expected: Float, actual: Float) {
        assertTrue("Expected a finite fraction, was $actual", actual.isFinite())
        assertTrue("Expected a fraction in 0..1, was $actual", actual >= 0f && actual <= 1f)
        assertEquals(expected, actual, 0.000001f)
    }
}
