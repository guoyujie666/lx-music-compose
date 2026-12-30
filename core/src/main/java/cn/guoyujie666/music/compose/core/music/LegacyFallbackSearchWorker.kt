package cn.guoyujie666.music.compose.core.music

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Isolate a legacy blocking metadata transport from the playback coroutine.
 *
 * HttpURLConnection and DNS may ignore thread interruption. Awaiting a child
 * running such a call would extend the caller's timeout until the child ends.
 * Instead, a cancelled continuation returns immediately and tries to interrupt
 * the old call. There is exactly one worker per known legacy source, with no
 * backlog: if a previous request is still stuck, another fails immediately.
 * A late result can never update the cancelled continuation or playback state.
 */
internal class LegacyFallbackSearchWorker(name: String) : AutoCloseable {
    private val executor = ThreadPoolExecutor(
        1, 1, 30L, TimeUnit.SECONDS, SynchronousQueue<Runnable>(),
        { task -> Thread(task, "lx-fallback-$name").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    suspend fun <T> run(block: suspend () -> T): T = suspendCancellableCoroutine { continuation ->
        val request = FutureTask<Unit> {
            val result = runCatching { runBlocking { block() } }
            continuation.resumeWith(result)
        }
        continuation.invokeOnCancellation { request.cancel(true) }
        try {
            executor.execute(request)
        } catch (e: RejectedExecutionException) {
            continuation.resumeWith(Result.failure(e))
        }
    }

    override fun close() {
        executor.shutdownNow()
    }
}

// Fixed source identities: arbitrary provider IDs cannot allocate more threads.
// No existing provider URL, credentials, headers, or signing behavior is copied.
internal object LegacyFallbackSearchWorkers {
    val tx = LegacyFallbackSearchWorker("tx")
    val wy = LegacyFallbackSearchWorker("wy")
    val mg = LegacyFallbackSearchWorker("mg")
}
