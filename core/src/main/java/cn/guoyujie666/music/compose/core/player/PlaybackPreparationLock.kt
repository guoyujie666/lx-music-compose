package cn.guoyujie666.music.compose.core.player

import android.os.PowerManager

/** Bridges the idle gap before ExoPlayer can hold its own playback wake lock. Main thread only. */
internal class PlaybackPreparationLock(
    private val createWakeLock: () -> PowerManager.WakeLock?
) {
    private var wakeLock: PowerManager.WakeLock? = null
    private var requestId: Long? = null

    fun begin(requestId: Long) {
        this.requestId = requestId
        val lock = wakeLock ?: createWakeLock()?.also {
            it.setReferenceCounted(false)
            wakeLock = it
        }
        // Reacquiring a non-reference-counted lock renews the bounded preparation window.
        lock?.acquire(TIMEOUT_MS)
    }

    fun end(requestId: Long) {
        if (this.requestId == requestId) cancel()
    }

    fun cancel() {
        requestId = null
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    companion object {
        const val TIMEOUT_MS = 120_000L
    }
}
