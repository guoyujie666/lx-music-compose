package cn.guoyujie666.music.compose.ui.diagnostics

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import cn.guoyujie666.music.compose.core.R
import cn.guoyujie666.music.compose.core.diagnostics.CrashPage
import cn.guoyujie666.music.compose.core.diagnostics.CrashReport
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PhoneCrashPageTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun selectsReportsAndCopiesWhileScrolledThenConfirmsDeletion() {
        val first = CrashReport("now", "now\nDevice: Phone\n\njava.lang.IllegalStateException: failed")
        val second = CrashReport("then", "then\nDevice: Phone\n\njava.io.IOException: stopped\n" +
            "    at example.read()\n".repeat(30) + "Caused by: test")
        val page = mutableStateOf(CrashPage(first, 0, 2, true))
        var copied: String? = null
        ui.setContent {
            LxMusicTheme(darkTheme = false) {
                PhoneCrashPage(page.value, { copied = page.value.report?.text },
                    { page.value = CrashPage(second, it, 2) }, { page.value = CrashPage() }, {})
            }
        }
        ui.onNodeWithText("IllegalStateException").assertIsDisplayed()
        ui.onNodeWithContentDescription(context.getString(R.string.crash_older)).performClick()
        ui.onNodeWithText("IOException").assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Caused by: test"))
        ui.onNodeWithText(context.getString(R.string.crash_copy)).assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(second.text, copied) }
        val clear = context.getString(R.string.crash_clear)
        ui.onNodeWithContentDescription(clear).performClick()
        ui.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
        ui.onNodeWithContentDescription(clear).performClick()
        ui.onNode(hasText(clear) and hasClickAction()).performClick()
        ui.onNodeWithText(context.getString(R.string.crash_empty)).assertIsDisplayed()
    }
}
