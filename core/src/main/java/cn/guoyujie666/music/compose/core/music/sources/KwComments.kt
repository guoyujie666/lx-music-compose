package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.CommentHttp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/** Port of musicSdk/kw/comment.js at upstream 0669d1b6. */
internal object KwComments {
    suspend fun get(music: MusicInfo, page: Int, limit: Int, hot: Boolean): Result<CommentResult> =
        KwKgTxCommentSupport.result {
            val actualPage = page.coerceAtLeast(1)
            val actualLimit = limit.coerceIn(1, 100)
            val songId = music.meta.songId.removePrefix("MUSIC_").ifBlank {
                music.id.removePrefix("kw_").removePrefix("MUSIC_")
            }
            require(songId.isNotBlank()) { "KW 评论缺少歌曲 ID" }
            val type = if (hot) "get_rec_comment" else "get_comment"
            val offset = (actualPage - 1L) * actualLimit
            val url = "http://ncomment.kuwo.cn/com.s?f=web&type=$type&aapiver=1&prod=kwplayer_ar_10.5.2.0" +
                "&digest=15&sid=${URLEncoder.encode(songId, "UTF-8")}&start=$offset&msgflag=1&count=$actualLimit&newver=3&uid=0"
            val body = CommentHttp.get(url, mapOf("User-Agent" to "Dalvik/2.1.0 (Linux; U; Android 9;)"))
            with(KwKgTxCommentSupport) {
                requireCode(body, "code", 200, "KW")
                val listKey = if (hot) "hot_comments" else "comments"
                val totalKey = if (hot) "hot_comments_counts" else "comments_counts"
                val list = pageObjects(body, listKey).mapIndexed { index, item ->
                    parse(item, "kw_${actualPage}_$index")
                }
                buildPage(list, count(body, totalKey), actualPage, actualLimit)
            }
        }

    private fun parse(item: JsonObject, fallbackId: String): CommentItem = with(KwKgTxCommentSupport) {
        val time = text(item, "time")
        val timestamp = timestamp(time)
        val replies = objects(item, "child_comments").mapIndexed { index, child ->
            parseReply(child, "${fallbackId}_reply_$index")
        }
        parseReply(item, fallbackId).copy(
            time = displayTime(timestamp, time),
            replies = replies,
            replyCount = count(item, "child_comments_count") ?: count(item, "reply_num") ?: replies.size
        )
    }

    private fun parseReply(item: JsonObject, fallbackId: String): CommentItem = with(KwKgTxCommentSupport) {
        val time = text(item, "time")
        val timestamp = timestamp(time)
        CommentItem(
            id = optionalText(item, "id") ?: fallbackId,
            userName = decodeText(text(item, "u_name")),
            avatar = optionalText(item, "u_pic"),
            content = decodeText(text(item, "msg")),
            time = displayTime(timestamp, time),
            likes = count(item, "like_num") ?: 0,
            userId = optionalText(item, "u_id"),
            images = images(item, "mpic"),
            location = optionalText(item, "location"),
            timestamp = timestamp
        )
    }
}
