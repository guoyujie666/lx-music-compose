package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.Composable
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import androidx.wear.compose.ui.tooling.preview.WearPreviewFontScales

private val previewTracks = listOf(
    WearTrack("Blue Hour", "LX Sessions"),
    WearTrack("Night Drive", "LX Sessions"),
    WearTrack("First Light", "LX Sessions"),
)

private val previewPlayback = WearPlaybackState(
    currentTrack = previewTracks.first(),
    currentQueueIndex = 0,
    queue = previewTracks,
    isPlaying = true,
    positionMs = 87_000,
    durationMs = 210_000,
    canSkipNext = true,
    isReady = true,
)

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun PlayerPreview() {
    WearMusicScaffold {
        NowPlayingScreen(
            playback = previewPlayback,
            onPlaybackAction = {},
            onOpenMore = {},
            onOpenVolume = {},
            onOpenLibrary = {},
        )
    }
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun EmptyPlayerPreview() {
    WearMusicScaffold {
        NowPlayingScreen(
            playback = WearPlaybackState(),
            onPlaybackAction = null,
            onOpenMore = {},
            onOpenVolume = {},
            onOpenLibrary = {},
        )
    }
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun QueuePreview() {
    WearMusicScaffold { PlaybackQueueScreen(previewPlayback, onAction = {}, onOpenLibrary = {}) }
}

@WearPreviewDevices
@Composable
private fun BrowsePreview() {
    WearMusicScaffold {
        WearHomeBrowseScreen(
            playback = previewPlayback,
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
        )
    }
}
