package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class KwArtworkTest {
    private val source = KwSource()
    private val song = MusicInfo("kw_42", "Same title", "Same artist", "kw",
        meta = MusicInfoMetaOnline("MUSIC_42", ""))

    @Test fun missingCoverUsesSearchMetadataOnlyForIdenticalRid() = runBlocking {
        val calls = mutableListOf<String>()
        val art = source.resolvePicture(song) { url ->
            calls.add(url)
            """{"TOTAL":3,"abslist":[
                {"MUSICRID":"MUSIC_99","NAME":"Same title","ARTIST":"Same artist","pic":"https://example.invalid/wrong.jpg"},
                {"MUSICRID":"MUSIC_42","NAME":"Same title","ARTIST":"Same artist"},
                {"MUSICRID":"MUSIC_42","NAME":"Same title","web_albumpic_short":"120/test/cover.jpg"}
            ]}"""
        }
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/test/cover.jpg", art)
        assertEquals(1, calls.size)
        assertTrue(calls.single().startsWith("https://search.kuwo.cn/r.s?"))
    }

    @Test fun noExactResultUsesLegacyRidOnlyAndAcceptsTrimmedUrl() = runBlocking {
        val calls = mutableListOf<String>()
        val art = source.resolvePicture(song) { url ->
            calls.add(url)
            if (calls.size == 1) """{"abslist":[{"MUSICRID":"MUSIC_99","NAME":"Same title","pic":"https://example.invalid/wrong.jpg"}]}"""
            else "\uFEFF  //img1.kuwo.cn/star/artistpic/500/test.jpg\n"
        }
        assertEquals("https://img1.kuwo.cn/star/artistpic/500/test.jpg", art)
        assertTrue(calls.last().startsWith("http://artistpicserver.kuwo.cn/pic.web?"))
        assertTrue(calls.last().endsWith("rid=42"))
    }

    @Test fun malformedMetadataDoesNotOverrideValidAlternateCoverAndNeverFetchesAudio() = runBlocking {
        val valid = Json.parseToJsonElement("""{"pic":"invalid","albumpic":"http://img1.kuwo.cn/test.png"}""").jsonObject
        val invalid = Json.parseToJsonElement("""{"pic":"https://example.invalid/audio.mp3","web_albumpic_short":"no picture"}""").jsonObject
        assertEquals("https://img1.kuwo.cn/test.png", source.pictureFromRow(valid))
        assertNull(source.pictureFromRow(invalid))
        val known = song.copy(meta = MusicInfoMetaOnline("42", "", "https://img1.kuwo.cn/test.png"))
        assertEquals("https://img1.kuwo.cn/test.png", source.resolvePicture(known) { error("cached artwork should not request metadata") })
        assertEquals("", source.resolvePicture(song) { "https://example.invalid/audio.flac" })
    }

    @Test fun cancellationDoesNotFallBackToSecondRequest() = runBlocking {
        var count = 0
        try {
            source.resolvePicture(song) { count++; throw CancellationException() }
            fail("Cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals(1, count)
        }
    }
}
