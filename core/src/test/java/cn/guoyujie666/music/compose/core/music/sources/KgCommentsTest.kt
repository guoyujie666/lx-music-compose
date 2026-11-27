package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import io.mockk.coEvery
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
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

class KgCommentsTest {
    private val source = KgSource()
    private val hash = "0123456789ABCDEF0123456789ABCDEF"
    private val music = MusicInfo("kg_123", "歌曲", "歌手", "kg", meta = MusicInfoMetaOnline(
        "123", "专辑", extra = mapOf("hash" to hash)))

    @Before fun setUp() { mockkObject(CommentHttp) }
    @After fun tearDown() { unmockkObject(CommentHttp) }

    @Test fun newestUsesHashOneBasedPagesAndUpstreamAndroidSignature() = runTest {
        val url = slot<String>()
        val headers = slot<Map<String, String>>()
        coEvery { CommentHttp.get(capture(url), capture(headers)) } returns fixture()
        val result = source.getNewComments(music, 2, 3).getOrThrow()
        val params = query(url.captured)
        assertTrue(source.supportsComments)
        assertEquals("m.comment.service.kugou.com", URI(url.captured).host)
        assertEquals("/r/v1/rank/newest", URI(url.captured).path)
        assertEquals(mapOf("dfid" to "0", "mid" to "16249512204336365674023395779019", "uuid" to "0",
            "extdata" to hash, "appid" to "1005", "code" to "fc4be23b4e972707f36b8a828a93ba8a",
            "schash" to hash, "clientver" to "11409", "p" to "2", "clienttoken" to "", "pagesize" to "3",
            "ver" to "10", "kugouid" to "0"), params - setOf("clienttime", "signature"))
        assertTrue(params.getValue("clienttime").toLong() > 0L)
        val signing = (params - "signature").toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" }
        val key = "OIlwieks28dk2k092lksi2UIkp"
        val expected = MessageDigest.getInstance("MD5").digest((key + signing + key).toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(expected, params["signature"])
        assertTrue(headers.captured.getValue("User-Agent").contains("Chrome/107.0.0.0"))
        assertEquals(2, result.page)
        assertEquals(23, result.total)
        assertTrue(result.hasMore)
        assertEquals(3, result.list.size)
    }

    @Test fun parsesAtHtmlImagesUserAndQuotedParentWithoutLosingChild() = runTest {
        coEvery { CommentHttp.get(any(), any()) } returns fixture()
        val list = source.getNewComments(music, 1, 20).getOrThrow().list
        val first = list[0]
        assertEquals("@小<明> 好&听🎵\n@小<明> ", first.content)
        assertEquals("甲&乙", first.userName)
        assertEquals("123", first.userId)
        assertEquals("https://img.test/kg-avatar.jpg", first.avatar)
        assertEquals(listOf("https://img.test/kg.jpg"), first.images)
        assertEquals("广东", first.location)
        assertEquals(9, first.likes)
        assertEquals(6, first.replyCount)
        assertNotNull(first.timestamp)
        assertEquals("2023-11-14 22:13:20", first.time)
        val parent = list[1]
        assertEquals("kg-quoted", parent.id)
        assertEquals("父&评论", parent.content)
        assertEquals("父作者", parent.userName)
        assertEquals("77", parent.userId)
        assertNull(parent.timestamp)
        assertEquals(1, parent.replyCount)
        val child = parent.replies.single()
        assertEquals("子评论", child.content)
        assertEquals("子作者", child.userName)
        assertEquals("88", child.userId)
        assertEquals(listOf("https://img.test/child.jpg"), child.images)
        assertEquals(0, child.likes)
        assertNull(child.timestamp)
        assertEquals("", list[2].content)
        assertEquals(0, list[2].likes)
    }

    @Test fun hotClampsPageAndLimitAndFallsBackToMetadataHash() = runTest {
        val url = slot<String>()
        coEvery { CommentHttp.get(capture(url), any()) } returns fixture()
        val directHash = music.copy(meta = MusicInfoMetaOnline(hash, ""))
        val result = source.getHotComments(directHash, 0, 1000).getOrThrow()
        assertEquals("/r/v1/rank/topliked", URI(url.captured).path)
        assertEquals("1", query(url.captured)["p"])
        assertEquals("100", query(url.captured)["pagesize"])
        assertEquals(hash, query(url.captured)["schash"])
        assertEquals(1, result.page)
        assertFalse(result.hasMore)
    }

    @Test fun emptyPagesStopAndMissingOptionalListIsAccepted() = runTest {
        coEvery { CommentHttp.get(any(), any()) } returns json("""{"err_code":0,"count":1000}""")
        val result = source.getNewComments(music, 3, 20).getOrThrow()
        assertTrue(result.list.isEmpty())
        assertFalse(result.hasMore)
    }

    @Test fun businessErrorsAreFailures() = runTest {
        for (body in listOf("""{"err_code":10,"list":[]}""", """{"list":[]}""",
            """{"err_code":0,"list":{}}""")) {
            coEvery { CommentHttp.get(any(), any()) } returns json(body)
            assertTrue(source.getNewComments(music, 1, 20).isFailure)
            assertTrue(source.getHotComments(music, 1, 20).isFailure)
        }
    }

    @Test fun cancellationPropagates() = runTest {
        coEvery { CommentHttp.get(any(), any()) } throws CancellationException("cancel fixture")
        try {
            source.getNewComments(music, 1, 20)
            fail("expected cancellation")
        } catch (_: CancellationException) { }
    }

    private fun fixture() = javaClass.getResourceAsStream("/comments/kg-comments.json")!!.bufferedReader().use { json(it.readText()) }
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
    }
}
