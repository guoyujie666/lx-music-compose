package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.core.model.DownloadTaskStatuses
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy
import cn.guoyujie666.music.compose.wear.download.WearDownloadScreen
import cn.guoyujie666.music.compose.wear.download.WearDownloadTaskItem
import cn.guoyujie666.music.compose.wear.download.WearDownloadUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w280dp-h640dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearDownloadProgressTest {
    @get:Rule val ui = createComposeRule()

    @Test fun activeCardRendersLongFilledSegmentAndVisibleTrackWithFormalQualityName() {
        val progress = mutableFloatStateOf(.61f)
        val song = MusicInfo("test", "Offline song", "Artist", KnownSources.WY,
            meta = MusicInfoMetaOnline("1", "", null))
        ui.setContent {
            WearMusicScaffold(isWatch = false) {
                MaterialTheme(colorScheme = ColorScheme(primary = Color.White, surfaceContainer = Color.Black)) {
                    WearDownloadScreen(
                        uiState = WearDownloadUiState(
                            tasks = listOf(WearDownloadTaskItem(
                                id = "test", song = song, quality = KnownQualities.FLAC_24BIT,
                                fileName = "test.flac", filePath = "/test.flac",
                                status = DownloadTaskStatuses.RUN, progress = progress.floatValue,
                            )),
                            policy = WearDownloadPolicy(quality = KnownQualities.FLAC_24BIT),
                        ),
                        currentMediaId = null, isPlaying = false, onOpenPolicy = {}, onCancelTask = {},
                        onClearCompleted = {}, onPlayDownloaded = { _, _ -> }, onDeleteDownloaded = {},
                    )
                }
            }
        }
        ui.onNodeWithText("FLAC Hi-Res · Wi-Fi").assertIsDisplayed()
        ui.onNodeWithText("Downloading 61% · FLAC Hi-Res").assertIsDisplayed()
        val bar = ui.onNodeWithTag("wear-download-progress-test", useUnmergedTree = true)
        fun checkProgress(fraction: Float, filledAt: Float, trackAt: Float) {
            bar.assertIsDisplayed().assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(fraction, 0f..1f),
            ))
            val pixels = bar.captureToImage().toPixelMap()
            assertTrue("Progress indicator has no usable width", pixels.width > pixels.height * 4)
            fun value(x: Float) = pixels[(pixels.width * x).toInt(), pixels.height / 2].luminance()
            assertTrue("Filled segment missing", value(filledAt) > .7f)
            assertTrue("Empty track must be visible but dimmer than fill", value(trackAt) in 0.015f..0.3f)
        }
        checkProgress(.61f, .45f, .8f)
        ui.runOnIdle { progress.floatValue = .21f }
        ui.onNodeWithText("Downloading 21% · FLAC Hi-Res").assertIsDisplayed()
        checkProgress(.21f, .12f, .45f)
    }
}
