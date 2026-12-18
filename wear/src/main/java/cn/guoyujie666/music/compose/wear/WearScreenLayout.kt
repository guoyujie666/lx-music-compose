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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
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
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PageIndicatorDefaults
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import cn.guoyujie666.music.compose.wear.settings.WearScreenType

internal val LocalWatchWindow = staticCompositionLocalOf { true }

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
    // Wear M3 uses a no-op list transformation for reduced motion, including item height.
    CompositionLocalProvider(
        LocalWatchWindow provides isWatch,
        LocalConfiguration provides configuration,
        LocalReduceMotion provides (!configuration.isScreenRound || LocalReduceMotion.current),
        content = content,
    )
}

@Composable
internal fun WearTimeText(source: TimeSource) {
    if (LocalConfiguration.current.isScreenRound) {
        TimeText(timeSource = source)
    } else {
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                text = source.currentTime(),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                modifier = Modifier.background(TimeTextDefaults.backgroundColor(), RoundedCornerShape(50))
                    .padding(horizontal = 5.dp),
            )
        }
    }
}

@Composable
internal fun WearHorizontalPager(
    state: PagerState,
    gestureInclusion: GestureInclusion = PagerDefaults.gestureInclusion(state),
    content: @Composable (Int) -> Unit,
) {
    val round = LocalConfiguration.current.isScreenRound
    HorizontalPagerScaffold(
        pagerState = state,
        pageIndicator = {
            if (round) HorizontalPageIndicator(state) else FlatPageIndicator(state)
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
    val selected = PageIndicatorDefaults.selectedColor
    val unselected = PageIndicatorDefaults.unselectedColor
    Canvas(
        Modifier.padding(bottom = 3.dp)
            .background(PageIndicatorDefaults.backgroundColor, RoundedCornerShape(50))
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
