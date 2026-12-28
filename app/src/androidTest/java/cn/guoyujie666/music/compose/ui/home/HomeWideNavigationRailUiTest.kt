package cn.guoyujie666.music.compose.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class HomeWideNavigationRailUiTest {
    @get:Rule val compose = createComposeRule()

    private val labels = listOf("搜索", "歌单", "排行榜", "我的列表", "设置")

    @Test fun shortExpandedRailKeepsFiveDestinationsAndPeerContentReachable() {
        var selected by mutableIntStateOf(0)
        compose.setContent {
            val density = LocalDensity.current
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                    Row(Modifier.width(640.dp).height(360.dp)) {
                        HomeWideNavigationRail(
                            labels, selected, onSelect = { selected = it },
                            modifier = Modifier.testTag("rail"),
                            state = rememberWideNavigationRailState(WideNavigationRailValue.Expanded),
                        )
                        Box(Modifier.weight(1f).fillMaxHeight().testTag("content"))
                    }
                }
            }
        }
        val rail = compose.onNodeWithTag("rail").fetchSemanticsNode().boundsInRoot
        val peer = compose.onNodeWithTag("content").fetchSemanticsNode().boundsInRoot
        assertTrue("Rail must leave the adjacent page its own width", rail.right <= peer.left + 1 && peer.width > 0)
        for ((index, label) in labels.withIndex()) {
            val node = compose.onNodeWithText(label)
            node.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
            compose.runOnIdle { assertEquals(index, selected) }
        }
        // The header is not inside the item scroller and remains reachable.
        compose.onNodeWithContentDescription(Strings.get("nav_collapse")).assertIsDisplayed()
    }

    @Test fun veryShortLargeTextRailScrollsAndBringsSelectedSettingsIntoView() {
        var selected by mutableIntStateOf(0)
        compose.setContent {
            val density = LocalDensity.current
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                    Row(Modifier.width(640.dp).height(220.dp)) {
                        HomeWideNavigationRail(
                            labels, selected, onSelect = { selected = it },
                            state = rememberWideNavigationRailState(WideNavigationRailValue.Expanded),
                        )
                        Box(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
        val settings = compose.onNodeWithText("设置")
        settings.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(4, selected); selected = 0 }
        compose.onNodeWithText("搜索").assertIsDisplayed().assertIsSelected()
        compose.runOnIdle { selected = 4 }
        settings.assertIsDisplayed().assertIsSelected()
        // Collapsing in a small viewport must not make the selected destination unreachable.
        compose.onNodeWithContentDescription(Strings.get("nav_collapse")).performClick()
        settings.performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithContentDescription(Strings.get("nav_expand")).assertIsDisplayed()
    }
}
