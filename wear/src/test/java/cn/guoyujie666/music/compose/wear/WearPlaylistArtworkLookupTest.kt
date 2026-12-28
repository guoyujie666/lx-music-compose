package cn.guoyujie666.music.compose.wear

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary
import cn.guoyujie666.music.compose.wear.library.PlaylistDetailScreen
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h227dp-round-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class WearPlaylistArtworkLookupTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private fun online(i: Int, pic: String? = null) = MusicInfo(
        "track-$i", "Song $i", "Artist", KnownSources.WY,
        meta = MusicInfoMetaOnline("track-$i", "", pic),
    )

    @Test fun neighbourhoodIsBoundedAndDuplicatesLocalAndKnownCoversNeverLookUp() = runBlocking {
        val requested = mutableListOf<MusicInfo>()
        val missing = online(2)
        val invalid = online(4, "https://example.invalid/song.flac")
        val known = online(1, "https://example.invalid/known.jpg")
        val local = MusicInfo.local("local", "Local", "Artist", filePath = "/fixtures/local.flac")
        val songs = listOf(local, known, missing, missing, invalid, online(5))
        val cache = WearPlaylistArtworkLookup(lookup = {
            requested.add(it)
            if (it == invalid) "https://example.invalid/not-a-cover.mp3" else "https://example.invalid/new.jpg"
        })
        cache.resolveNear(songs, 2)
        assertEquals(listOf(missing), requested)
        assertEquals("https://example.invalid/new.jpg", cache.reference(missing, null))
        assertEquals(known.meta.picUrl, cache.reference(known, known.meta.picUrl))
        cache.resolveNear(songs, 0)
        assertEquals("/fixtures/local.flac", cache.reference(local, null))
        cache.resolveNear(songs, 3)
        cache.resolveNear(songs, 3)
        assertEquals(listOf(missing, invalid), requested)
        assertNull(cache.reference(invalid, null))
    }

    @Test fun leavingDuringLookupCancelsWithoutCachingAFailure(): Unit = runBlocking {
        var attempts = 0
        val started = CompletableDeferred<Unit>()
        val song = online(0)
        val cache = WearPlaylistArtworkLookup(lookup = {
            attempts++
            if (attempts == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            "https://example.invalid/retry.jpg"
        })
        val job = launch { cache.resolveNear(listOf(song), 0) }
        started.await()
        job.cancelAndJoin()
        assertNull(cache.reference(song, null))
        cache.resolveNear(listOf(song), 0)
        assertEquals(2, attempts)
        assertEquals("https://example.invalid/retry.jpg", cache.reference(song, null))
    }

    @Test fun openingPlaylistLoadsNearbyArtworkWithoutPlayingAndClickKeepsOriginalQueue() {
        val songs = List(7) { online(it) }
        val listId = "test"
        val requested = mutableListOf<MusicInfo>()
        val rendered = mutableSetOf<String>()
        val played = mutableListOf<Pair<List<MusicInfo>, Int>>()
        val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).asImageBitmap()
        val library = WearLibraryUiState(
            playlists = listOf(WearPlaylistSummary(listId, "Test list", songs.size, false)),
            songsByListId = mapOf(listId to songs),
        )
        ui.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { key ->
                if (key?.startsWith("https://example.invalid/") == true) {
                    rendered.add(key)
                    cover
                } else null
            }) {
                WearMusicScaffold(isWatch = true) {
                    WearPlaylistFlowPages(
                        library = library, currentMediaId = null, canPlay = true, routeVisible = true,
                        onPlay = { _, rows, index, _, _ -> played.add(rows to index) },
                        onDetails = {},
                        resolveArtwork = { song ->
                            requested.add(song)
                            "https://example.invalid/${song.id}.jpg"
                        },
                        lists = { choose ->
                            Box(Modifier.fillMaxSize().clickable { choose(listId) }) { Text("Open test list") }
                        },
                    )
                }
            }
        }
        ui.runOnIdle { assertTrue(requested.isEmpty()) }
        ui.onNodeWithText("Open test list").performClick()
        ui.waitUntil(5_000) { rendered.contains("https://example.invalid/track-0.jpg") }
        ui.runOnIdle {
            assertEquals(songs.take(2), requested)
            assertTrue(played.isEmpty())
        }
        ui.onNodeWithTag("wear-flow-card-0").performClick()
        ui.runOnIdle { assertEquals(listOf(songs to 0), played) }
    }
    @Test fun ordinaryPlaylistFillsVisibleRowsOnScrollWithoutScanningOrChangingQueue() {
        val songs = List(40) { online(it) }
        val requested = mutableListOf<MusicInfo>()
        val rendered = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val played = mutableListOf<Pair<List<MusicInfo>, Int>>()
        val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).asImageBitmap()
        ui.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { key ->
                if (key?.startsWith("https://example.invalid/") == true) {
                    rendered.add(key)
                    cover
                } else null
            }) {
                WearMusicScaffold(isWatch = true) {
                    PlaylistDetailScreen(
                        playlist = WearPlaylistSummary("test-ordinary", "Ordinary list", songs.size, false),
                        songs = songs, currentMediaId = null, isPlaying = false, canPlay = true,
                        onPlaySongs = { rows, index, _ -> played.add(rows to index); true },
                        onRemoveSong = {}, onOpenSongDetail = {}, onOpenManage = {}, onOpenBackup = {},
                        resolveArtwork = { song ->
                            requested.add(song)
                            "https://example.invalid/${song.id}.jpg"
                        },
                    )
                }
            }
        }
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(2)
        ui.waitUntil(5_000) { rendered.contains("https://example.invalid/track-0.jpg") }
        ui.runOnIdle {
            assertTrue(requested.size < 8)
            assertFalse(requested.contains(songs[25]))
            assertTrue(played.isEmpty())
        }
        list.performScrollToIndex(27)
        ui.waitUntil(5_000) { rendered.contains("https://example.invalid/track-25.jpg") }
        ui.onNodeWithText("Song 25").performClick()
        ui.runOnIdle {
            assertEquals(listOf(songs to 25), played)
            assertEquals(requested.distinct(), requested)
        }
    }
}
