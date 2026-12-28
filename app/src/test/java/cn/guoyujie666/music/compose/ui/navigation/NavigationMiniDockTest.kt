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
        assertFalse(SettingsDetailRoute("theme").hasMiniDock())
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
}
