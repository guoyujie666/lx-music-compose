package cn.guoyujie666.music.compose.core.player

import android.os.PowerManager
import android.net.wifi.WifiManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreparationLockTest {
    private var held = false
    private val wakeLock = mockk<PowerManager.WakeLock>(relaxed = true).also { lock ->
        every { lock.isHeld } answers { held }
        every { lock.acquire(any<Long>()) } answers { held = true }
        every { lock.release() } answers { held = false }
    }
    private var wifiHeld = false
    private val wifiLock = mockk<WifiManager.WifiLock>(relaxed = true).also { lock ->
        every { lock.isHeld } answers { wifiHeld }
        every { lock.acquire() } answers { wifiHeld = true }
        every { lock.release() } answers { wifiHeld = false }
    }
    private val preparation = PlaybackPreparationLock(createWifiLock = { wifiLock }) { wakeLock }

    @Test
    fun loadingHoldsABoundedLockUntilTheMatchingRequestFinishes() {
        preparation.begin(1L)
        assertTrue(held)
        assertTrue(wifiHeld)
        assertTrue(preparation.preparing.value)
        verify(exactly = 1) { wakeLock.setReferenceCounted(false) }
        verify(exactly = 1) { wifiLock.setReferenceCounted(false) }
        verify(exactly = 1) { wifiLock.acquire() }
        verify(exactly = 1) { wakeLock.acquire(120_000L) }
        preparation.end(1L)
        assertFalse(held)
        assertFalse(wifiHeld)
        assertFalse(preparation.preparing.value)
        verify(exactly = 1) { wakeLock.release() }
        verify(exactly = 1) { wifiLock.release() }
    }

    @Test
    fun completionOfAnObsoleteRequestCannotReleaseTheNewRequestsLock() {
        preparation.begin(1L)
        preparation.begin(2L)
        preparation.end(1L)
        assertTrue(held)
        assertTrue(wifiHeld)
        assertTrue(preparation.preparing.value)
        verify(exactly = 0) { wakeLock.release() }
        assertTrue(wifiHeld)
        verify(exactly = 0) { wifiLock.release() }
        verify(exactly = 2) { wakeLock.acquire(120_000L) }
        verify(exactly = 1) { wakeLock.setReferenceCounted(false) }
        verify(exactly = 1) { wifiLock.setReferenceCounted(false) }
        verify(exactly = 1) { wifiLock.acquire() }
        preparation.end(2L)
        assertFalse(held)
        assertFalse(wifiHeld)
    }

    @Test
    fun pauseOrStopCancelsTheLockAndLateCompletionDoesNotReleaseTwice() {
        preparation.begin(3L)
        preparation.cancel()
        preparation.cancel()
        preparation.end(3L)
        assertFalse(held)
        assertFalse(wifiHeld)
        verify(exactly = 1) { wakeLock.release() }
        verify(exactly = 1) { wifiLock.release() }
    }

    @Test
    fun SystemTimeoutDoesNotCauseAnUnderLockedRelease() {
        preparation.begin(4L)
        held = false // Android automatically releases acquire(timeout) when it expires.
        preparation.end(4L)
        verify(exactly = 0) { wakeLock.release() }
        assertFalse(wifiHeld)
        preparation.begin(5L)
        assertTrue(held)
        preparation.cancel()
        verify(exactly = 1) { wakeLock.release() }
        verify(exactly = 2) { wifiLock.release() }
        assertFalse(wifiHeld)
    }

    @Test
    fun unavailableWifiDoesNotPreventCpuLockCleanup() {
        every { wifiLock.acquire() } throws SecurityException("Unavailable")
        runCatching { preparation.begin(6L) }
        assertTrue(held)
        preparation.end(6L)
        assertFalse(held)
        assertFalse(preparation.preparing.value)
    }

    @Test
    fun unavailableCpuDoesNotPreventNetworkLockCleanup() {
        every { wakeLock.acquire(any<Long>()) } throws SecurityException("Unavailable")
        runCatching { preparation.begin(7L) }
        assertTrue(wifiHeld)
        preparation.cancel()
        assertFalse(wifiHeld)
        assertFalse(preparation.preparing.value)
    }

    @Test
    fun missingPowerServiceDoesNotBlockPlaybackOrCleanup() {
        val unavailable = PlaybackPreparationLock { null }
        unavailable.begin(1L)
        assertTrue(unavailable.preparing.value)
        unavailable.end(0L)
        assertTrue(unavailable.preparing.value)
        unavailable.end(1L)
        unavailable.cancel()
        assertFalse(unavailable.preparing.value)
    }
}
