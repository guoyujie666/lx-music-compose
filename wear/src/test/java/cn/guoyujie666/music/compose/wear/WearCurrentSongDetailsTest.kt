package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.wear.library.SongDetailScreen
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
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
class WearCurrentSongDetailsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val song = MusicInfo("song1", "Current song", "Test artist", KnownSources.KW,
        interval = "03:50", meta = MusicInfoMetaOnline("1", "Real album"))
    private fun playback(song: MusicInfo) = WearPlaybackState(
        currentTrack = song.toWearTrack(), currentOnlineSong = song, currentMediaId = song.id,
        currentQuality = KnownQualities.FLAC, durationMs = 230_000, isReady = true, isMediaReady = true,
    )
    private val now = mutableStateOf(playback(song))
    private val sync = mutableStateOf(WearSyncUiState())
    private val pending = mutableStateOf<WearCoverFlowPending?>(null)
    private val favorites = mutableListOf<MusicInfo>()
    private val commentTargets = mutableListOf<MusicInfo?>()
    private val switchedSong = mutableStateOf<MusicInfo?>(null)
    private val actions = mutableListOf<WearPlaybackAction>()
    private var cancelled = 0
    private val pages get() = ui.onNodeWithTag("wear-current-song-pages")
    private val player get() = ui.onNodeWithContentDescription("More options")
    private val detail get() = ui.onNodeWithTag("wear-current-song-overview")
    private val detailList get() = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-song-detail")))
    private fun mount() = ui.setContent {
        WearMusicApp(
            playback = now.value, onPlaybackAction = { actions.add(it) },
            localLibrary = WearLocalLibraryState.PermissionRequired, onRefreshLibrary = {}, onRequestLibraryAccess = {},
            onPlayLocalTracks = { _, _, _ -> false },
            playlistCallbacks = WearPlaylistCallbacks(onToggleLove = { favorites.add(it) },
                onCancelCoverFlow = { cancelled++; pending.value = null }),
            phase3State = WearPhase3State(coverFlowPending = pending.value, sourceSwitchOrigin = switchedSong.value),
            phase3Callbacks = WearPhase3Callbacks(
                onSelectCommentSong = { commentTargets.add(it) },
                onStartSourceSwitch = { switchedSong.value = it },
            ),
            phase5State = WearPhase5State(sync = sync.value),
        )
    }
    private fun down() = pages.performTouchInput { swipeDown(startY = height*.25f, endY = height*.86f) }
    private fun up() = pages.performTouchInput { swipeUp(startY = height*.84f, endY = height*.18f) }
    private fun back() = ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }

    @Test fun shortPullCancelsThenVerticalDetailAndReturnReuseRealPlayerAndActions() {
        mount()
        player.assertIsDisplayed()
        pages.performTouchInput {
            down(center); moveTo(center.copy(y = center.y + height*.10f), 250); advanceEventTime(400); up()
        }
        player.assertIsDisplayed()
        down()
        detail.assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Current song").assertExists()
        ui.onNodeWithText("Album: Real album").assertExists()
        ui.onNodeWithText("FLAC", substring = true).assertExists()
        ui.onNodeWithTag("wear-nowplaying-crown").assertDoesNotExist()

        // Ordinary upward scrolling must reveal actions rather than escape
        // the detail while its own list still has more content.
        up()
        detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Favorite"))
        ui.onNodeWithText("Favorite").performClick()
        ui.runOnIdle { assertEquals(listOf(song), favorites); assertTrue(actions.isEmpty()) }
        detailList.performScrollToNode(hasText("Add to playlist"))
        ui.onNodeWithText("Add to playlist").performClick()
        ui.onNodeWithTag("wear-pick-playlist").assertIsDisplayed()
        back()
        detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Switch quality"))
        ui.onNodeWithText("Switch quality").assertIsDisplayed()
        detailList.performScrollToIndex(8)
        up()
        player.assertIsDisplayed()
        ui.onNodeWithTag("wear-nowplaying-crown").assertExists()
        down(); detail.assertIsDisplayed()
        detailList.performScrollToIndex(0)
        ui.onNodeWithTag("wear-detail-back-player").performClick()
        player.assertIsDisplayed()
        down(); detail.assertIsDisplayed(); back(); player.assertIsDisplayed()
        // Original horizontal pager remains functional after vertical gestures.
        ui.onRoot().performTouchInput { swipeRight(startX = width*.3f, endX = width*.92f) }
        ui.onNodeWithTag("wear-browse-home").assertIsDisplayed()
    }

    @Test fun cancelledShortPullAllowsImmediateHorizontalSwipeWithoutWaitingForIdle() {
        mount()
        val initialY = rootY(player)
        ui.mainClock.autoAdvance = false
        pages.performTouchInput {
            down(center.copy(y = height * .28f))
            moveTo(center.copy(y = height * .44f), 160)
            advanceEventTime(150)
            up()
        }
        // Use a real frame budget rather than waitForIdle(), which silently
        // advances the clock through the long default spring tail.
        ui.mainClock.advanceTimeBy(300)
        assertEquals("short downward gesture returns within 300 ms", initialY, rootY(player), 2f)
        ui.onNodeWithTag("wear-nowplaying-crown").assertExists()
        immediateHorizontalSwipe()
        detail.assertIsNotDisplayed()
    }

    // Control: the exact same frame-stepped gesture on the untouched player
    // must succeed as well, otherwise the manual test clock is the problem.
    @Test fun frameSteppedHorizontalSwipeWorksOnRestingPlayer() {
        mount()
        player.assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        immediateHorizontalSwipe()
    }

    private fun immediateHorizontalSwipe() {
        val root = ui.onRoot()
        root.performTouchInput { down(center.copy(x = width * .86f, y = height * .36f)) }
        ui.mainClock.advanceTimeByFrame()
        for (i in 1..12) {
            root.performTouchInput {
                moveTo(center.copy(x = width * (.86f - .72f * i/12), y = height * .36f), 16)
            }
            ui.mainClock.advanceTimeByFrame()
        }
        root.performTouchInput { up() }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        ui.onNodeWithTag("wear-lyrics-page").assertIsDisplayed()
    }

    @Test fun moreOnlyContainsPlaybackToolsAndSongActionsRemainInDetails() {
        mount()
        player.performClick()
        ui.onNodeWithTag("wear-player-options").assertExists()
        val moreList = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-player-options")))
        moreList.performScrollToNode(hasText("Seek & speed"))
        moreList.performScrollToNode(hasText("Sleep timer"))
        for (label in listOf("Favorite", "Add to playlist", "Comments", "Switch quality", "Switch source", "Play mode")) {
            assertTrue("Unexpected More row: $label", runCatching { moreList.performScrollToNode(hasText(label)) }.isFailure)
        }
        back()
        player.assertIsDisplayed()
        ui.onNodeWithContentDescription("List loop").performClick()
        ui.runOnIdle { assertEquals(listOf(WearPlaybackAction.CyclePlayMode), actions) }
        down(); detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Comments"))
        ui.onNodeWithText("Comments").performClick()
        ui.onNodeWithTag("wear-comments").assertExists()
        ui.runOnIdle { assertEquals(listOf(song), commentTargets) }
        back(); detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Switch source"))
        ui.onNodeWithText("Switch source").performClick()
        ui.onNodeWithTag("wear-source-switch").assertExists()
        ui.runOnIdle { assertEquals(song, switchedSong.value) }
        back(); detail.assertIsDisplayed()
    }

    @Test fun openDetailFollowsTrackButNoTrackReturnsToPlayerAndUnknownRemoteIsNotLocal() {
        mount(); down(); detail.assertIsDisplayed()
        ui.runOnIdle { now.value = playback(song.copy(id="song2",name="Changed track",
            meta=MusicInfoMetaOnline("2","Changed album"))) }
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Changed track").assertExists()
        ui.onNodeWithText("Album: Changed album").assertExists()
        ui.runOnIdle { now.value = WearPlaybackState(isReady=true) }
        player.assertIsDisplayed()
        down(); player.assertIsDisplayed()
        ui.runOnIdle {
            sync.value = WearSyncUiState(target = PlaybackTarget.Phone, remotePlayback =
                RemotePlaybackState(currentTrack = RemoteTrackSnapshot("phone-id","Phone song","Phone artist")))
        }
        down(); detail.assertIsDisplayed()
        ui.onNodeWithText("Phone song").assertIsDisplayed()
        ui.onNodeWithText("Phone remote", substring=true).assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertDoesNotExist()
        ui.onNodeWithText("Favorite").assertDoesNotExist()
    }

    @Test fun pendingDetailsUseSelectedSongAndBackReturnsWithoutCancelingPreparation() {
        val selected = song.copy(id="new-song",name="Selected song",meta=MusicInfoMetaOnline("new","Selected album"))
        pending.value = WearCoverFlowPending(selected.toWearTrack(),loading=true,song=selected)
        mount(); down(); detail.assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Selected song").assertExists()
        ui.onNodeWithText("Album: Selected album").assertExists()
        ui.onNodeWithText("FLAC", substring=true).assertDoesNotExist()
        ui.onNodeWithText("Favorite").assertDoesNotExist()
        ui.onNodeWithText("Add to playlist").assertDoesNotExist()
        back()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree=true).assertExists()
        ui.runOnIdle { assertEquals(0,cancelled); assertNotNull(pending.value) }
        back()
        ui.runOnIdle { assertEquals(1,cancelled); assertNull(pending.value) }
    }
    @Test fun detailsCannotSwipeHorizontallyEvenWithFastOrDiagonalDrags() {
        mount(); down(); detail.assertIsDisplayed()
        pages.performTouchInput { swipeLeft(startX = width * .84f, endX = width * .12f, durationMillis = 100) }
        detail.assertIsDisplayed()
        pages.performTouchInput { swipe(center.copy(x=width*.21f,y=height*.60f),
            center.copy(x=width*.88f,y=height*.48f), 140) }
        detail.assertIsDisplayed()
        back(); player.assertIsDisplayed()
        ui.onRoot().performTouchInput { swipeRight(startX = width*.3f, endX = width*.92f) }
        ui.onNodeWithTag("wear-browse-home").assertIsDisplayed()
        pages.performTouchInput { swipeDown() }
        ui.onNodeWithTag("wear-browse-home").assertIsDisplayed()
        detail.assertDoesNotExist()
    }

    private fun rootY(node: SemanticsNodeInteraction) =
        node.fetchSemanticsNode().layoutInfo.coordinates.positionInRoot().y

    @Test fun lowerRowAndItsRealPageIndicatorTravelTogetherAndCancelSnapsWithoutResidualOffset() {
        assertRowAndIndicatorTravelTogether()
    }

    @Config(sdk = [35], qualifiers = "en-rUS-w200dp-h240dp-notround-xhdpi")
    @Test fun rectangularPlayerIndicatorTravelsWithTheRowAndSnapsBack() {
        assertRowAndIndicatorTravelTogether()
    }

    private fun assertRowAndIndicatorTravelTogether() {
        mount()
        val indicator = ui.onNodeWithTag("wear-horizontal-indicator", useUnmergedTree = true)
        val y = rootY(player)
        val dotY = rootY(indicator)
        pages.performTouchInput {
            down(center.copy(y=height*.24f))
            moveTo(center.copy(y=height*.37f), 80)
            moveTo(center.copy(y=height*.54f), 100)
        }
        val dy = rootY(player) - y
        assertTrue("player follows the finger, dy=$dy", dy > 12f)
        assertEquals("page indicator translates with the row", dy, rootY(indicator) - dotY, 1f)
        pages.performTouchInput { cancel() }
        ui.waitForIdle()
        assertEquals("cancel snaps to the original player pixel", y, rootY(player), 1f)
        assertEquals(dotY, rootY(indicator), 1f)
        ui.onNodeWithTag("wear-nowplaying-crown").assertExists()
        down()
        detail.assertIsDisplayed()
        indicator.assertIsNotDisplayed()
        assertEquals("top page fills the viewport", rootY(pages), rootY(detail), 1f)
    }

    @Test fun interruptSettlingDragReverseAndChangeTrackStillLandsOnOnePage() {
        mount()
        val y = rootY(player)
        ui.mainClock.autoAdvance = false
        pages.performTouchInput { swipe(center.copy(y=height*.19f), center.copy(y=height*.78f), 110) }
        ui.mainClock.advanceTimeByFrame()
        pages.performTouchInput {
            down(center.copy(y=height*.74f))
            moveTo(center.copy(y=height*.55f), 32)
            moveTo(center.copy(y=height*.13f), 64)
            up()
        }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        // A second touch can catch the old animation at different points. Only
        // canonical endpoints are legal, never an idle partial page.
        val isOnPlayer = ui.onAllNodesWithTag("wear-nowplaying-crown").fetchSemanticsNodes().isNotEmpty()
        if (isOnPlayer) assertEquals(y, rootY(player), 1f)
        else {
            assertEquals(rootY(pages), rootY(detail), 1f)
            back(); assertEquals(y, rootY(player), 1f)
        }
        ui.runOnIdle { now.value = playback(song.copy(id="changed", name="Second song")) }
        down(); detail.assertIsDisplayed()
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Second song").assertExists()
        back(); assertEquals(y, rootY(player), 1f)
        ui.onRoot().performTouchInput { swipeLeft(startX=width*.85f,endX=width*.16f) }
        ui.onNodeWithTag("wear-lyrics-page").assertIsDisplayed()
        val lyrics = ui.onNodeWithTag("wear-lyrics-page")
        val lyricsY = rootY(lyrics)
        pages.performTouchInput { swipeDown() }
        detail.assertIsNotDisplayed()
        assertEquals("side page cannot budge vertically", lyricsY, rootY(lyrics), 0f)
        lyrics.assertIsDisplayed()
    }

    @Test fun detailScrollThumbAndTrackPaintDistinctPixelsOnRoundAndFlatDisplays() {
        val shape = mutableStateOf(WearScreenType.Round)
        ui.setContent {
            WearMusicScaffold(isWatch = true, screenType = shape.value) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
                    outlineVariant = Color.Magenta, onSurface = Color.Cyan,
                )) {
                    SongDetailScreen(song, false, true, {}, {}, {}, {}, {}, {}, onOpenQuality = {})
                }
            }
        }
        for (form in listOf(WearScreenType.Round, WearScreenType.Square)) {
            ui.runOnIdle { shape.value = form }
            ui.onNodeWithTag("wear-song-detail-scroll-indicator", useUnmergedTree = true).assertExists()
            val list = ui.onNode(hasScrollToIndexAction())
            list.performTouchInput {
                down(center.copy(y=height*.72f))
                moveTo(center, 100)
            }
            ui.mainClock.advanceTimeBy(120)
            val image = ui.onRoot().captureToImage().toPixelMap()
            fun count(color: Color): Int {
                var n = 0
                for (x in image.width*4/5 until image.width)
                    for (y in image.height/5 until image.height*4/5)
                        if (image[x,y].toArgb() == color.toArgb()) n++
                return n
            }
            assertTrue("$form missing opaque track", count(Color.Magenta) > 3)
            assertTrue("$form missing thumb", count(Color.Cyan) > 3)
            if (form == WearScreenType.Square) {
                // At 227dp wide the library uses a 6dp stroke, inset 2dp from
                // the end edge. Unlike the old overlapping lines, there is an
                // actual open interval between the bright thumb and the track.
                val x = image.width - (5 * ui.density.density).toInt()
                val ys = image.height / 5 until image.height * 4 / 5
                val thumb = ys.filter { image[x, it].toArgb() == Color.Cyan.toArgb() }
                val track = ys.filter { image[x, it].toArgb() == Color.Magenta.toArgb() }
                assertTrue("expressive thumb and track must share the right-edge axis", thumb.isNotEmpty() && track.isNotEmpty())
                val closest = thumb.minOf { a -> track.minOf { b -> kotlin.math.abs(a - b) } }
                assertTrue("expected a gap, not an overlapping M2-style thumb", closest > 2)
            }
            list.performTouchInput { up() }
        }
    }

    @Test fun playerMoreMenuNoLongerDuplicatesSongDetails() {
        mount()
        player.performClick()
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(6)
        ui.onNodeWithText("Song details").assertDoesNotExist()
        back(); down()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
    }
}
