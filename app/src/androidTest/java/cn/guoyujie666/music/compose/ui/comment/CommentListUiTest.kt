package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPageState
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CommentListUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun retryReplacesTheInitialErrorWithTheThreadAndItsReply() {
        val reply = CommentItem("r", "回复作者", content = "回复正文", time = "20:01")
        val thread = CommentItem("c", "评论作者", content = "主评论正文", time = "20:00", location = " 上海 ", replies = listOf(reply))
        var retries = 0
        compose.setContent {
            var page by remember { mutableStateOf(CommentPageState(error = "请求失败")) }
            MaterialTheme {
                CommentList(page, 16.dp, prefetch = false, onLoadMore = {}, onRetry = {
                    retries++
                    page = CommentPageState(items = listOf(thread), total = 1, page = 1, loaded = true)
                }, activeImage = null, onImageOpen = {}, onImageSave = {})
            }
        }
        compose.onNodeWithText(Strings.get("retry")).performClick()
        compose.onNodeWithText("主评论正文").assertExists()
        compose.onNodeWithText("回复正文").assertExists()
        val time = compose.onNodeWithText("20:00").fetchSemanticsNode().boundsInRoot
        val location = compose.onNodeWithText("上海").fetchSemanticsNode().boundsInRoot
        assertTrue(location.left > time.right)
        compose.onNodeWithText("20:01").assertExists()
        compose.onNodeWithText("请求失败").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, retries) }
    }
}
