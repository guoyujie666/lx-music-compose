package cn.guoyujie666.music.compose.ui.navigation

import cn.guoyujie666.music.compose.core.model.PlayerCoverAnimation
import cn.guoyujie666.music.compose.ui.navigation.PlayerTransitionRoute.HOME
import cn.guoyujie666.music.compose.ui.navigation.PlayerTransitionRoute.OTHER
import cn.guoyujie666.music.compose.ui.navigation.PlayerTransitionRoute.PLAYER
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverTransitionTest {
    @Test fun onlyRandomModeDrawsAnAnimationOnOpen() {
        assertFalse(PlayerCoverAnimation.Zoom.useFlip { error("Unexpected draw") })
        assertTrue(PlayerCoverAnimation.Flip.useFlip { error("Unexpected draw") })
        assertTrue(PlayerCoverAnimation.Random.useFlip { true })
        assertFalse(PlayerCoverAnimation.Random.useFlip { false })
    }

    @Test fun bothCoversAgreeOnFlipDirectionDuringPushAndPop() {
        for (opening in listOf(true, false)) {
            val start = if (opening) 0f else 1f
            val end = 1f - start
            assertEquals(start, playerCoverFlipTarget(expanded = opening, visible = false), 0f)
            assertEquals(start, playerCoverFlipTarget(expanded = !opening, visible = true), 0f)
            assertEquals(end, playerCoverFlipTarget(expanded = opening, visible = true), 0f)
            assertEquals(end, playerCoverFlipTarget(expanded = !opening, visible = false), 0f)
        }
    }

    @Test fun flipSwitchesFacesEdgeOnAndKeepsArtworkUpright() {
        assertEquals(0f, playerCoverRotationY(0f), 0f)
        assertEquals(45f, playerCoverRotationY(0.25f), 0f)
        assertEquals(-90f, playerCoverRotationY(0.5f), 0f)
        assertEquals(-45f, playerCoverRotationY(0.75f), 0f)
        assertEquals(0f, playerCoverRotationY(1f), 0f)
    }

    @Test fun onlyMiniPlayerPushUsesTheCover() {
        assertTrue(usesPlayerCoverTransition(HOME, PLAYER, fromMiniPlayer = true, coverSettled = true))
        assertFalse(usesPlayerCoverTransition(HOME, PLAYER, fromMiniPlayer = false, coverSettled = true))
        assertFalse(usesPlayerCoverTransition(OTHER, PLAYER, fromMiniPlayer = true, coverSettled = true))
    }

    @Test fun returnToMiniPlayerUsesTheCoverOnlyOnTheSettledCoverPage() {
        assertTrue(usesPlayerCoverTransition(PLAYER, HOME, fromMiniPlayer = true, coverSettled = true))
        assertFalse(usesPlayerCoverTransition(PLAYER, HOME, fromMiniPlayer = true, coverSettled = false))
        assertFalse(usesPlayerCoverTransition(PLAYER, HOME, fromMiniPlayer = false, coverSettled = true))
    }

    @Test fun transitionsInAndOutOfCommentsKeepTheDefaultAnimation() {
        assertFalse(usesPlayerCoverTransition(PLAYER, OTHER, fromMiniPlayer = true, coverSettled = true))
        assertFalse(usesPlayerCoverTransition(OTHER, PLAYER, fromMiniPlayer = true, coverSettled = true))
    }
    @Test fun sharedCornerEndpointsMatchTheActualCoverOnBothPages() {
        for (miniRadius in listOf(6.dp, 8.dp)) {
            assertEquals(miniRadius, playerCoverCornerRadius(expanded = false, visible = true, miniRadius))
            assertEquals(16.dp, playerCoverCornerRadius(expanded = true, visible = true, miniRadius))
            assertEquals(miniRadius, playerCoverCornerRadius(expanded = true, visible = false, miniRadius))
            assertEquals(16.dp, playerCoverCornerRadius(expanded = false, visible = false, miniRadius))
        }
    }

    @Test fun sharedCornerInterpolatesInBothDirectionsAndCanSeekBackToTheStart() {
        val expand = TargetBasedAnimation(
            animationSpec = playerCoverCornerAnimationSpec(),
            typeConverter = Dp.VectorConverter,
            initialValue = playerCoverCornerRadius(expanded = true, visible = false),
            targetValue = playerCoverCornerRadius(expanded = true, visible = true)
        )
        val collapse = TargetBasedAnimation(
            animationSpec = playerCoverCornerAnimationSpec(),
            typeConverter = Dp.VectorConverter,
            initialValue = playerCoverCornerRadius(expanded = false, visible = false),
            targetValue = playerCoverCornerRadius(expanded = false, visible = true)
        )
        val end = PLAYER_COVER_TRANSITION_MS * 1_000_000L
        assertEquals(6.dp, expand.getValueFromNanos(0))
        assertEquals(16.dp, expand.getValueFromNanos(end))
        assertEquals(16.dp, collapse.getValueFromNanos(0))
        assertEquals(6.dp, collapse.getValueFromNanos(end))
        var previous = 6f
        for (step in 1..9) {
            val time = end * step / 10
            val opening = expand.getValueFromNanos(time).value
            val closing = collapse.getValueFromNanos(time).value
            assertTrue(opening > previous && opening < 16f)
            assertTrue(closing > 6f && closing < 16f)
            assertEquals(22f, opening + closing, 0.001f)
            previous = opening
        }
        // Predictive back cancellation seeks the same transition back, without a new timer.
        assertEquals(16.dp, collapse.getValueFromNanos(0))
    }
}
