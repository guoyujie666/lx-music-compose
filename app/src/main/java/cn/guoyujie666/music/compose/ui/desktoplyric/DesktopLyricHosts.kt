package cn.guoyujie666.music.compose.ui.desktoplyric

/** Main-thread owners. Tokens prevent a departing owner from clearing a replacement owner. */
internal class DesktopLyricHosts {
    private val activities = mutableSetOf<Any>()
    private var playbackSession = false
    private val hasOwner get() = activities.isNotEmpty() || playbackSession

    fun activity(token: Any, visible: Boolean): Boolean {
        if (visible) activities.add(token) else activities.remove(token)
        return hasOwner
    }

    fun playback(hasTrack: Boolean, playing: Boolean): Boolean {
        if (!hasTrack) playbackSession = false
        else if (playing) playbackSession = true
        // Pausing a track does not end the session. A restored but never played track
        // does not create an overlay outside the visible app on cold start.
        return hasOwner
    }
}
