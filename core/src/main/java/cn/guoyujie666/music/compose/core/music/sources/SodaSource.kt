package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.core.music.*
import cn.guoyujie666.music.compose.core.userapi.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

/**
 * SD metadata/playback adapter for the active, user-supplied source script.
 * No built-in service, credentials, endpoint, media or automatic external fetch.
 * IDs in the script's DTO must be strings, never JS numbers (some are > 2^53).
 */
internal class SodaSource(
    private val hasAction: (String) -> Boolean,
    private val activeBridge: suspend () -> UserApiSourceBridge?,
    private val isCurrentBridge: (UserApiSourceBridge) -> Boolean = { true },
    private val official: SodaOfficialSource = SodaOfficialSource(),
) : MusicSource {
    override val sourceId = KnownSources.SD
    override val sourceName = "汽水音乐"
    override val isEnabled: Boolean get() = true
    override val supportedQualities = listOf(KnownQualities._128K, KnownQualities._320K, KnownQualities.FLAC)
    override val supportsSongList: Boolean get() = true
    override val supportsLeaderboard: Boolean get() = true
    override val supportsComments: Boolean get() = true

    private fun unsupported(action: String) = UnsupportedOperationException(
        "汽水音乐：请启用支持 $action 的自定义音源"
    )

    private suspend fun <T> useBridge(action: String, call: suspend (UserApiSourceBridge) -> Result<T>): Result<T> {
        return try {
            currentCoroutineContext().ensureActive()
            val bridge = activeBridge() ?: return Result.failure(unsupported(action))
            if (!isCurrentBridge(bridge)) return Result.failure(IllegalStateException("Source changed"))
            val result = call(bridge)
            currentCoroutineContext().ensureActive()
            if (!isCurrentBridge(bridge)) Result.failure(IllegalStateException("Source changed")) else result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun <T> request(
        action: String, info: JsonObject,
        decode: (JsonObject, SodaRoute) -> T,
    ): Result<T> = useBridge(action) { bridge ->
        val route = bridge.apiInfo.preferredSodaRoute()
            ?: return@useBridge Result.failure(unsupported(action))
        bridge.requestSodaMetadata(route, action, info).mapCatching { decode(it, route) }
    }

    private suspend fun <T> requestBound(
        action: String, value: String, kind: SodaRefKind, info: (String) -> JsonObject,
        decode: (JsonObject, SodaRoute) -> T,
    ): Result<T> = useBridge(action) { bridge ->
        val ref = SodaCatalogRef.resolve(bridge.apiInfo, value, kind)
            ?: return@useBridge Result.failure(UnsupportedOperationException("Soda catalog identity belongs to another source"))
        bridge.requestSodaMetadata(ref.route, action, info(ref.rawId)).mapCatching { decode(it, ref.route) }
    }

    private fun pageInfo(page: Int, limit: Int, vararg fields: Pair<String, String>) = buildJsonObject {
        fields.forEach { (k, v) -> put(k, v) }
        put("page", page.coerceAtLeast(1))
        put("limit", limit.coerceIn(1, 100))
    }

    override suspend fun searchMusic(keyword: String, page: Int, limit: Int): Result<SearchResult> {
        if (!hasAction("searchMusic")) return official.searchMusic(keyword, page, limit)
        val p = page.coerceAtLeast(1); val l = limit.coerceIn(1, 100)
        return request("searchMusic", pageInfo(p, l, "keyword" to keyword)) { data, route -> SodaMetadata.search(data, p, l, route) }
    }

    override suspend fun tipSearch(keyword: String): Result<TipSearchResult> =
        if (hasAction("tipSearch")) request("tipSearch", buildJsonObject { put("keyword", keyword) }) { data, _ -> TipSearchResult(SodaMetadata.words(data)) }
        else official.tipSearch(keyword)

    override suspend fun hotSearch(): Result<List<String>> =
        if (hasAction("hotSearch")) request("hotSearch", buildJsonObject {}) { data, _ -> SodaMetadata.words(data) }
        else official.hotSearch()

    override suspend fun getSongListTags(): Result<List<SongListTag>> {
        if (!hasAction("getSongListTags") || !hasAction("getSongList") || !hasAction("getSongListDetail")) return official.getSongListTags()
        // Tags are optional. A missing declaration is not a browse error, while
        // initialization/transport errors remain Results and cancellation propagates.
        val result = request("getSongListTags", buildJsonObject {}) { data, route -> SodaMetadata.tags(data, route) }
        return if (result.exceptionOrNull() is UnsupportedOperationException)
            Result.success(emptyList()) else result
    }

    override suspend fun getSongList(sortId: String, tagId: String, page: Int): Result<List<SongListItem>> {
        if (!hasAction("getSongList") || !hasAction("getSongListDetail")) return official.getSongList(sortId, tagId, page)
        val p = page.coerceAtLeast(1)
        val makeInfo: (String) -> JsonObject = { rawTag -> pageInfo(p, 100, "sortId" to sortId, "tagId" to rawTag) }
        val decode: (JsonObject, SodaRoute) -> List<SongListItem> = { data, route ->
            SodaMetadata.playlists(data, p, route = route)
        }
        return if (tagId.isEmpty()) request("getSongList", makeInfo(""), decode)
        else requestBound("getSongList", tagId, SodaRefKind.Tag, makeInfo, decode)
    }

    override suspend fun searchSongList(keyword: String, page: Int): Result<List<SongListItem>> =
        if (!hasAction("searchSongList") || !hasAction("getSongListDetail")) official.searchSongList(keyword, page)
        else request("searchSongList", pageInfo(page, 30, "keyword" to keyword)) { data, route ->
            SodaMetadata.playlists(data, page.coerceAtLeast(1), 30, route)
        }

    override suspend fun getSongListDetail(listId: String, page: Int, limit: Int): Result<SongListDetailResult> {
        if (SodaOfficialSource.isNativeRef(listId) || listId.matches(Regex("(?:chart|album|artist)_[0-9]+")) ||
            Regex("https?://(?:qishui\\.douyin\\.com|music\\.douyin\\.com|(?:www\\.)?qishui\\.com)/").containsMatchIn(listId) ||
            !hasAction("getSongListDetail")) return official.getSongListDetail(listId, page, limit)
        val p = page.coerceAtLeast(1); val l = limit.coerceIn(1, 100)
        return requestBound("getSongListDetail", listId, SodaRefKind.Playlist,
            { raw -> pageInfo(p, l, "listId" to raw) }) { data, route -> SodaMetadata.playlistDetail(data, p, l, route) }
    }

    override suspend fun getLeaderboards(): Result<List<LeaderboardItem>> =
        if (!hasAction("getLeaderboards") || !hasAction("getLeaderboardDetail")) official.getLeaderboards()
        else request("getLeaderboards", buildJsonObject {}) { data, route -> SodaMetadata.leaderboards(data, route) }

    override suspend fun getLeaderboardDetail(boardId: String, page: Int, limit: Int): Result<SearchResult> {
        if (SodaOfficialSource.isNativeRef(boardId) || boardId.startsWith("sd__") || !hasAction("getLeaderboardDetail"))
            return official.getLeaderboardDetail(boardId, page, limit)
        val p = page.coerceAtLeast(1); val l = limit.coerceIn(1, 100)
        return requestBound("getLeaderboardDetail", boardId, SodaRefKind.Board,
            { raw -> pageInfo(p, l, "boardId" to raw) }) { data, route -> SodaMetadata.search(data, p, l, route) }
    }

    override suspend fun getMusicUrl(musicInfo: MusicInfo, quality: Quality): Result<String> =
        if (musicInfo.canonicalizeSodaAlias().source != sourceId || quality !in supportedQualities) Result.failure(unsupported("musicUrl"))
        else useBridge("musicUrl") { it.getMusicUrl(musicInfo, quality) }

    override suspend fun getLyric(musicInfo: MusicInfo): Result<LyricInfo> =
        if (musicInfo.canonicalizeSodaAlias().source != sourceId) Result.failure(unsupported("lyric"))
        else if (musicInfo.sodaTrackOrigin() == null && !hasAction("lyric")) official.getLyric(musicInfo)
        else useBridge("lyric") { it.getLyric(musicInfo) }.let { result ->
            if (result.isFailure && musicInfo.sodaTrackOrigin() == null) official.getLyric(musicInfo) else result
        }

    override suspend fun getPic(musicInfo: MusicInfo): Result<String> =
        if (musicInfo.canonicalizeSodaAlias().source != sourceId) Result.failure(unsupported("pic"))
        else if (musicInfo.sodaTrackOrigin() == null && !hasAction("pic")) official.getPic(musicInfo)
        else useBridge("pic") { it.getPic(musicInfo) }.let { result ->
            if (result.isFailure && musicInfo.sodaTrackOrigin() == null) official.getPic(musicInfo) else result
        }

    override suspend fun getHotComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
        comments("getHotComments", musicInfo, page, limit)

    override suspend fun getNewComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
        comments("getNewComments", musicInfo, page, limit)

    private suspend fun comments(action: String, song: MusicInfo, page: Int, limit: Int): Result<CommentResult> {
        if (song.canonicalizeSodaAlias().source != sourceId) return Result.failure(unsupported(action))
        if (song.sodaTrackOrigin() == null && !hasAction(action)) return if (action == "getHotComments")
            official.getHotComments(song, page, limit) else official.getNewComments(song, page, limit)
        val p = page.coerceAtLeast(1); val l = limit.coerceIn(1, 100)
        val result = useBridge(action) { bridge ->
            val route = bridge.apiInfo.sodaTrackRoute(song) ?: return@useBridge Result.failure(unsupported(action))
            bridge.requestSodaMetadata(route, action, pageInfo(p, l, "songId" to song.meta.songId))
                .mapCatching { SodaMetadata.comments(it, p, l) }
        }
        return if (result.isFailure && song.sodaTrackOrigin() == null) {
            if (action == "getHotComments") official.getHotComments(song, page, limit) else official.getNewComments(song, page, limit)
        } else result
    }
}

/** DTO parser for optional SD metadata. Only canonical app data, no provider-specific requests. */
internal object SodaMetadata {
    private val qualities = setOf(KnownQualities._128K, KnownQualities._320K, KnownQualities.FLAC)
    private fun JsonObject.string(key: String): String =
        (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
    private fun JsonObject.id(key: String): String? = string(key).takeIf(::isValidSodaId)
    private fun JsonObject.long(key: String): Long = (get(key) as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0) ?: 0L
    private fun JsonObject.items(key: String = "list"): List<JsonElement> =
        (get(key) as? JsonArray)?.take(100).orEmpty()
    private fun JsonObject.picture(key: String): String? = string(key).takeIf {
        it.length <= 2048 && (it.startsWith("https://") || it.startsWith("http://"))
    }

    private fun verifyPage(obj: JsonObject, page: Int) {
        val reported = obj["page"] ?: return
        require((reported as? JsonPrimitive)?.intOrNull == page) { "SD returned a different page" }
    }

    private fun song(obj: JsonObject, route: SodaRoute?): MusicInfo? {
        val meta = obj["meta"] as? JsonObject ?: obj
        val id = meta.id("songId") ?: return null
        val name = obj.string("name").takeIf(String::isNotBlank) ?: return null
        val types = meta.items("qualitys").mapNotNull { value ->
            val item = value as? JsonObject ?: return@mapNotNull null
            val type = item.string("type").takeIf { it in qualities } ?: return@mapNotNull null
            MusicQualityType(type, item.string("size").takeIf(String::isNotBlank))
        }.distinctBy { it.type }
        val extra = (meta["extra"] as? JsonObject)?.entries?.take(32)?.mapNotNull { (key, value) ->
            val v = (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return@mapNotNull null
            (key to v).takeIf { key.length <= 128 && v.length <= 2048 }
        }?.toMap().orEmpty().withoutSodaOrigin()
        val suppliedMusicId = obj["id"]
        if (suppliedMusicId != null && suppliedMusicId != JsonNull && obj.id("id") == null) return null
        val origin = route?.let { SodaTrackOrigin(it.apiId, it.wireSource, id, obj.id("id")) }
        if (origin != null && !origin.isValid) return null
        return MusicInfo(
            id = origin?.canonicalId() ?: "sd_$id", name = name, singer = obj.string("singer"), source = KnownSources.SD,
            interval = obj.string("interval").takeIf(String::isNotBlank),
            meta = MusicInfoMetaOnline(id, meta.string("albumName"), meta.picture("picUrl"),
                types, meta.id("albumId"), extra + origin?.asExtra().orEmpty())
        )
    }

    fun search(obj: JsonObject, page: Int, limit: Int, route: SodaRoute? = null): SearchResult {
        verifyPage(obj, page)
        val rows = obj.items().mapNotNull { (it as? JsonObject)?.let { o -> song(o, route) } }
            .distinctBy { it.id }.take(limit)
        return SearchResult(rows, obj.long("total").coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            page, limit)
    }

    fun words(obj: JsonObject): List<String> = obj.items().mapNotNull {
        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull?.takeIf(String::isNotBlank)
    }.distinct().take(30)

    private fun scoped(route: SodaRoute?, kind: SodaRefKind, id: String) =
        route?.let { SodaCatalogRef(it, kind, id).encode() } ?: id

    private fun tag(obj: JsonObject, depth: Int, route: SodaRoute?): SongListTag? {
        val id = obj.id("id") ?: return null
        val name = obj.string("name").takeIf(String::isNotBlank) ?: return null
        val children = if (depth < 2) obj.items("children").mapNotNull { (it as? JsonObject)?.let { o -> tag(o, depth + 1, route) } }
        else emptyList()
        return SongListTag(name, scoped(route, SodaRefKind.Tag, id), children.distinctBy { it.id })
    }

    fun tags(obj: JsonObject, route: SodaRoute? = null): List<SongListTag> =
        obj.items().mapNotNull { (it as? JsonObject)?.let { o -> tag(o, 0, route) } }.distinctBy { it.id }

    fun playlists(obj: JsonObject, page: Int, limit: Int = 100, route: SodaRoute? = null): List<SongListItem> {
        verifyPage(obj, page)
        return obj.items().mapNotNull {
            val item = it as? JsonObject ?: return@mapNotNull null
            val id = item.id("id") ?: return@mapNotNull null
            val name = item.string("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
            SongListItem(scoped(route, SodaRefKind.Playlist, id), name, item.picture("pic"), item.long("playCount"), item.string("author"),
                item.string("desc"), KnownSources.SD)
        }.distinctBy { it.id }.take(limit)
    }

    fun playlistDetail(obj: JsonObject, page: Int, limit: Int, route: SodaRoute? = null): SongListDetailResult {
        val search = search(obj, page, limit, route)
        val info = obj["info"] as? JsonObject ?: JsonObject(emptyMap())
        return SongListDetailResult(search.list, search.total, page, limit,
            SongListDetailInfo(info.string("name"), info.picture("pic"), info.string("desc"),
                info.string("author"), info.long("playCount")))
    }

    fun leaderboards(obj: JsonObject, route: SodaRoute? = null): List<LeaderboardItem> = obj.items().mapNotNull {
        val item = it as? JsonObject ?: return@mapNotNull null
        val id = item.id("id") ?: return@mapNotNull null
        val name = item.string("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
        LeaderboardItem(scoped(route, SodaRefKind.Board, id), name, item.picture("pic"))
    }.distinctBy { it.id }

    private fun comment(obj: JsonObject, depth: Int): CommentItem? {
        val id = obj.id("id") ?: return null
        val replies = if (depth < 1) obj.items("replies").mapNotNull { (it as? JsonObject)?.let { o -> comment(o, depth + 1) } }
        else emptyList()
        return CommentItem(id, obj.string("userName"), obj.picture("avatar"), obj.string("content"),
            obj.string("time"), obj.long("likes").coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            obj.id("userId"), emptyList(), obj.string("location").takeIf(String::isNotBlank),
            replies, obj.long("replyCount").coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            obj.long("timestamp").takeIf { it > 0 })
    }

    fun comments(obj: JsonObject, page: Int, limit: Int): CommentResult {
        verifyPage(obj, page)
        val items = obj.items().mapNotNull { (it as? JsonObject)?.let { o -> comment(o, 0) } }.distinctBy { it.id }.take(limit)
        return CommentResult(items, obj.long("total").coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            page, items.isNotEmpty() && ((obj["hasMore"] as? JsonPrimitive)?.booleanOrNull == true))
    }
}
