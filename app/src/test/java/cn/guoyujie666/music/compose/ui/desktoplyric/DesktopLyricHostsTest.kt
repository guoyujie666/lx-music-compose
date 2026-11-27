package cn.guoyujie666.music.compose.ui.desktoplyric

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLyricHostsTest {
    @Test fun visibleActivityCanShowAnOverlayWithoutPlayback() {
        val hosts = DesktopLyricHosts()
        val activity = Any()
        assertTrue(hosts.activity(activity, true))
        assertFalse(hosts.activity(activity, false))
    }

    @Test fun backgroundPauseRetainsWindowUntilPlaybackStops() {
        val hosts = DesktopLyricHosts()
        val activity = Any()
        assertTrue(hosts.activity(activity, true))
        assertTrue(hosts.playback(hasTrack = true, playing = true))
        assertTrue(hosts.activity(activity, false))
        assertTrue(hosts.playback(hasTrack = true, playing = false))
        assertTrue(hosts.playback(hasTrack = true, playing = true))
        assertFalse(hosts.playback(hasTrack = false, playing = false))
    }

    @Test fun activityStillOwnsTheWindowWhenPlaybackStops() {
        val hosts = DesktopLyricHosts()
        val activity = Any()
        assertTrue(hosts.playback(hasTrack = true, playing = true))
        assertTrue(hosts.activity(activity, true))
        assertTrue(hosts.playback(hasTrack = false, playing = false))
        assertFalse(hosts.activity(activity, false))
    }

    @Test fun restoredPausedTrackDoesNotOpenAnOverlayInTheBackground() {
        val hosts = DesktopLyricHosts()
        assertFalse(hosts.playback(hasTrack = true, playing = false))
    }

    @Test fun lateReleaseCannotClearAReplacementOwner() {
        val hosts = DesktopLyricHosts()
        val old = Any()
        val current = Any()
        assertTrue(hosts.activity(old, true))
        assertTrue(hosts.activity(current, true))
        assertTrue(hosts.activity(old, false))
        assertTrue(hosts.activity(old, false))
        assertFalse(hosts.activity(current, false))
    }
}
