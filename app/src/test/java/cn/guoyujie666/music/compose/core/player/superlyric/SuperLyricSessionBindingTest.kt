package cn.guoyujie666.music.compose.core.player.superlyric

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.FlagSet
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.player.PlaybackLyricDocument
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SuperLyricSessionBindingTest {
    private fun doc(id: Long) = PlaybackLyricDocument(id, "local_synthetic", "Synthetic title", "artist", "album",
        listOf(LyricLine(1000L, "Synthetic text")))

    // Real Media3 items/metadata; fake player lifecycle and Binder sink.
    private class Session(private val title: String = "Synthetic title") {
        var requestId: Long? = null
        var item: MediaItem? = null
        var state = Player.STATE_IDLE
        var metadata: MediaMetadata = MediaMetadata.EMPTY
        var duration = 4000L
        private val listeners = mutableSetOf<Player.Listener>()
        val player = mockk<Player>(relaxed = true).also {
            every { it.currentMediaItem } answers { item }
            every { it.playbackState } answers { state }
            every { it.mediaMetadata } answers { metadata }
            every { it.duration } answers { duration }
            every { it.addListener(any()) } answers { listeners.add(firstArg()); Unit }
            every { it.removeListener(any()) } answers { listeners.remove(firstArg()); Unit }
        }
        fun setTrack(request: Long, mediaId: String = "request:$request:1", ready: Boolean = true, displayTitle: String = title) {
            requestId = request
            metadata = MediaMetadata.Builder().setTitle(displayTitle).build()
            item = MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(metadata).build()
            state = if (ready) Player.STATE_READY else Player.STATE_BUFFERING
            emit()
        }
        fun emit() {
            val events = Player.Events(FlagSet.Builder().build())
            listeners.toList().forEach { it.onEvents(player, events) }
        }
    }

    @Test fun bindingRejectsRetainedItemAndMetadataMismatchSurvivesBufferingAndOldServiceClose() = runBlocking {
        val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val events = ConcurrentLinkedQueue<String>()
        val queue = SuperLyricPublicationQueue(worker, object : SuperLyricTransport {
            override fun publish(publication: SuperLyricPublication): SuperLyricResult {
                events.add("publish:${publication.document.requestId}")
                return SuperLyricResult.ACCEPTED
            }
            override fun clear() { events.add("clear") }
        })
        val bindings = SuperLyricSessionBindings(queue)
        val enabled = MutableStateFlow(false)
        val docs = MutableStateFlow<PlaybackLyricDocument?>(doc(2))
        val old = Session()
        val oldBinding = bindings.bind(this, old.player, { old.requestId }, docs, enabled)
        try {
            old.setTrack(2)
            delay(80)
            assertTrue(events.isEmpty())
            enabled.value = true
            old.setTrack(2, mediaId = "request:1:7")
            delay(80); assertTrue(events.isEmpty())
            old.setTrack(2, displayTitle = "Bluetooth title")
            delay(80); assertTrue(events.isEmpty())
            old.setTrack(2, ready = false)
            delay(80); assertTrue(events.isEmpty())
            old.setTrack(2)
            waitUntil { events.toList() == listOf("publish:2") }
            old.state = Player.STATE_BUFFERING
            old.duration = 0; old.emit()
            old.state = Player.STATE_READY
            old.duration = 4000; old.emit()
            delay(80); assertEquals(listOf("publish:2"), events.toList())

            // New service must not be cleared by a late close of the previous binding.
            val newer = Session().apply { setTrack(3) }
            val newDocs = MutableStateFlow<PlaybackLyricDocument?>(doc(3))
            val newBinding = bindings.bind(this, newer.player, { newer.requestId }, newDocs, enabled)
            try {
                waitUntil { events.toList() == listOf("publish:2", "clear", "publish:3") }
                oldBinding.close()
                old.emit()
                delay(80); assertEquals(listOf("publish:2", "clear", "publish:3"), events.toList())
                enabled.value = false
                waitUntil { events.lastOrNull() == "clear" && events.size == 4 }
                enabled.value = true
                waitUntil { events.lastOrNull() == "publish:3" && events.size == 5 }
                newer.state = Player.STATE_IDLE
                newer.emit()
                waitUntil { events.lastOrNull() == "clear" && events.size == 6 }
            } finally { newBinding.close() }
        } finally {
            oldBinding.close()
            worker.cancel()
        }
    }

    @Test fun disablingDuringAnInflightBinderPublishClearsImmediatelyAfterReturn() = runBlocking {
        val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val events = ConcurrentLinkedQueue<String>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val queue = SuperLyricPublicationQueue(worker, object : SuperLyricTransport {
            override fun publish(publication: SuperLyricPublication): SuperLyricResult {
                events.add("publish")
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                return SuperLyricResult.ACCEPTED
            }
            override fun clear() { events.add("clear") }
        })
        val track = Session().apply { setTrack(1) }
        val enabled = MutableStateFlow(true)
        val docs = MutableStateFlow<PlaybackLyricDocument?>(doc(1))
        val binding = SuperLyricSessionBindings(queue).bind(this, track.player, { track.requestId }, docs, enabled)
        try {
            waitUntil { started.count == 0L }
            enabled.value = false
            delay(80)
            release.countDown()
            waitUntil { events.toList() == listOf("publish", "clear") }
        } finally {
            release.countDown()
            binding.close()
            worker.cancel()
        }
    }

    private suspend fun waitUntil(predicate: () -> Boolean) = withTimeout(5000) {
        while (!predicate()) delay(10)
    }
}
