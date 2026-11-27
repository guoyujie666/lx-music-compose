package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.CommentHttp
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

/** Offline fixtures; all HTTP entry points used by the implementation are mocked. */
class MgCommentsTest {
    private data class Get(val url: String, val headers: Map<String, String>) {
        val params: Map<String, String> get() = URI(url).rawQuery.split('&').associate {
            val pair = it.split('=', limit = 2)
            URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        }
    }
    private data class Post(val url: String, val form: Map<String, String>, val headers: Map<String, String>)
    private val gets = mutableListOf<Get>()
    private val posts = mutableListOf<Post>()
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun song(copyright: String = "60000000001") = MusicInfo("mg_$copyright", "song", "singer", "mg",
        meta = MusicInfoMetaOnline(copyright, ""))
    private fun explicit(id: String = "98765", copyright: String = "cp-a") = song(copyright).copy(
        meta = MusicInfoMetaOnline(id, "", extra = mapOf("copyrightId" to copyright)))

    @Before fun setup() { mockkObject(CommentHttp) }
    @After fun teardown() { unmockkObject(CommentHttp) }

    private fun respondGet(block: (Get) -> JsonObject) {
        coEvery { CommentHttp.get(any(), any()) } coAnswers {
            val request = Get(firstArg(), secondArg())
            gets.add(request)
            block(request)
        }
    }
    private fun respondPost(block: (Post) -> JsonObject) {
        coEvery { CommentHttp.postForm(any(), any(), any()) } coAnswers {
            val request = Post(firstArg(), secondArg(), thirdArg())
            posts.add(request)
            block(request)
        }
    }

    @Test fun hot_mapsEvenNumericCopyrightIdAndDecodesRichCommentsAndReplies() = runBlocking {
        respondPost { request ->
            assertEquals("https://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do?resourceType=2", request.url)
            assertEquals(mapOf("resourceId" to "60000000001"), request.form)
            obj("""{"code":"000000","data":{"resource":[{"copyrightId":"60000000001","songId":98765}]}}""")
        }
        respondGet { obj("""{"code":"000000","data":{"cfgHotCount":"7","hotComments":[{
          "commentId":"main","commentInfo":"<p>你好 &amp; &#x1F600;<br><img src='https://pic/a?x=1&amp;y=2' alt='🙂'></p>",
          "commentTime":"2024-01-02T03:04:05Z","opNumItem":{"thumbNum":"13"},"replyTotalCount":"5",
          "user":{"nickName":"user&amp;","userId":42,"middleIcon":"","bigIcon":"https://avatar/big","smallIcon":"https://avatar/small"},
          "ipLocation":{"location":"江苏"},"images":[{"picUrl":"https://pic/extra"}],
          "replyComments":[{"replyId":"reply","replyInfo":"<b>reply</b>&nbsp;👍","replyTime":"2024-01-02T03:05:05Z",
            "user":{"nickName":"reply-user","userId":"43","smallIcon":"https://avatar/reply"},"opNumItem":{"thumbNum":2}}]
        }]}}""") }
        val comments = MgComments()
        val result = comments.hot(song(), 2, 2).getOrThrow()
        assertEquals(7, result.total)
        assertEquals(2, result.page)
        assertTrue(result.hasMore)
        assertEquals(1, posts.size)
        assertEquals(mapOf("pageSize" to "2", "queryType" to "2", "resourceId" to "98765", "resourceType" to "2", "hotCommentStart" to "2"), gets.single().params)
        assertTrue(gets.single().headers.getValue("User-Agent").contains("iPhone"))
        val main = result.list.single()
        assertEquals("main", main.id)
        assertEquals("你好 & 😀\n🙂\n", main.content)
        assertEquals("user&", main.userName)
        assertEquals("42", main.userId)
        assertEquals("https://avatar/big", main.avatar)
        assertEquals("江苏", main.location)
        assertEquals(13, main.likes)
        assertEquals(5, main.replyCount)
        assertEquals(1704164645000L, main.timestamp)
        assertEquals(listOf("https://pic/extra", "https://pic/a?x=1&y=2"), main.images)
        val reply = main.replies.single()
        assertEquals("reply", reply.id)
        assertEquals("reply 👍", reply.content)
        assertEquals("43", reply.userId)
        assertEquals(2, reply.likes)
        assertEquals(1704164705000L, reply.timestamp)
    }

    @Test fun newest_pageOneTwoRepeatedErrorRetryAndEncoding() = runBlocking {
        val tail = "last/&?中文"
        val fixtures = ArrayDeque(listOf(
            """{"code":"000000","data":{"commentNums":"6","comments":[{"commentId":"$tail"}]}}""",
            """{"code":"100001","info":"fixture failure"}""",
            """{"code":"000000","data":{"commentNums":"6","comments":[{"commentId":"tail2"}]}}""",
            """{"code":"000000","data":{"commentNums":"6","comments":[{"commentId":"tail2"}]}}""",
            """{"code":"000000","data":{"commentNums":"6","comments":[{"commentId":"tail3"}]}}"""
        ))
        respondGet { obj(fixtures.removeFirst()) }
        val comments = MgComments()
        assertTrue(comments.newest(explicit(), 1, 2).getOrThrow().hasMore)
        assertTrue(comments.newest(explicit(), 2, 2).isFailure)
        comments.newest(explicit(), 2, 2).getOrThrow()
        comments.newest(explicit(), 2, 2).getOrThrow()
        assertFalse(comments.newest(explicit(), 3, 2).getOrThrow().hasMore)
        assertEquals("", gets[0].params["commentId"])
        for (i in 1..3) {
            assertEquals(tail, gets[i].params["commentId"])
            assertTrue(gets[i].url.contains("last%2F%26%3F%E4%B8%AD%E6%96%87"))
        }
        assertEquals(gets[1].params, gets[2].params)
        assertEquals(gets[2].params, gets[3].params)
        assertEquals("tail2", gets[4].params["commentId"])
        assertTrue(gets.all { it.params["queryType"] == "1" && it.params["resourceType"] == "2" })
        assertTrue(posts.isEmpty())
    }

    @Test fun newest_cacheIsPerSongAndLimitAndRefreshDropsOldPagesOnlyForItsKey() = runBlocking {
        respondGet { request ->
            obj("""{"code":"000000","data":{"commentNums":20,"comments":[{"commentId":"${request.params["resourceId"]}-${gets.size}"}]}}""")
        }
        val comments = MgComments()
        val a = explicit("111", "cp-a")
        val b = explicit("222", "cp-b")
        comments.newest(a, 1, 2).getOrThrow()
        assertTrue(comments.newest(b, 2, 2).isFailure)
        assertTrue(comments.newest(a, 2, 3).isFailure)
        assertEquals(1, gets.size)
        comments.newest(b, 1, 2).getOrThrow()
        comments.newest(a, 2, 2).getOrThrow()
        assertEquals("111-1", gets[2].params["commentId"])
        comments.newest(a, 1, 3).getOrThrow()
        comments.newest(a, 2, 3).getOrThrow()
        assertEquals("111-4", gets[4].params["commentId"])
        comments.newest(a, 1, 2).getOrThrow()
        assertTrue(comments.newest(a, 3, 2).isFailure)
        comments.newest(a, 2, 2).getOrThrow()
        assertEquals("111-6", gets[6].params["commentId"])
        comments.newest(b, 2, 2).getOrThrow()
        assertEquals("222-2", gets[7].params["commentId"])
    }

    @Test fun lookupUsesRawFormIdFallbackAndCachesOnlySuccessfulMapping() = runBlocking {
        val copyright = "cp&中文=1"
        val fixtures = ArrayDeque(listOf(
            """{"code":"100001"}""",
            """{"code":"000000","resource":[{"copyrightId":"$copyright"}]}""",
            """{"code":"000000","resource":[{"copyrightId":"wrong","songId":"999"}]}""",
            """{"returnCode":"000000","resource":[{"copyrightId":"$copyright","songId":"123456"}]}"""
        ))
        respondPost { request ->
            assertEquals(mapOf("resourceId" to copyright), request.form)
            obj(fixtures.removeFirst())
        }
        respondGet { obj("""{"code":"000000","data":{"cfgHotCount":0,"hotComments":[]}}""") }
        val music = song().copy(id = "mg_$copyright", meta = MusicInfoMetaOnline("", ""))
        val comments = MgComments()
        repeat(3) { assertTrue(comments.hot(music, 1, 20).isFailure) }
        assertTrue(gets.isEmpty())
        assertTrue(comments.hot(music, 1, 20).getOrThrow().list.isEmpty())
        comments.hot(music, 2, 20).getOrThrow()
        assertEquals(4, posts.size)
        assertEquals("123456", gets[0].params["resourceId"])
        assertEquals("20", gets[1].params["hotCommentStart"])
    }

    @Test fun explicitMetadataIdBypassesLookupAndDataArrayMappingIsAccepted() = runBlocking {
        respondPost { obj("""{"code":"000000","data":[{"copyrightId":"cp","songId":"333"}]}""") }
        respondGet { obj("""{"code":"000000","data":{}}""") }
        val comments = MgComments()
        comments.hot(song("cp"), 1, 20).getOrThrow()
        val extraId = song("cp-2").copy(meta = MusicInfoMetaOnline("cp-2", "", extra = mapOf("songId" to "444")))
        comments.hot(extraId, 1, 20).getOrThrow()
        assertEquals(1, posts.size)
        assertEquals("333", gets[0].params["resourceId"])
        assertEquals("444", gets[1].params["resourceId"])
    }

    @Test fun missingFieldsGenerateStableIdsButNeverFabricatePaginationCursor() = runBlocking {
        respondGet { obj("""{"code":"000000","data":{"commentNums":"100","comments":[{},null,4,{"id":"id-fallback","user":null}]}}""") }
        val comments = MgComments()
        val first = comments.newest(explicit(), 1, 2).getOrThrow()
        val repeated = comments.newest(explicit(), 1, 2).getOrThrow()
        assertEquals(first, repeated)
        assertEquals(2, first.list.size)
        assertTrue(first.list[0].id.startsWith("mg_"))
        assertEquals("", first.list[0].content)
        assertEquals("", first.list[0].time)
        assertNull(first.list[0].timestamp)
        assertTrue(first.list[0].replies.isEmpty())
        assertEquals("id-fallback", first.list[1].id)
        assertFalse(first.hasMore)
        assertTrue(comments.newest(explicit(), 2, 2).isFailure)
        assertEquals(2, gets.size)
        respondGet { obj("""{"code":"000000"}""") }
        assertTrue(comments.hot(explicit(), 1, 20).getOrThrow().list.isEmpty())
        respondGet { obj("""{}""") }
        assertTrue(comments.hot(explicit(), 1, 20).isFailure)
        respondGet { obj("""{"code":"999999"}""") }
        assertTrue(comments.newest(explicit(), 1, 20).isFailure)
    }

    @Test fun boundsAndCancellationPropagateWithoutCursorCommit() = runBlocking {
        val comments = MgComments()
        assertTrue(comments.hot(song(), 0, 20).isFailure)
        assertTrue(comments.newest(song(), 1, 101).isFailure)
        assertTrue(comments.hot(song(), 1, 0).isFailure)
        coEvery { CommentHttp.get(any(), any()) } throws CancellationException("cancel fixture")
        try {
            comments.newest(explicit(), 1, 20)
            fail("CancellationException must propagate")
        } catch (expected: CancellationException) {
            assertEquals("cancel fixture", expected.message)
        }
        assertTrue(comments.newest(explicit(), 2, 20).isFailure)
        assertTrue(posts.isEmpty())
    }

    @Test fun sourceAdvertisesCommentsAndDelegatesToMockableHttp() = runBlocking {
        respondGet { obj("""{"code":"000000","data":{}}""") }
        val source = MgSource()
        assertTrue(source.supportsComments)
        assertTrue(source.getHotComments(explicit(), 1, 20).getOrThrow().list.isEmpty())
        assertEquals("98765", gets.single().params["resourceId"])
    }
}
