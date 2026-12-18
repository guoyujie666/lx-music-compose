package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation3.rememberSwipeDismissableSceneStrategy
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPageState
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import cn.guoyujie666.music.compose.wear.comment.WearCommentImagePreviewScreen
import cn.guoyujie666.music.compose.wear.comment.WearCommentScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
class WearCommentsUiTest {
    @get:Rule val compose = createComposeRule()
    private val artwork by lazy { android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }

    @Test fun repliesIncludeMetadataAndImagesBeyondTheFirstFive() {
        val urls = listOf("a", "b")
        val replies = List(6) { index ->
            CommentItem(
                id = "", userName = "用户$index", content = "回复$index",
                time = "昨天", location = if (index == 5) "杭州" else null, likes = 20 + index,
                images = if (index == 5) urls else emptyList(),
            )
        }
        val state = SongCommentsState(
            musicInfo = MusicInfo("wy_5", "Song", "Artist", "wy"),
            hot = CommentPageState(
                items = listOf(CommentItem("c", "楼主", replies = replies)), loaded = true,
            ),
        )
        var opened: Pair<List<String>, Int>? = null
        compose.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { artwork }) {
                WearMusicScaffold(isWatch = true) {
                    WearCommentScreen(state, {}, {}, {}, { images, index -> opened = images to index })
                }
            }
        }
        compose.onNodeWithText("展开 6 条回复").performClick()
        val list = compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-comments-hot")))
        list.performScrollToNode(hasText("回复5"))
        compose.onNodeWithText("用户5").assertExists()
        compose.onNodeWithText("昨天 · 杭州").assertExists()
        compose.onNodeWithText("25").assertExists()
        compose.onAllNodesWithContentDescription("配图预览")[1].performClick()
        assertEquals(urls to 1, opened)
        list.performScrollToNode(hasText("收起回复"))
        compose.onNodeWithText("收起回复").performClick()
        compose.onNodeWithText("展开 6 条回复").assertExists()
    }

    private fun openPreview(count: Int, index: Int = 0) {
        compose.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { artwork }) {
                WearMusicScaffold(isWatch = true) {
                    val stack = rememberNavBackStack(CommentsRoute, CommentImagePreviewRoute)
                    NavDisplay(
                        backStack = stack,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        sceneStrategies = listOf(rememberSwipeDismissableSceneStrategy()),
                        entryProvider = entryProvider {
                            entry<CommentsRoute> { Text("返回评论") }
                            entry<CommentImagePreviewRoute> {
                                WearCommentImagePreviewScreen(List(count) { it.toString() }, index)
                            }
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun edgeSwipe() {
        compose.onRoot().performTouchInput {
            swipe(Offset(3f, centerY), Offset(width * 0.9f, centerY), 300)
        }
        compose.onNodeWithText("返回评论").assertIsDisplayed()
    }

    @Test fun edgeDismissesSingleImage() {
        openPreview(1)
        edgeSwipe()
    }

    @Test fun middleSwipePagesAndLeftEdgeDismissesAfterZoom() {
        openPreview(3)
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.85f, centerY), Offset(width * 0.1f, centerY), 300)
        }
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
        compose.onRoot().performTouchInput { doubleClick(center) }
        compose.onNodeWithText("2.4x").assertIsDisplayed()
        compose.onRoot().performTouchInput {
            swipe(center, Offset(width * 0.93f, centerY), 200)
        }
        compose.onNodeWithText("2.4x").assertIsDisplayed()
        edgeSwipe()
    }

    @Test fun edgeDismissesGalleryOpenedOnLastImage() {
        openPreview(3, 2)
        edgeSwipe()
    }
}
