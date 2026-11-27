package cn.guoyujie666.music.compose.core.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

const val MAX_SLEEP_TIMER_MINUTES = 1440

fun parseSleepTimerMinutes(input: String): Int? = input.trim()
    .takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }
    ?.toIntOrNull()
    ?.takeIf { it in 1..MAX_SLEEP_TIMER_MINUTES }

sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data class CountingDown(val remainingSeconds: Long) : SleepTimerState
    data object WaitingForTrack : SleepTimerState

    val isActive: Boolean get() = this != Off
}

data class SleepTimerPreferences(val minutes: Int? = null, val finishCurrentTrack: Boolean = false)

/** Lives in the player scope. All entry points and callbacks are serialized on the player thread. */
internal class SleepTimer(
    private val scope: CoroutineScope,
    private val elapsedRealtime: () -> Long,
    private val playingRequest: () -> Long?,
    private val stopPlayback: () -> Unit,
) {
    private data class Countdown(val deadlineMs: Long, val finishCurrentTrack: Boolean)

    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()
    private var countdown: Countdown? = null
    private var ticker: Job? = null
    private var waitingRequestId: Long? = null

    fun start(minutes: Int, finishCurrentTrack: Boolean): Boolean {
        if (minutes !in 1..MAX_SLEEP_TIMER_MINUTES) return false
        ticker?.cancel()
        waitingRequestId = null
        val durationMs = minutes * 60_000L
        val timer = Countdown(elapsedRealtime() + durationMs, finishCurrentTrack)
        countdown = timer
        _state.value = SleepTimerState.CountingDown(durationMs / 1000L)
        ticker = scope.launch {
            while (countdown === timer) {
                val remainingMs = timer.deadlineMs - elapsedRealtime()
                if (remainingMs <= 0L) {
                    countdown = null
                    ticker = null
                    val requestId = if (timer.finishCurrentTrack) playingRequest() else null
                    if (requestId == null) {
                        _state.value = SleepTimerState.Off
                        stopPlayback()
                    } else {
                        waitingRequestId = requestId
                        _state.value = SleepTimerState.WaitingForTrack
                    }
                    return@launch
                }
                _state.value = SleepTimerState.CountingDown((remainingMs + 999L) / 1000L)
                // Recompute from the monotonic deadline after scheduling delays or device sleep.
                delay((remainingMs - 1L) % 1000L + 1L)
            }
        }
        return true
    }

    fun cancel() {
        countdown = null
        ticker?.cancel()
        ticker = null
        waitingRequestId = null
        _state.value = SleepTimerState.Off
    }

    /** A user pause or track change supersedes only a deferred stop, not a running countdown. */
    fun onPlaybackInterrupted() {
        if (waitingRequestId != null) cancel()
    }

    /** Run before auto-next/repeat; a player callback can reach the deadline before the ticker. */
    fun shouldStopAtTrackEnd(requestId: Long): Boolean {
        if (waitingRequestId != requestId && countdown?.let { elapsedRealtime() >= it.deadlineMs } != true) {
            return false
        }
        cancel()
        return true
    }
}
