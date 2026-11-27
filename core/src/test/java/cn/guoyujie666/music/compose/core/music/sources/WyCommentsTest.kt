package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Offline fixtures: no test in this file opens a connection. */
class WyCommentsTest {
    private data class Request(val url: String, val form: Map<String, String>, val headers: Map<String, String>)
    private val requests = mutableListOf<Request>()
    private val secret = "0123456789abcdef"
    private val source = WySource()
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun song(id: String = "123") = MusicInfo("wy_$id", "song", "singer", "wy", meta = MusicInfoMetaOnline(id, ""))
    private fun encrypted(data: Map<String, JsonElement>): String = WySource::class.java
        .getDeclaredMethod("weapi", Map::class.java, String::class.java)
        .apply { isAccessible = true }.invoke(source, data, secret) as String
    private fun client(now: () -> Long = { 1700000000000L }) = WyComments(::encrypted, now)

    @Before fun setup() { mockkObject(CommentHttp) }
    @After fun teardown() { unmockkObject(CommentHttp) }

    private fun respond(block: (Request) -> JsonObject) {
        coEvery { CommentHttp.postForm(any(), any(), any()) } coAnswers {
            val request = Request(firstArg(), secondArg(), thirdArg())
            requests.add(request)
            block(request)
        }
    }

    private fun payload(index: Int): JsonObject {
        val form = requests[index].form
        assertEquals(setOf("params", "encSecKey"), form.keys)
        assertTrue(form.getValue("encSecKey").matches(Regex("[0-9a-f]{256}")))
        // The raw form value must be base64, not an already URL-encoded base64 string.
        val outerBytes = Base64.getDecoder().decode(form.getValue("params"))
        fun decrypt(bytes: ByteArray, key: String): ByteArray = Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(), "AES"), IvParameterSpec("0102030405060708".toByteArray()))
            doFinal(bytes)
        }
        val innerBase64 = String(decrypt(outerBytes, secret), Charsets.UTF_8)
        val plain = String(decrypt(Base64.getDecoder().decode(innerBase64), "0CoJUm6Qyw8W8jud"), Charsets.UTF_8)
        return obj(plain)
    }

    @Test fun hot_encryptsTypedOffsetAndDecodesQuotedParent() = runBlocking {
        respond { obj("""{"code":200,"total":3,"hotComments":[{
          "commentId":9,"content":"Hi &amp; [大笑]<br>&#x1F600;<img src='https://pic/x?a=1&amp;b=2' alt='[爱心]'>",
          "time":1700000000123,"likedCount":12,"ipLocation":{"location":"浙江"},
          "user":{"nickname":"child&amp;","avatarUrl":"https://avatar/9","userId":99},
          "images":[{"url":"https://pic/extra"}],"replyCount":4,
          "beReplied":[{"beRepliedCommentId":7,"content":"parent[可爱]","ipLocation":{"location":"上海"},
            "user":{"nickname":"parent","avatarUrl":"https://avatar/7","userId":77}}]
        }]}""") }
        val result = client().hot(song(), 2, 2).getOrThrow()
        assertEquals(2, result.page)
        assertEquals(3, result.total)
        assertFalse(result.hasMore)
        val root = result.list.single()
        assertEquals("9", root.id) // Upstream keeps the current comment's unique row ID when quoting a parent.
        assertEquals(1700000000123L, root.timestamp)
        assertEquals("parent😊", root.content)
        assertEquals("77", root.userId)
        assertEquals("上海", root.location)
        val reply = root.replies.single()
        assertEquals("9", reply.id)
        assertEquals("child&", reply.userName)
        assertEquals("Hi & 😃\n😀❤️", reply.content)
        assertEquals(12, reply.likes)
        assertEquals(4, reply.replyCount)
        assertEquals(1700000000123L, reply.timestamp)
        assertEquals(listOf("https://pic/extra", "https://pic/x?a=1&b=2"), reply.images)
        val data = payload(0)
        assertEquals("R_SO_4_123", data["rid"]!!.jsonPrimitive.content)
        assertEquals(2L, data["offset"]!!.jsonPrimitive.long)
        assertFalse(data["offset"]!!.jsonPrimitive.isString)
        assertFalse(data["limit"]!!.jsonPrimitive.isString)
        assertTrue(data["beforeTime"]!!.jsonPrimitive.isString)
        assertTrue(requests.single().url.endsWith("/hotcomments/R_SO_4_123"))
        assertEquals("https://music.163.com", requests.single().headers["Origin"])
        assertEquals("https://music.163.com/", requests.single().headers["Referer"])
    }

    @Test fun newest_pageOneTwoRepeatedAndErrorRetryKeepOriginalRequestCursor() = runBlocking {
        val fixtures = ArrayDeque(listOf(
            """{"code":200,"data":{"cursor":"c1","totalCount":6,"comments":[{"commentId":1}]}}""",
            """{"code":500,"message":"retry"}""",
            """{"code":200,"data":{"cursor":"c2","totalCount":6,"comments":[{"commentId":2}]}}""",
            """{"code":200,"data":{"cursor":"c2","totalCount":6,"comments":[{"commentId":2}]}}""",
            """{"code":200,"data":{"cursor":"c3","totalCount":6,"comments":[{"commentId":3}]}}"""
        ))
        respond { obj(fixtures.removeFirst()) }
        val comments = client()
        assertTrue(comments.newest(song(), 1, 2).getOrThrow().hasMore)
        assertTrue(comments.newest(song(), 2, 2).isFailure)
        comments.newest(song(), 2, 2).getOrThrow()
        comments.newest(song(), 2, 2).getOrThrow()
        assertFalse(comments.newest(song(), 3, 2).getOrThrow().hasMore)
        val first = payload(0)
        assertEquals(1700000000000L, first["cursor"]!!.jsonPrimitive.long)
        assertFalse(first["cursor"]!!.jsonPrimitive.isString)
        assertEquals(1, first["pageNo"]!!.jsonPrimitive.int)
        assertEquals(2, first["pageSize"]!!.jsonPrimitive.int)
        for (i in 1..3) {
            assertEquals("c1", payload(i)["cursor"]!!.jsonPrimitive.content)
            assertEquals(0L, payload(i)["offset"]!!.jsonPrimitive.long)
            assertEquals(1, payload(i)["orderType"]!!.jsonPrimitive.int)
        }
        assertEquals("c2", payload(4)["cursor"]!!.jsonPrimitive.content)
    }

    @Test fun newest_isolatesSongAndLimitSupportsBackwardAndRefresh() = runBlocking {
        var now = 1000L
        respond { obj("""{"code":200,"data":{"cursor":"next-${requests.size}","totalCount":20,"comments":[]}}""") }
        val comments = client { now }
        comments.newest(song("a"), 1, 2).getOrThrow() // next-1
        comments.newest(song("a"), 3, 2).getOrThrow() // next-2, skips one page
        comments.newest(song("a"), 2, 2).getOrThrow() // next-3, uncached backward request
        assertEquals("next-1", payload(1)["cursor"]!!.jsonPrimitive.content)
        assertEquals(2L, payload(1)["offset"]!!.jsonPrimitive.long)
        assertEquals("next-2", payload(2)["cursor"]!!.jsonPrimitive.content)
        assertEquals(0, payload(2)["orderType"]!!.jsonPrimitive.int)
        assertTrue(comments.newest(song("b"), 2, 2).isFailure)
        assertTrue(comments.newest(song("a"), 2, 3).isFailure)
        assertEquals(3, requests.size)
        comments.newest(song("b"), 1, 2).getOrThrow()
        comments.newest(song("a"), 3, 2).getOrThrow() // exact same page 3 input despite other requests
        assertEquals(payload(1), payload(4))
        now = 2000
        comments.newest(song("a"), 1, 2).getOrThrow()
        comments.newest(song("a"), 2, 2).getOrThrow()
        assertEquals(2000L, payload(5)["cursor"]!!.jsonPrimitive.long)
        assertEquals("next-6", payload(6)["cursor"]!!.jsonPrimitive.content)
        comments.newest(song("b"), 2, 2).getOrThrow()
        assertEquals("next-4", payload(7)["cursor"]!!.jsonPrimitive.content)
    }

    @Test fun missingFieldsIdsAndSongFallbackAreStableAndEmptyIsSuccess() = runBlocking {
        respond { obj("""{"code":200,"hotComments":[{},null,12,{"id":"fallback","user":null}],"total":0}""") }
        val comments = client()
        val music = song().copy(id = "wy_321", meta = MusicInfoMetaOnline("", ""))
        val first = comments.hot(music, 1, 20).getOrThrow()
        val second = comments.hot(music, 1, 20).getOrThrow()
        assertEquals(first.list, second.list)
        assertEquals(2, first.list.size)
        assertTrue(first.list[0].id.startsWith("wy_"))
        assertEquals("", first.list[0].userName)
        assertNull(first.list[0].timestamp)
        assertEquals("fallback", first.list[1].id)
        assertEquals("R_SO_4_321", payload(0)["rid"]!!.jsonPrimitive.content)
        respond { obj("""{"code":200,"data":{}}""") }
        assertTrue(comments.newest(music, 1, 20).getOrThrow().list.isEmpty())
        respond { obj("""{"code":403}""") }
        assertTrue(comments.hot(music, 1, 20).isFailure)
        respond { obj("""{}""") }
        assertTrue(comments.newest(music, 1, 20).isFailure)
    }

    @Test fun boundsCancellationAndPathEncoding() = runBlocking {
        val comments = client()
        assertTrue(comments.hot(song(), 0, 20).isFailure)
        assertTrue(comments.newest(song(), 1, 101).isFailure)
        assertTrue(comments.hot(song(), 1, 0).isFailure)
        assertEquals(0, requests.size)
        respond { obj("""{"code":200,"hotComments":[]}""") }
        comments.hot(song("a/&?"), 1, 1).getOrThrow()
        assertTrue(requests.single().url.endsWith("R_SO_4_a%2F%26%3F"))
        coEvery { CommentHttp.postForm(any(), any(), any()) } throws CancellationException("cancel fixture")
        try {
            comments.newest(song(), 1, 20)
            fail("CancellationException must propagate")
        } catch (expected: CancellationException) {
            assertEquals("cancel fixture", expected.message)
        }
    }

    @Test fun sourceAdvertisesCommentsAndDelegatesToMockableHttp() = runBlocking {
        respond { obj("""{"code":200,"total":0,"hotComments":[]}""") }
        assertTrue(source.supportsComments)
        assertTrue(source.getHotComments(song(), 1, 20).getOrThrow().list.isEmpty())
        assertEquals(setOf("params", "encSecKey"), requests.single().form.keys)
    }
}
