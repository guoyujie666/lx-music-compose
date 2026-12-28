package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary
import cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h227dp-round-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class WearCoverFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tracks = List(5) { WearTrack("Cover $it", "Artist $it", "art:$it", "row-$it") }
    private val actions = mutableListOf<WearPlaybackAction>()
    private val state = mutableStateOf(WearPlaybackState(
        queue = tracks, currentQueueIndex = 1, currentMediaId = tracks[1].mediaId, currentTrack = tracks[1], isReady = true,
    ))
    private val enabled = mutableStateOf(true)
    private val target = mutableStateOf(PlaybackTarget.Watch)
    private val gallery get() = ui.onNodeWithTag("wear-flow-gallery")

    private fun content() {
        // Synthetic color covers. No network, local music, or live playback needed.
        val art = List(5) { i ->
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(intArrayOf(0xff954579.toInt(), 0xff227bbb.toInt(), 0xff2aaa6b.toInt(),
                    0xffd67d28.toInt(), 0xff5948a0.toInt())[i])
            }.asImageBitmap()
        }
        ui.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { key ->
                key?.removePrefix("art:")?.toIntOrNull()?.let(art::getOrNull)
            }) {
                WearMusicScaffold(isWatch = true) {
                    WearTopLevelPager(
                        state.value, { a ->
                            actions.add(a)
                            if (a is WearPlaybackAction.PlayQueueItem) state.value = state.value.copy(
                                currentTrack = state.value.queue[a.index], currentQueueIndex = a.index,
                                currentMediaId = state.value.queue[a.index].mediaId,
                            )
                        },
                        {}, {}, {}, {}, {}, {}, {}, coverFlowEnabled = enabled.value, playbackTarget = target.value,
                    )
                }
            }
        }
    }

    @Test fun crownBrowsesWithoutPlaybackAndClickFlipsToPlayer_thenBackRestoresCurrentCover() {
        content()
        ui.onNodeWithText("Cover 1").assertIsDisplayed()
        gallery.performRotaryScrollInput { rotateToScrollVertically(58f) }
        ui.waitForIdle()
        ui.onNodeWithText("Cover 2").assertIsDisplayed()
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
        ui.onNodeWithTag("wear-flow-card-2").performClick()
        ui.onNodeWithTag("wear-flow-detail").assertIsDisplayed()
        gallery.assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(listOf(WearPlaybackAction.PlayQueueItem(2)), actions)
            ui.activity.onBackPressedDispatcher.onBackPressed()
        }
        ui.onNodeWithText("Cover 2").assertIsDisplayed()
        ui.onNodeWithTag("wear-flow-card-2").performClick()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
        ui.runOnIdle { assertEquals(1, actions.size) } // opening current song does not restart playback
    }

    @Test fun roundGalleryShowsCenteredAndSideCovers_withoutUsingAnyMusic() {
        content()
        val image = gallery.captureToImage().asAndroidBitmap()
        val y = (image.height * .40f).toInt()
        val middle = image.getPixel(image.width / 2, y)
        val left = image.getPixel(image.width / 8, y)
        val right = image.getPixel(image.width * 7 / 8, y)
        assertTrue("Expected a blue center cover", android.graphics.Color.blue(middle) > android.graphics.Color.red(middle))
        assertNotEquals("Both tilted neighbors must be visible", left, right)
        val report = File("build/reports/cover-flow/round-gallery.png")
        report.parentFile?.mkdirs()
        report.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun fastBackDuringFlipReturnsToOneInteractiveGallery() {
        content()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("wear-flow-card-1").performClick()
        ui.mainClock.advanceTimeBy(100)
        ui.onNodeWithTag("wear-flow-detail").assertExists()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(600)
        ui.mainClock.autoAdvance = true
        gallery.assertIsDisplayed()
        ui.onNodeWithTag("wear-flow-detail").assertDoesNotExist()
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test fun swipingMovesOnlyGalleryBrowseOpensMenuAndQueueChangesDoNotPlay() {
        content()
        ui.onNodeWithTag("wear-flow-covers").performTouchInput { swipeLeft() }
        ui.onNodeWithText("Cover 1").assertDoesNotExist()
        gallery.assertIsDisplayed()
        ui.runOnIdle {
            assertTrue(actions.isEmpty())
            state.value = state.value.copy(queue = listOf(tracks[1]), currentQueueIndex = 0)
        }
        ui.onNodeWithText("Cover 1").assertIsDisplayed()
        gallery.performRotaryScrollInput { rotateToScrollVertically(500f) }
        ui.onNodeWithText("Cover 1").assertIsDisplayed()
        ui.onNodeWithText("Browse").performClick()
        gallery.assertDoesNotExist()
        ui.onNodeWithText("Library & Menu").assertExists()
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test fun defaultRemoteAndEmptyQueueKeepTheOriginalPlayer() {
        enabled.value = WearSettingsUiState().coverFlowEnabled
        content()
        gallery.assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
        ui.runOnIdle { enabled.value = true; target.value = PlaybackTarget.Phone }
        gallery.assertDoesNotExist()
        ui.runOnIdle { target.value = PlaybackTarget.Watch; state.value = WearPlaybackState() }
        gallery.assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
    }

    @Test fun settingTogglesAndSurvivesControllerRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val cache = WearPlaybackCacheManager(context, settings)
        fun controller() = WearSettingsController(context, settings, cache)
        val live = controller()
        ui.setContent {
            val value by live.uiState.collectAsState()
            WearMusicScaffold(isWatch = true) {
                WearAppearanceSettingsScreen(value, {}, {}, {}, {}, onToggleCoverFlow = live::setCoverFlowEnabled)
            }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        val toggle = ui.onNodeWithTag("wear-cover-flow-setting")
        toggle.assertIsOff().performClick().assertIsOn()
        assertTrue(controller().uiState.value.coverFlowEnabled)
        toggle.performClick().assertIsOff()
        assertFalse(controller().uiState.value.coverFlowEnabled)
    }

    @Test fun openingFavoritesFromTileWaitsForTheFirstLibrarySnapshot() {
        val library = mutableStateOf(WearLibraryUiState(isLoading = true))
        val tile = mutableStateOf<String?>(LxWearTileService.TARGET_FAVORITES)
        ui.setContent {
            WearMusicApp(
                playback = state.value, onPlaybackAction = {}, localLibrary = WearLocalLibraryState.PermissionRequired,
                onRefreshLibrary = {}, onRequestLibraryAccess = {}, onPlayLocalTracks = { _, _, _ -> false },
                playlistState = library.value, phase4State = WearPhase4State(tileLaunchTarget = tile.value),
                phase4Callbacks = WearPhase4Callbacks(onConsumeTileLaunchTarget = { tile.value = null }),
            )
        }
        ui.onNodeWithText("Loading…").assertExists()
        ui.runOnIdle {
            library.value = WearLibraryUiState(playlists = listOf(WearPlaylistSummary(ListIds.LOVE, "My test favorites", 0, true)))
        }
        ui.onNodeWithText("My test favorites").assertExists()
    }

    @Test fun crownAccumulatesSmoothlyClampsAtEndsAndFlipNeverMirrorsTheFace() {
        val steps = CoverCrownSteps()
        assertEquals(1, steps.advance(20f, 26f, 1, 3))
        assertEquals(2, steps.advance(8f, 26f, 1, 3))
        assertEquals(3, steps.advance(120f, 26f, 2, 3))
        assertEquals(3, steps.advance(100f, 26f, 3, 3))
        assertEquals(2, steps.advance(-26f, 26f, 3, 3))
        assertEquals(0, steps.advance(-500f, 26f, 2, 3))
        assertEquals(0f, wearCoverFlip(0f), 0f)
        assertEquals(0f, wearCoverFlip(1f), 0f)
        assertTrue(wearCoverFlip(.49f) > 85f && wearCoverFlip(.51f) < -85f)
    }
}
