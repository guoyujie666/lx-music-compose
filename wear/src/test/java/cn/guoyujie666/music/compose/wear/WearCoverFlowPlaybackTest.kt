package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class WearCoverFlowPlaybackTest {
    private val songs = List(3) { MusicInfo("song-$it", "Song $it", "Band", KnownSources.WY,
        meta = MusicInfoMetaOnline("$it", "", null)) }
    private val tracks = songs.map { WearTrack(it.name, it.singer, "art:${it.id}", it.id) }

    @Test fun clickImmediatelyShowsSelectedTrackBeforeResolverAndRetainsQueueUntilReady() = runBlocking {
        val ready = CompletableDeferred<Boolean>()
        var actual: WearCoverFlowSelection? = null
        val coordinator = WearCoverFlowPlayback(this, { "Failed" }) {
            actual = it
            ready.await()
        }
        coordinator.start(songs, 2, tracks[2], recordTrial = true)
        assertEquals(WearCoverFlowPending(tracks[2], loading = true, song = songs[2]), coordinator.pending.value)
        yield()
        assertEquals(songs, actual?.songs)
        assertEquals(2, actual?.index)
        assertTrue(actual?.recordTrial == true)
        assertTrue(coordinator.pending.value?.loading == true)
        ready.complete(true)
        yield()
        assertNull(coordinator.pending.value)
    }

    @Test fun resolverFailureKeepsSelectedCoverAndRetryUsesExactlyTheSameQueue() = runBlocking {
        val requests = mutableListOf<WearCoverFlowSelection>()
        val controller = WearCoverFlowPlayback(this, { "Failed" }) {
            requests += it
            requests.size > 1
        }
        controller.start(songs, 1, tracks[1], recordTrial = false)
        yield()
        assertEquals(WearCoverFlowPending(tracks[1], loading = false, error = "Failed", song = songs[1]), controller.pending.value)
        controller.retry()
        assertTrue(controller.pending.value?.loading == true)
        yield()
        assertEquals(2, requests.size)
        assertEquals(requests[0], requests[1])
        assertNull(controller.pending.value)
    }

    @Test fun replacementAndCancellationRejectEvenLateNonCooperativeResolverResults() = runBlocking {
        val stale = CompletableDeferred<Boolean>()
        val latest = CompletableDeferred<Boolean>()
        val controller = WearCoverFlowPlayback(this, { "Failed" }) {
            if (it.index == 0) withContext(NonCancellable) { stale.await() } else latest.await()
        }
        controller.start(songs, 0, tracks[0], recordTrial = false)
        yield()
        controller.start(songs, 1, tracks[1], recordTrial = false)
        yield()
        stale.complete(false)
        yield()
        assertEquals(WearCoverFlowPending(tracks[1], loading = true, song = songs[1]), controller.pending.value)
        controller.cancel()
        latest.complete(true)
        yield()
        assertNull(controller.pending.value)
        controller.retry()
        assertNull(controller.pending.value)
    }
}
