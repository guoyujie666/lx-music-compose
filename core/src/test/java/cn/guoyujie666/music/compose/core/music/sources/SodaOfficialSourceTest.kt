package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SodaOfficialSourceTest {
    @Test fun signatureMatchesUpstreamVector() {
        val headers = SodaOfficialApi.sign("a=1&b=%E4%B8%AD", "{\"q\":\"test\"}", 1700000000)
        assertEquals("c2f0d049172c867d6100f1cb24ce221a", headers["x-ss-stub"])
        assertEquals("0404b4d9400089b57c6ef4f23aecfbeac413362c8dbaebdbc2c0", headers["X-Gorgon"])
        assertEquals("1700000000", headers["X-Khronos"])
    }

    @Test fun searchKeepsLongIdsAndBuffersOpaqueCursorPages() = runTest {
        val cursors = mutableListOf<String>()
        val api = SodaOfficialApi({ url, headers, body ->
            assertTrue(url.startsWith("https://api5-lq.qishui.com/luna/search/track?"))
            assertTrue(url.contains("device_platform=android&os=android&ssmix=a&cdid="))
            assertTrue(url.contains("resolution=1080*2250"))
            assertTrue(url.contains("&_rticket=1700000000000&charge=1"))
            assertEquals("okhttp/3.10.0", headers["User-Agent"])
            assertEquals("1700000000000", headers["x-ss-req-ticket"])
            assertNotNull(headers["X-Gorgon"])
            assertNotNull(headers["x-argus"])
            assertNotNull(headers["x-ladon"])
            assertEquals("application/json", headers["Content-Type"])
            val cursor = body?.let { Json.parseToJsonElement(it).jsonObject["cursor"]?.toString()?.trim('"') }.orEmpty()
            cursors += cursor
            val ids = if (cursor.isEmpty()) listOf("9223372036854775801", "9223372036854775802") else listOf("9223372036854775803")
            """{"result_groups":[{"id":"tracks","data":[${ids.joinToString(",") { id ->
                """{"entity":{"track_wrapper":{"track":{"id":"$id","name":"Synthetic $id","artists":[{"name":"Test"}],"duration":201000,"bit_rates":[{"quality":"highest","size":10485760}],"album":{"id":"9223372036854775804","name":"Synthetic album"}}}}}"""
            }}],"next_cursor":"${if (cursor.isEmpty()) "opaque-next" else ""}","has_more":${cursor.isEmpty()}}]}"""
        }, { 1700000000000 })
        val source = SodaOfficialSource(api)
        val second = source.searchMusic("synthetic", 2, 2).getOrThrow()
        assertEquals(listOf("", "opaque-next"), cursors)
        assertEquals("sd_9223372036854775803", second.list.single().id)
        assertEquals("9223372036854775803", second.list.single().meta.songId)
        assertEquals("3:21", second.list.single().interval)
        assertEquals("320k", (second.list.single().meta as MusicInfoMetaOnline).qualitys.single().type)
    }

    @Test fun emptySearchResponseExplainsFailure() = runTest {
        val api = SodaOfficialApi({ _, _, _ -> "" })
        val error = runCatching { api.search("track", "test") }.exceptionOrNull()
        assertEquals("汽水音乐接口返回空响应", error?.message)
    }

    @Test fun challengedSearchResponseExplainsFailure() = runTest {
        val api = SodaOfficialApi({ _, _, _ -> """{"status_info":{"now":1798605692},"extra":{"empty_search":1}}""" })
        val error = runCatching { api.search("track", "test") }.exceptionOrNull()
        assertEquals("汽水音乐接口返回空搜索结果，可能触发了滑块验证", error?.message)
    }

    @Test fun lyricAndCommentsParseTimedDataWithoutMediaFetch() = runTest {
        val seen = mutableListOf<String>()
        val source = SodaOfficialSource(SodaOfficialApi({ url, _, body ->
            seen += url.substringBefore('?')
            when {
                url.contains("/track_v2") -> {
                    assertTrue(body.orEmpty().contains("9223372036854775801"))
                    """{"lyric":{"content":"[1200,900]One<0,300,0> two<300,600,0>\n[2200,900]Line","lang_translations":{"ZH-HANS-CN":{"content":"[1200,900]一行\n[2200,900]二行"}}}}"""
                }
                url.contains("/comments") -> """{"comments":[{"id":"c1","content":"Synthetic comment","time_created":1700000000,"count_digged":3,"user":{"id":"u1","nickname":"Test user"}}],"cursor":"","has_more":false,"count":1}"""
                else -> error("Unexpected request")
            }
        }))
        val song = MusicInfo("sd_9223372036854775801", "Synthetic", "", "sd", meta = MusicInfoMetaOnline("9223372036854775801", ""))
        val lyric = source.getLyric(song).getOrThrow()
        assertTrue(lyric.lyric.contains("[00:01.200]One two"))
        assertTrue(lyric.lxlyric.orEmpty().contains("<0,300>"))
        assertTrue(lyric.tlyric.orEmpty().contains("[00:01.200]一行"))
        val comments = source.getHotComments(song, 1, 20).getOrThrow()
        assertEquals("Synthetic comment", comments.list.single().content)
        assertEquals(3, comments.list.single().likes)
        assertEquals(listOf("https://api.qishui.com/luna/track_v2", "https://api.qishui.com/luna/comments"), seen)
    }

    @Test fun nativeCatalogReferencesAreDistinctFromScriptReferences() {
        assertTrue(SodaOfficialSource.isNativeRef(SodaOfficialSource.nativeRef("playlist", "123")))
        assertFalse(SodaOfficialSource.isNativeRef("123"))
        assertFalse(SodaOfficialSource.isNativeRef("sd__123"))
        val row = SodaOfficialSource.playlist(Json.parseToJsonElement("""{"id":"9223372036854775801","title":"Synthetic list"}""").jsonObject)!!
        assertEquals("sd-native:playlist:9223372036854775801", row.id)
    }

    @Test fun playlistAndChartPagesKeepNativeReferencesAndCursorState() = runTest {
        val cursors = mutableListOf<String>()
        val api = SodaOfficialApi({ url, _, body ->
            when {
                url.contains("/playlist/detail") -> {
                    val cursor = Json.parseToJsonElement(body!!).jsonObject["cursor"]!!.toString().trim('"')
                    cursors += cursor
                    val id = if (cursor.isEmpty()) "9223372036854775801" else "9223372036854775802"
                    """{"playlist":{"id":"123","title":"Synthetic list","count_tracks":2},"media_resources":[{"track":{"id":"$id","name":"Synthetic $id"}}],"next_cursor":"${if (cursor.isEmpty()) "next" else ""}"}"""
                }
                url.contains("/charts/") -> """{"chart":{"track_ranks":[{"track":{"id":"9223372036854775803","name":"Synthetic chart track"}}]}}"""
                else -> error("Unexpected request $url")
            }
        })
        val source = SodaOfficialSource(api)
        val board = source.getLeaderboards().getOrThrow().first()
        assertEquals("sd-native:board:7036274230471712007", board.id)
        assertEquals("sd_9223372036854775803", source.getLeaderboardDetail(board.id, 1, 100).getOrThrow().list.single().id)
        val listing = source.getSongList("charts", page = 1).getOrThrow().first()
        assertEquals("sd-native:chart:7036274230471712007", listing.id)
        val page = source.getSongListDetail("sd-native:playlist:123", 2, 1).getOrThrow()
        assertEquals(listOf("", "next"), cursors)
        assertEquals("Synthetic list", page.info.name)
        assertEquals("sd_9223372036854775802", page.list.single().id)
        assertEquals(2, page.total)
    }
}
