package cn.guoyujie666.music.compose.ui.songlistdetail

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistDescriptionTest {
    @Test
    fun normalizesBreakTagsWithoutLosingParagraphSpacing() {
        assertEquals(
            "第一句\n第二句\n\n第三句\n第四句\n第五句",
            formatPlaylistDescription("第一句<br>第二句<BR/><br />第三句&lt;br /&gt;第四句\r\n第五句"),
        )
    }

    @Test
    fun dropsBlankDescriptionsAndKeepsOrdinaryText() {
        assertEquals("", formatPlaylistDescription(" <br />\r\n<br> "))
        assertEquals("1 < 2\n歌单", formatPlaylistDescription(" 1 < 2\r歌单 "))
    }
}
