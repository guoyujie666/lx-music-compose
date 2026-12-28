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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.wear.compose.material3.ScrollIndicatorColors
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.wear.compose.material3.timeTextSeparator
import cn.guoyujie666.music.compose.wear.settings.WearScreenType

internal val LocalWatchWindow = staticCompositionLocalOf { true }
private val LocalSystemReduceMotion = staticCompositionLocalOf<Boolean?> { null }

@Composable
internal fun wearCoverReduceMotion(): Boolean = LocalSystemReduceMotion.current ?: LocalReduceMotion.current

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
internal fun WearTimeText(source: TimeSource, showBatteryPercent: Boolean = false) {
    // Read this Android device even when the Wear APK runs on a non-Wear OS phone.
    // Never use remote playback state. Off means no active battery receiver.
    val percent = if (showBatteryPercent) rememberLocalDeviceBatteryPercent() else null
    val locale = LocalConfiguration.current.locales[0]
    val battery = remember(percent, locale) { percent?.let { localizedWatchBatteryPercent(it, locale) } }
    val background = MaterialTheme.colorScheme.background.copy(alpha = 0.94f)
    val batteryTag = if (battery != null) Modifier.testTag("wear-time-battery") else Modifier
    if (LocalConfiguration.current.isScreenRound) {
        val style = TimeTextDefaults.timeTextStyle(color = MaterialTheme.colorScheme.onBackground)
        if (battery == null) {
            // Keep the original clock exactly unchanged when the optional status is off.
            TimeText(timeSource = source, backgroundColor = background) { time ->
                timeTextCurvedText(time, style)
            }
        } else {
            // More sweep than the clock alone, so the native curved status row
            // accommodates translated 12h time, 100%, and accessibility fonts.
            TimeText(modifier = batteryTag, timeSource = source, backgroundColor = background,
                maxSweepAngle = 120f) { time ->
                timeTextCurvedText(time, style)
                timeTextSeparator(style)
                timeTextCurvedText(battery, style)
            }
        }
    } else {
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.TopCenter) {
            val time = source.currentTime()
            Text(
                text = if (battery == null) time else "$time · $battery",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = batteryTag.background(background, RoundedCornerShape(50))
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
    userScrollEnabled: Boolean = true,
    content: @Composable (Int) -> Unit,
) {
    val round = LocalConfiguration.current.isScreenRound
    HorizontalPagerScaffold(
        pagerState = state,
        pageIndicator = {
            if (round) HorizontalPageIndicator(state, Modifier.testTag("wear-horizontal-indicator")) else FlatPageIndicator(state)
        },
    ) {
        HorizontalPager(state = state, gestureInclusion = gestureInclusion, userScrollEnabled = userScrollEnabled) { page ->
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
        Modifier.testTag("wear-horizontal-indicator").padding(bottom = 3.dp)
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
internal fun CaptureAwareScrollIndicator(
    state: TransformingLazyColumnState,
    colors: ScrollIndicatorColors = ScrollIndicatorDefaults.colors(),
    modifier: Modifier = Modifier,
) {
    if (LocalScrollCaptureInProgress.current) return
    if (LocalConfiguration.current.isScreenRound) {
        ScrollIndicator(state = state, modifier = modifier, colors = colors)
    } else {
        FlatScrollIndicator(state, colors, modifier)
    }
}

@Composable
private fun FlatScrollIndicator(state: TransformingLazyColumnState, colors: ScrollIndicatorColors, modifier: Modifier) {
    Canvas(modifier.padding(end = 3.dp).size(width = 3.dp, height = 50.dp)) {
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
