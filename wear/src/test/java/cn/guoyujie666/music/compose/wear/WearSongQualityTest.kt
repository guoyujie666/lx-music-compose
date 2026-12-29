package cn.guoyujie666.music.compose.wear

import android.content.Context
import cn.guoyujie666.music.compose.core.player.AudioStreamInfo
import cn.guoyujie666.music.compose.core.player.ProbedStream
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.player.probeAudioStream
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wearsync.ProxyUrlRequest
import cn.guoyujie666.music.compose.wearsync.ProxyUrlResponse
import cn.guoyujie666.music.compose.wearsync.WearSyncCodec
import java.lang.reflect.Proxy
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h260dp-notround-xhdpi")
class WearSongQualityTest {
    @get:Rule val ui = createComposeRule()
    private val song = MusicInfo("wy_1", "First", "Band", "wy", meta = MusicInfoMetaOnline("1", "", null))
    private val url = "https://example.com/track.flac"

    private fun playing(track: MusicInfo, quality: String) = WearPlaybackState(
        currentTrack = WearTrack(track.name, track.singer, mediaId = track.id),
        currentMediaId = track.id, currentOnlineSong = track, currentQuality = quality, isReady = true,
    )

    @Test fun detailsShowActualQualityAndOnlyOfferVerifiedStreams() {
        val playback = mutableStateOf(playing(song, "128k"))
        val probes = mutableListOf<String>()
        var selected: Triple<String, String, String?>? = null
        val callbacks = WearPhase3Callbacks(
            probeQuality = { _, quality ->
                probes.add(quality)
                when (quality) {
                    "192k" -> error("source unavailable")
                    "flac" -> ProbedStream(url, AudioStreamInfo(bytes = 12345678, codec = "FLAC", bits = 16, sampleRate = 44100, channels = 2))
                    else -> null
                }
            },
            onSelectSongQuality = { id, q, stream ->
                selected = Triple(id, q, stream)
                playback.value = playing(song, q)
                true
            },
        )
        ui.setContent {
            WearMusicApp(
                playback = playback.value, onPlaybackAction = {},
                localLibrary = WearLocalLibraryState.PermissionRequired,
                onRefreshLibrary = {}, onRequestLibraryAccess = {}, onPlayLocalTracks = { _, _, _ -> false },
                phase3Callbacks = callbacks,
            )
        }
        ui.onNodeWithTag("wear-current-song-pages").performTouchInput { swipeDown(startY = height * .25f, endY = height * .86f) }
        ui.onNodeWithTag("wear-song-detail").assertExists()
        val detail = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-song-detail")))
        detail.performScrollToNode(hasText("Switch quality"))
        ui.runOnIdle { assertTrue(probes.isEmpty()) }
        ui.onNode(hasText("Switch quality") and hasText("128k Standard")).performClick()
        ui.onNodeWithText("128k Standard").assertIsSelected()
        ui.onNodeWithText("192k High").assertDoesNotExist()
        ui.onNodeWithText("320k HQ").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("128k", "192k", "320k", "flac", "flac24bit"), probes) }
        ui.onNodeWithText("12.3 MB", substring = true).assertExists()
        ui.onNodeWithText("FLAC Lossless").performClick()
        ui.runOnIdle { assertEquals(Triple(song.id, "flac", url), selected) }
        ui.onNodeWithTag("wear-song-detail").assertExists()
        detail.performScrollToNode(hasText("Switch quality"))
        ui.onNode(hasText("Switch quality") and hasText("FLAC Lossless")).assertExists()
    }

    @Test fun changingSongsCancelsOldProbesAndClearsUrls() {
        val track = mutableStateOf(song)
        var cancelled = false
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                SongQualityScreen(track.value, "128k", probe = { music, quality ->
                    when {
                        music.id != song.id -> null
                        quality == "128k" -> null
                        quality == "192k" -> ProbedStream(url, AudioStreamInfo())
                        else -> try { awaitCancellation() } finally { cancelled = true }
                    }
                }, onSelect = { _, _ -> false })
            }
        }
        ui.onNodeWithText("192k High").assertExists()
        track.value = song.copy(id = "wy_2")
        ui.onNodeWithText("192k High").assertDoesNotExist()
        ui.onNodeWithText("No other qualities available").assertExists()
        ui.runOnIdle { assertTrue(cancelled) }
    }

    @Test fun remembersOnlyTheSelectedSongAcrossStoreRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = WearSongQualities(context)
        store.save(song.id, "flac")
        val reopened = WearSongQualities(context)
        assertEquals("flac", reopened.get(song.id))
        assertNull(reopened.get("wy_2"))
        assertNull(reopened.get("tx_1"))
        reopened.save(song.id, "320k")
        assertEquals("320k", store.get(song.id))
    }

    @Test fun prefetchAndDuplicateUrlsCannotOverrideCurrentOrSavedQuality() {
        val store = WearSongQualities(ApplicationProvider.getApplicationContext())
        val uri = Uri.parse(url)
        store.save(song.id, "320k")
        store.recordStream(song.id, uri, "128k")
        store.recordStream("wy_2", Uri.parse("https://example.com/other"), "flac")
        assertTrue(store.sameStream(song.id, uri))
        assertFalse(store.sameStream("wy_2", uri))
        assertEquals("128k", store.resolvedQuality(song.id))
        assertEquals("320k", store.get(song.id))
    }

    @Test fun actualFallbackQualityAndOriginalIdentitySurviveQueueRestore() {
        val other = song.copy(id = "tx_1", source = "tx")
        val item = WearResolveUrlResult.Resolved(buildOnlineMediaItem(other, url), other, true, "320k")
            .queueItemFor(song)
        val restored = item.toPersistedWearTrack()!!.toMediaItem()
        assertEquals("320k", restored.streamQuality)
        assertEquals(song, restored.onlineSong())
        assertEquals(url, restored.localConfiguration!!.uri.toString())
    }

    @Test fun proxyRequestsAreExactOnlyWhenRequestedAndLegacyResponsesStayUnknown() {
        val request = ProxyUrlRequest(song, "flac", exactQuality = true)
        assertEquals(request, WearSyncCodec.decode<ProxyUrlRequest>(WearSyncCodec.encode(request)))
        assertNull(WearSyncCodec.decode<ProxyUrlResponse>("""{"ok":true}""").resolvedQuality)
        val reply = ProxyUrlResponse(true, url, song, resolvedQuality = "flac")
        assertEquals(reply, WearSyncCodec.decode<ProxyUrlResponse>(WearSyncCodec.encode(reply)))
    }

    @Test fun switchKeepsQueueIndexAndPositionWithoutForcingPlay() {
        val item = buildOnlineMediaItem(song, url)
        val calls = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getCurrentMediaItemIndex" -> 7
                "getPlaybackState" -> Player.STATE_BUFFERING
                "replaceMediaItem" -> {
                    calls.add(method.name)
                    assertEquals(7, args[0])
                    assertEquals(item, args[1])
                }
                "seekTo" -> {
                    calls.add(method.name)
                    assertEquals(7, args[0])
                    assertEquals(87_500L, args[1])
                }
                else -> error("Unexpected player call: ${method.name}")
            }
        } as Player
        player.replaceCurrentStream(item, 87_500L)
        assertEquals(listOf("replaceMediaItem", "seekTo"), calls)
    }

    @Test fun skipsLargeCoverWithOneBoundedRangeAndHandlesIgnoredRanges() = runBlocking {
        for (supportsRange in listOf(true, false)) {
            ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5000
                val requests = async(Dispatchers.IO) {
                    List(2) { index ->
                        server.accept().use { socket ->
                            socket.soTimeout = 5000
                            val range = socket.getInputStream().bufferedReader().lineSequence()
                                .takeWhile { it.isNotEmpty() }.single { it.startsWith("Range:", true) }
                            val payload = if (index == 0) {
                                // ID3v2 with a 16 KiB picture. Audio starts at 16394.
                                byteArrayOf(73, 68, 51, 3, 0, 0, 0, 1, 0, 0).copyOf(8192)
                            } else byteArrayOf(-1, -5, -112, 0)
                            val start = if (index == 0) 0 else 16394
                            val status = if (index == 0 || supportsRange) {
                                "206 Partial Content\r\nContent-Range: bytes $start-${start + payload.size - 1}/9400000"
                            } else "200 OK"
                            val response = "HTTP/1.1 $status\r\nContent-Type: audio/mpeg\r\n" +
                                "Content-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                            socket.getOutputStream().write(response.toByteArray() + payload)
                            range.substringAfter(':').trim()
                        }
                    }
                }
                val info = probeAudioStream(Uri.parse("http://127.0.0.1:${server.localPort}/large"))
                assertEquals(listOf("bytes=0-8191", "bytes=16394-24585"), requests.await())
                assertEquals(9400000L, info?.bytes)
                assertEquals(if (supportsRange) 128 else null, info?.kbps)
            }
        }
    }

    @Test fun probeRequestsOnlyASmallRangeAndRejectsErrorPages() = runBlocking {
        for (type in listOf("audio/flac", "text/html")) {
            ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5000
                val request = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val headers = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
                        val response = "HTTP/1.1 206 Partial Content\r\nContent-Type: $type\r\n" +
                            "Content-Range: bytes 0-31/23456789\r\nContent-Length: 32\r\nConnection: close\r\n\r\n" + "fLaC".repeat(8)
                        socket.getOutputStream().write(response.toByteArray())
                        headers
                    }
                }
                val opened = probeAudioStream(Uri.parse("http://127.0.0.1:${server.localPort}/stream"))
                assertTrue(request.await().any { it.equals("Range: bytes=0-8191", ignoreCase = true) })
                assertEquals(type == "audio/flac", opened != null)
                if (opened != null) assertEquals(23456789L, opened.bytes)
            }
        }
    }
}
