package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsPageInsetsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsScrollsToWindowEdgeButLastActionClearsNavigationAndPlayer() {
        var clicks = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().testTag("window")) {
                    CompositionLocalProvider(LocalMiniPlayerBottomPadding provides 64.dp) {
                        SettingsPage(
                            title = "Settings",
                            onBack = {},
                            contentWindowInsets = WindowInsets(bottom = 48.dp),
                        ) {
                            Spacer(Modifier.height(2000.dp))
                            Button(onClick = { clicks++ }, modifier = Modifier.testTag("lastAction")) {
                                Text("Apply")
                            }
                        }
                    }
                }
            }
        }
        val windowBottom = compose.onNodeWithTag("window").fetchSemanticsNode().boundsInRoot.bottom
        val scrollBottom = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot.bottom
        // The viewport really reaches the edge rather than clipping at the 48dp inset.
        assertEquals(windowBottom, scrollBottom, 1f)

        val lastAction = compose.onNodeWithTag("lastAction")
        // Scroll to the actual end, not just far enough to first expose the button.
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
            it(0f, 100_000f)
        }
        lastAction.performScrollTo().assertIsDisplayed()
        val actionBottom = lastAction.fetchSemanticsNode().boundsInRoot.bottom
        val protectedHeight = with(compose.density) { (48.dp + 64.dp).toPx() }
        assertTrue(windowBottom - actionBottom >= protectedHeight - 1f)
        lastAction.performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }
}
