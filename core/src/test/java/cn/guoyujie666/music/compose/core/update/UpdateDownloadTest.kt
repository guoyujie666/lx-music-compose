package cn.guoyujie666.music.compose.core.update

import com.sun.net.httpserver.HttpServer
import io.ktor.utils.io.ByteReadChannel
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDownloadTest {
    private val sha = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun proxyOnlyWrapsTheOfficialDownloadWhenSelected() {
        val url = "$REPOSITORY/releases/download/v3/LX-Phone-arm64-v8a.apk"
        assertEquals(url, githubUrl(url, false))
        assertEquals("https://gh-proxy.com/$url", githubUrl(url, true))
    }

    @Test fun verifiesKnownDigestWithoutContentLength() = runTest {
        val output = ByteArrayOutputStream()
        streamApk(ByteReadChannel("abc".toByteArray()), output, null, sha) { assertEquals(3L, it) }
        assertArrayEquals("abc".toByteArray(), output.toByteArray())
    }

    @Test fun followsReleaseRedirectAndReportsProgressForChunkedBody() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val file = File.createTempFile("lx-test-", ".apk")
        try {
            server.createContext("/release") { exchange ->
                exchange.responseHeaders.add("Location", "/asset")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }
            server.createContext("/asset") { exchange ->
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.use { it.write("abc".toByteArray()) }
            }
            server.start()
            val url = "http://127.0.0.1:${server.address.port}/release"
            val release = ReleaseUpdate.Available("3", "", url, 30, 3, sha)
            val events = mutableListOf<UpdateState.Downloading>()
            downloadApk(release, false, file) { events += it }
            assertEquals("abc", file.readText())
            assertEquals(UpdateState.Downloading(false, 3, 3), events.last())
        } finally {
            server.stop(0)
            file.delete()
        }
    }

    @Test fun rejectsEmptyTruncatedOversizedAndModifiedDownloads() = runTest {
        suspend fun rejected(data: String, size: Long?, digest: String? = null) {
            val output = ByteArrayOutputStream()
            val failure = runCatching {
                streamApk(ByteReadChannel(data.toByteArray()), output, size, digest) {}
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
        }
        rejected("", null)
        rejected("ab", 3)
        rejected("abcd", 3)
        rejected("abc", Long.MAX_VALUE)
        rejected("abd", 3, sha)
    }

    @Test fun cancellationStopsStreamingBeforeTheEnd() = runTest {
        val output = ByteArrayOutputStream()
        val input = ByteArray(1024 * 1024)
        val failure = runCatching {
            streamApk(ByteReadChannel(input), output, input.size.toLong(), null) {
                throw CancellationException()
            }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertTrue(output.size() in 1 until input.size)
    }
}
