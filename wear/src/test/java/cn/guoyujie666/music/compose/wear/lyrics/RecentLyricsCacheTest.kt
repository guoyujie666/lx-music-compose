package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.model.LyricInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecentLyricsCacheTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun newInstanceRestoresOnlyTheMatchingSourceAndKeepsWordTiming() {
        val info = LyricInfo("[00:02.00]Song", "[00:02.00]歌曲", lxlyric = "[00:02.00]<0,500>Song")
        val cache = RecentLyricsCache(directory.root)
        cache.write("wy:42", info)
        val restored = RecentLyricsCache(directory.root)
        assertEquals(info, restored.read("wy:42"))
        assertNull(restored.read("tx:42"))
        repeat(20) { restored.write("wy:$it", info) }
        assertEquals(16, directory.root.resolve("recent-lyrics").listFiles()!!.size)
        assertEquals(info, restored.read("wy:19"))
    }
}
