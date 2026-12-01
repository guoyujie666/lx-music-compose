package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.model.MusicInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortTest {
    @Test fun durationSortUsesMinutesAndSecondsInTheirCorrectOrder() {
        val songs = listOf(track("1:02"), track(null), track("0:58"), track("1:00:00"), track("10:04"))
        val ascending = listOf(null, "0:58", "1:02", "10:04", "1:00:00")

        assertEquals(ascending, sortList(songs, "time", "up").map { it.interval })
        assertEquals(ascending.reversed(), sortList(songs, "time", "down").map { it.interval })
    }

    private fun track(duration: String?): MusicInfo = MusicInfo.local(
        id = duration.orEmpty(),
        name = duration.orEmpty(),
        singer = "",
        interval = duration,
    )
}
