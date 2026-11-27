package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.security.MessageDigest

/** Port of musicSdk/kg/comment.js and util.js signatureParams at upstream 0669d1b6. */
internal object KgComments {
    suspend fun get(music: MusicInfo, page: Int, limit: Int, hot: Boolean): Result<CommentResult> =
        KwKgTxCommentSupport.result {
            val actualPage = page.coerceAtLeast(1)
            val actualLimit = limit.coerceIn(1, 100)
            val hash = (music.meta as? MusicInfoMetaOnline)?.extra?.get("hash")
                ?.takeIf { it.isNotBlank() } ?: music.meta.songId
            require(hash.isNotBlank()) { "KG 评论缺少歌曲 hash" }
            val params = "dfid=0&mid=16249512204336365674023395779019&clienttime=${System.currentTimeMillis()}" +
                "&uuid=0&extdata=$hash&appid=1005&code=fc4be23b4e972707f36b8a828a93ba8a&schash=$hash" +
                "&clientver=11409&p=$actualPage&clienttoken=&pagesize=$actualLimit&ver=10&kugouid=0"
            // Sign the unencoded parameter values, exactly as signatureParams does upstream.
            val query = params.split('&').joinToString("&") { parameter ->
                val key = parameter.substringBefore('=')
                val value = parameter.substringAfter('=', "")
                "$key=${URLEncoder.encode(value, "UTF-8")}"
            }
            val method = if (hot) "topliked" else "newest"
            val body = CommentHttp.get(
                "http://m.comment.service.kugou.com/r/v1/rank/$method?$query&signature=${signature(params)}",
                mapOf("User-Agent" to USER_AGENT)
            )
            with(KwKgTxCommentSupport) {
                requireCode(body, "err_code", 0, "KG")
                val list = pageObjects(body, "list").mapIndexed { index, item ->
                    parse(item, "kg_${actualPage}_$index")
                }
                buildPage(list, count(body, "count"), actualPage, actualLimit)
            }
        }

    private fun signature(params: String): String {
        val key = "OIlwieks28dk2k092lksi2UIkp"
        val data = key + params.split('&').sorted().joinToString("") + key
        return MessageDigest.getInstance("MD5").digest(data.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun parse(item: JsonObject, fallbackId: String): CommentItem = with(KwKgTxCommentSupport) {
        var content = text(item, "content")
        for (at in objects(item, "atlist")) {
            val id = optionalText(at, "id") ?: continue
            content = content.replace("[at=$id]", "@${text(at, "name")} ")
        }
        val time = text(item, "addtime")
        val timestamp = timestamp(time)
        val data = CommentItem(
            id = optionalText(item, "id") ?: fallbackId,
            userName = decodeText(text(item, "user_name")),
            avatar = optionalText(item, "user_pic"),
            content = decodeText(content),
            time = displayTime(timestamp, time),
            likes = objectValue(item, "like")?.let { count(it, "likenum") } ?: 0,
            userId = optionalText(item, "user_id"),
            images = images(item, "images"),
            location = optionalText(item, "location"),
            replyCount = count(item, "reply_num") ?: 0,
            timestamp = timestamp
        )
        // KG returns the replying user's record plus a compact quoted parent in pcontent.
        if (text(item, "pcontent").isEmpty()) return@with data
        CommentItem(
            id = data.id,
            userName = decodeText(text(item, "puser")),
            content = decodeText(text(item, "pcontent")),
            userId = optionalText(item, "puser_id"),
            replies = listOf(data),
            replyCount = 1
        )
    }

    private const val USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/107.0.0.0 Safari/537.36 Edg/107.0.1418.24"
}
