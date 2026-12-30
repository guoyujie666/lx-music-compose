package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SodaMetadataTest {
    private fun data(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun preservesLongStringIdsAndRejectsNumbersDuplicatesAndUnsupportedQuality() {
        val dto = data("""{"page":2,"total":500,"list":[
            {"songId":"9223372036854775801","name":"Synthetic track","singer":"Test artist","albumId":"9223372036854775802","qualitys":[{"type":"flac"},{"type":"flac24bit"},{"type":"flac"},{"type":"320k","size":"3 MB"}]},
            {"songId":"9223372036854775801","name":"Duplicate"},
            {"songId":9223372036854775803,"name":"Unsafe numeric ID"},
            {"name":"Missing ID"},
            {"id":"ignored","name":"Nested track","meta":{"songId":"9223372036854775804","albumName":"Test album","extra":{"test":"one","number":2}}}
        ]}""")
        val result = SodaMetadata.search(dto, 2, 20)
        assertEquals(500, result.total)
        assertEquals(2, result.page)
        assertEquals(20, result.limit)
        assertEquals(listOf("sd_9223372036854775801", "sd_9223372036854775804"), result.list.map { it.id })
        assertTrue(result.list.all { it.source == KnownSources.SD })
        val meta = result.list.first().meta as MusicInfoMetaOnline
        assertEquals("9223372036854775801", meta.songId)
        assertEquals("9223372036854775802", meta.albumId)
        assertEquals(listOf("flac","320k"), meta.qualitys.map { it.type })
        assertEquals(mapOf("test" to "one"), (result.list.last().meta as MusicInfoMetaOnline).extra)
    }

    @Test fun pageMismatchRejectedAndResultsBounded() {
        assertTrue(runCatching { SodaMetadata.search(data("""{"page":1,"list":[]}"""), 2, 30) }.isFailure)
        val rows = (1..110).joinToString(",") { """{"songId":"$it","name":"Synthetic $it"}""" }
        val result = SodaMetadata.search(data("""{"total":9999999999,"list":[$rows]}"""), 1, 40)
        assertEquals(40, result.list.size)
        assertEquals(Int.MAX_VALUE, result.total)
    }

    @Test fun catalogIdsStayStringsAndNeverTrustSourceField() {
        val lists = SodaMetadata.playlists(data("""{"page":1,"list":[
            {"id":"9223372036854775801","name":"List","source":"tx"},
            {"id":"9223372036854775801","name":"duplicate"},
            {"id":9223372036854775802,"name":"unsafe"}
        ]}"""), 1)
        assertEquals(1, lists.size)
        assertEquals("9223372036854775801", lists.single().id)
        assertEquals("sd", lists.single().source)
        val board = SodaMetadata.leaderboards(data("""{"list":[{"id":"9223372036854775804","name":"Board"}]}"""))
        assertEquals("9223372036854775804", board.single().id)
        val detail = SodaMetadata.playlistDetail(data("""{"list":[],"total":42,"info":{"name":"List","playCount":123}}"""), 1, 100)
        assertEquals("List", detail.info.name)
        assertEquals(123L, detail.info.playCount)
        assertEquals(42, detail.total)
    }

    @Test fun emptyCommentPageCannotAdvertiseMoreAndTagsAreBounded() {
        val result = SodaMetadata.comments(data("""{"list":[],"total":100,"hasMore":true}"""), 2, 20)
        assertFalse(result.hasMore)
        val tags = SodaMetadata.tags(data("""{"list":[{"id":"a","name":"A","children":[{"id":"b","name":"B","children":[{"id":"c","name":"C","children":[{"id":"d","name":"D"}]}]}]}]}"""))
        assertTrue(tags.single().children.single().children.single().children.isEmpty())
    }
}
