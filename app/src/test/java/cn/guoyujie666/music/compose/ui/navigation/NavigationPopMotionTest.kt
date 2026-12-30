package cn.guoyujie666.music.compose.ui.navigation

import androidx.navigation3.runtime.NavKey
import cn.guoyujie666.music.compose.ui.navigation.NavigationPopMotion.*
import cn.guoyujie666.music.compose.ui.navigation.PlayerTransitionRoute.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPopMotionTest {
    private fun motion(
        shared: Boolean = false,
        committed: Boolean = false,
        from: PlayerTransitionRoute = MINI_DETAIL,
        to: PlayerTransitionRoute = HOME,
        fromMini: Boolean = false,
        settled: Boolean = true,
        page: Boolean = true,
    ) = navigationPopMotion(shared, committed, from, to, fromMini, settled, page)

    @Test fun ordinaryBackUsesPageAnimationEvenWhenReturningHome() {
        assertEquals(PAGE_SLIDE, motion())
        assertEquals(SHARED_SLIDE, motion(shared = true))
        assertEquals(PAGE_SLIDE, motion(from = OTHER, to = PLAYER))
        assertEquals(EXPRESSIVE, motion(from = PLAYER, page = false))
    }

    @Test fun completedGestureKeepsExistingTransitionSelection() {
        assertEquals(NONE, motion(committed = true))
        assertEquals(NONE, motion(shared = true, committed = true, to = PLAYER))
        assertEquals(PAGE_SLIDE, motion(committed = true, to = MINI_DETAIL))
        assertEquals(EXPRESSIVE, motion(committed = true, from = PLAYER, to = MINI_DETAIL, page = false))
    }

    @Test fun miniCoverReturnKeepsCoverTransitionAndSharedBackgroundUsesMatchingSlide() {
        for (target in listOf(HOME, MINI_DETAIL)) {
            for (committed in listOf(false, true)) {
                assertEquals(PLAYER_COVER, motion(committed = committed, from = PLAYER, to = target, fromMini = true, page = false))
            }
            assertEquals(SHARED_SLIDE, motion(shared = true, from = PLAYER, to = target, fromMini = true, page = false))
            assertEquals(EXPRESSIVE, motion(from = PLAYER, to = target, fromMini = true, settled = false, page = false))
        }
    }

    @Test fun staleBackButtonCannotPopTheEntryUnderneathOrInterruptAGesture() {
        val first = SettingsDetailRoute("theme")
        val second = CommentRoute
        val navigator = Navigator(mutableListOf<NavKey>(HomeRoute, first, second))
        assertTrue(navigator.acceptsEntryBack(second, false))
        assertFalse(navigator.acceptsEntryBack(second, true))
        navigator.pop()
        assertFalse(navigator.acceptsEntryBack(second, false))
        assertTrue(navigator.acceptsEntryBack(first, false))
        navigator.pop()
        assertFalse(navigator.acceptsEntryBack(HomeRoute, false))
    }
}
