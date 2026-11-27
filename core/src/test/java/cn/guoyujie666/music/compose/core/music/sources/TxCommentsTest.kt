package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class TxCommentsTest {
    private val source = TxSource()
    private val musicUrl = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private val newUrl = "http://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg"
    private fun music(mid: String = "001MidA", id: String? = "101") = MusicInfo(
        "tx_$mid", "歌曲", "歌手", "tx", meta = MusicInfoMetaOnline(mid, "专辑",
            extra = id?.let { mapOf("songId" to it) }.orEmpty()))

    @Before fun setUp() { mockkObject(CommentHttp) }
    @After fun tearDown() { unmockkObject(CommentHttp) }

    @Test fun newestUsesNumericMetadataAndZeroBasedForm() = runTest {
        val form = slot<Map<String, String>>()
        val headers = slot<Map<String, String>>()
        coEvery { CommentHttp.postForm(newUrl, capture(form), capture(headers)) } returns fixture("tx-new-comments")
        val result = source.getNewComments(music(), 2, 3).getOrThrow()
        assertTrue(source.supportsComments)
        assertEquals(mapOf("uin" to "0", "format" to "json", "cid" to "205360772", "reqtype" to "2",
            "biztype" to "1", "topid" to "101", "cmd" to "8", "needmusiccrit" to "1",
            "pagenum" to "1", "pagesize" to "3"), form.captured)
        assertTrue(headers.captured.getValue("User-Agent").contains("MSIE 9.0"))
        coVerify(exactly = 0) { CommentHttp.postJson(any(), any(), any()) }
        assertEquals(2, result.page)
        assertEquals(20, result.total)
        assertTrue(result.hasMore)
    }

    @Test fun newestPreservesReplyChainAttributionEmojiTimeAndMalformedRows() = runTest {
        coEvery { CommentHttp.postForm(any(), any(), any()) } returns fixture("tx-new-comments")
        val list = source.getNewComments(music(), 1, 20).getOrThrow().list
        assertEquals(3, list.size)
        val root = list[0]
        assertEquals("root_latest", root.id)
        assertEquals("父&评论😂\n😂", root.content)
        assertEquals("父作者", root.userName)
        assertEquals("root-user", root.userId)
        assertNull(root.avatar)
        assertNull(root.timestamp)
        assertEquals(0, root.likes)
        assertEquals(10, root.replyCount)
        assertEquals(listOf("sub_root_older", "sub_root_latest"), root.replies.map { it.id })
        val latest = root.replies.last()
        assertEquals("最新❤️", latest.content)
        assertEquals("新作者", latest.userName)
        assertEquals("latest-user", latest.userId)
        assertEquals("https://img.test/latest-avatar.jpg", latest.avatar)
        assertEquals(14, latest.likes)
        assertEquals(1_700_000_000_000L, latest.timestamp)
        assertNull(root.replies.first().timestamp)
        assertEquals("未知[em]e999999[/em]", list[1].content)
        assertEquals(1_700_000_001_000L, list[1].timestamp)
        assertEquals("", list[2].userName)
        assertEquals("", list[2].content)
        assertEquals(0, list[2].likes)
        assertNull(list[2].timestamp)
    }

    @Test fun hotUsesExactMusicuBodyAndParsesImagesLocationReplies() = runTest {
        val body = slot<JsonObject>()
        val headers = slot<Map<String, String>>()
        coEvery { CommentHttp.postJson(musicUrl, capture(body), capture(headers)) } returns fixture("tx-hot-comments")
        val result = source.getHotComments(music(), 3, 1000).getOrThrow()
        val req = body.captured.getValue("req").jsonObject
        assertEquals("music.globalComment.CommentRead", req.getValue("module").jsonPrimitive.content)
        assertEquals("GetHotCommentList", req.getValue("method").jsonPrimitive.content)
        assertEquals(json("""{"BizType":1,"BizId":"101","LastCommentSeqNo":"","PageSize":100,"PageNum":2,"HotType":1,"WithAirborne":0,"PicEnable":1}"""), req.getValue("param"))
        assertEquals(json("""{"cv":4747474,"ct":24,"format":"json","inCharset":"utf-8","outCharset":"utf-8","notice":0,"platform":"yqq.json","needNewCode":1,"uin":0}"""), body.captured.getValue("comm"))
        assertEquals("https://y.qq.com/", headers.captured["referer"])
        assertEquals("https://y.qq.com", headers.captured["origin"])
        assertEquals(3, result.page)
        assertEquals(45, result.total)
        assertFalse(result.hasMore)
        assertEquals(2, result.list.size)
        val hot = result.list.first()
        assertEquals("seq_hot", hot.id)
        assertEquals("热门👍\n&🎵", hot.content)
        assertEquals("热&评作者", hot.userName)
        assertEquals("hot-user", hot.userId)
        assertEquals("上海", hot.location)
        assertEquals(listOf("https://img.test/hot.jpg"), hot.images)
        assertEquals(123, hot.likes)
        assertEquals(1_700_000_000_000L, hot.timestamp)
        assertEquals(7, hot.replyCount)
        val reply = hot.replies.single()
        assertEquals("sub_subseq_reply", reply.id)
        assertEquals("回复👑", reply.content)
        assertEquals("hot-reply-user", reply.userId)
        assertEquals(listOf("https://img.test/hot-reply.jpg"), reply.images)
        assertEquals(8, reply.likes)
        assertEquals(1_700_000_002_000L, reply.timestamp)
        assertEquals("", result.list[1].userName)
        assertTrue(result.list[1].images.isEmpty())
        assertNull(result.list[1].timestamp)
    }

    @Test fun resolvesEachMidSeparatelyAndReusesOnlyMatchingCachedNumericId() = runTest {
        val forms = mutableListOf<Map<String, String>>()
        coEvery { CommentHttp.postForm(newUrl, capture(forms), any()) } returns fixture("tx-new-comments")
        coEvery { CommentHttp.postJson(musicUrl, any(), any()) } answers {
            val request = secondArg<JsonObject>().getValue("req").jsonObject
            if (request.getValue("method").jsonPrimitive.content == "GetHotCommentList") {
                assertEquals("101", request.getValue("param").jsonObject.getValue("BizId").jsonPrimitive.content)
                fixture("tx-hot-comments")
            } else {
                val mid = request.getValue("param").jsonObject.getValue("song_mid").jsonPrimitive.content
                assertEquals("music.pf_song_detail_svr", request.getValue("module").jsonPrimitive.content)
                assertEquals(setOf("song_type", "song_mid"), request.getValue("param").jsonObject.keys)
                detail(if (mid == "001MidA") "101" else "202")
            }
        }
        source.getNewComments(music("001MidA", null), 1, 20).getOrThrow()
        source.getNewComments(music("002MidB", null), 1, 20).getOrThrow()
        source.getHotComments(music("001MidA", null), 1, 20).getOrThrow()
        assertEquals(listOf("101", "202"), forms.map { it.getValue("topid") })
        coVerify(exactly = 2) { CommentHttp.postJson(musicUrl, match { method(it) == "get_song_detail_yqq" }, any()) }
        coVerify(exactly = 1) { CommentHttp.postJson(musicUrl, match { method(it) == "GetHotCommentList" }, any()) }
    }

    @Test fun acceptsLegacyNumericMetadataWithoutTreatingAlphanumericMidAsId() = runTest {
        coEvery { CommentHttp.postForm(any(), any(), any()) } returns fixture("tx-new-comments")
        source.getNewComments(music("303", null), 1, 20).getOrThrow()
        coVerify { CommentHttp.postForm(newUrl, match { it["topid"] == "303" }, any()) }
        coVerify(exactly = 0) { CommentHttp.postJson(any(), any(), any()) }
    }

    @Test fun detailBusinessFailuresAndNonNumericIdsNeverReachCommentEndpointOrCache() = runTest {
        for (response in listOf(
            """{"code":9,"req":{"code":0}}""",
            """{"code":0,"req":{"code":9}}""",
            """{"code":0,"req":{"code":0,"data":{"track_info":{"id":"001MidA"}}}}"""
        )) {
            coEvery { CommentHttp.postJson(any(), any(), any()) } returns json(response)
            assertTrue(source.getNewComments(music(id = null), 1, 20).isFailure)
        }
        coVerify(exactly = 3) { CommentHttp.postJson(any(), any(), any()) }
        coVerify(exactly = 0) { CommentHttp.postForm(any(), any(), any()) }
    }

    @Test fun latestAndHotBusinessFailuresAreNotEmptySuccesses() = runTest {
        for (response in listOf("""{"code":1}""", """{}""", """{"code":0}""",
            """{"code":0,"comment":{"commenttotal":0}}""")) {
            coEvery { CommentHttp.postForm(any(), any(), any()) } returns json(response)
            assertTrue(source.getNewComments(music(), 1, 20).isFailure)
        }
        for (response in listOf("""{"code":1}""", """{"code":0,"req":{"code":9}}""", """{"code":0,"req":{"code":0}}""")) {
            coEvery { CommentHttp.postJson(any(), any(), any()) } returns json(response)
            assertTrue(source.getHotComments(music(), 1, 20).isFailure)
        }
    }

    @Test fun clampsPageAndMinimumLimitAndStopsAtEmptyLists() = runTest {
        coEvery { CommentHttp.postForm(any(), any(), any()) } returns json("""{"code":0,"comment":{"commenttotal":999,"commentlist":[]}}""")
        val result = source.getNewComments(music(), -2, 0).getOrThrow()
        assertEquals(1, result.page)
        assertFalse(result.hasMore)
        coVerify { CommentHttp.postForm(newUrl, match { it["pagenum"] == "0" && it["pagesize"] == "1" }, any()) }
        coEvery { CommentHttp.postJson(any(), any(), any()) } returns json("""{"code":0,"req":{"code":0,"data":{"CommentList":{"Total":999,"Comments":[]}}}}""")
        assertFalse(source.getHotComments(music(), -2, 0).getOrThrow().hasMore)
        coVerify { CommentHttp.postJson(musicUrl, match {
            it["req"]?.jsonObject?.get("param")?.jsonObject?.get("PageNum")?.jsonPrimitive?.content == "0" &&
                it["req"]?.jsonObject?.get("param")?.jsonObject?.get("PageSize")?.jsonPrimitive?.content == "1"
        }, any()) }
    }

    @Test fun cacheEvictsOldSongIdsAfter128Entries() = runTest {
        coEvery { CommentHttp.postForm(any(), any(), any()) } returns json("""{"code":0,"comment":{"commenttotal":0,"commentlist":[]}}""")
        coEvery { CommentHttp.postJson(any(), any(), any()) } returns detail("101")
        for (index in 0..128) source.getNewComments(music("mid-$index", null), 1, 20).getOrThrow()
        source.getNewComments(music("mid-0", null), 1, 20).getOrThrow()
        coVerify(exactly = 130) { CommentHttp.postJson(any(), any(), any()) }
    }

    @Test fun cancellationWhileResolvingSongIdPropagates() = runTest {
        coEvery { CommentHttp.postJson(any(), any(), any()) } throws CancellationException("cancel fixture")
        try {
            source.getNewComments(music(id = null), 1, 20)
            fail("expected cancellation")
        } catch (_: CancellationException) { }
    }

    private fun fixture(name: String) = javaClass.getResourceAsStream("/comments/$name.json")!!.bufferedReader().use { json(it.readText()) }
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun method(body: JsonObject) = body.getValue("req").jsonObject.getValue("method").jsonPrimitive.content
    private fun detail(id: String) = buildJsonObject {
        put("code", 0)
        putJsonObject("req") { put("code", 0); putJsonObject("data") { putJsonObject("track_info") { put("id", id) } } }
    }
}
