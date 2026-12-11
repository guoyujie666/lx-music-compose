package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.os.SystemClock
import cn.guoyujie666.music.compose.core.player.SleepTimer
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class WearSleepTimerController(
    context: Context,
    scope: CoroutineScope,
    playingTrackToken: () -> Long?,
    onStopPlayback: () -> Unit,
) {
    private val prefs = context.getSharedPreferences("wear_sleep_timer", Context.MODE_PRIVATE)
    private val engine = SleepTimer(
        scope = scope,
        elapsedRealtime = SystemClock::elapsedRealtime,
        playingRequest = playingTrackToken,
        stopPlayback = onStopPlayback,
    )

    val state: StateFlow<SleepTimerState> = engine.state

    private val _lastMinutes = MutableStateFlow(prefs.getInt(KEY_MINUTES, 30).coerceIn(1, 240))
    val lastMinutes: StateFlow<Int> = _lastMinutes.asStateFlow()

    private val _finishCurrentTrack = MutableStateFlow(prefs.getBoolean(KEY_FINISH_TRACK, false))
    val finishCurrentTrack: StateFlow<Boolean> = _finishCurrentTrack.asStateFlow()

    fun start(minutes: Int, finishTrack: Boolean): Boolean {
        val started = engine.start(minutes, finishTrack)
        if (started) {
            _lastMinutes.value = minutes
            _finishCurrentTrack.value = finishTrack
            prefs.edit()
                .putInt(KEY_MINUTES, minutes)
                .putBoolean(KEY_FINISH_TRACK, finishTrack)
                .apply()
        }
        return started
    }

    fun cancel() = engine.cancel()

    fun onPlaybackInterrupted() = engine.onPlaybackInterrupted()

    fun shouldStopAtTrackEnd(trackToken: Long): Boolean = engine.shouldStopAtTrackEnd(trackToken)

    companion object {
        private const val KEY_MINUTES = "last_minutes"
        private const val KEY_FINISH_TRACK = "finish_track"
    }
}

internal fun formatSleepRemaining(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, mins, secs)
    else "%02d:%02d".format(mins, secs)
}
