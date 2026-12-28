package cn.guoyujie666.music.compose.core.player

import android.os.PowerManager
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
    private val preparation = PlaybackPreparationLock { wakeLock }

    @Test
    fun loadingHoldsABoundedLockUntilTheMatchingRequestFinishes() {
        preparation.begin(1L)
        assertTrue(held)
        assertTrue(preparation.preparing.value)
        verify(exactly = 1) { wakeLock.setReferenceCounted(false) }
        verify(exactly = 1) { wakeLock.acquire(120_000L) }
        preparation.end(1L)
        assertFalse(held)
        assertFalse(preparation.preparing.value)
        verify(exactly = 1) { wakeLock.release() }
    }

    @Test
    fun completionOfAnObsoleteRequestCannotReleaseTheNewRequestsLock() {
        preparation.begin(1L)
        preparation.begin(2L)
        preparation.end(1L)
        assertTrue(held)
        assertTrue(preparation.preparing.value)
        verify(exactly = 0) { wakeLock.release() }
        verify(exactly = 2) { wakeLock.acquire(120_000L) }
        verify(exactly = 1) { wakeLock.setReferenceCounted(false) }
        preparation.end(2L)
        assertFalse(held)
    }

    @Test
    fun pauseOrStopCancelsTheLockAndLateCompletionDoesNotReleaseTwice() {
        preparation.begin(3L)
        preparation.cancel()
        preparation.cancel()
        preparation.end(3L)
        assertFalse(held)
        verify(exactly = 1) { wakeLock.release() }
    }

    @Test
    fun SystemTimeoutDoesNotCauseAnUnderLockedRelease() {
        preparation.begin(4L)
        held = false // Android automatically releases acquire(timeout) when it expires.
        preparation.end(4L)
        verify(exactly = 0) { wakeLock.release() }
        preparation.begin(5L)
        assertTrue(held)
        preparation.cancel()
        verify(exactly = 1) { wakeLock.release() }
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
