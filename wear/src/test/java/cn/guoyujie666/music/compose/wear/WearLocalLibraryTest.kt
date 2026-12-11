package cn.guoyujie666.music.compose.wear

import android.Manifest
import android.net.Uri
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
