package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary
import cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
    private val fluid = mutableStateOf(false)
    private val target = mutableStateOf(PlaybackTarget.Watch)
    private val gallery get() = ui.onNodeWithTag("wear-flow-gallery")

    private val songs = List(5) { i -> MusicInfo("id-$i", "List song $i", "Artist $i", KnownSources.LOCAL,
        meta = MusicInfoMetaLocal("id-$i", "", "art:$i", "/fixture/$i")) }
    private val library = mutableStateOf(WearLibraryUiState(
        playlists = listOf(WearPlaylistSummary(ListIds.LOVE, "Test collection", songs.size, true),
            WearPlaylistSummary(ListIds.DEFAULT, "Empty collection", 0, true)),
        songsByListId = mapOf(ListIds.LOVE to songs),
    ))
    private val submitted = mutableListOf<Pair<List<MusicInfo>, Int>>()
    private val onlineSubmitted = mutableListOf<Pair<List<MusicInfo>, Int>>()
    private val tile = mutableStateOf<String?>(null)
    private val pending = mutableStateOf<WearCoverFlowPending?>(null)
    private var cancellations = 0
    private var retries = 0

    private fun content(openLists: Boolean = true, reduceMotion: Boolean = false, meshFixture: Boolean = false) {
        tile.value = if (openLists) LxWearTileService.TARGET_PLAYLISTS else null
        val art = List(5) { i ->
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(intArrayOf(0xff954579.toInt(), 0xff227bbb.toInt(), 0xff2aaa6b.toInt(),
                    0xffd67d28.toInt(), 0xff5948a0.toInt())[i])
                if (meshFixture) {
                    val samples = intArrayOf(0xffb3564d.toInt(), 0xff645dba.toInt(), 0xff24476b.toInt(),
                        0xffaf6d35.toInt(), 0xff46759d.toInt(), 0xff287668.toInt(),
                        0xffa34f85.toInt(), 0xff9b7844.toInt(), 0xff453b77.toInt())
                    for (y in 0 until height) for (x in 0 until width)
                        setPixel(x, y, samples[y * 3 / height * 3 + x * 3 / width])
                }
            }.asImageBitmap()
        }
        ui.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion, LocalWearArtworkOverride provides { key ->
                key?.removePrefix("art:")?.toIntOrNull()?.let(art::getOrNull)
            }) {
                WearMusicApp(
                    playback = state.value, onPlaybackAction = actions::add,
                    localLibrary = WearLocalLibraryState.PermissionRequired, onRefreshLibrary = {}, onRequestLibraryAccess = {},
                    onPlayLocalTracks = { _, _, _ -> false }, playlistState = library.value,
                    playlistCallbacks = WearPlaylistCallbacks(
                        onPlayCoverFlowSongs = { rows, index, track, _ ->
                            if (rows[index].isLocal) {
                                submitted.add(rows to index)
                                state.value = state.value.copy(currentTrack = track, currentMediaId = rows[index].id)
                            } else {
                                onlineSubmitted.add(rows to index)
                                pending.value = WearCoverFlowPending(track, loading = true)
                            }
                        },
                        onCancelCoverFlow = { cancellations++; pending.value = null },
                        onRetryCoverFlow = { retries++; pending.value = pending.value?.copy(loading = true, error = null) },
                    ),
                    phase3State = WearPhase3State(coverFlowPending = pending.value),
                    phase4State = WearPhase4State(settings = WearSettingsUiState(coverFlowEnabled = enabled.value, fluidBackgroundEnabled = fluid.value), tileLaunchTarget = tile.value),
                    phase4Callbacks = WearPhase4Callbacks(onConsumeTileLaunchTarget = { tile.value = null }),
                    phase5State = WearPhase5State(sync = WearSyncUiState(target = target.value)),
                )
            }
        }
    }

    private fun choose(name: String = "Test collection", index: Int = 2) {
        ui.onNodeWithTag("wear-playlist-list").assertExists()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-playlist-list")))
            .performScrollToIndex(index)
        ui.onNodeWithText(name).performClick()
        ui.waitForIdle()
    }

    @Test fun playerStillOpensNormally_playlistTapThenCrownAndTapPlaysChosenListNotOldQueue() {
        content(openLists = false)
        gallery.assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
        // The ordinary user path, from the player through the Browse page (not a deep link).
        ui.onRoot().performTouchInput { swipeRight(startX = width * .3f, endX = width * .92f, durationMillis = 180) }
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-browse-home")))
            .performScrollToIndex(3)
        ui.onNodeWithText("My playlists").performClick()
        choose()
        ui.onNodeWithText("List song 0").assertIsDisplayed()
        gallery.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(600)
        val chosen = songs.indices.firstOrNull { ui.onNodeWithText("List song $it").isDisplayed() }
            ?: error("Missing gallery caption")
        assertTrue("Crown should move forward, selected=$chosen", chosen > 0)
        ui.runOnIdle { assertTrue(submitted.isEmpty()); assertTrue(actions.isEmpty()) }
        ui.onNodeWithTag("wear-flow-card-$chosen").performClick()
        gallery.assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(songs to chosen), submitted); assertTrue(actions.isEmpty()) }
    }

    @Test fun centeredCaptionAnimatesWhilePausedAndRapidReverseDoesNotChangeSong() =
        checkCaptionTransition(reduceMotion = false)

    @Test fun reducedMotionShowsCenteredCaptionWithoutTextTransition() =
        checkCaptionTransition(reduceMotion = true)

    private fun checkCaptionTransition(reduceMotion: Boolean) {
        val rows = songs.mapIndexed { i, song ->
            when (i) {
                1 -> song.copy(singer = songs[0].singer)
                3 -> song.copy(name = songs[2].name)
                else -> song
            }
        }
        library.value = library.value.copy(songsByListId = mapOf(ListIds.LOVE to rows))
        content(reduceMotion = reduceMotion); choose()
        val caption = ui.onNodeWithTag("wear-flow-title")
        fun pixels(line: String): List<Int> {
            val image = ui.onNodeWithTag("wear-flow-caption-$line", useUnmergedTree = true).captureToImage().toPixelMap()
            return buildList {
                for (y in 0 until image.height) for (x in 0 until image.width) add(image[x, y].toArgb())
            }
        }
        val artist = pixels("artist")
        caption.assertTextContains("List song 0")
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("wear-flow-card-1").performClick()
        var first: List<Int>? = null
        repeat(45) {
            ui.mainClock.advanceTimeByFrame()
            if (first == null && ui.onAllNodes(hasTestTag("wear-flow-title") and hasText("List song 1"))
                    .fetchSemanticsNodes().size == 1) {
                first = pixels("title")
            }
            assertEquals("same artist caption must remain visually unchanged", artist, pixels("artist"))
        }
        caption.assertTextContains("List song 1")
        val settled = pixels("title")
        assertNotNull("caption never reached the selected song", first)
        assertEquals("caption transition during accessibility reduce motion=$reduceMotion",
            reduceMotion, settled == first)
        // Next song has a different artist; sample both independently.
        ui.onNodeWithTag("wear-flow-card-2").performClick()
        var firstArtist: List<Int>? = null
        var firstTitle: List<Int>? = null
        repeat(45) {
            ui.mainClock.advanceTimeByFrame()
            if (firstArtist == null && ui.onAllNodes(hasTestTag("wear-flow-title") and hasText("List song 2"))
                    .fetchSemanticsNodes().size == 1) {
                firstArtist = pixels("artist")
                firstTitle = pixels("title")
            }
        }
        assertNotNull(firstArtist)
        assertEquals(reduceMotion, firstArtist == pixels("artist"))
        assertEquals(reduceMotion, firstTitle == pixels("title"))
        // Reverse the direction twice before animations finish. The caption
        // must settle on the real centered row, not on outdated title/artist.
        ui.onNodeWithTag("wear-flow-card-1").performClick()
        ui.mainClock.advanceTimeBy(64)
        ui.onNodeWithTag("wear-flow-card-2").performClick()
        ui.mainClock.advanceTimeBy(64)
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        val centered = rows.indices.single {
            ui.onAllNodes(hasTestTag("wear-flow-card-$it") and isSelected()).fetchSemanticsNodes().size == 1
        }
        caption.assertTextContains(rows[centered].name)
        ui.onNodeWithText(rows[centered].singer).assertIsDisplayed()
        // An interrupted pager may choose either adjacent snap target; the
        // caption must agree with that target. Move to row 2 only if needed.
        if (centered != 2) {
            ui.onNodeWithTag("wear-flow-card-2").performClick()
            ui.waitForIdle()
        }
        caption.assertTextContains("List song 2")
        val title = pixels("title")
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("wear-flow-card-3").performClick()
        repeat(45) {
            ui.mainClock.advanceTimeByFrame()
            assertEquals("same title must remain visually unchanged", title, pixels("title"))
        }
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("Artist 3").assertIsDisplayed()
        caption.assertTextContains("List song 2")
        ui.runOnIdle { assertTrue(submitted.isEmpty()); assertTrue(actions.isEmpty()) }
    }

    @Test fun downSwipeCancelsOrReturnsToSamePlaylistRow_withoutChangingPlayback() {
        content()
        val p = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-playlist-list")))
        p.performScrollToIndex(2)
        val before = ui.onNodeWithText("Test collection").fetchSemanticsNode().boundsInRoot.center.y
        ui.onNodeWithText("Test collection").performClick()
        gallery.performTouchInput {
            down(center); moveTo(center.copy(y = center.y + height * .12f), 200)
            advanceEventTime(500); up()
        }
        gallery.assertIsDisplayed()
        ui.onNodeWithTag("wear-flow-covers").performTouchInput { swipeLeft() }
        gallery.assertIsDisplayed()
        gallery.performTouchInput { swipeDown() }
        ui.onNodeWithText("Test collection").assertIsDisplayed()
        val after = ui.onNodeWithText("Test collection").fetchSemanticsNode().boundsInRoot.center.y
        assertEquals(before, after, 2f)
        ui.runOnIdle { assertTrue(submitted.isEmpty()); assertTrue(actions.isEmpty()) }
    }

    @Test fun onlineSelectionImmediatelyShowsChosenPlayerWhileLoadingAndBackCancels() {
        val onlineSongs = songs.map { it.copy(source = KnownSources.WY, meta = MusicInfoMetaOnline(it.id, "", picUrl = "art:0")) }
        library.value = library.value.copy(songsByListId = mapOf(ListIds.LOVE to onlineSongs))
        content(); choose()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("wear-flow-card-0").performClick()
        ui.mainClock.advanceTimeBy(48)
        ui.onNodeWithTag("wear-cover-flight").assertExists()
        ui.onNodeWithText("List song 0").assertExists()
        ui.mainClock.advanceTimeBy(320)
        ui.mainClock.autoAdvance = true
        gallery.assertDoesNotExist()
        ui.onNodeWithText("List song 0").assertIsDisplayed()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertExists()
        ui.onNodeWithTag("wear-cover-flight").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(onlineSongs to 0), onlineSubmitted); assertTrue(submitted.isEmpty()) }
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.runOnIdle { assertEquals(1, cancellations); assertNull(pending.value) }
    }

    @Test fun playlistEditsAfterTapCannotReplaceTheAlreadySubmittedQueue() {
        content(); choose()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("wear-flow-card-0").performClick()
        ui.mainClock.advanceTimeBy(32)
        ui.runOnUiThread { library.value = library.value.copy(songsByListId = mapOf(ListIds.LOVE to songs.drop(1))) }
        ui.mainClock.advanceTimeBy(400)
        ui.mainClock.autoAdvance = true
        gallery.assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(songs to 0), submitted) }
    }

    @Test fun emptyPlaylistCanOpenOrdinarySongListAndReturn() {
        content(); choose("Empty collection", 3)
        ui.onNodeWithTag("wear-flow-empty").assertIsDisplayed()
        ui.onNodeWithText("Song list").performClick()
        ui.onNodeWithText("Empty collection").assertExists()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag("wear-flow-empty").assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag("wear-playlist-list").assertIsDisplayed()
    }

    @Test fun disabledAndRemoteKeepOrdinarySongList() {
        enabled.value = WearSettingsUiState().coverFlowEnabled
        content(); choose()
        gallery.assertDoesNotExist()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed(); enabled.value = true; target.value = PlaybackTarget.Phone }
        choose()
        gallery.assertDoesNotExist()
        ui.onNodeWithText("Test collection").assertExists()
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

    @Test fun fluidSettingTogglesAndSurvivesControllerRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val cache = WearPlaybackCacheManager(context, settings)
        fun controller() = WearSettingsController(context, settings, cache)
        val live = controller()
        ui.setContent {
            val value by live.uiState.collectAsState()
            WearMusicScaffold(isWatch = true) {
                WearAppearanceSettingsScreen(value, {}, {}, {}, {}, onToggleFluidBackground = live::setFluidBackgroundEnabled)
            }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        val toggle = ui.onNodeWithTag("wear-fluid-background-setting")
        toggle.assertIsOff().performClick().assertIsOn()
        assertTrue(controller().uiState.value.fluidBackgroundEnabled)
        toggle.performClick().assertIsOff()
        assertFalse(controller().uiState.value.fluidBackgroundEnabled)
    }

    @Test fun playerAndLyricsRespectFluidSwitchAndMissingCover() {
        content(openLists = false, reduceMotion = true, meshFixture = true)
        val mesh = ui.onNodeWithTag("wear-player-fluid-background", useUnmergedTree = true)
        mesh.assertDoesNotExist()
        ui.runOnIdle { fluid.value = true }
        mesh.assertIsDisplayed()
        val pixels = mesh.captureToImage().asAndroidBitmap()
        assertNotEquals(pixels.getPixel(pixels.width / 4, pixels.height / 2),
            pixels.getPixel(3 * pixels.width / 4, pixels.height / 2))
        val evidence = java.io.File("build/reports/fluid-background/player.png")
        evidence.parentFile?.mkdirs()
        evidence.outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        ui.onRoot().performTouchInput { swipeLeft() }
        ui.waitForIdle()
        mesh.assertIsDisplayed()
        ui.runOnIdle { state.value = WearPlaybackState(isReady = true) }
        ui.mainClock.advanceTimeBy(1000)
        mesh.assertDoesNotExist()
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

    @Test fun flipNeverMirrorsTheFace() {
        assertEquals(0f, wearCoverFlip(0f), 0f)
        assertEquals(0f, wearCoverFlip(1f), 0f)
        assertTrue(wearCoverFlip(.49f) > 85f && wearCoverFlip(.51f) < -85f)
    }
}
