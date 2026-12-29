package cn.guoyujie666.music.compose.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import cn.guoyujie666.music.compose.ui.navigation.PlayerTransitionRoute.*

class NavigationMiniDockTest {
    private val playlist = SonglistDetailRoute("42", "kw")

    @Test fun eligibleRoutesOnly() {
        assertTrue(HomeRoute.hasMiniDock())
        assertTrue(playlist.hasMiniDock())
        assertTrue(SettingsDetailRoute("theme").hasMiniDock())
        assertTrue(SettingsDetailRoute("desktopLyric").hasMiniDock())
        assertFalse(SettingsDetailRoute("desktopLyric", fromPlayer = true).hasMiniDock())
        assertFalse(CommentRoute.hasMiniDock())
        assertFalse(PlayDetailRoute(true).hasMiniDock())
    }

    @Test fun homePushAndReturnUseOneContinuousPosition() {
        assertEquals(0f, miniDockDetailFraction(HomeRoute, null, null), 0f)
        assertEquals(1f, miniDockDetailFraction(playlist, HomeRoute, null), 0f)
        for (fraction in listOf(0f, .25f, .5f, .75f, 1f, .5f, .25f, 0f)) {
            assertEquals(1f-fraction, miniDockDetailFraction(playlist, HomeRoute, fraction), 0f)
        }
        assertEquals(1f, miniDockDetailFraction(playlist, HomeRoute, null), 0f)
    }

    @Test fun playerOpenedFromPlaylistKeepsPlaylistAnchorDuringReturn() {
        val player = PlayDetailRoute(true)
        assertEquals(1f, miniDockDetailFraction(player, playlist, null), 0f)
        assertEquals(1f, miniDockDetailFraction(player, playlist, .5f), 0f)
        assertEquals(0f, miniDockDetailFraction(player, HomeRoute, .5f), 0f)
        assertTrue(usesPlayerCoverTransition(MINI_DETAIL, PLAYER, true, true))
        assertTrue(usesPlayerCoverTransition(PLAYER, MINI_DETAIL, true, true))
        assertFalse(usesPlayerCoverTransition(PLAYER, MINI_DETAIL, true, false))
        assertFalse(usesPlayerCoverTransition(MINI_DETAIL, PLAYER, false, true))
    }

    @Test fun settingsKeepDockAndReturnToHomePositionDuringBack() {
        val settings = SettingsDetailRoute("theme")
        assertEquals(1f, miniDockDetailFraction(settings, HomeRoute, null), 0f)
        assertEquals(.6f, miniDockDetailFraction(settings, HomeRoute, .4f), .001f)
        assertEquals(1f, miniDockDetailFraction(settings, PlayDetailRoute(true), .4f), 0f)
        assertEquals(1f, miniDockDetailFraction(PlayDetailRoute(true), settings, null), 0f)
    }

    @Test fun coverTransitionRequiresActualPlayerReturnNotChildScreenReturn() {
        val player = PlayDetailRoute(true)
        val desktop = SettingsDetailRoute("desktopLyric")
        assertTrue(isMiniCoverReturn(player, HomeRoute, true))
        assertTrue(isMiniCoverReturn(player, desktop, true))
        assertFalse(isMiniCoverReturn(player, HomeRoute, false))
        assertFalse(isMiniCoverReturn(CommentRoute, player, true))
        assertFalse(isMiniCoverReturn(desktop, player, true))
        assertTrue(shouldReturnToExistingPlayer(desktop, player))
        assertFalse(shouldReturnToExistingPlayer(desktop, HomeRoute))
    }

    @Test fun playerDesktopLyricsNeverProvidesDockOrCoverReturnAnchor() {
        val player = PlayDetailRoute(fromMiniPlayer = true)
        val desktop = SettingsDetailRoute("desktopLyric", fromPlayer = true)
        for (progress in listOf(null, 0f, .25f, .9f, 1f)) {
            assertEquals(0f, miniDockDetailFraction(desktop, player, progress), 0f)
            assertEquals(0f, miniDockDetailFraction(player, desktop, progress), 0f)
        }
        assertFalse(isMiniCoverReturn(player, desktop, true))
        assertFalse(isMiniCoverReturn(desktop, player, true))
        assertEquals("SettingsDetailRoute(category=desktopLyric)", SettingsDetailRoute("desktopLyric").toString())
    }

    @Test fun physicalDockWidthIsIndependentOfInterfaceDensity() {
        // Home's width is a raw measurement after its optional rail. The
        // secondary page always uses the full physical viewport, even while
        // the two scenes are being resized/recomposed at different times.
        assertEquals(.7f, miniDockWidthFraction(1000, 700, 0f), .001f)
        assertEquals(.85f, miniDockWidthFraction(1000, 700, .5f), .001f)
        assertEquals(1f, miniDockWidthFraction(1000, 700, 1f), .001f)
        assertEquals(1f, miniDockWidthFraction(1000, 1200, 0f), .001f)
        assertEquals(1f, miniDockWidthFraction(1000, 0, .6f), .001f)
    }

    @Test fun predictiveDockIsClippedToRevealedPageOrDepartingSettings() {
        assertEquals(0f to 80f, miniDockBackBand(400f, .2f, fromRight = false, revealed = true))
        assertEquals(320f to 400f, miniDockBackBand(400f, .2f, fromRight = true, revealed = true))
        assertEquals(80f to 400f, miniDockBackBand(400f, .2f, fromRight = false, revealed = false))
        assertEquals(0f to 320f, miniDockBackBand(400f, .2f, fromRight = true, revealed = false))
        assertEquals(0f to 0f, miniDockBackBand(400f, 0f, fromRight = false, revealed = true))
        assertEquals(400f to 400f, miniDockBackBand(400f, 0f, fromRight = true, revealed = true))
        assertEquals(0f to 400f, miniDockBackBand(400f, 1f, fromRight = false, revealed = true))
    }
}
