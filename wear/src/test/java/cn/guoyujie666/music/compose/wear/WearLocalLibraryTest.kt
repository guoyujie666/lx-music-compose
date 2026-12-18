package cn.guoyujie666.music.compose.wear

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.library.trialSongsAfterPlay
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WearLocalLibraryTest {
    @Test fun selectsTheAudioPermissionForTheRunningWearVersion() {
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, wearAudioReadPermission(30))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, wearAudioReadPermission(32))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, wearAudioReadPermission(33))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, wearAudioReadPermission(37))
    }

    @Test fun extractsLeafFolderNameFromRelativePath() {
        assertEquals("Running", extractFolderName("Music/Running/"))
        assertEquals("Music", extractFolderName("Music/"))
        assertEquals("", extractFolderName("   "))
        assertEquals("", extractFolderName(null))
    }

    @Test fun groupsTracksByFolderArtistAndAlbumWithUnknownFallback() {
        val tracks = listOf(
            WearLocalTrack(Uri.parse("content://media/1"), WearTrack("A", "Singer B"), album = "Album X", folder = "Workout"),
            WearLocalTrack(Uri.parse("content://media/2"), WearTrack("B", ""), album = "Album A", folder = "Workout"),
            WearLocalTrack(Uri.parse("content://media/3"), WearTrack("C", "Singer A"), album = "", folder = "Commute"),
        )

        val byFolder = groupLocalTracks(tracks, WearLocalGroupMode.Folder, "Unknown")
        assertEquals(listOf("Commute", "Workout"), byFolder.map { it.title })
        assertEquals(listOf(1, 2), byFolder.map { it.tracks.size })

        val byArtist = groupLocalTracks(tracks, WearLocalGroupMode.Artist, "Unknown")
        assertEquals(listOf("Singer A", "Singer B", "Unknown"), byArtist.map { it.title })

        val byAlbum = groupLocalTracks(tracks, WearLocalGroupMode.Album, "Unknown")
        assertEquals(listOf("Album A", "Album X", "Unknown"), byAlbum.map { it.title })
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun mixedQueueKeepsOnlineNeighborsAndMapsIndexWhenLocalPathIsMissing() {
        val one = MusicInfo("wy_1", "一", "Artist", "wy", meta = MusicInfoMetaOnline("1", "Album"))
        val two = one.copy(id = "wy_2", name = "二 & ? #", meta = MusicInfoMetaOnline("2", "Album"))
        val local = MusicInfo("local", "三", "Artist", KnownSources.LOCAL,
            meta = MusicInfoMetaLocal("l", "Album", filePath = "/music/test.mp3"))
        val missing = local.copy(meta = MusicInfoMetaLocal("l", "Album"))
        val songs = listOf(missing, one, local, two)
        val queue = checkNotNull(buildWearQueue(songs, 2))
        assertEquals(listOf(one.id, local.id, two.id), queue.items.map { it.mediaId })
        assertEquals(1, queue.index)
        assertEquals(null, buildWearQueue(songs, 0))
        val restored = queue.items.last().toPersistedWearTrack()!!.toMediaItem()
        assertEquals(two, restored.onlineSong())
        assertEquals("lxqueue", restored.localConfiguration!!.uri.scheme)
        val opened = mutableListOf<MusicInfo>()
        val resolver = WearQueueResolver { song ->
            opened.add(song)
            WearResolveUrlResult.Resolved(buildOnlineMediaItem(song, "https://example.com/track"), song)
        }
        val request = DataSpec(restored.localConfiguration!!.uri)
        val localRequest = DataSpec(queue.items[1].localConfiguration!!.uri)
        assertEquals(localRequest, resolver.resolveDataSpec(localRequest))
        assertEquals("https://example.com/track", resolver.resolveDataSpec(request).uri.toString())
        assertEquals(24L, resolver.resolveDataSpec(request.subrange(24L)).position)
        assertEquals(listOf(two), opened)
        val resolved = MediaItem.Builder().setMediaId(two.id).setUri("https://example.com/song").build()
        for (atTop in listOf(true, false)) {
            val trial = trialSongsAfterPlay(listOf(local, two, one), two, atTop)
            val index = if (atTop) 0 else trial.lastIndex
            val selected = checkNotNull(buildWearQueue(trial, index, resolved))
            assertEquals(resolved, selected.items[selected.index])
            assertEquals(trial.map { it.id }, selected.items.map { it.mediaId })
        }
    }

    @Test fun onlineTrackSurvivesServiceRestartWithProviderMetadataAndQueuePosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val song = MusicInfo(
            "kg_123", "Title", "Artist", "kg", "03:45",
            MusicInfoMetaOnline("123", "Album", "https://example.com/cover", extra = mapOf("hash" to "abc")),
        )
        val item = MediaItem.Builder().setMediaId(song.id).setUri("https://example.com/music").build()
            .withOnlineSong(song)
        val state = PersistedWearPlaybackState(
            queue = listOf(PersistedWearTrack("local", "file:///Music/a.mp3", "Local"), item.toPersistedWearTrack()!!),
            currentIndex = 1, positionMs = 42_000, playbackSpeed = 1.5f,
        )
        WearPlaybackStateStore(context).save(state)
        val restored = WearPlaybackStateStore(context).load()
        assertEquals(state, restored)
        assertEquals(song, restored.queue[restored.currentIndex].toMediaItem().onlineSong())
        assertEquals(null, restored.queue.first().toMediaItem().onlineSong())
    }

    @Test fun legacyProviderIdIsRecoveredOnlyForStreams() {
        val legacy = PersistedWearTrack("wy_456", "https://example.com/music", "Title")
        assertEquals("456", legacy.toMediaItem().onlineSong()?.meta?.songId)
        assertEquals(null, legacy.copy(uri = "file:///Music/wy_456.mp3").toMediaItem().onlineSong())
    }

    @Test fun populatesAndRoundTripsArtworkUriThroughMediaItemAndPersistence() {
        val uri = Uri.parse("content://media/external/audio/media/42")
        val local = WearLocalTrack(
            uri = uri,
            track = WearTrack("Midnight Echo", "LX Sessions", artworkUri = uri.toString(), mediaId = uri.toString()),
            album = "Midnight",
            folder = "Running",
        )
        val item = local.toMediaItem()
        assertEquals(uri, item.mediaMetadata.artworkUri)
        val persisted = item.toPersistedWearTrack()
        assertEquals(uri.toString(), persisted?.artworkUri)
        assertEquals(uri, persisted?.toMediaItem()?.mediaMetadata?.artworkUri)
    }
}
