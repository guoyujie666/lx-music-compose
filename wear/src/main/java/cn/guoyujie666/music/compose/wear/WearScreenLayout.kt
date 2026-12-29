package cn.guoyujie666.music.compose.wear

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.GestureInclusion
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PageIndicatorDefaults
import androidx.wear.compose.material3.RevealState
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import androidx.wear.compose.material3.SwipeToReveal
import androidx.wear.compose.material3.SwipeToRevealScope
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.timeTextCurvedText
import cn.guoyujie666.music.compose.wear.settings.WearScreenType

internal val LocalWatchWindow = staticCompositionLocalOf { true }
private val LocalSystemReduceMotion = staticCompositionLocalOf<Boolean?> { null }

// Navigation3 also reads isScreenRound to clip the entire destination during swipe-back.
internal fun Configuration.forScreenType(type: WearScreenType): Configuration {
    val shape = when (type) {
        WearScreenType.Auto -> return this
        WearScreenType.Round -> Configuration.SCREENLAYOUT_ROUND_YES
        WearScreenType.Square -> Configuration.SCREENLAYOUT_ROUND_NO
    }
    return Configuration(this).apply {
        screenLayout = (screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK.inv()) or shape
    }
}

@Composable
internal fun WearScreenLayout(type: WearScreenType, isWatch: Boolean, content: @Composable () -> Unit) {
    val system = LocalConfiguration.current
    val configuration = remember(system, type) { system.forScreenType(type) }
    // Keep rectangular lists flat, but preserve the actual accessibility preference for dialogs.
    val reduceMotion = LocalReduceMotion.current
    CompositionLocalProvider(
        LocalWatchWindow provides isWatch,
        LocalConfiguration provides configuration,
        LocalSystemReduceMotion provides reduceMotion,
        LocalReduceMotion provides (!configuration.isScreenRound || reduceMotion),
        content = content,
    )
}

@Composable
internal fun WearDialog(visible: Boolean, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val flatLists = LocalReduceMotion.current
    CompositionLocalProvider(LocalReduceMotion provides (LocalSystemReduceMotion.current ?: flatLists)) {
        Dialog(visible = visible, onDismissRequest = onDismissRequest) {
            CompositionLocalProvider(LocalReduceMotion provides flatLists) {
                WearPageBackground(content)
            }
        }
    }
}

// Remember the last payload inside the dialog, so it survives the exit transition only.
@Composable
internal fun <T : Any> WearDialog(target: T?, onDismissRequest: () -> Unit, content: @Composable (T) -> Unit) {
    WearDialog(visible = target != null, onDismissRequest = onDismissRequest) {
        val last = remember { mutableStateOf(target) }
        if (target != null) SideEffect { last.value = target }
        (target ?: last.value)?.let { content(it) }
    }
}

@Composable
internal fun WearTimeText(source: TimeSource) {
    if (LocalConfiguration.current.isScreenRound) {
        // Translucent curved time text blends seamlessly into fluid/blurred backdrops without a heavy black pill.
        val style = TimeTextDefaults.timeTextStyle(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.88f))
        TimeText(timeSource = source, backgroundColor = Color.Transparent) { time ->
            timeTextCurvedText(time, style)
        }
    } else {
        val background = MaterialTheme.colorScheme.background.copy(alpha = 0.42f)
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                text = source.currentTime(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.90f),
                maxLines = 1,
                modifier = Modifier.background(background, RoundedCornerShape(50))
                    .padding(horizontal = 5.dp),
            )
        }
    }
}

@Composable
internal fun WearSwipeToReveal(
    primaryAction: @Composable SwipeToRevealScope.() -> Unit,
    onSwipePrimaryAction: () -> Unit,
    revealState: RevealState,
    modifier: Modifier = Modifier,
    secondaryAction: (@Composable SwipeToRevealScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    // WM3 uses 64/130 dp anchors but fades icons in over 15–21% / 30–36% of the screen.
    // Keep the anchor past the fade, including list insets, without narrowing the actual row.
    val configuration = LocalConfiguration.current
    val revealConfiguration = remember(configuration) {
        if (configuration.screenWidthDp <= 260) configuration
        else Configuration(configuration).apply { screenWidthDp = 260 }
    }
    CompositionLocalProvider(LocalConfiguration provides revealConfiguration) {
        SwipeToReveal(
            primaryAction = primaryAction,
            secondaryAction = secondaryAction,
            onSwipePrimaryAction = onSwipePrimaryAction,
            revealState = revealState,
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
internal fun WearHorizontalPager(
    state: PagerState,
    gestureInclusion: GestureInclusion = PagerDefaults.gestureInclusion(state),
    content: @Composable (Int) -> Unit,
) {
    val round = LocalConfiguration.current.isScreenRound
    var indicatorVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.currentPage, state.isScrollInProgress) {
        indicatorVisible = true
        if (!state.isScrollInProgress) {
            delay(1100L)
            indicatorVisible = false
        }
    }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (indicatorVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (indicatorVisible) 140 else 360),
        label = "pagerIndicatorAlpha",
    )
    HorizontalPagerScaffold(
        pagerState = state,
        pageIndicator = {
            if (indicatorAlpha > 0.01f) {
                Box(Modifier.alpha(indicatorAlpha)) {
                    if (round) {
                        HorizontalPageIndicator(
                            pagerState = state,
                            selectedColor = MaterialTheme.colorScheme.primary,
                            unselectedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.30f),
                            backgroundColor = Color.Transparent,
                        )
                    } else {
                        FlatPageIndicator(state)
                    }
                }
            }
        },
    ) {
        HorizontalPager(state = state, gestureInclusion = gestureInclusion) { page ->
            if (round) {
                AnimatedPage(pageIndex = page, pagerState = state) { content(page) }
            } else {
                // AnimatedPage always clips to CircleShape, even with reduced motion.
                Box(Modifier.fillMaxSize().clipToBounds()) { content(page) }
            }
        }
    }
}

@Composable
private fun FlatPageIndicator(state: PagerState) {
    val count = state.pageCount
    if (count < 2) return
    val visible = count.coerceAtMost(6)
    val selected = MaterialTheme.colorScheme.primary
    val unselected = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.30f)
    Canvas(
        Modifier.padding(bottom = 3.dp)
            .size(width = (visible * 7 + 2).dp, height = 8.dp),
    ) {
        val progress = (state.currentPage + state.currentPageOffsetFraction).coerceIn(0f, count - 1f)
        val start = (progress - (visible - 1) / 2f).coerceIn(0f, (count - visible).toFloat())
        val step = if (layoutDirection == LayoutDirection.Rtl) -7.dp.toPx() else 7.dp.toPx()
        fun position(index: Float) = Offset(center.x + (index - (visible - 1) / 2f) * step, center.y)
        repeat(visible) { drawCircle(unselected, 2.dp.toPx(), position(it.toFloat())) }
        drawCircle(selected, 2.dp.toPx(), position(progress - start))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CaptureAwareScrollIndicator(state: TransformingLazyColumnState) {
    if (LocalScrollCaptureInProgress.current) return
    if (LocalConfiguration.current.isScreenRound) {
        ScrollIndicator(state = state)
    } else {
        FlatScrollIndicator(state)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CaptureAwareScrollIndicator(state: LazyListState) {
    if (LocalScrollCaptureInProgress.current) return
    if (LocalConfiguration.current.isScreenRound) {
        ScrollIndicator(state = state)
    } else {
        FlatScrollIndicator(state)
    }
}

@Composable
private fun FlatScrollIndicator(state: LazyListState) {
    val colors = ScrollIndicatorDefaults.colors()
    Canvas(Modifier.padding(end = 3.dp).size(width = 3.dp, height = 50.dp)) {
        if (!state.canScrollBackward && !state.canScrollForward) return@Canvas
        val layout = state.layoutInfo
        val items = layout.visibleItemsInfo
        val first = items.firstOrNull() ?: return@Canvas
        val last = items.last()
        val totalCount = layout.totalItemsCount
        if (totalCount <= 0) return@Canvas
        val viewportSpan = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
        val firstFraction = ((layout.viewportStartOffset - first.offset).toFloat() /
            first.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val lastFraction = ((layout.viewportEndOffset - last.offset).toFloat() /
            last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val start = first.index + firstFraction
        val end = last.index + lastFraction
        val visible = (end - start).coerceAtLeast(viewportSpan.toFloat() / (viewportSpan + 1f))
        val progress = (start / (totalCount - visible).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        val track = size.height - size.width
        val thumb = track * (visible / totalCount).coerceIn(0.15f, 0.8f)
        val origin = Offset(center.x, size.width / 2)
        val offset = origin + Offset(0f, progress * (track - thumb))
        drawLine(colors.trackColor, origin, origin + Offset(0f, track), size.width, StrokeCap.Round)
        drawLine(colors.indicatorColor, offset, offset + Offset(0f, thumb), size.width, StrokeCap.Round)
    }
}

@Composable
private fun FlatScrollIndicator(state: TransformingLazyColumnState) {
    val colors = ScrollIndicatorDefaults.colors()
    Canvas(Modifier.padding(end = 3.dp).size(width = 3.dp, height = 50.dp)) {
        if (!state.canScrollBackward && !state.canScrollForward) return@Canvas
        val layout = state.layoutInfo
        val first = layout.visibleItems.firstOrNull() ?: return@Canvas
        val last = layout.visibleItems.last()
        // Include content padding so the thumb reaches both ends even on the centered lyrics list.
        val top = if (first.index == 0) layout.beforeContentPadding else 0
        val bottom = if (last.index == layout.totalItemsCount - 1) layout.afterContentPadding else 0
        val start = first.index + ((top - first.offset).toFloat() /
            (first.transformedHeight + top).coerceAtLeast(1)).coerceIn(0f, 1f)
        val end = last.index + ((layout.viewportSize.height - last.offset).toFloat() /
            (last.transformedHeight + bottom).coerceAtLeast(1)).coerceIn(0f, 1f)
        val visible = end - start
        val progress = (start / (layout.totalItemsCount - visible).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        val track = size.height - size.width
        val thumb = track * (visible / layout.totalItemsCount).coerceIn(0.15f, 0.8f)
        val origin = Offset(center.x, size.width / 2)
        val offset = origin + Offset(0f, progress * (track - thumb))
        drawLine(colors.trackColor, origin, origin + Offset(0f, track), size.width, StrokeCap.Round)
        drawLine(colors.indicatorColor, offset, offset + Offset(0f, thumb), size.width, StrokeCap.Round)
    }
}

@Composable
internal fun WearEdgeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: EdgeButtonSize = EdgeButtonSize.Medium,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalConfiguration.current.isScreenRound) {
        EdgeButton(onClick, modifier, buttonSize, enabled, content = content)
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            shape = RoundedCornerShape(14.dp),
            content = content,
        )
    }
}
