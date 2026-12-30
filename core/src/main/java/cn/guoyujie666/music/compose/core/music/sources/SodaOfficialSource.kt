package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.core.music.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Built-in Soda catalog adapter. Playback URLs still come from the selected user API. */
internal class SodaOfficialSource(private val api: SodaOfficialApi = SodaOfficialApi()) : MusicSource {
    override val sourceId = KnownSources.SD
    override val sourceName = "汽水音乐"
    override val isEnabled = true
    override val supportedQualities = listOf(KnownQualities._128K, KnownQualities._320K, KnownQualities.FLAC)
    override val supportsSongList = true
    override val supportsLeaderboard = true
    override val supportsComments = true

    companion object {
        private const val PREFIX = "sd-native:"
        private val boards = listOf(
            LeaderboardItem("${PREFIX}board:7036274230471712007", "热歌榜"),
            LeaderboardItem("${PREFIX}board:7060812597884869927", "新歌榜"),
            LeaderboardItem("${PREFIX}board:7061475546400005410", "欧美榜"),
        )
        private val qualityMap = mapOf("low" to "128k", "medium" to "128k", "higher" to "128k", "highest" to "320k", "lossless" to "flac")
        private val qualityOrder = listOf("128k", "320k", "flac")

        internal fun isNativeRef(id: String) = id.startsWith(PREFIX)
        internal fun nativeRef(kind: String, id: String) = "$PREFIX$kind:$id"
        private fun rawRef(ref: String, kind: String): String = ref.removePrefix("$PREFIX$kind:").also {
            require(ref.startsWith("$PREFIX$kind:") && it.matches(Regex("[0-9]+"))) { "无效的汽水音乐 ID" }
        }

        internal fun coverUrl(cover: JsonObject?): String? {
            val first = (cover.array("urls").firstOrNull() as? JsonPrimitive)?.contentOrNull ?: return null
            val uri = cover.value("uri")
            return if (cover?.get("need_complete_url")?.jsonPrimitive?.booleanOrNull == true || uri.isEmpty()) first
                else "${first}${uri}~c5_480x480.jpg"
        }

        internal fun unwrap(item: JsonObject): JsonObject {
            val entity = item.obj("entity")
            return entity.obj("track_wrapper").obj("track").takeIf { it.isNotEmpty() }
                ?: entity.obj("track").takeIf { it.isNotEmpty() }
                ?: item.obj("track").takeIf { it.isNotEmpty() } ?: item
        }

        internal fun track(item: JsonObject): MusicInfo? {
            val track = unwrap(item)
            val id = track.value("id").takeIf { it.matches(Regex("[0-9]+")) } ?: return null
            val name = track.value("name").takeIf { it.isNotBlank() } ?: return null
            val album = track.obj("album")
            val qualities = linkedMapOf<String, String?>()
            val labels = track.obj("label_info")
            val qualityInfo = labels.obj("quality_info").takeIf { it.isNotEmpty() } ?: labels.obj("quality_map")
            qualityInfo.keys.forEach { qualityMap[it]?.let { type -> qualities[type] = null } }
            track.array("bit_rates").forEach { element ->
                val rate = element as? JsonObject ?: return@forEach
                val type = qualityMap[rate.value("quality")] ?: return@forEach
                val size = rate.number("size")
                qualities[type] = if (size > 0) String.format(Locale.ROOT, "%.2fM", size / 1048576.0) else null
            }
            if (qualities.isEmpty()) qualities["128k"] = null
            val duration = track.number("duration").coerceAtLeast(0) / 1000
            val singer = track.array("artists").mapNotNull { (it as? JsonObject)?.value("name")?.takeIf(String::isNotBlank) }.joinToString("、")
            return MusicInfo(
                id = "sd_$id", name = name, singer = singer, source = KnownSources.SD,
                interval = "${duration / 60}:${(duration % 60).toString().padStart(2, '0')}",
                meta = MusicInfoMetaOnline(id, album.value("name"), coverUrl(album.obj("url_cover")).orEmpty().ifEmpty { coverUrl(track.obj("url_cover")) },
                    qualityOrder.mapNotNull { type -> qualities[type]?.let { MusicQualityType(type, it) } ?: if (type in qualities) MusicQualityType(type) else null },
                    album.value("id"), mapOf(NATIVE_SODA_TRACK to "1"))
            )
        }

        internal fun tracks(items: JsonArray): List<MusicInfo> = items.mapNotNull { (it as? JsonObject)?.let(::track) }.distinctBy { it.id }

        internal fun playlist(item: JsonObject): SongListItem? {
            val id = item.value("id").takeIf { it.matches(Regex("[0-9]+")) } ?: return null
            return SongListItem(nativeRef("playlist", id), item.value("title").ifEmpty { item.value("name") },
                coverUrl(item.obj("url_cover")), item.number("count_tracks"),
                item.obj("owner").value("nickname").ifEmpty { item.obj("owner").value("name") },
                item.value("desc").ifEmpty { item.value("intro") }, KnownSources.SD)
        }

        private fun parseSearchGroup(body: JsonObject, groupId: String): JsonObject {
            require(body["result_groups"] is JsonArray) { "汽水音乐搜索失败" }
            return body.array("result_groups").mapNotNull { it as? JsonObject }.firstOrNull { it.value("id") == groupId }
                ?: JsonObject(emptyMap())
        }

        private val lineTag = Regex("^\\[(\\d+):(\\d{2})(?:\\.(\\d{1,3}))?\\]")
        private val commaTag = Regex("^\\[(\\d+),\\d+\\](.*)$")
        private val metadataTag = Regex("^\\[(?:ar|ti|al|by|offset):")
        private val wordTag = Regex("<(\\d+),(\\d+),\\d+>")
        private val simpleWordTag = Regex("<\\d+,\\d+>")
        private fun msTag(ms: Long): String = "[${(ms / 60000).toString().padStart(2, '0')}:${((ms / 1000) % 60).toString().padStart(2, '0')}.${(ms % 1000).toString().padStart(3, '0')}]"

        internal fun parseLines(raw: String): Pair<String, String> {
            val normal = mutableListOf<String>(); val word = mutableListOf<String>()
            raw.replace("\r", "").lineSequence().forEach { original ->
                val line = original.trim()
                val timed = commaTag.matchEntire(line)
                when {
                    timed != null -> {
                        val tag = msTag(timed.groupValues[1].toLongOrNull() ?: 0)
                        val words = timed.groupValues[2].replace(wordTag, "<$1,$2>")
                        normal += tag + words.replace(simpleWordTag, "")
                        if (simpleWordTag.containsMatchIn(words)) word += tag + words
                    }
                    lineTag.containsMatchIn(line) -> {
                        val match = lineTag.find(line)!!
                        val g = match.groupValues
                        normal += "[${g[1].padStart(2, '0')}:${g[2]}.${g[3].padEnd(3, '0')}]" + line.substring(match.range.last + 1)
                    }
                    metadataTag.containsMatchIn(line) -> { normal += line; word += line }
                }
            }
            return normal.joinToString("\n") to word.joinToString("\n")
        }

        internal fun lyric(raw: JsonObject): LyricInfo {
            val content = raw.value("content")
            val (plain, word) = parseLines(content)
            val times = plain.lineSequence().mapNotNull { lineTag.find(it)?.value }.toList()
            val translations = raw.obj("lang_translations")
            val preferred = listOf("ZH-HANS-CN", "ZH-HANS", "ZH-CN", "ZH").firstNotNullOfOrNull { wanted ->
                translations.entries.firstOrNull { it.key.uppercase() == wanted }?.value as? JsonObject
            } ?: translations.entries.firstOrNull { it.key.startsWith("zh", ignoreCase = true) }?.value as? JsonObject
            var translated = preferred?.value("content").orEmpty()
            if (translated.isEmpty()) {
                val encoded = Regex("\\[language:([A-Za-z0-9+/=]+)\\]").find(content)?.groupValues?.get(1)
                if (encoded != null) runCatching {
                    val decoded = String(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT), Charsets.UTF_8)
                    val entries = Json.parseToJsonElement(decoded).jsonObject.array("content")
                    val rows = (entries.firstOrNull { (it as? JsonObject)?.value("type") == "1" } as? JsonObject)?.array("lyricContent")
                    translated = times.mapIndexed { index, time -> time + (rows?.getOrNull(index) as? JsonArray).orEmpty().joinToString("") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() } }.joinToString("\n")
                }
            }
            val translationLines = parseLines(translated).first.lineSequence().filter { lineTag.containsMatchIn(it) && it.replace(lineTag, "").isNotBlank() }.toList()
            val aligned = translationLines.mapIndexed { index, line ->
                if (translationLines.size == times.size) line.replaceFirst(lineTag, times[index]) else line
            }.joinToString("\n")
            return LyricInfo(plain, aligned.ifBlank { null }, lxlyric = word.ifBlank { null })
        }

        internal fun comment(item: JsonObject, depth: Int = 0): CommentItem {
            val seconds = item.number("time_created")
            val millis = seconds * 1000
            val user = item.obj("user")
            return CommentItem(
                id = item.value("id"), userName = user.value("nickname"),
                avatar = coverUrl(user.obj("medium_avatar_url")) ?: coverUrl(user.obj("thumb_avatar_url")),
                content = item.value("content"), time = if (seconds > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis)) else "",
                likes = item.number("count_digged").coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), userId = user.value("id"),
                images = item.array("image_list").mapNotNull { image -> (image as? JsonObject)?.let { coverUrl(it.obj("medium_url")) ?: coverUrl(it.obj("origin_url")) } },
                location = item.value("ip_label"),
                replies = if (depth == 0) item.array("replies").mapNotNull { (it as? JsonObject)?.let { reply -> comment(reply, 1) } } else emptyList(),
                replyCount = item.number("count_reply").coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), timestamp = millis,
            )
        }
    }

    private val songs = SodaPager<MusicInfo> { keyword, cursor ->
        val group = parseSearchGroup(api.search("track", keyword, cursor), "tracks")
        SodaPager.Page(tracks(group.array("data")), group.value("next_cursor"), group.value("has_more") == "true")
    }
    private val lists = SodaPager<SongListItem> { keyword, cursor ->
        val group = parseSearchGroup(api.search("playlist", keyword, cursor), "playlists")
        SodaPager.Page(group.array("data").mapNotNull { (it as? JsonObject)?.obj("entity")?.obj("playlist")?.let(::playlist) },
            group.value("next_cursor"), group.value("has_more") == "true")
    }
    private val playlistInfo = ConcurrentHashMap<String, SongListDetailInfo>()
    private val details = SodaPager<MusicInfo> { id, cursor ->
        val body = api.request("/luna/playlist/detail", body = buildJsonObject {
            put("cursor", cursor); put("feed_playlist_extra", buildJsonObject {}); put("playlist_id", id)
        })
        require(body["playlist"] is JsonObject) { "汽水音乐歌单获取失败" }
        playlist(body.obj("playlist"))?.let { item ->
            playlistInfo[id] = SongListDetailInfo(item.name, item.pic, item.desc, item.author, item.playCount)
        }
        require(body["media_resources"] is JsonArray || body["tracks"] is JsonArray) { "汽水音乐歌单获取失败" }
        val rows = body.array("media_resources").takeIf { it.isNotEmpty() } ?: body.array("tracks")
        SodaPager.Page(tracks(rows), body.value("next_cursor"), body.value("next_cursor").isNotEmpty(), body.obj("playlist").value("count_tracks").toIntOrNull())
    }
    private val artists = SodaPager<MusicInfo> { id, cursor ->
        val body = api.request("/luna/artists/$id/tracks", mapOf("cursor" to cursor.ifEmpty { "0" }, "count" to "50", "sort_type" to "0"))
        require(body["tracks"] is JsonArray) { "汽水音乐歌手歌曲获取失败" }
        SodaPager.Page(tracks(body.array("tracks")), body.value("next_cursor"), body.value("has_more") == "true")
    }
    private val comments = SodaPager<CommentItem> { key, cursor ->
        val (id, sort, count) = key.split('|')
        val body = api.request("/luna/comments", mapOf("group_id" to id, "cursor" to cursor,
            "count" to count, "group_type" to "0", "image_strategy" to "2", "sort_type" to sort))
        require(body["comments"] == null || body["comments"] is JsonArray) { "汽水音乐评论获取失败" }
        SodaPager.Page(body.array("comments").mapNotNull { (it as? JsonObject)?.let(::comment) },
            body.value("cursor"), body.value("has_more") == "true", body.value("count").toIntOrNull())
    }

    private suspend inline fun <T> attempt(crossinline block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    override suspend fun searchMusic(keyword: String, page: Int, limit: Int) = attempt {
        val (items, total) = songs.get(keyword, page, limit)
        SearchResult(items, total, page, limit)
    }
    override suspend fun tipSearch(keyword: String) = attempt {
        val body = api.request("/luna/sug", mapOf("q" to keyword, "sug_scene" to "main", "sug_search_id" to System.currentTimeMillis().toString()))
        TipSearchResult(body.array("sugs").mapNotNull { (it as? JsonObject)?.value("suggestion")?.takeIf(String::isNotBlank) })
    }
    override suspend fun hotSearch() = attempt {
        val body = api.request("/luna/search-block", body = buildJsonObject { put("from_query", ""); put("includes", buildJsonArray { add("search_chart") }) })
        body.obj("search_chart_block").array("charts").flatMap { (it as? JsonObject)?.array("content").orEmpty() }
            .mapNotNull { (it as? JsonObject)?.value("keyword")?.takeIf(String::isNotBlank) }.distinct().take(20)
    }
    override suspend fun getSongListTags() = Result.success(emptyList<SongListTag>())
    override suspend fun getSongList(sortId: String, tagId: String, page: Int) = Result.success(
        if (page == 1) boards.map { SongListItem(nativeRef("chart", it.id.substringAfterLast(':')), it.name, author = "汽水音乐", source = KnownSources.SD) } else emptyList()
    )
    override suspend fun searchSongList(keyword: String, page: Int) = attempt { lists.get(keyword, page, 30).first }

    override suspend fun getSongListDetail(listId: String, page: Int, limit: Int) = attempt {
        val (kind, id) = parseCatalogId(listId)
        val info: SongListDetailInfo
        val result: Pair<List<MusicInfo>, Int>
        when (kind) {
            "chart" -> {
                val board = getLeaderboardDetail(nativeRef("board", id), page, limit).getOrThrow()
                info = SongListDetailInfo(name = boards.firstOrNull { it.id.endsWith(":$id") }?.name.orEmpty(), author = "汽水音乐")
                result = board.list to board.total
            }
            "album" -> {
                val body = api.request("/luna/albums/$id")
                require(body["album_info"] is JsonObject && body["tracks"] is JsonArray) { "汽水音乐专辑获取失败" }
                val album = body.obj("album_info")
                val all = tracks(body.array("tracks"))
                info = SongListDetailInfo(album.value("name"), coverUrl(album.obj("url_cover")), album.value("intro"),
                    album.array("artists").mapNotNull { (it as? JsonObject)?.value("name") }.joinToString("、"))
                result = all.drop((page - 1) * limit).take(limit) to all.size
            }
            "artist" -> {
                info = SongListDetailInfo()
                result = artists.get(id, page, limit)
            }
            else -> {
                result = details.get(id, page, limit)
                info = playlistInfo[id] ?: SongListDetailInfo()
            }
        }
        SongListDetailResult(result.first, result.second, page, limit, info)
    }

    private suspend fun parseCatalogId(input: String): Pair<String, String> {
        val text = input.trim()
        Regex("^sd-native:(playlist|chart|album|artist):([0-9]+)$").matchEntire(text)?.let { return it.groupValues[1] to it.groupValues[2] }
        Regex("^(?:(chart|album|artist)_)?([0-9]+)$").matchEntire(text)?.let { return (it.groupValues[1].ifEmpty { "playlist" }) to it.groupValues[2] }
        val official = Regex("https?://(?:qishui\\.douyin\\.com|music\\.douyin\\.com|(?:www\\.)?qishui\\.com)/[^\\s<>\"“”]+")
        var url = official.find(text)?.value ?: error("无效的汽水音乐歌单链接或 ID")
        for (hop in 0 until 5) {
            val query = Regex("[?&](playlist_id|album_id|artist_id|chart_id)=([0-9]+)").find(url)
            if (query != null) return query.groupValues[1].removeSuffix("_id") to query.groupValues[2]
            val path = Regex("/(playlist|album|artist|chart)s?/([0-9]+)").find(url)
            if (path != null) return path.groupValues[1] to path.groupValues[2]
            val next = api.followShareRedirect(url) ?: break
            if (!official.matches(next) || next == url) break
            url = next
        }
        error("无法解析汽水音乐分享链接")
    }

    override suspend fun getLeaderboards() = Result.success(boards)
    override suspend fun getLeaderboardDetail(boardId: String, page: Int, limit: Int) = attempt {
        val id = if (boardId.startsWith("sd__")) boardId.removePrefix("sd__") else rawRef(boardId, "board")
        require(boards.any { it.id.endsWith(":$id") }) { "未知汽水音乐排行榜" }
        val chart = api.request("/luna/charts/$id").obj("chart")
        require(chart["track_ranks"] is JsonArray) { "汽水音乐排行榜获取失败" }
        val all = tracks(chart.array("track_ranks"))
        SearchResult(all.drop((page - 1) * limit).take(limit), all.size, page, limit)
    }

    override suspend fun getMusicUrl(musicInfo: MusicInfo, quality: Quality): Result<String> =
        Result.failure(UnsupportedOperationException("汽水音乐播放地址需自定义音源"))
    override suspend fun getLyric(musicInfo: MusicInfo) = attempt {
        val body = api.track(musicInfo.meta.songId)
        val raw = body.obj("lyric")
        require(raw.value("content").isNotBlank()) { "汽水音乐暂无歌词" }
        lyric(raw)
    }
    override suspend fun getPic(musicInfo: MusicInfo) = attempt {
        musicInfo.meta.picUrl?.takeIf(String::isNotBlank) ?: run {
            val item = api.track(musicInfo.meta.songId).obj("track")
            coverUrl(item.obj("album").obj("url_cover")) ?: coverUrl(item.obj("url_cover")) ?: error("汽水音乐封面获取失败")
        }
    }
    override suspend fun getHotComments(musicInfo: MusicInfo, page: Int, limit: Int) = getComments(musicInfo, "smart_hot", page, limit)
    override suspend fun getNewComments(musicInfo: MusicInfo, page: Int, limit: Int) = getComments(musicInfo, "time", page, limit)
    private suspend fun getComments(musicInfo: MusicInfo, sort: String, page: Int, limit: Int) = attempt {
        val (items, total) = comments.get("${musicInfo.meta.songId}|$sort|$limit", page, limit)
        CommentResult(items, total, page, items.size == limit && page * limit < total)
    }
}
