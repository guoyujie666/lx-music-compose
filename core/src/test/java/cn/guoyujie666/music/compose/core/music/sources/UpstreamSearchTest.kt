package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpstreamSearchTest {
    @Test fun netEaseAcceptsCurrentAndLegacyRowsAndKeepsQualityAndArtwork() {
        val result = requireNotNull(WySource().parseEapiSearch("""{
          "code":200,"data":{"totalCount":"50","resources":[
            null, {"baseInfo":null}, {"baseInfo":{"name":"No ID"}},
            {"resourceId":99,"baseInfo":{"id":12,"name":"Song","dt":125000,
              "ar":[{"name":"One"},{"name":"Two"}],"privilege":{"maxbr":320000},
              "al":{"id":4,"name":"Album","picUrl":"http://cdn.example/a"}}},
            {"resourceId":"13","baseInfo":{"simpleSongData":{"name":"Old","al":null}}}
          ]}}
        """, 2, 15))
        assertEquals(listOf("wy_12", "wy_13"), result.list.map { it.id })
        val song = result.list.first()
        assertEquals("One/Two", song.singer)
        assertEquals("2:05", song.interval)
        assertEquals("https://cdn.example/a", song.meta.picUrl)
        assertEquals("12", song.meta.songId)
        assertEquals(listOf("320k", "128k"), (song.meta as MusicInfoMetaOnline).qualitys.map { it.type })
        assertEquals(listOf(50, 2, 15), listOf(result.total, result.page, result.limit))
    }

    @Test fun netEaseFallsBackOnEmptyInvalidOrRejectedResponses() {
        val source = WySource()
        for (body in listOf(
            """{"code":200,"data":{"resources":[]}}""",
            """{"code":200,"data":{"resources":[null,{}, {"baseInfo":{"id":1}}]}}""",
            """{"code":500}""",
        )) assertNull(source.parseEapiSearch(body, 1, 15))
    }

    @Test fun netEasePlaylistParametersUseNumericIdAndSubscriberCount() {
        val source = WySource()
        val expected = Json.parseToJsonElement("""{"id":12345678901,"n":100000,"s":8}""")
        for (id in listOf("12345678901", "https://music.163.com/#/playlist?id=12345678901&x=2",
            "https://music.163.com/playlist/12345678901/other")) {
            assertEquals(expected, source.playlistParams(id))
        }
        assertTrue(runCatching { source.playlistParams("123,456") }.isFailure)
    }

    @Test fun kugouUsesChildIdentityAndKeepsDistinctRecordingsInOrder() {
        val result = KgSource().parseSearch("""{"error_code":0,"data":{"total":30,"lists":[
          {"Audioid":1,"FileHash":"A","SongName":"First","Grp":[
            null, {}, {"Audioid":1,"FileHash":"a","SongName":"Duplicate"},
            {"Audioid":2,"FileHash":"B","SongName":"Second","MixSongID":24,
              "Singers":[{"name":"Singer"}],"AlbumImage":"//cdn.example/{size}/b.jpg"},
            {"Audioid":1,"FileHash":"C","SongName":"Third"}
          ]},
          {"Audioid":2,"FileHash":"B","SongName":"Duplicate again","Grp":[
            {"Audioid":3,"FileHash":"B","SongName":"Fourth"}]},
          {"Audioid":4,"FileHash":"D","SongName":"Fifth","Grp":null}
        ]}}""", 2, 15)
        assertEquals(listOf("First", "Second", "Third", "Fourth", "Fifth"), result.list.map { it.name })
        assertEquals(5, result.list.map { it.id }.distinct().size)
        val second = result.list[1]
        assertEquals("kg_2", second.id)
        assertEquals("Singer", second.singer)
        assertEquals("B", second.meta.songId)
        assertEquals("24", (second.meta as MusicInfoMetaOnline).extra["audioId"])
        assertEquals("https://cdn.example/400/b.jpg", second.meta.picUrl)
        assertEquals(listOf(30, 2, 15), listOf(result.total, result.page, result.limit))
    }
}
