package cn.guoyujie666.music.compose.core.player

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SearchResult
import cn.guoyujie666.music.compose.core.music.searchFallbackSources
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FastSourceFallbackTest {
    private fun song(source: String, name: String = "Synthetic song", singer: String = "Synthetic artist", duration: String = "03:00") =
        MusicInfo("id_$source", name, singer, source, duration, MusicInfoMetaOnline(songId = "id_$source", albumName = "Synthetic album"))
    private val original = song("kw")
    private val alt1 = song("wy")
    private val alt2 = song("tx")
    private val alt3 = song("mg")

    @Test fun stalledSearchIsIndividuallyCancelledAndOtherSourcesReturn() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val slow = mockk<MusicSource>()
        val fast = mockk<MusicSource>()
        every { slow.isEnabled } returns true
        every { fast.isEnabled } returns true
        var cancelled = false
        coEvery { slow.searchMusic(any(), any(), any()) } coAnswers {
            try { awaitCancellation() } finally { cancelled = true }
        }
        coEvery { fast.searchMusic(any(), any(), any()) } coAnswers {
            delay(100)
            Result.success(SearchResult(listOf(alt1)))
        }
        val task = async { searchFallbackSources(listOf(slow, fast), "synthetic", dispatcher = dispatcher) }
        advanceTimeBy(5_999)
        assertFalse(task.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(cancelled)
        assertEquals(listOf(alt1), task.await().flatMap { it.list })
        assertEquals(6_000L, currentTime)
    }

    @Test fun providerInnerCancellationDoesNotHangTheSearchOrRace() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val aborted = mockk<MusicSource>()
        val good = mockk<MusicSource>()
        every { aborted.isEnabled } returns true
        every { good.isEnabled } returns true
        coEvery { aborted.searchMusic(any(), any(), any()) } throws CancellationException("provider aborted")
        coEvery { good.searchMusic(any(), any(), any()) } returns Result.success(SearchResult(listOf(alt1, alt2)))
        val fallback = FastSourceFallback(2) { currentTime }
        val winner = fallback.resolve(original, listOf("flac"), "api",
            search = { searchFallbackSources(listOf(aborted, good), "synthetic", dispatcher = dispatcher).flatMap { it.list } },
            resolveOrigin = { null },
            resolveAlternate = { candidate, _ ->
                if (candidate == alt1) throw CancellationException("provider aborted")
                else candidate.source
            },
        )
        assertEquals("tx", winner)
        assertEquals(250L, currentTime)
    }

    @Test fun fastPrimaryDoesNotSendUnnecessarySearchOrAlternateRequests() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        var searches = 0
        var alternateRequests = 0
        val result = fallback.resolve(original, listOf("flac"), "api",
            search = { searches++; listOf(alt1) },
            resolveOrigin = { delay(599); "primary" },
            resolveAlternate = { _, _ -> alternateRequests++; "other" },
        )
        assertEquals("primary", result)
        assertEquals(0, searches)
        assertEquals(0, alternateRequests)
        assertEquals(599L, currentTime)
    }

    @Test fun primaryTimeoutUsesPrefetchAndStaggeredSameTierWinnerCancelsLosers() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        var originCancelled = false
        var loserCancelled = false
        var searchBeganAt = -1L
        val started = mutableListOf<Triple<String, String, Long>>()
        val winner = fallback.resolve(original, listOf("flac", "320k"), "api",
            search = { searchBeganAt = currentTime; delay(2_000); listOf(alt1, alt2, alt3) },
            resolveOrigin = { try { awaitCancellation() } finally { originCancelled = true } },
            resolveAlternate = { song, tier ->
                started += Triple(song.source, tier, currentTime)
                if (song == alt1) {
                    try { awaitCancellation() } finally { loserCancelled = true }
                } else {
                    delay(100)
                    song.source
                }
            },
        )
        assertEquals(600L, searchBeganAt)
        assertTrue(originCancelled)
        assertTrue(loserCancelled)
        assertEquals("tx", winner)
        assertEquals(listOf(Triple("wy", "flac", 8_000L), Triple("tx", "flac", 8_250L)), started)
        assertEquals(8_350L, currentTime)
    }

    @Test fun originIsNotAbandonedAtEightSecondsWhenNoReliableReplacementExists() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        var attempts = 0
        var alternateRequests = 0
        val result = fallback.resolve(original, listOf("flac"), "api",
            search = { listOf(song("wy", singer = "Wrong artist")) },
            resolveOrigin = { attempts++; delay(60_001); "primary" },
            resolveAlternate = { _, _ -> alternateRequests++; "other" },
        )
        assertEquals("primary", result)
        assertEquals(1, attempts)
        assertEquals(0, alternateRequests)
        assertEquals(60_001L, currentTime)
    }

    @Test fun strictMatchingAndTierOrderPreventWrongSongOrLowerQualityWinning() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        val requests = mutableListOf<Pair<String, String>>()
        val winner = fallback.resolve(original, listOf("flac", "320k"), "api",
            search = { listOf(song("kg", singer = "Wrong artist"), song("mg", duration = "03:40"), alt1, alt2) },
            resolveOrigin = { null },
            resolveAlternate = { candidate, tier ->
                requests += candidate.source to tier
                if (tier == "flac") { delay(500); null } else candidate.source
            },
        )
        assertEquals("wy", winner)
        assertEquals(listOf("wy" to "flac", "tx" to "flac", "wy" to "320k"), requests)
    }

    @Test fun rateLimitStopsRaceAndCancelsPendingWorkWithoutSendingNextHedge() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        val requests = mutableListOf<String>()
        val result = runCatching {
            fallback.resolve(original, listOf("flac", "320k"), "api",
                search = { listOf(alt1, alt2, alt3) },
                resolveOrigin = { null },
                resolveAlternate = { candidate, _ ->
                    requests += candidate.source
                    throw FastSourceRateLimitException(IllegalStateException("HTTP 429"))
                },
            )
        }
        assertTrue(result.exceptionOrNull() is FastSourceRateLimitException)
        assertEquals(listOf("wy"), requests)
        assertTrue(IllegalStateException("服务器繁忙").isSourceRateLimited())
        assertTrue(IllegalStateException("HTTP 429").isSourceRateLimited())
        assertFalse(IllegalStateException("song id 429 not found").isSourceRateLimited())
    }

    @Test fun callerCancellationDiscardsPrefetchAndAllActiveCandidates() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        val cancelled = mutableListOf<String>()
        val task = async {
            fallback.resolve<String>(original, listOf("flac"), "api",
                search = { listOf(alt1, alt2, alt3) }, resolveOrigin = { null },
                resolveAlternate = { candidate, _ ->
                    try { awaitCancellation() } finally { cancelled += candidate.source }
                },
            )
        }
        advanceTimeBy(300)
        task.cancelAndJoin()
        assertEquals(setOf("wy", "tx"), cancelled.toSet())
        assertTrue(task.isCancelled)
    }

    @Test fun recentlyFailedCandidateIsCooledDownAndExpiredEntryCanRetry() = runTest {
        val fallback = FastSourceFallback(2) { currentTime }
        var count = 0
        suspend fun attempt(apiId: String) = fallback.resolve(original, listOf("flac"), apiId,
            search = { listOf(alt1) }, resolveOrigin = { null },
            resolveAlternate = { _, _ -> count++; null as String? },
        )
        assertNull(attempt("api"))
        assertNull(attempt("api"))
        assertEquals(1, count)
        assertNull(attempt("another-api"))
        assertEquals(2, count)
        advanceTimeBy(8_000)
        assertNull(attempt("api"))
        assertEquals(3, count)
    }
}
