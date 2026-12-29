package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.text.format.Formatter
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.UpdateState
import cn.guoyujie666.music.compose.wear.settings.WearUpdateDownloadControls
import cn.guoyujie666.music.compose.wear.settings.WearUpdateScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w280dp-h440dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearUpdateProgressTest {
    @get:Rule val ui = createComposeRule()
    private val download = mutableStateOf<UpdateState>(UpdateState.Idle)
    private val sources = mutableListOf<Boolean>()
    private var cancels = 0
    private val barTag = "wear-update-download-progress"
    private val statusTag = "wear-update-download-status"

    // Mount the real update page with only its controller replaced by deterministic transfer state.
    private fun mount(total: Long?) {
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                MaterialTheme(colorScheme = ColorScheme(primary = Color.White, background = Color.Black)) {
                    WearUpdateScreen(
                        initial = ReleaseUpdate.Available("26", "notes", "https://example.invalid/update.apk", 100026),
                        downloadControls = {
                            WearUpdateDownloadControls(
                                state = download.value,
                                download = { viaProxy ->
                                    sources += viaProxy
                                    download.value = UpdateState.Downloading(viaProxy, 0L, total)
                                },
                                cancel = {
                                    cancels++
                                    download.value = UpdateState.Idle
                                },
                                install = { error("Unexpected install") },
                            )
                        },
                    ) { error("Already checked") }
                }
            }
        }
    }

    private fun tap(label: String) {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        ui.onNodeWithText(label).performClick()
    }

    private fun progressBar(): SemanticsNodeInteraction {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(barTag))
        return ui.onNodeWithTag(barTag, useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertFraction(value: Float): SemanticsNodeInteraction = progressBar().assert(
        SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(value, 0f..1f)),
    )

    @Test fun knownSizeShowsRealBytesAndGrowingFilledBarThenCancels() {
        val total = 8_000_000L
        mount(total)
        tap("Direct download")
        assertFraction(0f)
        ui.runOnIdle { download.value = UpdateState.Downloading(false, total / 4, total) }
        val bar = assertFraction(.25f)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val totalText = Formatter.formatShortFileSize(context, total)
        val currentText = Formatter.formatShortFileSize(context, total / 4)
        ui.onNodeWithTag(statusTag).assertTextEquals("GitHub · $currentText / $totalText · 25%")
        fun sample(node: SemanticsNodeInteraction, x: Float): Float {
            val pixels = node.captureToImage().toPixelMap()
            assertTrue("Progress bar has no usable width", pixels.width > pixels.height * 4)
            return pixels[(pixels.width * x).toInt(), pixels.height / 2].luminance()
        }
        assertTrue("Completed segment is not drawn", sample(bar, .12f) > .7f)
        assertTrue("Track must be visible and dimmer than the segment", sample(bar, .60f) in 0.015f..0.3f)
        ui.runOnIdle { download.value = UpdateState.Downloading(false, total * 3 / 4, total) }
        val more = assertFraction(.75f)
        ui.onNodeWithTag(statusTag).assert(hasText("75%", substring = true))
        assertTrue("The visible segment must grow with the downloaded bytes", sample(more, .60f) > .7f)
        tap("Cancel download")
        ui.onNodeWithTag(barTag, useUnmergedTree = true).assertDoesNotExist()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Direct download"))
        ui.runOnIdle {
            assertEquals(listOf(false), sources)
            assertEquals(1, cancels)
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w227dp-h227dp-round-xhdpi")
    fun roundScreenUnknownSizeHasIndeterminateBarAndCanRevealKnownSize() {
        mount(null)
        tap("GH-Proxy download")
        progressBar().assert(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        ))
        ui.runOnIdle { download.value = UpdateState.Downloading(true, 1_000_000L, null) }
        progressBar().assert(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        ))
        val status = ui.onNodeWithTag(statusTag)
        status.assert(hasText("GH-Proxy", substring = true))
        status.assert(!hasText("%", substring = true))
        ui.runOnIdle { download.value = UpdateState.Downloading(true, 2_000_000L, 4_000_000L) }
        assertFraction(.5f)
        status.assert(hasText("50%", substring = true))
        tap("Cancel download")
        ui.onNodeWithTag(barTag, useUnmergedTree = true).assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf(true), sources)
            assertEquals(1, cancels)
        }
    }
}
