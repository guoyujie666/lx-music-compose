package cn.guoyujie666.music.compose.core.player

import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test

class PlaybackForegroundPolicyTest {
    @Test fun firstSongWithoutTimelineUsesTemporaryForeground() {
        assertFalse(projectPreparingBuffering(true, false, Player.STATE_IDLE))
        assertEquals(PreparationNotificationAction.SHOW, action(true, false, false, false, false, Player.STATE_IDLE))
    }

    @Test fun pendingNextTrackWithRetainedTimelineIsBuffering() {
        assertTrue(projectPreparingBuffering(true, true, Player.STATE_IDLE))
        assertTrue(projectPreparingBuffering(true, true, Player.STATE_ENDED))
        assertFalse(projectPreparingBuffering(false, true, Player.STATE_IDLE))
        assertFalse(projectPreparingBuffering(true, true, Player.STATE_READY))
        assertEquals(PreparationNotificationAction.SHOW, action(true, true, false, true, true, Player.STATE_BUFFERING))
        assertEquals(PreparationNotificationAction.DELEGATE, action(true, true, true, true, true, Player.STATE_BUFFERING))
    }

    @Test fun waitForNotificationControllerToCatchUpButNotAfterPause() {
        assertEquals(PreparationNotificationAction.KEEP, action(false, true, false, true, true, Player.STATE_BUFFERING))
        assertEquals(PreparationNotificationAction.KEEP, action(false, true, false, true, true, Player.STATE_READY))
        assertEquals(PreparationNotificationAction.DELEGATE, action(false, true, true, true, true, Player.STATE_READY))
        assertEquals(PreparationNotificationAction.DELEGATE, action(false, true, false, true, false, Player.STATE_BUFFERING))
        assertEquals(PreparationNotificationAction.DELEGATE, action(false, false, false, true, false, Player.STATE_IDLE))
    }

    private fun action(preparing: Boolean, item: Boolean, foreground: Boolean, temporary: Boolean, play: Boolean, state: Int) =
        preparationNotificationAction(preparing, item, foreground, temporary, play, state)
}
