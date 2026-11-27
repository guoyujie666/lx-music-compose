package cn.guoyujie666.music.compose.core.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Transport shared by the comment APIs ported from lyswhut/lx-music-mobile. */
internal object CommentHttp {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/113.0.0.0 Safari/537.36"

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): JsonObject =
        request(url, "GET", null, null, headers)

    suspend fun postForm(url: String, form: Map<String, String>, headers: Map<String, String> = emptyMap()): JsonObject =
        request(url, "POST", form.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }, "application/x-www-form-urlencoded; charset=UTF-8", headers)

    suspend fun postJson(url: String, body: JsonObject, headers: Map<String, String> = emptyMap()): JsonObject =
        request(url, "POST", body.toString(), "application/json; charset=UTF-8", headers)

    private suspend fun request(
        url: String,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String>
    ): JsonObject = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.requestMethod = method
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("评论请求失败（HTTP $status）")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            currentCoroutineContext().ensureActive()
            json.parseToJsonElement(text).jsonObject
        } finally {
            connection.disconnect()
        }
    }
}
