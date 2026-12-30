@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.common.ShadowInsetMenuPositionProvider

/**
 * Android's separate Dialog/Popup composition supplies a fresh LocalDensity
 * from the physical window. Capture the already resolved app density outside
 * the window; restore it inside each content slot without scaling it again.
 * Native window geometry, IME, system bars, gestures and M3 chrome stay owned
 * by the actual Android window.
 */
private fun Density.wrap(content: (@Composable () -> Unit)?): (@Composable () -> Unit)? =
    content?.let { { CompositionLocalProvider(LocalDensity provides this) { it() } } }

@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
) {
    val density = LocalDensity.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = checkNotNull(density.wrap(confirmButton)),
        modifier = modifier,
        dismissButton = density.wrap(dismissButton),
        icon = density.wrap(icon),
        title = density.wrap(title),
        text = density.wrap(text),
        containerColor = containerColor,
    )
}

@Composable
internal fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetGesturesEnabled: Boolean = true,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetGesturesEnabled = sheetGesturesEnabled,
        containerColor = containerColor,
        dragHandle = density.wrap(dragHandle),
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        // Keep the ColumnScope receiver: weight, scroll and safe-area
        // padding still belong to the native sheet and use its pixel insets.
        val scope = this
        CompositionLocalProvider(LocalDensity provides density) { scope.content() }
    }
}

// M3E groups cast their 3 dp shadow outside their measured bounds. Reserve
// transparent space inside the actual popup AND inside its scroll viewport.
internal val MenuShadowGutter = 12.dp

@Composable
internal fun AppDropdownMenuPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    popupPositionProvider: DropdownMenuPopupPositionProvider,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val gutterPx = with(density) { MenuShadowGutter.roundToPx() }
    val position = remember(popupPositionProvider, gutterPx) {
        ShadowInsetMenuPositionProvider(popupPositionProvider, gutterPx)
    }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val safeDrawing = WindowInsets.safeDrawing
    val maxHeight = if (windowHeight > 0) with(density) {
        val safeHeight = windowHeight - safeDrawing.getTop(this) - safeDrawing.getBottom(this)
        (safeHeight.toDp() - 16.dp).coerceAtLeast(0.dp)
    } else Dp.Unspecified
    val dismiss by rememberUpdatedState(onDismissRequest)
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        popupPositionProvider = position,
    ) {
        CompositionLocalProvider(LocalDensity provides density) {
            val scroll = rememberScrollState()
            Column(
                Modifier.heightIn(max = maxHeight)
                    // Taps on the transparent gutter still count as outside the visible menu.
                    // Don't consume normal item clicks or scrolling gestures.
                    .pointerInput(gutterPx, scroll) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val p = down.position
                            val inGutter = p.x < gutterPx || p.x >= size.width - gutterPx ||
                                (scroll.value == 0 && p.y < gutterPx) ||
                                (scroll.value == scroll.maxValue && p.y >= size.height - gutterPx)
                            if (inGutter) {
                                waitForUpOrCancellation()?.let { up ->
                                    up.consume()
                                    dismiss()
                                }
                            }
                        }
                    }
                    .verticalScroll(scroll)
                    .padding(MenuShadowGutter)
                    .then(modifier),
                content = content,
            )
        }
    }
}
