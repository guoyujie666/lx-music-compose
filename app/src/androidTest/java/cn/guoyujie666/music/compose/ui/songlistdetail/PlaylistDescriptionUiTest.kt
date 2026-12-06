package cn.guoyujie666.music.compose.ui.songlistdetail

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class PlaylistDescriptionUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longDescriptionExpandsAndReturnsToItsPreviewHeight() {
        compose.setContent {
            MaterialExpressiveTheme {
                PlaylistDescription("One<br>Two<BR/>Three<br />Four<br>Five", Modifier.testTag("description"))
            }
        }
        val card = compose.onNodeWithTag("description")
        val initialHeight = card.fetchSemanticsNode().boundsInRoot.height
        compose.onNodeWithText(Strings.get("playlist_show_more")).assertIsDisplayed().performClick()
        compose.onNodeWithText(Strings.get("playlist_show_less")).assertIsDisplayed()
        assertTrue(card.fetchSemanticsNode().boundsInRoot.height > initialHeight)

        compose.onNodeWithText(Strings.get("playlist_show_less")).performClick()
        compose.onNodeWithText(Strings.get("playlist_show_more")).assertIsDisplayed()
        assertEquals(initialHeight, card.fetchSemanticsNode().boundsInRoot.height, 1f)
    }

    @Test
    fun shortDescriptionHasNoExpandButton() {
        compose.setContent {
            MaterialExpressiveTheme { PlaylistDescription("One<br>Two") }
        }
        compose.onNodeWithText("One\nTwo").assertIsDisplayed()
        compose.onNodeWithText(Strings.get("playlist_show_more")).assertDoesNotExist()
    }
}
