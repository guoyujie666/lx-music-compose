package cn.guoyujie666.music.compose.ui.common

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MusicToggleSheetUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyAvailableCandidateCanBeConfirmed() {
        val original = MusicInfo("kw_original", "Original", "Artist", "kw")
        val duplicate = MusicInfo("kg_duplicate", "Duplicate", "Artist", "kg")
        val available = MusicInfo("kg_available", "Available", "Artist", "kg")
        var replacement: Pair<MusicInfo, MusicInfo>? = null
        var dismissed = false

        compose.setContent {
            MaterialExpressiveTheme {
                MusicToggleSheet(
                    song = original,
                    allSongs = listOf(original, duplicate),
                    onDismiss = { dismissed = true },
                    onReplace = { old, new -> replacement = old to new },
                    searchMusic = { _, _ -> Result.success(listOf("kg" to listOf(duplicate, available, available))) },
                )
            }
        }

        val confirm = compose.onNodeWithText(Strings.get("music_toggle__confirm"))
        compose.onNodeWithText("Duplicate").assertIsNotEnabled()
        confirm.assertIsNotEnabled()
        compose.onNodeWithText("Available").performClick().assertIsSelected()
        confirm.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(original to available, replacement)
            assertTrue(dismissed)
        }
    }
}
