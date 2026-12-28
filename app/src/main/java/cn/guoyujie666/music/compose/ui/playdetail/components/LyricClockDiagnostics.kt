package cn.guoyujie666.music.compose.ui.playdetail.components

internal const val LYRIC_CLOCK_TAG = "LxLyricClock"

/** One aggregate every five seconds, instantiated only for opt-in debug logs. */
internal class LyricClockDiagnostics {
    private var periodStart = 0L
    private var previousFrame: Long? = null
    private var lastRaw: Long? = null
    private var lastChange: Long? = null
    private var samples = 0
    private var changes = 0
    private var frames = 0
    private var maxFrameGapMs = 0L
    private var maxRawGapMs = 0L

    fun record(frameNanos: Long, speed: Float, sample: Long?, displayed: Long): String? {
        val previous = previousFrame
        if (previous == null) periodStart = frameNanos
        previousFrame = frameNanos
        frames++
        if (previous != null) maxFrameGapMs = maxOf(maxFrameGapMs, (frameNanos - previous) / 1_000_000L)
        if (sample != null) {
            samples++
            if (sample != lastRaw) {
                lastChange?.let { maxRawGapMs = maxOf(maxRawGapMs, (frameNanos - it) / 1_000_000L) }
                lastChange = frameNanos
                lastRaw = sample
                changes++
            }
        }
        if (frameNanos - periodStart < 5_000_000_000L) return null
        lastChange?.let { maxRawGapMs = maxOf(maxRawGapMs, (frameNanos - it) / 1_000_000L) }
        val report = "speed=$speed frames=$frames samples=$samples changed=$changes " +
            "maxFrameGapMs=$maxFrameGapMs maxRawGapMs=$maxRawGapMs rawMs=$lastRaw displayedMs=$displayed"
        periodStart = frameNanos
        samples = 0
        changes = 0
        frames = 0
        maxFrameGapMs = 0L
        maxRawGapMs = 0L
        return report
    }
}
