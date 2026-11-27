package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.CommentHttp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.array
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.count
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.flag
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.id
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.obj
import cn.guoyujie666.music.compose.core.music.sources.WyMgCommentSupport.string
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

/** Port of wy/comment.js at upstream 0669d1b, with transactional, per-song/limit cursors. */
internal class WyComments(
    private val weapi: (Map<String, JsonElement>) -> String,
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class Key(val songId: String, val limit: Int)
    private data class CursorRequest(val cursor: JsonPrimitive, val orderType: Int, val offset: Long)
    private data class CursorState(
        val page: Int,
        val cursor: JsonPrimitive?,
        val requests: Map<Int, CursorRequest>
    )
    private val cursorMutex = Mutex()
    private val cursors = mutableMapOf<Key, CursorState>()
    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36",
        "Origin" to "https://music.163.com", "Referer" to "https://music.163.com/"
    )

    suspend fun hot(music: MusicInfo, page: Int, limit: Int): Result<CommentResult> = WyMgCommentSupport.result {
        WyMgCommentSupport.validatePage(page, limit)
        val rid = "R_SO_4_${songId(music)}"
        val response = post("https://music.163.com/weapi/v1/resource/hotcomments/${URLEncoder.encode(rid, "UTF-8")}", mapOf(
            "rid" to JsonPrimitive(rid), "limit" to JsonPrimitive(limit),
            "offset" to JsonPrimitive((page - 1L) * limit), "beforeTime" to JsonPrimitive(now().toString())
        ))
        val list = parse(response.array("hotComments"))
        val total = response.count("total")
        CommentResult(list, total, page, response.flag("hasMore") ?: ((page.toLong() * limit) < total))
    }

    suspend fun newest(music: MusicInfo, page: Int, limit: Int): Result<CommentResult> = WyMgCommentSupport.result {
        WyMgCommentSupport.validatePage(page, limit)
        val id = songId(music)
        cursorMutex.withLock {
            val key = Key(id, limit)
            val previous = cursors[key]
            val request = when {
                page == 1 -> CursorRequest(JsonPrimitive(now()), 1, 0)
                previous == null -> throw IOException("请先加载该歌曲及每页数量的第一页评论")
                previous.requests.containsKey(page) -> previous.requests.getValue(page)
                previous.cursor == null -> throw IOException("网易评论响应未包含下一页游标")
                page > previous.page -> CursorRequest(previous.cursor, 1, (page - previous.page - 1L) * limit)
                else -> CursorRequest(previous.cursor, 0, (previous.page - page - 1L) * limit)
            }
            val rid = "R_SO_4_$id"
            val response = post("https://music.163.com/weapi/comment/resource/comments/get", mapOf(
                "cursor" to request.cursor, "offset" to JsonPrimitive(request.offset),
                "orderType" to JsonPrimitive(request.orderType), "pageNo" to JsonPrimitive(page),
                "pageSize" to JsonPrimitive(limit), "rid" to JsonPrimitive(rid), "threadId" to JsonPrimitive(rid)
            ))
            val data = response.obj("data") ?: JsonObject(emptyMap())
            val list = parse(data.array("comments"))
            val total = data.count("totalCount")
            val result = CommentResult(list, total, page, data.flag("hasMore") ?: data.flag("more") ?: ((page.toLong() * limit) < total))
            val next = (data["cursor"] as? JsonPrimitive)?.takeIf { it.contentOrNull?.isNotBlank() == true }
            // Commit only after a successful response and decoding; a failed retry retains the same input.
            val requests = if (page == 1) mutableMapOf() else previous?.requests.orEmpty().toMutableMap()
            requests[page] = request
            cursors[key] = CursorState(page, next, requests)
            result
        }
    }

    private suspend fun post(url: String, data: Map<String, JsonElement>): JsonObject {
        // Existing WySource.weapi returns an encoded query. CommentHttp encodes raw fields once.
        val form = weapi(data).split('&').associate { part ->
            val pair = part.split('=', limit = 2)
            URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        }
        val response = CommentHttp.postForm(url, form, headers)
        if (response.string("code") != "200") throw IOException("网易评论请求失败（code=${response.string("code")}）")
        return response
    }

    private fun songId(music: MusicInfo): String = music.meta.songId.removePrefix("wy_").trim()
        .ifEmpty { music.id.removePrefix("wy_").trim() }
        .also { require(it.isNotEmpty()) { "网易歌曲 ID 为空" } }

    private fun parse(raw: JsonArray?): List<CommentItem> = raw.orEmpty().mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val own = parseItem(item)
        // Upstream presents a quoted parent as the root, with the current comment as its reply.
        val parent = item.array("beReplied")?.firstOrNull() as? JsonObject
        if (parent == null) own else {
            val root = parseItem(parent, "beRepliedCommentId")
            // Keep the current comment's row ID, as upstream does; several replies may quote one parent.
            root.copy(id = own.id, timestamp = root.timestamp ?: own.timestamp,
                replies = listOf(own), replyCount = maxOf(root.replyCount, 1))
        }
    }

    private fun parseItem(item: JsonObject, idKey: String = "commentId"): CommentItem {
        val user = item.obj("user") ?: JsonObject(emptyMap())
        val rawContent = item.string("content")
        val timestamp = WyMgCommentSupport.timestamp(item.string("time"))
        val content = emojis.fold(WyMgCommentSupport.text(rawContent)) { text, (name, emoji) -> text.replace("[$name]", emoji) }
        return CommentItem(
            id = item.id("wy", idKey, "commentId", "id"),
            userName = WyMgCommentSupport.text(user.string("nickname")), avatar = user.string("avatarUrl"),
            content = content, time = item.string("timeStr") ?: WyMgCommentSupport.formattedTime(timestamp),
            likes = item.count("likedCount"), userId = user.string("userId"),
            images = WyMgCommentSupport.images(item, rawContent), location = item.obj("ipLocation")?.string("location"),
            replyCount = maxOf(item.count("replyCount"), item.count("replyTotalCount")), timestamp = timestamp
        )
    }

    private companion object {
        val emojis = listOf(
            "大笑" to "😃", "可爱" to "😊", "憨笑" to "☺️", "色" to "😍", "亲亲" to "😙", "惊恐" to "😱", "流泪" to "😭",
            "亲" to "😚", "呆" to "😳", "哀伤" to "😔", "呲牙" to "😁", "吐舌" to "😝", "撇嘴" to "😒", "怒" to "😡",
            "奸笑" to "😏", "汗" to "😓", "痛苦" to "😖", "惶恐" to "😰", "生病" to "😨", "口罩" to "😷", "大哭" to "😂",
            "晕" to "😵", "发怒" to "👿", "开心" to "😄", "鬼脸" to "😜", "皱眉" to "😞", "流感" to "😢", "爱心" to "❤️",
            "心碎" to "💔", "钟情" to "💘", "星星" to "⭐️", "生气" to "💢", "便便" to "💩", "强" to "👍", "弱" to "👎",
            "拜" to "🙏", "牵手" to "👫", "跳舞" to "👯‍♀️", "禁止" to "🙅‍♀️", "这边" to "💁‍♀️", "爱意" to "💏", "示爱" to "👩‍❤️‍👨",
            "嘴唇" to "👄", "狗" to "🐶", "猫" to "🐱", "猪" to "🐷", "兔子" to "🐰", "小鸡" to "🐤", "公鸡" to "🐔",
            "幽灵" to "👻", "圣诞" to "🎅", "外星" to "👽", "钻石" to "💎", "礼物" to "🎁", "男孩" to "👦", "女孩" to "👧",
            "蛋糕" to "🎂", "18" to "🔞", "圈" to "⭕", "叉" to "❌"
        )
    }
}
