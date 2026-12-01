package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class LibrarySelectionToolbarUiTest {
    @get:Rule val compose = createComposeRule()

    @Test @SdkSuppress(minSdkVersion = 26)
    fun compactToolbarHasItsOwnBackgroundWithoutReservingAFullWidthRow() {
        val availableHeight = 360.dp
        val songColor = Color(0xFF80CBC4)
        val colors = lightColorScheme()
        compose.setContent {
            MaterialExpressiveTheme(colorScheme = colors) {
                Box(Modifier.fillMaxWidth().height(availableHeight).testTag("selection")) {
                    Box(Modifier.fillMaxSize().background(songColor).testTag("songs"))
                    LibrarySelectionToolbar(
                        count = 0,
                        onInvert = {},
                        onAdd = {},
                        onMove = {},
                        onDelete = {},
                        modifier = Modifier.align(Alignment.BottomCenter).testTag("toolbar"),
                    )
                }
            }
        }
        val toolbar = compose.onNodeWithTag("toolbar")
        toolbar.assertHeightIsEqualTo(FloatingToolbarDefaults.ContainerSize)
        compose.onNodeWithTag("songs").assertHeightIsEqualTo(availableHeight)

        val selection = compose.onNodeWithTag("selection")
        val selectionBounds = selection.fetchSemanticsNode().boundsInRoot
        val toolbarBounds = toolbar.fetchSemanticsNode().boundsInRoot
        val x = (toolbarBounds.center.x - selectionBounds.left).toInt()
        val y = (toolbarBounds.bottom - selectionBounds.top).toInt() - 4
        val pixels = selection.captureToImage().toPixelMap()
        assertEquals(colors.surfaceContainerHighest.toArgb(), pixels[x, y].toArgb())
        assertEquals(songColor.toArgb(), pixels[2, y].toArgb())
    }
}
