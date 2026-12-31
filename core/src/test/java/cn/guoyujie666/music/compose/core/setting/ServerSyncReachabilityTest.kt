package cn.guoyujie666.music.compose.core.setting

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ServerSyncReachabilityTest {
    private fun probe(body: String, status: String = "200 OK"): Boolean = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 4000
            var path = ""
            val responder = thread {
                server.accept().use { conn ->
                    val reader = conn.getInputStream().bufferedReader()
                    path = reader.readLine()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    val data = body.toByteArray()
                    conn.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(data)
                        flush()
                    }
                }
            }
            val reachable = verifyServerSyncReachability(ServerSyncAddress("127.0.0.1", server.localPort.toString()))
            responder.join(4000)
            assertEquals("GET /hello HTTP/1.1", path)
            reachable
        }
    }

    @Test fun acceptsOnlyExpectedHelloResponse() {
        assertTrue(probe("Hello~::^-^::"))
        assertFalse(probe("<html>OK</html>"))
        assertFalse(probe("Hello~::^-^::", "403 Forbidden"))
        assertFalse(probe("Hello~::^-^::", "302 Found"))
    }

    @Test fun removalIsExactAndDoesNotChangeOtherHistory() {
        val a = "http://192.168.0.10:8088"
        val b = "http://192.168.0.11:8088"
        assertEquals(b, removeSyncAddress("$a;$b;$a", a))
        assertEquals("", removeSyncAddress(a, a))
        assertEquals("$a;$b", removeSyncAddress("$a;$b", "http://192.168.0.1:8088"))
    }
}
