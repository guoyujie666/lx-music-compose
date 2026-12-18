package cn.guoyujie666.music.compose.wear

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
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
