package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.wear.download.WearDownloadScreen
import cn.guoyujie666.music.compose.wear.download.WearDownloadUiState
import cn.guoyujie666.music.compose.wear.download.WearDownloadedFile
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w240dp-h640dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearLocalQualityScreenTest {
    @get:Rule val ui = createComposeRule()

    // A deliberately mislabeled synthetic STREAMINFO header. No music/audio frames.
    private fun fixture(): File = File.createTempFile(
        "local-quality-", ".mp3", ApplicationProvider.getApplicationContext<Context>().cacheDir,
    ).apply { writeFlacMetadata(this, 24) }

    private fun writeFlacMetadata(file: File, bits: Int) {
        val flac = ByteBuffer.allocate(42).put("fLaC".toByteArray()).putInt(34)
        flac.putLong(18, (96000L shl 44) or (1L shl 41) or ((bits - 1L) shl 36) or 9_600_000L)
        file.writeBytes(flac.array())
    }

    private fun waitForBadge(label: String) {
        ui.waitUntil(10_000L) {
            ui.onAllNodesWithText(label, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText(label, useUnmergedTree = true).assertExists()
    }

    @Test fun localLibraryUsesActualMetadataAndRefreshInvalidatesBadge() {
        val file = fixture()
        try {
            val uri = Uri.fromFile(file)
            val track = WearLocalTrack(
                uri, WearTrack("Fixture title", "Artist", mediaId = uri.toString()),
                sizeBytes = file.length(), modifiedSeconds = 1L,
            )
            val library = mutableStateOf(WearLocalLibraryState.Loaded(listOf(track)))
            var played: WearLocalTrack? = null
            val thumbnail = ImageBitmap(1, 1)
            ui.setContent {
                CompositionLocalProvider(LocalWearArtworkOverride provides { thumbnail }) {
                    WearMusicScaffold(isWatch = true) {
                        LocalLibraryScreen(
                            library = library.value, canPlay = true, onRequestAccess = {}, onRefresh = {},
                            onPlayTracks = { tracks, index, _ -> played = tracks[index] },
                        )
                    }
                }
            }
            waitForBadge("Hi-Res")
            ui.onNodeWithText("Fixture title").performClick()
            ui.runOnIdle { assertEquals(track.uri, played?.uri) }
            writeFlacMetadata(file, 16)
            ui.runOnIdle {
                library.value = WearLocalLibraryState.Loaded(listOf(track.copy(modifiedSeconds = 2L)))
            }
            waitForBadge("SQ")
            ui.onNodeWithText("Hi-Res", useUnmergedTree = true).assertDoesNotExist()
        } finally {
            file.delete()
        }
    }

    @Test fun downloadedPointPlayReturnsToPlaybackPageNotBrowsePager() {
        val file = fixture()
        try {
            val download = WearDownloadedFile(file.name, "Offline fixture", "Artist", file.absolutePath,
                file.length(), file.lastModified())
            val playback = mutableStateOf(WearPlaybackState(
                currentTrack = WearTrack("Old song", "Artist", mediaId = "old"), isReady = true,
            ))
            var accepted = false
            var attempts = 0
            val thumbnail = ImageBitmap(1, 1)
            ui.setContent {
                CompositionLocalProvider(LocalWearArtworkOverride provides { thumbnail }) {
                    WearMusicApp(
                        playback = playback.value, onPlaybackAction = {},
                        localLibrary = WearLocalLibraryState.PermissionRequired, onRefreshLibrary = {},
                        onRequestLibraryAccess = {}, onPlayLocalTracks = { _, _, _ -> false },
                        phase4State = WearPhase4State(downloads = WearDownloadUiState(downloadedFiles = listOf(download))),
                        phase4Callbacks = WearPhase4Callbacks(onPlayDownloadedFiles = { files, index ->
                            attempts++
                            assertEquals(download, files[index])
                            if (accepted) playback.value = playback.value.copy(
                                currentTrack = WearTrack(download.title, "Artist", mediaId = download.filePath),
                                currentMediaId = download.filePath, isPlaying = true,
                            )
                            accepted
                        }),
                    )
                }
            }
            ui.onNodeWithTag("wear-current-song-pages").performTouchInput { swipeRight(startX = width * .2f, endX = width * .8f) }
            ui.onNodeWithTag("wear-browse-home").assertExists()
            ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-browse-home")))
                .performScrollToNode(hasText("Offline downloads"))
            ui.onNodeWithText("Offline downloads").performClick()
            ui.onNodeWithTag("wear-downloads").assertExists()
            ui.onNodeWithText("Offline fixture").performClick()
            ui.onNodeWithTag("wear-downloads").assertExists()
            ui.runOnIdle { accepted = true }
            ui.onNodeWithText("Offline fixture").performClick()
            ui.onNodeWithTag("wear-downloads").assertDoesNotExist()
            ui.onNodeWithText("Offline fixture").assertIsDisplayed()
            ui.onNodeWithContentDescription("More options").assertIsDisplayed()
            ui.runOnIdle { assertEquals(2, attempts) }
        } finally {
            file.delete()
        }
    }

    @Test fun alreadyDownloadedFileAlsoShowsActualQuality() {
        val file = fixture()
        try {
            val download = WearDownloadedFile(
                file.name, "Offline fixture", "Artist", file.absolutePath,
                file.length(), file.lastModified(),
            )
            var played: WearDownloadedFile? = null
            val thumbnail = ImageBitmap(1, 1)
            ui.setContent {
                CompositionLocalProvider(LocalWearArtworkOverride provides { thumbnail }) {
                    WearMusicScaffold(isWatch = true) {
                        WearDownloadScreen(
                            uiState = WearDownloadUiState(downloadedFiles = listOf(download)),
                            currentMediaId = null, isPlaying = false,
                            onOpenPolicy = {}, onCancelTask = {}, onClearCompleted = {},
                            onPlayDownloaded = { files, index -> played = files[index] }, onDeleteDownloaded = {},
                        )
                    }
                }
            }
            waitForBadge("Hi-Res")
            ui.onNodeWithText("Offline fixture").performClick()
            ui.runOnIdle { assertEquals(download.filePath, played?.filePath) }
        } finally {
            file.delete()
        }
    }
}
