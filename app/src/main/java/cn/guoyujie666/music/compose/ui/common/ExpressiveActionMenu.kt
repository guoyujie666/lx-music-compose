@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import cn.guoyujie666.music.compose.ui.theme.AppDropdownMenuPopup as DropdownMenuPopup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ExpressiveActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(4.dp),
    secondary: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val margin = with(density) { 8.dp.roundToPx() }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val safeDrawing = WindowInsets.safeDrawing
    val maxContentHeight = if (windowHeight > 0) with(density) {
        val safeHeight = windowHeight - safeDrawing.getTop(this) - safeDrawing.getBottom(this)
        (safeHeight.toDp() - 24.dp).coerceAtLeast(0.dp)
    } else Dp.Unspecified
    val position = remember(margin) { TouchMenuPositionProvider(touchInAnchor = null, margin = margin) }
    val shape = MaterialTheme.shapes.largeIncreased
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 120.dp, max = 280.dp),
        popupPositionProvider = position,
    ) {
        Column(Modifier.heightIn(max = maxContentHeight).verticalScroll(rememberScrollState())) {
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShapes(shape = shape, inactiveShape = shape),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = contentPadding,
                content = content,
            )
            // Destructive or less related actions sit in their own group, M3E's replacement for dividers.
            if (secondary != null) {
                Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShapes(shape = shape, inactiveShape = shape),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentPadding = contentPadding,
                    content = secondary,
                )
            }
        }
    }
}
