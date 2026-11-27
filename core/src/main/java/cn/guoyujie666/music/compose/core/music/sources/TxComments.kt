package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Port of musicSdk/tx/comment.js, with the existing TX musicInfo lookup contract. */
internal class TxComments {
    private val songIds = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 128
    }

    suspend fun get(music: MusicInfo, page: Int, limit: Int, hot: Boolean): Result<CommentResult> =
        KwKgTxCommentSupport.result {
            val actualPage = page.coerceAtLeast(1)
            val actualLimit = limit.coerceIn(1, 100)
            val songId = songId(music)
            if (hot) fetchHot(songId, actualPage, actualLimit) else fetchNewest(songId, actualPage, actualLimit)
        }

    private suspend fun songId(music: MusicInfo): String {
        val extra = (music.meta as? MusicInfoMetaOnline)?.extra.orEmpty()
        // In this Kotlin project meta.songId normally holds songmid, unlike the upstream JS model.
        for (candidate in listOf(extra["songId"], extra["songid"], music.meta.songId)) {
            candidate?.takeIf(::isNumericId)?.let { return it }
        }
        val mid = extra["songmid"]?.takeIf { it.isNotBlank() }
            ?: extra["songMid"]?.takeIf { it.isNotBlank() }
            ?: music.meta.songId.takeIf { it.isNotBlank() }
            ?: music.id.removePrefix("tx_").takeIf { it.isNotBlank() }
            ?: error("TX 评论缺少 songmid")
        synchronized(songIds) { songIds[mid] }?.let { return it }
        // Same module/method/parameters as TxSource.getTxSongId and tx/musicInfo.js; use the
        // suspend IO transport rather than the legacy blocking lyric helper.
        val body = CommentHttp.postJson(MUSIC_URL, buildJsonObject {
            putJsonObject("comm") { put("ct", "19"); put("cv", "1859"); put("uin", "0") }
            putJsonObject("req") {
                put("module", "music.pf_song_detail_svr")
                put("method", "get_song_detail_yqq")
                putJsonObject("param") { put("song_type", 0); put("song_mid", mid) }
            }
        }, mapOf("User-Agent" to LEGACY_USER_AGENT))
        val id = with(KwKgTxCommentSupport) {
            requireCode(body, "code", 0, "TX 歌曲信息")
            val req = objectValue(body, "req") ?: error("TX 歌曲信息缺少 req")
            requireCode(req, "code", 0, "TX 歌曲信息")
            val track = objectValue(req, "data")?.let { objectValue(it, "track_info") }
                ?: error("TX 歌曲信息缺少 track_info")
            text(track, "id").takeIf(::isNumericId) ?: error("TX 歌曲信息缺少 numeric songId")
        }
        synchronized(songIds) { songIds[mid] = id }
        return id
    }

    private suspend fun fetchNewest(songId: String, page: Int, limit: Int): CommentResult {
        val body = CommentHttp.postForm(
            "http://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg",
            linkedMapOf(
                "uin" to "0", "format" to "json", "cid" to "205360772", "reqtype" to "2",
                "biztype" to "1", "topid" to songId, "cmd" to "8", "needmusiccrit" to "1",
                "pagenum" to (page - 1).toString(), "pagesize" to limit.toString()
            ),
            mapOf("User-Agent" to LEGACY_USER_AGENT)
        )
        return with(KwKgTxCommentSupport) {
            requireCode(body, "code", 0, "TX 最新")
            val comment = objectValue(body, "comment") ?: error("TX 最新评论缺少 comment")
            val list = pageObjects(comment, "commentlist", allowMissing = false).mapIndexed { index, item ->
                parseNew(item, "tx_${page}_$index")
            }
            buildPage(list, count(comment, "commenttotal"), page, limit)
        }
    }

    private suspend fun fetchHot(songId: String, page: Int, limit: Int): CommentResult {
        val body = CommentHttp.postJson(MUSIC_URL, buildJsonObject {
            putJsonObject("comm") {
                put("cv", 4747474); put("ct", 24); put("format", "json")
                put("inCharset", "utf-8"); put("outCharset", "utf-8"); put("notice", 0)
                put("platform", "yqq.json"); put("needNewCode", 1); put("uin", 0)
            }
            putJsonObject("req") {
                put("module", "music.globalComment.CommentRead")
                put("method", "GetHotCommentList")
                putJsonObject("param") {
                    put("BizType", 1); put("BizId", songId); put("LastCommentSeqNo", "")
                    put("PageSize", limit); put("PageNum", page - 1); put("HotType", 1)
                    put("WithAirborne", 0); put("PicEnable", 1)
                }
            }
        }, mapOf("User-Agent" to HOT_USER_AGENT, "referer" to "https://y.qq.com/", "origin" to "https://y.qq.com"))
        return with(KwKgTxCommentSupport) {
            requireCode(body, "code", 0, "TX 热门")
            val req = objectValue(body, "req") ?: error("TX 热门评论缺少 req")
            requireCode(req, "code", 0, "TX 热门")
            val comment = objectValue(req, "data")?.let { objectValue(it, "CommentList") }
                ?: error("TX 热门评论缺少 CommentList")
            val list = pageObjects(comment, "Comments", allowMissing = false).mapIndexed { index, item ->
                parseHot(item, "tx_hot_${page}_$index")
            }
            buildPage(list, count(comment, "Total"), page, limit)
        }
    }

    private fun parseNew(item: JsonObject, fallbackId: String): CommentItem = with(KwKgTxCommentSupport) {
        val rootId = optionalText(item, "rootcommentid") ?: fallbackId
        val commentId = optionalText(item, "commentid") ?: rootId
        val timestamp = timestamp(text(item, "time"))
        val middle = objects(item, "middlecommentcontent")
        // The first reply carries the comment's avatar/likes; upstream reverses the chain
        // after this transfer. Preserve that ordering without mutating the fixture/response.
        val replies = middle.mapIndexed { index, reply ->
            val replyId = optionalText(reply, "subcommentid") ?: "${fallbackId}_$index"
            val replyTimestamp = timestamp.takeIf { replyId == commentId }
            CommentItem(
                id = "sub_${rootId}_$replyId",
                userName = decodeText(text(reply, "replynick").drop(1)),
                avatar = if (index == 0) optionalText(item, "avatarurl") else optionalText(reply, "avatarurl"),
                content = replaceEmoji(text(reply, "subcommentcontent")),
                time = displayTime(replyTimestamp),
                likes = if (index == 0) count(item, "praisenum") ?: 0 else count(reply, "praisenum") ?: 0,
                userId = optionalText(reply, "encrypt_replyuin"),
                images = images(reply, "pic"),
                timestamp = replyTimestamp
            )
        }.asReversed()
        val rootTimestamp = timestamp.takeIf { rootId == commentId }
        CommentItem(
            id = "${rootId}_$commentId",
            userName = decodeText(text(item, "rootcommentnick").drop(1)),
            avatar = if (middle.isEmpty()) optionalText(item, "avatarurl") else null,
            content = replaceEmoji(text(item, "rootcommentcontent")),
            time = displayTime(rootTimestamp),
            likes = if (middle.isEmpty()) count(item, "praisenum") ?: 0 else 0,
            userId = optionalText(item, "encrypt_rootcommentuin"),
            images = images(item, "pic"),
            location = optionalText(item, "location"),
            replies = replies,
            replyCount = count(item, "replynum") ?: count(item, "reply_num") ?: replies.size,
            timestamp = rootTimestamp
        )
    }

    private fun parseHot(item: JsonObject, fallbackId: String): CommentItem = with(KwKgTxCommentSupport) {
        val replies = objects(item, "SubComments").mapIndexed { index, child ->
            parseHotItem(child, "${fallbackId}_reply_$index", true)
        }
        parseHotItem(item, fallbackId, false).copy(
            replies = replies,
            replyCount = count(item, "SubCommentCount") ?: count(item, "SubCommentNum")
                ?: count(item, "ReplyCount") ?: replies.size
        )
    }

    private fun parseHotItem(item: JsonObject, fallbackId: String, reply: Boolean): CommentItem =
        with(KwKgTxCommentSupport) {
            val seq = optionalText(item, "SeqNo") ?: fallbackId
            val id = optionalText(item, "CmId") ?: seq
            val timestamp = timestamp(text(item, "PubTime"))
            CommentItem(
                id = "${if (reply) "sub_" else ""}${seq}_$id",
                userName = decodeText(text(item, "Nick")),
                avatar = optionalText(item, "Avatar"),
                content = replaceEmoji(text(item, "Content")),
                time = displayTime(timestamp),
                likes = count(item, "PraiseNum") ?: 0,
                userId = optionalText(item, "EncryptUin"),
                images = images(item, "Pic"),
                location = optionalText(item, "Location"),
                timestamp = timestamp
            )
        }

    private fun replaceEmoji(text: String): String = KwKgTxCommentSupport.decodeText(EMOJI.replace(text) {
        EMOJIS[it.groupValues[1]] ?: it.value
    })

    private fun isNumericId(value: String): Boolean = value.isNotEmpty() && value.all { it in '0'..'9' } &&
        (value.toLongOrNull() ?: 0L) > 0L

    private companion object {
        const val MUSIC_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        const val LEGACY_USER_AGENT = "Mozilla/5.0 (compatible; MSIE 9.0; Windows NT 6.1; WOW64; Trident/5.0)"
        const val HOT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/113.0.0.0 Safari/537.36 Edg/113.0.0.0"
        val EMOJI = Regex("\\[em](e\\d+)\\[/em]")
        val EMOJIS = mapOf(
            "e400846" to "😘", "e400874" to "😴", "e400825" to "😃", "e400847" to "😙",
            "e400835" to "😍", "e400873" to "😳", "e400836" to "😎", "e400867" to "😭",
            "e400832" to "😊", "e400837" to "😏", "e400875" to "😫", "e400831" to "😉",
            "e400855" to "😡", "e400823" to "😄", "e400862" to "😨", "e400844" to "😖",
            "e400841" to "😓", "e400830" to "😈", "e400828" to "😆", "e400833" to "😋",
            "e400822" to "😀", "e400843" to "😕", "e400829" to "😇", "e400824" to "😂",
            "e400834" to "😌", "e400877" to "😷", "e400132" to "🍉", "e400181" to "🍺",
            "e401067" to "☕️", "e400186" to "🥧", "e400343" to "🐷", "e400116" to "🌹",
            "e400126" to "🍃", "e400613" to "💋", "e401236" to "❤️", "e400622" to "💔",
            "e400637" to "💣", "e400643" to "💩", "e400773" to "🔪", "e400102" to "🌛",
            "e401328" to "🌞", "e400420" to "👏", "e400914" to "🙌", "e400408" to "👍",
            "e400414" to "👎", "e401121" to "✋", "e400396" to "👋", "e401115" to "✊",
            "e400402" to "👌", "e400905" to "🙈", "e400906" to "🙉", "e400907" to "🙊",
            "e400562" to "👻", "e400932" to "🙏", "e400644" to "💪", "e400611" to "💉",
            "e400185" to "🎁", "e400655" to "💰", "e400325" to "🐥", "e400612" to "💊",
            "e400198" to "🎉", "e401685" to "⚡️", "e400631" to "💝", "e400768" to "🔥",
            "e400432" to "👑"
        )
    }
}
