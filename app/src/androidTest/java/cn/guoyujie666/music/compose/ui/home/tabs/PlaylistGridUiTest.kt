package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaylistGridUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun threeCardsFitWithLargeTextAndCanBeClicked() {
        val songs = List(3) { SongListItem("$it", "A particularly long playlist title $it", playCount = 123456789, author = "Long artist name") }
        var selected: String? = null
        compose.setContent {
            val native = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(native.density, 2f)) {
                LxMusicTheme(darkTheme = false) {
                    LazyVerticalGrid(
                        columns = playlistGridCells(3),
                        modifier = Modifier.size(328.dp, 320.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(songs) { song ->
                            SongListCardExpressive(song, { selected = song.id }, Modifier.testTag("card${song.id}"))
                        }
                    }
                }
            }
        }
        val bounds = (0..2).map { compose.onNodeWithTag("card$it").fetchSemanticsNode().boundsInRoot }
        assertEquals(bounds[0].top, bounds[1].top, 0.1f)
        assertEquals(bounds[0].top, bounds[2].top, 0.1f)
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left })
        compose.onNodeWithTag("card2").performClick()
        compose.runOnIdle { assertEquals("2", selected) }
    }
}
