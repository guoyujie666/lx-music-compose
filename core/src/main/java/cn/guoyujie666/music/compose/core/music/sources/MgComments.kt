package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.array
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.count
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.id
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.obj
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.string
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.URLEncoder

/** Port of mg/comment.js and songId.js + musicInfo.js at upstream 0669d1b. */
internal class MgComments {
    private data class Key(val songId: String, val limit: Int)
    private val mutex = Mutex()
    // Both tabs resolve the ID concurrently, so the cache itself must tolerate parallel access.
    private val songIds = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val lastCommentIds = mutableMapOf<Key, Map<Int, String>>()
    private val headers = mapOf("User-Agent" to
        "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1")

    suspend fun hot(music: MusicInfo, page: Int, limit: Int): Result<CommentResult> = WyMgCommentSupport.result {
        WyMgCommentSupport.validatePage(page, limit)
        // Hot comments are offset-based and share no cursor state, so they must not wait
        // behind the newest-comments request.
        val id = songId(music)
        val response = CommentHttp.get(url(mapOf(
            "pageSize" to limit.toString(), "queryType" to "2", "resourceId" to id,
            "resourceType" to "2", "hotCommentStart" to ((page - 1L) * limit).toString()
        )), headers)
        checkCode(response)
        val data = response.obj("data") ?: JsonObject(emptyMap())
        val list = parse(data.array("hotComments"))
        val total = data.count("cfgHotCount")
        CommentResult(list, total, page, (page.toLong() * limit) < total)
    }

    suspend fun newest(music: MusicInfo, page: Int, limit: Int): Result<CommentResult> = WyMgCommentSupport.result {
        WyMgCommentSupport.validatePage(page, limit)
        mutex.withLock {
            val id = songId(music)
            val key = Key(id, limit)
            val previous = lastCommentIds[key]
            val commentId = if (page == 1) "" else previous?.get(page)?.takeIf(String::isNotBlank)
                ?: throw IOException("请先加载该歌曲及每页数量的上一页评论")
            val response = CommentHttp.get(url(mapOf(
                "pageSize" to limit.toString(), "queryType" to "1", "resourceId" to id,
                "resourceType" to "2", "commentId" to commentId
            )), headers)
            checkCode(response)
            val data = response.obj("data") ?: JsonObject(emptyMap())
            val raw = data.array("comments")
            val list = parse(raw)
            val total = data.count("commentNums")
            // Cursor must be the API's last raw commentId, never a locally generated display ID.
            val nextId = (raw?.lastOrNull() as? JsonObject)?.string("commentId")?.takeIf(String::isNotBlank)
            val hasMore = nextId != null && (page.toLong() * limit) < total
            val result = CommentResult(list, total, page, hasMore)
            val updated = if (page == 1) mutableMapOf() else previous.orEmpty().toMutableMap()
            updated[page] = commentId
            if (nextId == null) updated.remove(page + 1) else updated[page + 1] = nextId
            // A refresh resets only this song/limit after success; errors leave all cursors retryable.
            lastCommentIds[key] = updated
            result
        }
    }

    private fun url(params: Map<String, String>): String =
        "https://app.c.nf.migu.cn/MIGUM3.0/user/comment/stack/v1.0?" + params.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }

    private fun checkCode(response: JsonObject) {
        if ((response.string("code") ?: response.string("returnCode")) != "000000") {
            throw IOException("咪咕评论请求失败（code=${response.string("code") ?: response.string("returnCode")}）")
        }
    }

    /** Existing Kotlin metadata stores copyrightId as songId; only explicit distinct IDs bypass lookup. */
    private suspend fun songId(music: MusicInfo): String {
        val extra = (music.meta as? MusicInfoMetaOnline)?.extra.orEmpty()
        val copyrightId = extra["copyrightId"]?.takeIf(String::isNotBlank)
            ?: music.meta.songId.takeIf(String::isNotBlank)
            ?: music.id.removePrefix("mg_").takeIf(String::isNotBlank)
            ?: throw IOException("咪咕歌曲版权 ID 为空")
        val explicit = sequenceOf(extra["songId"], extra["songmid"], extra["mgSongId"],
            music.meta.songId.takeIf { extra["copyrightId"] != null })
            .filterNotNull().firstOrNull { it != copyrightId && it.isNotEmpty() && it.all(Char::isDigit) }
        if (explicit != null) return explicit
        songIds[copyrightId]?.let { return it }
        // Same endpoint, POST form and resource[].songId mapping as upstream musicInfo.getMusicInfo.
        val response = CommentHttp.postForm(
            "https://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do?resourceType=2",
            mapOf("resourceId" to copyrightId), headers
        )
        checkCode(response)
        val resources = response.obj("data")?.array("resource") ?: response.array("resource") ?: response.array("data")
        val objects = resources.orEmpty().mapNotNull { it as? JsonObject }
        val resource = objects.firstOrNull { it.string("copyrightId") == copyrightId }
            ?: objects.singleOrNull()?.takeIf { it.string("copyrightId").isNullOrBlank() }
            ?: throw IOException("咪咕歌曲映射缺少匹配版权 ID")
        val resolved = resource.string("songId")?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?: throw IOException("咪咕歌曲映射缺少数字 songId")
        songIds[copyrightId] = resolved
        return resolved
    }

    private fun parse(raw: JsonArray?): List<CommentItem> = raw.orEmpty().mapNotNull { element ->
        (element as? JsonObject)?.let { parseItem(it, false, 0) }
    }

    private fun parseItem(item: JsonObject, reply: Boolean, depth: Int): CommentItem {
        val user = item.obj("user") ?: JsonObject(emptyMap())
        val rawContent = item.string(if (reply) "replyInfo" else "commentInfo") ?: item.string("content")
        val rawTime = item.string(if (reply) "replyTime" else "commentTime") ?: item.string("time")
        val timestamp = WyMgCommentSupport.timestamp(rawTime)
        val replies = if (depth >= 8) emptyList() else item.array("replyComments").orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.let { parseItem(it, true, depth + 1) }
        }
        return CommentItem(
            id = item.id("mg", if (reply) "replyId" else "commentId", "commentId", "replyId", "id"),
            userName = WyMgCommentSupport.text(user.string("nickName") ?: user.string("nickname")),
            avatar = sequenceOf("middleIcon", "bigIcon", "smallIcon").mapNotNull { user.string(it)?.takeIf(String::isNotBlank) }.firstOrNull(),
            content = WyMgCommentSupport.text(rawContent),
            time = rawTime?.takeUnless { it.toLongOrNull() != null } ?: WyMgCommentSupport.formattedTime(timestamp),
            likes = item.obj("opNumItem")?.count("thumbNum") ?: item.count("likedCount"), userId = user.string("userId"),
            images = WyMgCommentSupport.images(item, rawContent),
            location = item.obj("ipLocation")?.string("location") ?: item.string("location"),
            replies = replies, replyCount = maxOf(item.count("replyTotalCount"), replies.size), timestamp = timestamp
        )
    }
}
