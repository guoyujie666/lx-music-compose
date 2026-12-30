package cn.guoyujie666.music.compose.core.player

import android.os.PowerManager
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bridges the idle gap before ExoPlayer can hold its own CPU and Wi-Fi locks.
 * The URL resolver needs the network even though there is no active MediaItem.
 * Main thread only; the manager owns the bounded expiry and request handoff.
 */
internal class PlaybackPreparationLock(
    private val createWifiLock: () -> WifiManager.WifiLock? = { null },
    private val createWakeLock: () -> PowerManager.WakeLock?
) {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var requestId: Long? = null
    private val _preparing = MutableStateFlow(false)
    val preparing = _preparing.asStateFlow()

    fun isPreparing(requestId: Long): Boolean = this.requestId == requestId

    fun begin(requestId: Long) {
        this.requestId = requestId
        _preparing.value = true
        try {
            val lock = wakeLock ?: createWakeLock()?.also {
                it.setReferenceCounted(false)
                wakeLock = it
            }
            // Reacquiring a non-reference-counted lock renews the bounded preparation window.
            lock?.acquire(TIMEOUT_MS)
        } finally {
            // Media3 releases both locks in IDLE/ENDED; do not leave script HTTP requests
            // waiting on a suspended Wi-Fi connection until the activity becomes visible.
            val network = wifiLock ?: createWifiLock()?.also {
                it.setReferenceCounted(false)
                wifiLock = it
            }
            if (network?.isHeld == false) network.acquire()
        }
    }

    fun end(requestId: Long) {
        if (this.requestId == requestId) cancel()
    }

    fun cancel() {
        requestId = null
        _preparing.value = false
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } finally {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    companion object {
        const val TIMEOUT_MS = 120_000L
    }
}
