package cn.guoyujie666.music.compose.core.player.superlyric

import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.player.PlaybackLyricDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SuperLyricPublicationTest {
    private fun document(request: Long = 1, lines: List<LyricLine> = listOf(
        LyricLine(1000, "alpha beta", "synthetic translation", "synthetic phonetic",
            listOf(LyricWord("alpha ", 150, 280), LyricWord("beta", 430, 300))),
        LyricLine(2500, "gamma", words = listOf(LyricWord("gamma", 120, 500))),
    )) = PlaybackLyricDocument(request, "local_synthetic", "Synthetic song", "Example artist", "Example album", lines)

    private fun publication(request: Long = 1) = SuperLyricPublication(1, document(request), "request:$request:1", 4000)

    @Test fun conversionPreservesMetadataTranslationsAndAbsoluteWordTimes() {
        val doc = publication().toApiLyric()!!
        assertEquals("Synthetic song", doc.title)
        assertEquals("Example artist", doc.artist)
        assertEquals("Example album", doc.album)
        assertEquals(4000L, doc.duration)
        assertEquals(listOf(1000L, 2500L), doc.lines.map { it.start })
        assertEquals(listOf(2500L, 4000L), doc.lines.map { it.end })
        assertEquals(listOf(1150L, 1430L), doc.lines.first().words!!.map { it.start })
        assertEquals(listOf(1430L, 1730L), doc.lines.first().words!!.map { it.end })
        assertEquals("synthetic translation", doc.lines.first().translation)
        assertEquals("synthetic phonetic", doc.lines.first().phonetic)
        assertNotEquals(doc.id, publication(2).toApiLyric()!!.id)
    }

    @Test fun equalLineTimestampsOverlappingWordsAndUnknownDurationAreBounded() {
        val lines = listOf(
            LyricLine(1800, "tail"),
            LyricLine(1000, "x", words = listOf(LyricWord("x", 0, 900))),
            LyricLine(1000, "duplicate"),
            LyricLine(-10, "invalid"),
        )
        val mapped = publication().copy(document = document(lines = lines), durationMs = 0).toApiLyric()!!
        assertEquals(listOf(1000L, 1000L, 1800L), mapped.lines.map { it.start })
        assertEquals(listOf(1900L, 1800L, 6800L), mapped.lines.map { it.end })
        assertNull(mapped.lines[1].words)
        val short = publication().copy(document = document(lines = lines), durationMs = 1600).toApiLyric()!!
        assertEquals(2, short.lines.size)
        assertEquals(1600L, short.lines[0].words!!.single().end)
        assertEquals(1600L, short.lines[0].end)
    }

    @Test fun requiresActualRequestIdentityAndReadySessionAndKeepsPauseOrRebufferStable() {
        val doc = document(2)
        val ready = SuperLyricSessionTrack(2, "request:2:8", doc.title, 4000, ready = true)
        fun select(track: SuperLyricSessionTrack?, enabled: Boolean = true, previous: SuperLyricPublication? = null) =
            selectSuperLyricPublication(4, enabled, doc, track, previous)

        assertNull(select(ready.copy(mediaId = "request:1:7")))
        assertNull(select(ready.copy(requestId = 1)))
        assertNull(select(ready.copy(title = "Bluetooth lyric line")))
        assertNull(select(ready.copy(ready = false)))
        val published = select(ready)!!
        assertEquals(2L, published.document.requestId)
        assertEquals(published, select(ready.copy(ready = false, durationMs = 0), previous = published))
        assertNull(select(ready.copy(ready = false, mediaId = "request:2:9"), previous = published))
        assertNull(select(null, previous = published))
        assertNull(select(ready, enabled = false, previous = published))
        assertNull(selectSuperLyricPublication(4, true, document(1), ready, published))
    }

    @Test fun serializedQueueClearsOldInFlightSongAndOnlyPublishesLatest() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val events = ConcurrentLinkedQueue<String>()
        val began = CountDownLatch(1)
        val release = CountDownLatch(1)
        val queue = SuperLyricPublicationQueue(scope, object : SuperLyricTransport {
            override fun publish(publication: SuperLyricPublication): SuperLyricResult {
                val id = publication.document.requestId
                events.add("publish:$id")
                if (id == 1L) {
                    began.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
                return SuperLyricResult.ACCEPTED
            }
            override fun clear() { events.add("clear") }
        })
        try {
            queue.submit(publication(1))
            assertTrue(began.await(5, TimeUnit.SECONDS))
            queue.submit(publication(2))
            queue.submit(publication(3))
            release.countDown()
            waitUntil { events.toList() == listOf("publish:1", "clear", "publish:3") }
            queue.submit(publication(3))
            queue.submit(publication(3))
            queue.submit(null) // disable/stop/destroy
            waitUntil { events.toList() == listOf("publish:1", "clear", "publish:3", "clear") }
            delay(100)
            assertEquals(listOf("publish:1", "clear", "publish:3", "clear"), events.toList())
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    @Test fun unavailableServiceDoesNotRetryOrClearAndTrackMismatchRetriesOnlyOnce() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val events = ConcurrentLinkedQueue<String>()
        val queue = SuperLyricPublicationQueue(scope, object : SuperLyricTransport {
            override fun publish(publication: SuperLyricPublication): SuperLyricResult {
                val id = publication.document.requestId
                events.add("publish:$id")
                return when (id) {
                    1L -> SuperLyricResult.UNAVAILABLE_OR_REJECTED
                    2L -> SuperLyricResult.TRACK_MISMATCH
                    else -> SuperLyricResult.ACCEPTED
                }
            }
            override fun clear() { events.add("clear") }
        }, retryDelayMs = 20)
        try {
            queue.submit(publication(1))
            waitUntil { events.size == 1 }
            queue.submit(publication(1))
            delay(100)
            assertEquals(listOf("publish:1"), events.toList())
            queue.submit(publication(2))
            waitUntil { events.size == 3 }
            delay(100)
            assertEquals(listOf("publish:1", "publish:2", "publish:2"), events.toList())
            queue.submit(publication(3))
            waitUntil { events.size == 4 }
            queue.submit(null)
            waitUntil { events.size == 5 }
            assertEquals("clear", events.last())
        } finally {
            scope.cancel()
        }
    }

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(5000) {
        while (!condition()) delay(10)
    }
}
