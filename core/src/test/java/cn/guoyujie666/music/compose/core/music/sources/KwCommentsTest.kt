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
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

class KwCommentsTest {
    private val source = KwSource()
    private val music = MusicInfo("kw_123", "歌曲", "歌手", "kw", meta = MusicInfoMetaOnline("MUSIC_123", "专辑"))

    @Before fun setUp() { mockkObject(CommentHttp) }
    @After fun tearDown() { unmockkObject(CommentHttp) }

    @Test fun newestUsesOffsetAndPreservesCommentsAndReplies() = runTest {
        val url = slot<String>()
        val headers = slot<Map<String, String>>()
        coEvery { CommentHttp.get(capture(url), capture(headers)) } returns fixture()
        val result = source.getNewComments(music, 3, 2).getOrThrow()
        val params = query(url.captured)
        assertTrue(source.supportsComments)
        assertEquals("ncomment.kuwo.cn", URI(url.captured).host)
        assertEquals(mapOf("f" to "web", "type" to "get_comment", "aapiver" to "1",
            "prod" to "kwplayer_ar_10.5.2.0", "digest" to "15", "sid" to "123", "start" to "4",
            "msgflag" to "1", "count" to "2", "newver" to "3", "uid" to "0"), params)
        assertEquals("Dalvik/2.1.0 (Linux; U; Android 9;)", headers.captured["User-Agent"])
        assertEquals(3, result.page)
        assertEquals(8, result.total)
        assertTrue(result.hasMore)
        assertEquals(2, result.list.size)
        val first = result.list.first()
        assertEquals("kw-new", first.id)
        assertEquals("听&见🎵\n<b>", first.content)
        assertEquals("小&明", first.userName)
        assertEquals("123", first.userId)
        assertEquals("https://img.test/kw-avatar.jpg", first.avatar)
        assertEquals(12, first.likes)
        assertEquals(1_700_000_000_000L, first.timestamp)
        assertTrue(first.time.isNotEmpty())
        assertEquals(listOf("https://img.test/a+b.jpg"), first.images)
        assertEquals(8, first.replyCount)
        val reply = first.replies.single()
        assertEquals("kw-reply", reply.id)
        assertEquals("回复'你", reply.content)
        assertEquals("456", reply.userId)
        assertEquals(2, reply.likes)
        assertEquals(listOf("https://img.test/reply.jpg"), reply.images)
        assertEquals(1_700_000_001_000L, reply.timestamp)
        assertEquals("", result.list[1].content)
        assertEquals(0, result.list[1].likes)
        assertNull(result.list[1].timestamp)
    }

    @Test fun hotUsesHotCountsAndClampsPagination() = runTest {
        val url = slot<String>()
        coEvery { CommentHttp.get(capture(url), any()) } returns fixture()
        val result = source.getHotComments(music, -2, 999).getOrThrow()
        val params = query(url.captured)
        assertEquals("get_rec_comment", params["type"])
        assertEquals("0", params["start"])
        assertEquals("100", params["count"])
        assertEquals(1, result.page)
        assertEquals(6, result.total)
        assertEquals("kw-hot", result.list.single().id)
        assertFalse(result.hasMore)
    }

    @Test fun emptyListStopsEvenWhenServerTotalIsLarge() = runTest {
        coEvery { CommentHttp.get(any(), any()) } returns json("""{"code":200,"comments_counts":999,"comments":[]}""")
        val result = source.getNewComments(music, Int.MAX_VALUE, 0).getOrThrow()
        assertEquals(Int.MAX_VALUE, result.page)
        assertFalse(result.hasMore)
        coVerify { CommentHttp.get(match { query(it)["start"] == "2147483646" && query(it)["count"] == "1" }, any()) }
    }

    @Test fun businessErrorsAndMissingCodeAreFailures() = runTest {
        for (body in listOf("""{"code":500,"comments":[]}""", """{"comments":[]}""",
            """{"code":200,"comments":{},"hot_comments":{}}""")) {
            coEvery { CommentHttp.get(any(), any()) } returns json(body)
            assertTrue(source.getNewComments(music, 1, 20).isFailure)
            assertTrue(source.getHotComments(music, 1, 20).isFailure)
        }
    }

    @Test fun transportErrorsRemainFailures() = runTest {
        coEvery { CommentHttp.get(any(), any()) } throws IOException("fixture failure")
        assertTrue(source.getNewComments(music, 1, 20).exceptionOrNull() is IOException)
    }

    @Test fun cancellationPropagates() = runTest {
        coEvery { CommentHttp.get(any(), any()) } throws CancellationException("cancel fixture")
        try {
            source.getHotComments(music, 1, 20)
            fail("expected cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun malformedImagesAndNumericEntitiesRemainLocalToTheirFields() {
        assertEquals("bad%value", KwKgTxCommentSupport.decodeImage("bad%value"))
        assertEquals("a+b", KwKgTxCommentSupport.decodeImage("a+b"))
        assertEquals("🎵 &unknown; &#999999999999;", KwKgTxCommentSupport.decodeText("&#127925; &unknown; &#999999999999;"))
    }

    private fun fixture() = javaClass.getResourceAsStream("/comments/kw-comments.json")!!.bufferedReader().use { json(it.readText()) }
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
    }
}
