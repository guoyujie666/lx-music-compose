package cn.guoyujie666.music.compose.wear

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Test

class WearLocalLibraryTest {
    @Test fun selectsTheAudioPermissionForTheRunningWearVersion() {
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, wearAudioReadPermission(30))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, wearAudioReadPermission(32))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, wearAudioReadPermission(33))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, wearAudioReadPermission(37))
    }
}
