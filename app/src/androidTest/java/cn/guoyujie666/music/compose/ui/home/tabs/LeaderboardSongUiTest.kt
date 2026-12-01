package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.MusicQualityType
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class LeaderboardSongUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun qualityBadgeDoesNotTurnTheSubtitleIntoTwoLines() {
        val withBadge = MusicInfo(
            id = "1", name = "白日梦醒", singer = "周太初", source = "kg", interval = "3:31",
            meta = MusicInfoMetaOnline("1", "", qualitys = listOf(MusicQualityType("flac24bit"))),
        )
        val withoutBadge = withBadge.copy(id = "2", name = "再唱梅花谣", meta = MusicInfoMetaOnline("2", ""))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
                MaterialExpressiveTheme {
                    Column {
                        listOf(withBadge, withoutBadge).forEachIndexed { index, song ->
                            LeaderboardSong(
                                song = song,
                                index = index,
                                count = 2,
                                current = false,
                                showAlbum = false,
                                showDuration = true,
                                onPlay = {},
                                onPlayLater = {},
                                onAdd = {},
                            )
                        }
                    }
                }
            }
        }
        compose.onNode(hasClickAction() and hasText(withBadge.name)).assertHeightIsEqualTo(72.dp)
        compose.onNode(hasClickAction() and hasText(withoutBadge.name)).assertHeightIsEqualTo(72.dp)
    }
}
