package cn.guoyujie666.music.compose.core.userapi

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.sodaTrackOrigin
import cn.guoyujie666.music.compose.core.model.withoutSodaOrigin
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.OnlineSource
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.model.UserApiSourceInfo
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.music.SearchResult
import cn.guoyujie666.music.compose.core.music.SongListDetailResult
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.core.music.SongListTag
import cn.guoyujie666.music.compose.core.music.TipSearchResult
import cn.guoyujie666.music.compose.core.music.UserApiSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Bridges a QuickJS-backed user API script into the MusicSource interface.
 *
 * Protocol (ported from RN's preload script):
 * - Native → Script: sendAction("request", { requestKey, data: { source, action, info } })
 * - Script processes via lx.on('request', handler) → returns URL/lyric/pic
 * - Script → Native: nativeCall("response", { requestKey, status, result })
 *
 * The preload script's jsCall() only handles actions: "request", "response",
 * "__run_error__", "__set_timeout__". All music queries must use "request".
 */
class UserApiSourceBridge(
    override val sourceId: OnlineSource,
    override val sourceName: String,
    private val sourceInfo: UserApiSourceInfo,
    override val apiInfo: UserApiInfo,
    private val apiId: String,
    private val sendRawAction: (String, String) -> Boolean
) : UserApiSource {

    override val isEnabled: Boolean = true
    override val supportedQualities: List<Quality> = sourceInfo.qualitys
    override val supportsSongList: Boolean = false
    override val supportsLeaderboard: Boolean = false
    override val supportsComments: Boolean = false

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Store pending requests for response mapping
    private val pendingLock = Any()
    private val pendingRequests = mutableMapOf<String, CompletableDeferred<String>>()
    private var requestCounter = 0L
    private var destroyed = false

    // === MusicSearch (stubs — user APIs typically only handle musicUrl/lyric/pic) ===
    override suspend fun searchMusic(keyword: String, page: Int, limit: Int): Result<SearchResult> =
        Result.success(SearchResult())
    override suspend fun tipSearch(keyword: String): Result<TipSearchResult> =
        Result.success(TipSearchResult())
    override suspend fun hotSearch(): Result<List<String>> =
        Result.success(emptyList())
    override suspend fun getSongListTags(): Result<List<SongListTag>> =
        Result.success(emptyList())
    override suspend fun getSongList(sortId: String, tagId: String, page: Int): Result<List<SongListItem>> =
        Result.success(emptyList())
    override suspend fun getSongListDetail(listId: String, page: Int, limit: Int): Result<SongListDetailResult> =
        Result.success(SongListDetailResult())
    override suspend fun searchSongList(keyword: String, page: Int): Result<List<SongListItem>> =
        Result.success(emptyList())
    override suspend fun getLeaderboards(): Result<List<LeaderboardItem>> =
        Result.success(emptyList())
    override suspend fun getLeaderboardDetail(boardId: String, page: Int, limit: Int): Result<SearchResult> =
        Result.success(SearchResult())

    // === Core Music Operations ===

    /**
     * Get music URL from the script.
     * Sends "request" action with { source, action: "musicUrl", info: { type, ...musicInfo } }
     */
    /** A null declaration on older non-Soda sources keeps their legacy fallback. */
    fun declaredPlaybackQualities(song: MusicInfo): List<Quality>? {
        if (!isSodaSource(song.source)) return apiInfo.sources?.get(song.source)?.qualitys
        val declaration = apiInfo.sodaTrackRoute(song)?.declaration(apiInfo)
        return if (declaration == null || "musicUrl" !in declaration.actions) emptyList()
        else declaration.qualitys.filter { it in sodaQualityWhitelist }
    }

    fun supportsPlaybackQuality(song: MusicInfo, quality: Quality): Boolean {
        val supported = declaredPlaybackQualities(song)
        return if (isSodaSource(song.source)) quality in supported.orEmpty()
        else supported.isNullOrEmpty() || quality in supported
    }

    override suspend fun getMusicUrl(musicInfo: MusicInfo, quality: Quality): Result<String> {
        if (isSodaSource(musicInfo.source)) {
            if (!supportsPlaybackQuality(musicInfo, quality))
                return Result.failure(UnsupportedOperationException("Soda source/quality not declared for this track"))
            return requestSodaTrack("musicUrl", musicInfo, quality) { response ->
                response["url"]?.jsonPrimitive?.content ?: ""
            }
        }
        return sendRequest("musicUrl", musicInfo.source, mapOf(
            "type" to quality,
            "musicInfo" to buildMusicInfoJson(musicInfo)
        )) { responseObj ->
            responseObj["url"]?.jsonPrimitive?.content ?: ""
        }
    }

    private fun decodeLyric(responseObj: JsonObject) = LyricInfo(
        lyric = responseObj["lyric"]?.jsonPrimitive?.content ?: "",
        tlyric = responseObj["tlyric"]?.jsonPrimitive?.contentOrNull,
        rlyric = responseObj["rlyric"]?.jsonPrimitive?.contentOrNull,
        lxlyric = responseObj["lxlyric"]?.jsonPrimitive?.contentOrNull
    )

    override suspend fun getLyric(musicInfo: MusicInfo): Result<LyricInfo> {
        if (isSodaSource(musicInfo.source)) return requestSodaTrack("lyric", musicInfo, parser = ::decodeLyric)
        if ("lyric" !in sourceInfo.actions) return Result.failure(UnsupportedOperationException("Not supported"))
        return sendRequest("lyric", musicInfo.source, mapOf(
            "musicInfo" to buildMusicInfoJson(musicInfo)
        ), parser = ::decodeLyric)
    }

    override suspend fun getPic(musicInfo: MusicInfo): Result<String> {
        if (isSodaSource(musicInfo.source)) return requestSodaTrack("pic", musicInfo) {
            it["url"]?.jsonPrimitive?.content ?: ""
        }
        if ("pic" !in sourceInfo.actions) return Result.failure(UnsupportedOperationException("Not supported"))
        return sendRequest("pic", musicInfo.source, mapOf(
            "musicInfo" to buildMusicInfoJson(musicInfo)
        )) { responseObj ->
            responseObj["url"]?.jsonPrimitive?.content ?: ""
        }
    }

    override suspend fun getHotComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
        Result.success(CommentResult())
    override suspend fun getNewComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
        Result.success(CommentResult())

    internal suspend fun requestSodaMetadata(route: SodaRoute, action: String, info: JsonObject): Result<JsonObject> {
        if (action !in sodaMetadataActions || action !in route.declaration(apiInfo)?.actions.orEmpty())
            return Result.failure(UnsupportedOperationException("Soda metadata action not supported: $action"))
        return sendRequest(action, route.wireSource, emptyMap(), timeoutMs = 5_000L,
            literalInfo = info, strictRoute = true) { it }
    }

    private suspend fun <T> requestSodaTrack(
        action: String, song: MusicInfo, quality: Quality? = null, parser: (JsonObject) -> T,
    ): Result<T> {
        val route = apiInfo.sodaTrackRoute(song)
            ?: return Result.failure(UnsupportedOperationException("Soda track namespace not supported by this script"))
        if (action !in route.declaration(apiInfo)?.actions.orEmpty())
            return Result.failure(UnsupportedOperationException("Soda action not supported: $action"))
        val info = buildJsonObject {
            quality?.let { put("type", it) }
            put("musicInfo", buildSodaMusicInfoJson(song, route))
        }
        return sendRequest(action, route.wireSource, emptyMap(), literalInfo = info, strictRoute = true, parser = parser)
    }

    /** Keep both levels of the request on the original wire alias and opaque IDs.
     * The canonical app ID (especially a scoped QS hash) is never sent as a song ID. */
    private fun buildSodaMusicInfoJson(song: MusicInfo, route: SodaRoute): JsonObject {
        val m = song.meta as MusicInfoMetaOnline
        val origin = song.sodaTrackOrigin()
        val rawMusicId = origin?.musicId ?: if (route.wireSource == KnownSources.SD)
            (origin?.canonicalId() ?: song.id) else m.songId
        val extra = m.extra.withoutSodaOrigin()
        val nested = buildJsonObject {
            put("songId", m.songId)
            put("albumName", m.albumName)
            m.picUrl?.let { put("picUrl", it) }
            m.albumId?.let { put("albumId", it) }
            if (m.qualitys.isNotEmpty()) {
                put("qualitys", buildJsonArray {
                    for (q in m.qualitys) add(buildJsonObject {
                        put("type", q.type)
                        q.size?.let { put("size", it) }
                        put("hash", m.songId)
                    })
                })
                put("_qualitys", buildJsonObject {
                    for (q in m.qualitys) put(q.type, buildJsonObject {
                        q.size?.let { put("size", it) }
                        put("hash", m.songId)
                    })
                })
            }
            if (extra.isNotEmpty()) put("extra", buildJsonObject { extra.forEach { (k, v) -> put(k, v) } })
        }
        return buildJsonObject {
            put("id", rawMusicId)
            put("name", song.name)
            put("singer", song.singer)
            put("source", route.wireSource)
            song.interval?.let { put("interval", it) }
            put("songmid", m.songId)
            put("hash", extra["hash"] ?: m.songId)
            put("meta", nested)
            val reserved = setOf("id", "name", "singer", "source", "interval", "songmid", "hash", "meta")
            extra.forEach { (k, v) -> if (k !in reserved) put(k, v) }
        }
    }

    // === QuickJS-specific ===

    override suspend fun initialize(): Result<Unit> {
        return Result.success(Unit) // Init handled via lx.send('inited', ...) flow
    }

    override fun destroy() {
        val pending = synchronized(pendingLock) {
            destroyed = true
            pendingRequests.values.toList().also { pendingRequests.clear() }
        }
        pending.forEach { it.completeExceptionally(IllegalStateException("Script destroyed")) }
    }

    override suspend fun sendAction(action: String, data: String): Result<Boolean> {
        return try {
            Result.success(sendRawAction(action, data))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Called from UserApiManager when the script sends a "response" action.
     * Completes the matching pending request.
     */
    fun onScriptResponse(reqKey: String, data: String) {
        // The bundled preload ALWAYS echoes the key, including legacy scripts
        // (they return from lx.on('request'); preload builds the response envelope).
        // An unkeyed/unknown response can be a cancelled hedge or the previous song.
        if (reqKey.isEmpty()) return
        val pending = synchronized(pendingLock) { pendingRequests[reqKey] }
        pending?.complete(data)
    }

    /**
     * Build a JSON representation of MusicInfo for the script.
     * MUST match the EXACT structure from RN's MusicInfoOnline for kw/wy sources.
     * RN reference: src/types/music.d.ts — MusicInfo_online_common
     *
     * Top-level: id, name, singer, source, interval, meta
     * meta: songId, albumName, picUrl?, qualitys[], _qualitys{}, albumId?, extra?
     *
     * NO hash fields for kw/wy — those are kg-specific.
     */
    private fun buildMusicInfoJson(musicInfo: MusicInfo): String {
        val meta = musicInfo.meta
        val metaJson = org.json.JSONObject().apply {
            put("songId", meta.songId)
            put("albumName", meta.albumName)
            meta.picUrl?.let { put("picUrl", it) }
            if (meta is cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline) {
                meta.albumId?.let { put("albumId", it) }
                if (meta.qualitys.isNotEmpty()) {
                    val arr = org.json.JSONArray()
                    meta.qualitys.forEach { q ->
                        arr.put(org.json.JSONObject().apply {
                            put("type", q.type)
                            q.size?.let { put("size", it) }
                            put("hash", meta.songId)
                        })
                    }
                    put("qualitys", arr)
                    val qMap = org.json.JSONObject()
                    meta.qualitys.forEach { q ->
                        qMap.put(q.type, org.json.JSONObject().apply {
                            q.size?.let { put("size", it) }
                            put("hash", meta.songId)  // Required by many scripts
                        })
                    }
                    put("_qualitys", qMap)
                }
                if (meta.extra.isNotEmpty()) {
                    val extraObj = org.json.JSONObject()
                    meta.extra.forEach { (k, v) -> extraObj.put(k, v) }
                    put("extra", extraObj)
                }
            }
        }

        val topJson = org.json.JSONObject().apply {
            put("id", musicInfo.id)
            put("name", musicInfo.name)
            put("singer", musicInfo.singer)
            put("source", musicInfo.source)
            musicInfo.interval?.let { put("interval", it) }
            // Old-style fields — many scripts access these directly
            put("songmid", meta.songId)   // kw/tx/wy use songmid
            // kg/mg use hash — prefer extra["hash"] if the source stored one
            val hashValue = if (meta is cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline) meta.extra["hash"] ?: meta.songId else meta.songId
            put("hash", hashValue)
            put("meta", metaJson)
            // Also expose extra fields at top level for direct JS access (e.g. strMediaMid, copyrightId)
            if (meta is cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline) {
                for (entry in meta.extra) {
                    if (!has(entry.key)) put(entry.key, entry.value)
                }
            }
        }
        return topJson.toString()
    }

    // === Private helpers ===

    /**
     * Send a request to the script and wait for response.
     * Uses the preload script's "request" action protocol:
     *   { requestKey, data: { source, action, info: { ... } } }
     */
    private suspend fun <T> sendRequest(
        action: String,
        source: String,
        info: Map<String, String>,
        timeoutMs: Long = 15000,
        literalInfo: JsonObject? = null,
        strictRoute: Boolean = false,
        parser: (kotlinx.serialization.json.JsonObject) -> T
    ): Result<T> {
        currentCoroutineContext().ensureActive()
        val deferred = CompletableDeferred<String>()
        val requestKey = synchronized(pendingLock) {
            if (destroyed) return Result.failure(IllegalStateException("Script destroyed"))
            "req_${requestCounter++}".also { pendingRequests[it] = deferred }
        }
        return try {
            val payload = if (literalInfo != null) {
                // Typed metadata arguments: preserve numbers and user-entered strings
                // verbatim, even when a search term begins with a JSON delimiter.
                buildJsonObject {
                    put("requestKey", requestKey)
                    put("data", buildJsonObject {
                        put("source", source)
                        put("action", action)
                        put("info", literalInfo)
                    })
                }.toString()
            } else {
                // Keep the existing musicUrl/lyric/pic script payload contract.
                val infoObj = org.json.JSONObject()
                info.forEach { (k, v) ->
                    val trimmed = v.trim()
                    infoObj.put(k, when {
                        trimmed.startsWith("{") -> org.json.JSONObject(trimmed)
                        trimmed.startsWith("[") -> org.json.JSONArray(trimmed)
                        else -> v
                    })
                }
                org.json.JSONObject().apply {
                    put("requestKey", requestKey)
                    put("data", org.json.JSONObject().apply {
                        put("source", source)
                        put("action", action)
                        put("info", infoObj)
                    })
                }.toString()
            }

            currentCoroutineContext().ensureActive()
            if (!sendRawAction("request", payload)) {
                return Result.failure(IllegalStateException("Script request was not sent"))
            }
            val rawResult = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { deferred.await() }
                ?: return Result.failure(IllegalStateException("Script request timed out"))
            currentCoroutineContext().ensureActive()
            parseScriptResponse(rawResult, source.takeIf { strictRoute }, action.takeIf { strictRoute }, parser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            synchronized(pendingLock) { pendingRequests.remove(requestKey) }
        }
    }

    /**
     * Parse the script's response.
     * Script sends: { requestKey, status: true/false, result: { source, action, data: ... } }
     */
    private fun <T> parseScriptResponse(
        raw: String,
        expectedSource: String?,
        expectedAction: String?,
        parser: (kotlinx.serialization.json.JsonObject) -> T
    ): Result<T> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val status = root["status"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
            if (!status) {
                val errorMsg = root["errorMessage"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() }
                    ?: "Script returned error (no details)"
                android.util.Log.e("UserApi", "Script response error: $errorMsg, raw=${raw.take(500)}")
                return Result.failure(Exception(errorMsg))
            }
            val result = root["result"]?.jsonObject
                ?: return Result.failure(Exception("Missing result in script response"))
            if (expectedSource != null && ((result["source"] as? JsonPrimitive)?.contentOrNull != expectedSource ||
                    (result["action"] as? JsonPrimitive)?.contentOrNull != expectedAction))
                return Result.failure(IllegalStateException("Soda response route/action mismatch"))
            when (val data = result["data"]) {
                is JsonObject -> Result.success(parser(data))
                is JsonPrimitive -> {
                    val directStr = data.contentOrNull ?: return Result.failure(Exception("Empty response data"))
                    val decoded = runCatching { json.parseToJsonElement(directStr) as? JsonObject }.getOrNull()
                    Result.success(parser(decoded ?: JsonObject(mapOf("url" to JsonPrimitive(directStr)))))
                }
                else -> Result.failure(Exception("Cannot parse response data"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
