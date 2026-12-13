package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class SearchSourcesTest {
    @Test fun kuwoUsesTlsAndZeroBasedPages() {
        val url = KwSource().searchUrl("A&B + C", 2, 20)
        assertTrue(url.startsWith("https://search.kuwo.cn/r.s?"))
        val params = url.substringAfter('?').split('&')
        assertTrue("pn=1" in params && "rn=20" in params)
        assertTrue("all=A%26B+%2B+C" in params)
    }

    @Test fun kuwoUsesAlbumCoverAndSkipsMalformedRows() {
        val result = KwSource().parseSearch("""{
          "TOTAL":"41","abslist":[null,{}, {"NAME":"missing id"},
          {"MUSICRID":"MUSIC_228908","NAME":"Sunny","ARTIST":"A&amp;B","DURATION":"269",
           "web_albumpic_short":"120/s3s94/93/211513640.jpg","N_MINFO":null,
           "MINFO":"level:p,bitrate:320,format:mp3,size:10.29Mb"}]}""", 2, 20)
        val song = result.list.single()
        assertEquals("kw_228908", song.id)
        assertEquals("4:29", song.interval)
        assertEquals("A、B", song.singer)
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/s3s94/93/211513640.jpg", song.meta.picUrl)
        assertEquals("320k", (song.meta as MusicInfoMetaOnline).qualitys.single().type)
        assertEquals(listOf(41, 2, 20), listOf(result.total, result.page, result.limit))
    }

    @Test fun kuwoAlsoAcceptsLegacySingleQuotedResults() {
        val result = KwSource().parseSearch(
            """{'TOTAL':'1','abslist':[{'MUSICRID':'MUSIC_42','SONGNAME':'Don't Stop'}]}""", 1, 15)
        assertEquals("Don't Stop", result.list.single().name)
        assertNull(result.list.single().meta.picUrl)
    }

    @Test fun kugouExpandsImageAndUnionCoverWithoutExtraRequests() = runBlocking {
        val source = KgSource()
        val result = source.parseSearch("""{"error_code":0,"data":{"total":25,"lists":[
          {"Audioid":20505418,"MixSongID":"32100650","FileHash":"hash1","OriSongName":"Sunny",
           "Image":"http://imge.kugou.com/stdmusic/{size}/a.jpg"},
          {"FileHash":"hash2","OriSongName":"","SongName":"Rain","Image":"","AlbumImage":null,
           "trans_param":{"union_cover":"//imge.kugou.com/stdmusic/{size}/b.jpg"}},
          {"FileHash":"hash3","SongName":"Cloud","Image":null,"trans_param":null}
        ]}}""", 2, 15)
        val first = result.list.first()
        assertEquals("kg_20505418", first.id)
        assertEquals("hash1", first.meta.songId)
        assertEquals("32100650", (first.meta as MusicInfoMetaOnline).extra["audioId"])
        assertEquals("https://imge.kugou.com/stdmusic/400/a.jpg", first.meta.picUrl)
        assertEquals(first.meta.picUrl, source.getPic(first).getOrThrow())
        assertEquals("kg_hash2", result.list[1].id)
        assertEquals("https://imge.kugou.com/stdmusic/400/b.jpg", result.list[1].meta.picUrl)
        assertNull(result.list[2].meta.picUrl)
        assertEquals(listOf(25, 2, 15), listOf(result.total, result.page, result.limit))
    }

    @Test fun miguEncodesSwitchExactlyOnceAndAcceptsGroupedOrFlatResults() {
        val source = MgSource()
        val switch = source.searchUrl("A&B", 2, 15).substringAfter("searchSwitch=").substringBefore('&')
        assertTrue(URLDecoder.decode(switch, "UTF-8").startsWith("{\"song\":1,"))
        val result = source.parseSearch("""{"code":"000000","songResultData":{"totalCount":"26","resultList":[
          [{"copyrightId":"1","name":"First","albumImgs":[{"img":"//cdn.example/a.jpg"}],"audioFormats":null}],
          {"copyrightId":"1","name":"Duplicate"},null,
          {"copyrightId":"2","songName":"Second","singerList":[{"name":"Artist"}],"mediumPic":"http://cdn.example/b.jpg"}
        ]}}""", 2, 15)
        assertEquals(listOf("mg_1", "mg_2"), result.list.map { it.id })
        assertEquals(listOf("https://cdn.example/a.jpg", "https://cdn.example/b.jpg"), result.list.map { it.meta.picUrl })
        assertEquals("Artist", result.list.last().singer)
        assertEquals(listOf(26, 2, 15), listOf(result.total, result.page, result.limit))
    }

    @Test fun netEasePublicFallbackPreservesAlbumPictureAndPagination() {
        val result = WySource().parsePublicSearch("""{"code":200,"result":{"songCount":30,"songs":[
          {"id":123,"name":"Song","album":{"id":33,"picUrl":"http://p1.music.126.net/cover.jpg"}}
        ]}}""", 2, 20)
        assertEquals("https://p1.music.126.net/cover.jpg", result.list.single().meta.picUrl)
        assertEquals(listOf(30, 2, 20), listOf(result.total, result.page, result.limit))
    }
}
