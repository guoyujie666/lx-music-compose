package cn.guoyujie666.music.compose.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardMusicStorageTest {

    @Test
    fun targetRelativePathMatchesStandardDirectoryWithoutPrefixCollisions() {
        assertTrue(StandardMusicStorage.isTargetRelativePath("Music/LX Music/"))
        assertTrue(StandardMusicStorage.isTargetRelativePath("Music/LX Music"))
        assertTrue(StandardMusicStorage.isTargetRelativePath("music/lx music/"))
        assertTrue(StandardMusicStorage.isTargetRelativePath("/Music/LX Music/"))

        assertFalse(StandardMusicStorage.isTargetRelativePath("Music/LX Music 2/"))
        assertFalse(StandardMusicStorage.isTargetRelativePath("Music/LX Music/Sub/"))
        assertFalse(StandardMusicStorage.isTargetRelativePath("Music/"))
        assertFalse(StandardMusicStorage.isTargetRelativePath(""))
        assertFalse(StandardMusicStorage.isTargetRelativePath(null))
    }

    @Test
    fun displayNameValidationRejectsTraversalAndBlankValues() {
        assertTrue(StandardMusicStorage.isValidDisplayName("Blue Hour - LX Sessions.flac"))
        assertFalse(StandardMusicStorage.isValidDisplayName(""))
        assertFalse(StandardMusicStorage.isValidDisplayName("   "))
        assertFalse(StandardMusicStorage.isValidDisplayName("."))
        assertFalse(StandardMusicStorage.isValidDisplayName(".."))
        assertFalse(StandardMusicStorage.isValidDisplayName("sub/track.mp3"))
        assertFalse(StandardMusicStorage.isValidDisplayName("sub\\track.mp3"))
    }

    @Test
    fun supportedAudioFilterRejectsPartAndHiddenFiles() {
        assertTrue(StandardMusicStorage.isSupportedAudioFileName("track.mp3"))
        assertTrue(StandardMusicStorage.isSupportedAudioFileName("Track.FLAC"))
        assertTrue(StandardMusicStorage.isSupportedAudioFileName("song.m4a"))
        assertTrue(StandardMusicStorage.isSupportedAudioFileName("voice.opus"))

        assertFalse(StandardMusicStorage.isSupportedAudioFileName(".hidden.mp3"))
        assertFalse(StandardMusicStorage.isSupportedAudioFileName("track.mp3.part"))
        assertFalse(StandardMusicStorage.isSupportedAudioFileName("notes.txt"))
    }

    @Test
    fun mimeTypeResolvesCommonAudioExtensions() {
        assertEquals("audio/mpeg", StandardMusicStorage.mimeTypeForFileName("a.mp3"))
        assertEquals("audio/flac", StandardMusicStorage.mimeTypeForFileName("a.FLAC"))
        assertEquals("audio/mp4", StandardMusicStorage.mimeTypeForFileName("a.m4a"))
        assertEquals("audio/ogg", StandardMusicStorage.mimeTypeForFileName("a.ogg"))
        assertEquals("audio/wav", StandardMusicStorage.mimeTypeForFileName("a.wav"))
        assertEquals("audio/opus", StandardMusicStorage.mimeTypeForFileName("a.opus"))
    }
}
