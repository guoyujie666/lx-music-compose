package cn.guoyujie666.music.compose.core.music

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LegacyFallbackSearchWorkerTest {
    @Test fun uninterruptibleCallCannotExtendDeadlineOrQueueNewWork() = runBlocking {
        val inFlight = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val interruptions = AtomicInteger()
        val worker = LegacyFallbackSearchWorker("synthetic")
        try {
            val start = System.nanoTime()
            val slow = async {
                withTimeoutOrNull(500L) {
                    worker.run {
                        inFlight.countDown()
                        try {
                            while (true) {
                                try {
                                    release.await()
                                    break
                                } catch (_: InterruptedException) {
                                    interruptions.incrementAndGet()
                                }
                            }
                            "stale result"
                        } finally {
                            completed.countDown()
                        }
                    }
                }
            }
            assertNull(slow.await())
            assertEquals(0L, inFlight.count)
            assertEquals(1L, completed.count)
            assertTrue("Blocking call must not extend the caller deadline",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 3_000)
            // While the old transport is still physically blocked, every new
            // attempt is rejected rather than placed in an unbounded queue.
            repeat(10) {
                val rejected = runCatching {
                    withTimeout(1_000) { worker.run { fail("Should not execute queued task") } }
                }
                assertTrue(rejected.exceptionOrNull() is RejectedExecutionException)
            }
            release.countDown()
            assertTrue(completed.await(1, TimeUnit.SECONDS))
            val next = withTimeout(2_000L) {
                var result: String? = null
                while (result == null) {
                    try { result = worker.run { "fresh result" } }
                    catch (_: RejectedExecutionException) { delay(10L) }
                }
                result
            }
            assertEquals("fresh result", next)
            assertTrue("Cancellation attempted to interrupt the transport", interruptions.get() > 0)
        } finally {
            release.countDown()
            worker.close()
        }
    }
}
