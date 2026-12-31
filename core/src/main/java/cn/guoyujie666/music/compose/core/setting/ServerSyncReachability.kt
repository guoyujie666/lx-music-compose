package cn.guoyujie666.music.compose.core.setting

import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Verify the documented LX Sync /hello handshake; this is not data-session authentication. */
suspend fun verifyServerSyncReachability(endpoint: ServerSyncAddress): Boolean = withContext(Dispatchers.IO) {
    val canonical = serverSyncAddress(endpoint.host, endpoint.port) ?: return@withContext false
    val connection = URL("${canonical.url}/hello").openConnection(Proxy.NO_PROXY) as HttpURLConnection
    try {
        connection.connectTimeout = 3000
        connection.readTimeout = 3000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.useCaches = false
        if (connection.responseCode != 200) return@withContext false
        val response = connection.inputStream.use { stream ->
            val bytes = ByteArray(64)
            var offset = 0
            while (offset < bytes.size) {
                val count = stream.read(bytes, offset, bytes.size - offset)
                if (count < 0) break
                offset += count
            }
            String(bytes, 0, offset, Charsets.UTF_8)
        }
        ensureActive()
        response.trim() == "Hello~::^-^::"
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    } finally { connection.disconnect() }
}
