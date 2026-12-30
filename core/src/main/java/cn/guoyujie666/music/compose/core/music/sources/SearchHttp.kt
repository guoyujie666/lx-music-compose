package cn.guoyujie666.music.compose.core.music.sources

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText

/** The blocking source HTTP helpers cannot honor coroutine cancellation.
 * Kuwo/Kugou search uses a cancellable call on the existing OkHttp engine, so
 * an individual timeout cancels the underlying call instead of merely dropping it.
 */
internal object SearchHttp {
    private val client by lazy {
        HttpClient(OkHttp) {
            expectSuccess = true
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        }
    }

    suspend fun get(url: String, headers: Map<String, String>): String =
        client.get(url) {
            headers.forEach { (key, value) -> header(key, value) }
        }.bodyAsText()

}
