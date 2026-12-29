package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.DownloadManager
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.music.sources.KgSource
import cn.guoyujie666.music.compose.core.music.sources.KwSource
import cn.guoyujie666.music.compose.core.music.sources.MgSource
import cn.guoyujie666.music.compose.core.music.sources.TxSource
import cn.guoyujie666.music.compose.core.music.sources.WySource
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsController
import cn.guoyujie666.music.compose.wear.lyrics.WearMultiSourceLyricEngine
import cn.guoyujie666.music.compose.wear.sync.WearSyncController
import cn.guoyujie666.music.compose.wear.sync.parseHostPort
import cn.guoyujie666.music.compose.wear.sync.toWearPlaybackState
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy
import cn.guoyujie666.music.compose.wearsync.WearSyncCodec
import cn.guoyujie666.music.compose.wearsync.WearTransportKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class Phase5FeaturesTest {

    @Test
    fun parseHostPortHandlesValidAndInvalidInputs() {
        assertEquals("192.168.1.20" to 23339, parseHostPort("192.168.1.20:23339"))
        assertEquals("192.168.1.20" to WearSyncCodec.DEFAULT_LAN_PORT, parseHostPort("192.168.1.20"))
        assertEquals("10.0.0.8" to 8080, parseHostPort("http://10.0.0.8:8080/ping"))
        assertEquals("phone.local" to 9090, parseHostPort("https://phone.local:9090"))
        assertNull(parseHostPort("   "))
        assertNull(parseHostPort("192.168.1.20:0"))
        assertNull(parseHostPort("192.168.1.20:99999"))
        assertNull(parseHostPort("192.168.1.20:abc"))
    }

    @Test
    fun remotePlaybackStateMapsToWearPlaybackStateAcrossPlayModes() {
        val snapshot = RemotePlaybackState(
            currentTrack = RemoteTrackSnapshot(
                mediaId = "tx_99",
                title = "Night Drive",
                artist = "LX Band",
                artworkUri = "https://example.com/art.jpg",
            ),
            queuePreview = listOf(
                RemoteTrackSnapshot(mediaId = "tx_99", title = "Night Drive", artist = "LX Band"),
                RemoteTrackSnapshot(mediaId = "tx_100", title = "Dawn", artist = "LX Band"),
            ),
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = 180_000L,
            playMode = "singleLoop",
            volumePercent = 72,
        )

        val mapped = snapshot.toWearPlaybackState()
        assertEquals("Night Drive", mapped.currentTrack?.title)
        assertEquals("LX Band", mapped.currentTrack?.artist)
        assertEquals("tx_99", mapped.currentMediaId)
        assertEquals(2, mapped.queue.size)
        assertTrue(mapped.isPlaying)
        assertTrue(mapped.isReady)
        assertEquals(0.25f, mapped.progress ?: 0f, 0.001f)
        assertEquals(WearPlayMode.SingleLoop, mapped.playMode)

        assertEquals(WearPlayMode.Random, snapshot.copy(playMode = "random").toWearPlaybackState().playMode)
        assertEquals(WearPlayMode.ListOrder, snapshot.copy(playMode = "list").toWearPlaybackState().playMode)
        assertEquals(WearPlayMode.StopAfterTrack, snapshot.copy(playMode = "none").toWearPlaybackState().playMode)
        assertEquals(WearPlayMode.ListLoop, snapshot.copy(playMode = "listLoop").toWearPlaybackState().playMode)

        val empty = RemotePlaybackState().toWearPlaybackState()
        assertNull(empty.currentTrack)
        assertFalse(empty.canSkipNext)
        assertFalse(empty.canSkipPrevious)
    }

    @Test
    fun syncControllerPersistsTargetChannelStrategyAndLanEndpoint() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("wear_companion_sync_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        val httpClient = HttpClient(OkHttp)
        try {
            val controller = createSyncController(context, httpClient)
            assertEquals(PlaybackTarget.Watch, controller.uiState.value.target)
            assertEquals(WearTransportKind.Auto, controller.uiState.value.preferredChannel)
            assertEquals(SyncMergeStrategy.Merge, controller.uiState.value.syncStrategy)

            controller.setTarget(PlaybackTarget.Phone)
            controller.cycleChannel() // Auto -> DataLayer
            assertEquals(WearTransportKind.DataLayer, controller.uiState.value.preferredChannel)
            controller.cycleChannel() // DataLayer -> Lan
            assertEquals(WearTransportKind.Lan, controller.uiState.value.preferredChannel)
            controller.toggleSyncStrategy() // Merge -> Overwrite
            controller.updateLanEndpoint("192.168.50.10", 24444)
            controller.updatePairingCode("12ab34cd5678") // keeps 6 digits: 123456
            controller.stopRemotePolling()

            val reloaded = createSyncController(context, httpClient)
            assertEquals(PlaybackTarget.Phone, reloaded.uiState.value.target)
            assertEquals(WearTransportKind.Lan, reloaded.uiState.value.preferredChannel)
            assertEquals(SyncMergeStrategy.Overwrite, reloaded.uiState.value.syncStrategy)
            assertEquals("192.168.50.10", reloaded.uiState.value.lanHost)
            assertEquals(24444, reloaded.uiState.value.lanPort)
            assertEquals("123456", reloaded.uiState.value.pairingCode)
        } finally {
            httpClient.close()
        }
    }

    private fun createSyncController(context: Context, httpClient: HttpClient): WearSyncController {
        val registry = SourceRegistry()
        val eventBus = EventBus()
        val songListManager = SongListManager(context)
        val aggregate = AggregateSearch(
            kwSource = KwSource(),
            kgSource = KgSource(),
            txSource = TxSource(),
            wySource = WySource(),
            mgSource = MgSource(),
            sourceRegistry = registry,
        )
        val userApiManager = UserApiManager(context, eventBus, registry, httpClient)
        val userApiController = WearUserApiController(userApiManager, registry, aggregate, httpClient)
        val lyricsController = WearLyricsController(context, LrcParser(), aggregate, registry, WearMultiSourceLyricEngine(httpClient))
        val downloadController = WearDownloadController(context, DownloadManager(), userApiController, lyricsController, httpClient)
        return WearSyncController(
            context = context,
            songListManager = songListManager,
            userApiManager = userApiManager,
            downloadController = downloadController,
        )
    }
}
