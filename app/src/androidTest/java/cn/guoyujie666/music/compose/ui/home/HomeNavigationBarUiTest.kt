package cn.guoyujie666.music.compose.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeNavigationBarUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allFiveDestinationsFitAndCanBeSelectedOnACompactScreen() {
        val labels = listOf("搜索", "歌单", "排行榜", "我的列表", "设置")
        var selected by mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
                    HomeNavigationBar(labels, selected, onSelect = { selected = it })
                }
            }
        }

        val bounds = labels.map { label ->
            val item = compose.onNodeWithText(label).assertIsDisplayed()
            item.performClick().assertIsSelected()
            item.fetchSemanticsNode().boundsInRoot
        }
        assertTrue(bounds.zipWithNext().all { (left, right) -> left.right <= right.left })
        assertTrue(bounds.maxOf { it.width } - bounds.minOf { it.width } <= 1f)
    }
}
