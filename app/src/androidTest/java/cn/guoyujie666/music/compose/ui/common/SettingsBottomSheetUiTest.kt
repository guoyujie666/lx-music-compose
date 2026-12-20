package cn.guoyujie666.music.compose.ui.common

import android.view.View
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsBottomSheetUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun contentScrollsBehindGestureBar() = verifyBottomInset(20)

    @Test fun lastRowClearsThreeButtonNavigation() = verifyBottomInset(48)

    private fun verifyBottomInset(insetDp: Int) {
        lateinit var sheetView: View
        ui.setContent {
            MaterialTheme {
                SettingsBottomSheet(title = "Playback settings", onDismiss = {}) {
                    sheetView = LocalView.current
                    repeat(30) { Text("Setting $it", Modifier.fillMaxWidth().height(64.dp)) }
                }
            }
        }
        val scroll = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        val bottom = with(ui.density) { insetDp.dp.roundToPx() }
        ui.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
                .build()
            ViewCompat.dispatchApplyWindowInsets(sheetView, insets)
        }
        val viewport = scroll.fetchSemanticsNode().boundsInRoot
        assertEquals(sheetView.height.toFloat(), viewport.bottom, 1f)
        scroll.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        val last = ui.onNodeWithText("Setting 29").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(bottom + with(ui.density) { 32.dp.toPx() }, viewport.bottom - last.bottom, 1f)
    }
}
