package cn.guoyujie666.music.compose.core.update

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

/** Exercises the actual downloader, Ktor/OkHttp redirects and HTTP range bodies. */
class UpdateParallelDownloadTest {
    private enum class ResponseMode {
        Correct, Probe200, ProbeWrongRange, Range200, WrongInterval, WrongTotal,
        ShortChunked, ExcessChunked, ChangedEtag, MissingEtag, ModifiedRange, ModifiedAll,
    }

    private data class Request(val range: String?, val ifRange: String?, val encoding: String?)

    private class Fixture(
        private val mode: ResponseMode = ResponseMode.Correct,
        private val etag: String? = "\"asset-revision-7\"",
        private val requireParallelRequests: Boolean = false,
    ) : Closeable {
        // Odd length verifies non-even split boundaries; each range has
        // distinct contents, not a repeated zero-filled buffer.
        val body = ByteArray(4 * 1024 * 1024 + 17) { i -> ((i * 31) xor (i ushr 11) xor (i ushr 18)).toByte() }
        val size = body.size.toLong()
        val digest = "sha256:" + MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
        val requests = CopyOnWriteArrayList<Request>()
        val redirects = AtomicInteger()
        val fullRequests = AtomicInteger()
        val rangeRequests = AtomicInteger()
        private val parallel = CountDownLatch(4)
        private val executor = Executors.newFixedThreadPool(8)
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url: String

        init {
            server.executor = executor
            server.createContext("/release") { exchange ->
                redirects.incrementAndGet()
                exchange.responseHeaders.add("Location", "/asset")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }
            server.createContext("/asset") { exchange ->
                try {
                    serve(exchange)
                } catch (_: IOException) {
                    // Expected for cancelled requests or a rejected 200/206.
                } finally {
                    exchange.close()
                }
            }
            server.start()
            url = "http://127.0.0.1:${server.address.port}/release"
        }

        private fun serve(exchange: HttpExchange) {
            val range = exchange.requestHeaders.getFirst("Range")
            requests += Request(range, exchange.requestHeaders.getFirst("If-Range"),
                exchange.requestHeaders.getFirst("Accept-Encoding"))
            if (range == null) {
                fullRequests.incrementAndGet()
                val bytes = if (mode == ResponseMode.ModifiedAll) body.copyOf().apply {
                    this[0] = (this[0].toInt() xor 1).toByte()
                } else body
                exchange.sendResponseHeaders(200, size)
                exchange.responseBody.use { it.write(bytes) }
                return
            }
            if (range == "bytes=0-0") {
                if (mode == ResponseMode.Probe200) {
                    exchange.sendResponseHeaders(200, size)
                    exchange.responseBody.use { it.write(body) }
                    return
                }
                etag?.let { exchange.responseHeaders.set("ETag", it) }
                exchange.responseHeaders.set("Content-Range",
                    if (mode == ResponseMode.ProbeWrongRange) "bytes 1-1/$size" else "bytes 0-0/$size")
                exchange.sendResponseHeaders(206, 1L)
                exchange.responseBody.use { it.write(body, 0, 1) }
                return
            }
            rangeRequests.incrementAndGet()
            parallel.countDown()
            if (requireParallelRequests && !parallel.await(5, TimeUnit.SECONDS)) {
                exchange.sendResponseHeaders(503, -1)
                return
            }
            val parts = range.removePrefix("bytes=").split('-')
            val first = parts[0].toInt()
            val last = parts[1].toInt()
            val length = last - first + 1
            if (first < 0 || last < first || last >= body.size) {
                exchange.sendResponseHeaders(416, -1)
                return
            }
            // Reject just the first segment; other workers may already have
            // written data. A safe full retry must discard all of those bytes.
            val faulty = first == 0
            if (faulty && mode == ResponseMode.Range200) {
                exchange.sendResponseHeaders(200, length.toLong())
                exchange.responseBody.use { it.write(body, first, length) }
                return
            }
            val returnedTag = when {
                faulty && mode == ResponseMode.ChangedEtag -> "\"new-revision\""
                faulty && mode == ResponseMode.MissingEtag -> null
                else -> etag
            }
            returnedTag?.let { exchange.responseHeaders.set("ETag", it) }
            exchange.responseHeaders.set("Content-Range", when {
                faulty && mode == ResponseMode.WrongInterval -> "bytes ${first + 1}-${last + 1}/$size"
                faulty && mode == ResponseMode.WrongTotal -> "bytes $first-$last/${size + 1}"
                else -> "bytes $first-$last/$size"
            })
            when {
                faulty && mode == ResponseMode.ShortChunked -> {
                    exchange.sendResponseHeaders(206, 0)
                    exchange.responseBody.use { it.write(body, first, length - 1) }
                }
                faulty && mode == ResponseMode.ExcessChunked -> {
                    exchange.sendResponseHeaders(206, 0)
                    exchange.responseBody.use { it.write(body, first, length + 1) }
                }
                faulty && mode in setOf(ResponseMode.ModifiedRange, ResponseMode.ModifiedAll) -> {
                    val modified = body.copyOfRange(first, last + 1)
                    modified[0] = (modified[0].toInt() xor 1).toByte()
                    exchange.sendResponseHeaders(206, length.toLong())
                    exchange.responseBody.use { it.write(modified) }
                }
                else -> {
                    exchange.sendResponseHeaders(206, length.toLong())
                    exchange.responseBody.use { it.write(body, first, length) }
                }
            }
        }

        fun release(digest: String? = this.digest, expectedSize: Long? = size) =
            ReleaseUpdate.Available("4", "", url, 40, expectedSize, digest)

        override fun close() {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private suspend fun withFixture(
        mode: ResponseMode = ResponseMode.Correct,
        etag: String? = "\"asset-revision-7\"",
        requireParallelRequests: Boolean = false,
        test: suspend (Fixture, File) -> Unit,
    ) {
        Fixture(mode, etag, requireParallelRequests).use { fixture ->
            val file = File.createTempFile("lx-range-test-", ".apk")
            try {
                test(fixture, file)
            } finally {
                file.delete()
            }
        }
    }

    @Test fun parallelRangesAreConcurrentNonOverlappingAndUsePinnedStrongValidator() = runTest {
        withFixture(requireParallelRequests = true) { fixture, file ->
            val events = mutableListOf<UpdateState.Downloading>()
            val reporters = AtomicInteger()
            downloadApk(fixture.release(), false, file) { event ->
                assertEquals(1, reporters.incrementAndGet())
                // A suspension in the progress callback must not permit another
                // worker to concurrently publish its own snapshot.
                yield()
                events += event
                reporters.decrementAndGet()
            }
            assertArrayEquals(fixture.body, file.readBytes())
            assertEquals(1, fixture.redirects.get())
            assertEquals(4, fixture.rangeRequests.get())
            assertEquals(0, fixture.fullRequests.get())
            assertEquals(5, fixture.requests.size)
            val segments = fixture.requests.filter { it.range != "bytes=0-0" }
            assertEquals((0..3).map { index ->
                "bytes=${fixture.size * index / 4}-${fixture.size * (index + 1) / 4 - 1}"
            }.toSet(), segments.map { it.range }.toSet())
            assertTrue(segments.all { it.ifRange == "\"asset-revision-7\"" })
            assertTrue(fixture.requests.all { it.encoding == "identity" })
            assertEquals(UpdateState.Downloading(false, fixture.size, fixture.size), events.last())
            assertTrue(events.size >= 2)
            assertTrue(events.zipWithNext().all { (before, after) -> before.bytes < after.bytes })
            assertTrue(events.dropLast(1).all { it.bytes in 1 until fixture.size && it.fraction!! < 1f })
        }
    }

    @Test fun strongValidatorWithoutDigestAndDigestWithoutValidatorBothWork() = runTest {
        withFixture(requireParallelRequests = true) { fixture, file ->
            downloadApk(fixture.release(digest = null), false, file) {}
            assertArrayEquals(fixture.body, file.readBytes())
            assertEquals(4, fixture.rangeRequests.get())
            assertEquals(0, fixture.fullRequests.get())
        }
        withFixture(etag = "W/\"weak\"", requireParallelRequests = true) { fixture, file ->
            downloadApk(fixture.release(expectedSize = null), false, file) {}
            assertArrayEquals(fixture.body, file.readBytes())
            assertEquals(4, fixture.rangeRequests.get())
            assertEquals(0, fixture.fullRequests.get())
            assertTrue(fixture.requests.all { it.ifRange == null })
        }
    }

    @Test fun unsupportedOrUntrustedProbeUsesOneFullStream() = runTest {
        for (mode in listOf(ResponseMode.Probe200, ResponseMode.ProbeWrongRange)) {
            withFixture(mode) { fixture, file ->
                downloadApk(fixture.release(), false, file) {}
                assertArrayEquals(fixture.body, file.readBytes())
                assertEquals(0, fixture.rangeRequests.get())
                assertEquals(1, fixture.fullRequests.get())
            }
        }
        withFixture(etag = "W/\"weak\"") { fixture, file ->
            downloadApk(fixture.release(digest = null), false, file) {}
            assertArrayEquals(fixture.body, file.readBytes())
            assertEquals(0, fixture.rangeRequests.get())
            assertEquals(1, fixture.fullRequests.get())
        }
    }

    @Test fun unsafe206OrIgnoredRangeRetriesFromACompletelyTruncatedFile() = runTest {
        for (mode in listOf(ResponseMode.Range200, ResponseMode.WrongInterval, ResponseMode.WrongTotal,
            ResponseMode.ShortChunked, ResponseMode.ExcessChunked, ResponseMode.ChangedEtag, ResponseMode.MissingEtag,
            ResponseMode.ModifiedRange)
        ) {
            withFixture(mode) { fixture, file ->
                // Prove that old trailing bytes cannot survive the retry.
                file.writeBytes(ByteArray(fixture.body.size + 1024) { 0x55 })
                val events = mutableListOf<UpdateState.Downloading>()
                downloadApk(fixture.release(), false, file) { events += it }
                assertArrayEquals(mode.name, fixture.body, file.readBytes())
                assertTrue(mode.name, fixture.rangeRequests.get() > 0)
                assertEquals(mode.name, 1, fixture.fullRequests.get())
                assertTrue(mode.name, events.any { it.bytes == 0L })
                assertEquals(UpdateState.Downloading(false, fixture.size, fixture.size), events.last())
                assertEquals(1, events.count { it.bytes == fixture.size })
            }
        }
    }

    @Test fun digestFailureInBothAttemptsNeverReportsCompletion() = runTest {
        withFixture(ResponseMode.ModifiedAll) { fixture, file ->
            val events = mutableListOf<UpdateState.Downloading>()
            val failure = runCatching {
                downloadApk(fixture.release(), false, file) { events += it }
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertEquals(1, fixture.fullRequests.get())
            assertTrue(fixture.rangeRequests.get() > 0)
            assertTrue(events.none { it.bytes == fixture.size })
        }
    }

    @Test fun cancelParallelWorkerCancelsSiblingsWithoutStartingFallback() = runTest {
        withFixture(requireParallelRequests = true) { fixture, file ->
            val failure = runCatching {
                downloadApk(fixture.release(), false, file) { progress ->
                    if (progress.bytes > 0L) throw CancellationException("cancel transfer")
                }
            }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertEquals(0, fixture.fullRequests.get())
            assertFalse(fixture.body.contentEquals(file.readBytes()))
        }
    }

    @Test fun knownOversizeRejectedBeforeAnyNetworkRequestAndFractionIsBounded() = runTest {
        withFixture { fixture, file ->
            val failure = runCatching {
                downloadApk(fixture.release(expectedSize = 256L * 1024 * 1024 + 1L), false, file) {}
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertTrue(fixture.requests.isEmpty())
            assertEquals(0, fixture.redirects.get())
        }
        assertEquals(null, UpdateState.Downloading(false, 1, null).fraction)
        assertEquals(0f, UpdateState.Downloading(false, -1, 5).fraction)
        assertEquals(1f, UpdateState.Downloading(false, 6, 5).fraction)
        assertTrue(UpdateState.Downloading(false, 256L * 1024 * 1024 - 1, 256L * 1024 * 1024).fraction!! < 1f)
    }
}
