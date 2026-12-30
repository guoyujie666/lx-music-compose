package cn.guoyujie666.music.compose.core.music.sources

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/** The public, logged-out Luna endpoints used by lx-music-mobile PR #1218. */
internal class SodaOfficialApi(
    private val transport: suspend (String, Map<String, String>, String?) -> String = ::http,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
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

        private suspend fun http(url: String, headers: Map<String, String>, body: String?): String {
            val response = if (body == null) client.get(url) {
                headers.forEach { (key, value) -> header(key, value) }
            } else client.post(url) {
                headers.forEach { (key, value) -> header(key, value) }
                setBody(body)
            }
            require(response.headers["bdturing-verify"].isNullOrBlank()) {
                "汽水音乐要求滑块验证，当前请求无法完成"
            }
            return response.bodyAsText()
        }

        private val baseParams = linkedMapOf(
            "device_platform" to "android", "os" to "android", "ssmix" to "a",
            "_rticket" to "",
            "channel" to "tengxun_8478_64", "aid" to "8478", "app_name" to "luna",
            "version_code" to "100206030", "version_name" to "20.6.0",
            "manifest_version_code" to "100206030", "update_version_code" to "100206030",
            "resolution" to "1600*900", "dpi" to "240", "device_brand" to "SAMSUNG",
            "language" to "zh", "os_api" to "35", "os_version" to "15", "ac" to "wifi",
            "package" to "com.luna.music", "charge" to "0", "save_power" to "0",
            "font_size" to "1.00", "luna_apk_type" to "normal_apk",
            "luna_first_launch_apk_type" to "normal_apk", "output_device_type" to "Phone",
            "diversion_channel_name" to "tengxun_8478_64", "is_car_play" to "0",
            "battery" to "0.70", "network_speed" to "332", "volume" to "1.00",
            "hybrid_version_code" to "100206030", "brightness" to "0.08",
            "tz_name" to "Asia/Shanghai", "tz_offset" to "28800",
            "need_personal_recommend" to "1", "is_teen_mode" to "0", "sim_region" to "cn",
            "android_device_type" to "pad", "iid" to "1", "device_id" to "1",
        )
        private val baseHeaders = mapOf(
            "Accept" to "application/json",
            "User-Agent" to "com.luna.music/100206030 (Linux; U; Android 15; zh_CN; Unknown; Build/SQ1A.220205.002;tt-ok/3.12.13.19)",
            "x-luna-api-version" to "2023-01-04", "x-luna-is-background-req" to "0",
            "x-luna-personal-recommend-status" to "1", "x-luna-base-mode" to "0",
            "x-luna-teen-mode" to "0", "x-webcast-sdk-version" to "4370",
            "x-luna-is-login" to "0", "x-luna-is-android-pad" to "1",
            "x-vc-bdturing-sdk-version" to "4.0.5.cn", "sdk-version" to "2",
        )

        private fun md5(value: String): String = MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

        /** Keep the byte operations identical to PR #1218's sign.js. */
        internal fun sign(query: String, body: String, seconds: Long): Map<String, String> {
            val stub = if (body.isEmpty()) "" else md5(body)
            fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16) }
            val input = (bytes(md5(query).take(8)) + bytes(if (stub.isEmpty()) "00000000" else stub.take(8)) +
                List(8) { 0 } + bytes(seconds.toString(16).padStart(8, '0').takeLast(8))).toMutableList()
            val key = listOf(30, 64, 224, 217, 147, 69, 0, 180)
            val table = IntArray(256) { it }
            var tmp: Int? = null
            for (i in 0 until 256) {
                var a = if (i == 0) 0 else tmp ?: table[i - 1]
                if (a == 85 && i != 1 && tmp != 85) a = 0
                val c = (a + i + key[i % 8]) % 256
                tmp = if (c < i) c else null
                table[i] = table[c]
            }
            val copy = table.copyOf()
            var previous = 0
            for (i in 0 until 20) {
                val c = (table[i + 1] + previous) % 256
                previous = c
                val d = copy[c]
                copy[i + 1] = d
                input[i] = input[i] xor copy[(d * 2) % 256]
            }
            for (i in 0 until 20) {
                val value = (((input[i] ushr 4) or (input[i] shl 4)) and 255) xor input[(i + 1) % 20]
                var reversed = 0
                for (j in 0 until 8) reversed = (reversed shl 1) or ((value ushr j) and 1)
                input[i] = (reversed xor 20).inv() and 255
            }
            return buildMap {
                if (stub.isNotEmpty()) put("x-ss-stub", stub)
                put("X-Gorgon", "0404b4d94000" + input.joinToString("") { "%02x".format(it) })
                put("X-Khronos", seconds.toString())
            }
        }

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
            .replace("+", "%20").replace("%21", "!").replace("%27", "'")
            .replace("%28", "(").replace("%29", ")").replace("%2A", "*").replace("%7E", "~")
    }

    suspend fun request(path: String, params: Map<String, String> = emptyMap(), body: JsonObject? = null): JsonObject {
        require(path.startsWith("/luna/"))
        val now = clock()
        val query = (baseParams + mapOf("_rticket" to now.toString()) + params).entries
            .joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
        val bodyText = body?.toString().orEmpty()
        val headers = baseHeaders + mapOf("x-ss-req-ticket" to now.toString()) +
            (if (body != null || path == "/luna/comments") sign(query, bodyText, now / 1000) else emptyMap()) +
            (if (body != null) mapOf("Content-Type" to "application/json; charset=utf-8") else emptyMap())
        return read("https://api.qishui.com$path?$query", headers, bodyText.takeIf { body != null }, path)
    }

    private suspend fun read(url: String, headers: Map<String, String>, body: String?, path: String): JsonObject {
        val raw = transport(url, headers, body)
        require(raw.isNotBlank()) { "汽水音乐接口返回空响应" }
        val response = Json.parseToJsonElement(raw).jsonObject
        if (path.startsWith("/luna/search/") && response.obj("extra").value("empty_search") == "1" && response["result_groups"] == null) {
            error("汽水音乐接口返回空搜索结果，可能触发了滑块验证")
        }
        val status = response.obj("status_info")
        val code = response.value("status_code").ifEmpty { status.value("code") }.toLongOrNull() ?: 0L
        require(code == 0L) { status.value("status_msg").ifEmpty { status.value("message") }.ifEmpty { "汽水音乐请求失败 ($code)" } }
        return response
    }

    suspend fun search(type: String, keyword: String, cursor: String = ""): JsonObject {
        require(type == "track" || type == "playlist")
        val now = clock()
        val query = SodaMobileSigner.query(now)
        val body = buildJsonObject {
            put("ab_param", "{\"enable_search_all_video\":1,\"enable_search_video\":1}")
            put("q", keyword); put("search_id", UUID.randomUUID().toString())
            put("search_method", "input"); put("search_scene", "main")
            if (cursor.isNotEmpty()) put("cursor", cursor)
        }.toString()
        val headers = mapOf("User-Agent" to "okhttp/3.10.0", "x-ss-req-ticket" to now.toString(),
            "Content-Type" to "application/json") + sign(query, body, now / 1000) +
            SodaMobileSigner.extraHeaders(query, md5(body), now / 1000)
        val path = "/luna/search/$type"
        return read("https://api5-lq.qishui.com$path?$query", headers, body, path)
    }

    suspend fun track(id: String): JsonObject = request("/luna/track_v2", mapOf(
        "device_id" to "467720581219066", "iid" to "1202197119145354",
        "cdid" to "5d00171e-6745-4c9b-8dfc-a8fdce3ae65a",
    ), buildJsonObject { put("track_id", id) })

    suspend fun followShareRedirect(url: String): String? = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "okhttp/3.10.0")
        try {
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")
            if (code in 300..399 && !location.isNullOrBlank()) URL(URL(url), location).toString() else null
        } finally {
            connection.disconnect()
        }
    }
}

internal fun JsonObject?.obj(key: String): JsonObject = this?.get(key) as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject?.array(key: String): JsonArray = this?.get(key) as? JsonArray ?: JsonArray(emptyList())
internal fun JsonObject?.value(key: String): String = (this?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject?.number(key: String): Long = value(key).toLongOrNull() ?: 0L

/** Serializes cursor consumption so direct page jumps and concurrent calls cannot skip rows. */
internal class SodaPager<T>(private val fetch: suspend (String, String) -> Page<T>) {
    data class Page<T>(val list: List<T>, val cursor: String, val hasMore: Boolean, val total: Int? = null)
    private data class State<T>(val list: MutableList<T> = mutableListOf(), var cursor: String = "", var hasMore: Boolean = true, var total: Int? = null)
    private val mutex = Mutex()
    private val states = LinkedHashMap<String, State<T>>()

    suspend fun get(key: String, page: Int, limit: Int): Pair<List<T>, Int> {
        mutex.lock()
        try {
            val p = page.coerceAtLeast(1); val l = limit.coerceIn(1, 100)
            if (p == 1) states.remove(key)
            val state = states.getOrPut(key) { State() }
            if (states.size > 5) states.remove(states.keys.first())
            val end = p * l
            while (state.list.size < end && state.hasMore) {
                val next = fetch(key, state.cursor)
                state.list.addAll(next.list)
                state.total = next.total ?: state.total
                state.hasMore = next.hasMore && next.cursor.isNotEmpty() && next.cursor != state.cursor
                state.cursor = next.cursor
            }
            val total = if (state.hasMore) maxOf(state.total ?: 0, state.list.size + l) else state.list.size
            return state.list.drop((p - 1) * l).take(l) to total
        } finally {
            mutex.unlock()
        }
    }
}
