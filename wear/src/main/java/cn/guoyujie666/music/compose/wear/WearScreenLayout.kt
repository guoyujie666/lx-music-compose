package cn.guoyujie666.music.compose.wear

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.wear.compose.material3.ScrollIndicatorColors
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.GestureInclusion
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealState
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
import io.github.guoyujie666.wearsquare.AdaptiveEdgeButton
import io.github.guoyujie666.wearsquare.AdaptiveHorizontalPageIndicator
import io.github.guoyujie666.wearsquare.ExpressiveScrollIndicator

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
    val shape = if (LocalConfiguration.current.isScreenRound) WearScreenType.Round else WearScreenType.Square
    val flatLists = LocalReduceMotion.current
    val systemReduceMotion = LocalSystemReduceMotion.current ?: flatLists
    CompositionLocalProvider(LocalReduceMotion provides systemReduceMotion) {
        Dialog(visible = visible, onDismissRequest = onDismissRequest) {
            // Compose creates a separate Android window and installs its own
            // LocalConfiguration. Keep that window's dimensions, density,
            // locale and IME configuration, but restore the chosen screen shape.
            val windowConfiguration = LocalConfiguration.current
            val dialogConfiguration = remember(windowConfiguration, shape) {
                windowConfiguration.forScreenType(shape)
            }
            CompositionLocalProvider(
                LocalConfiguration provides dialogConfiguration,
                LocalSystemReduceMotion provides systemReduceMotion,
                LocalReduceMotion provides flatLists,
            ) {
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
            if (round || state.pageCount > 1) {
                AdaptiveHorizontalPageIndicator(state, Modifier.testTag("wear-horizontal-indicator"))
            }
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

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CaptureAwareScrollIndicator(
    state: TransformingLazyColumnState,
    colors: ScrollIndicatorColors = ScrollIndicatorDefaults.colors(),
    modifier: Modifier = Modifier,
) {
    if (LocalScrollCaptureInProgress.current) return
    ExpressiveScrollIndicator(state = state, modifier = modifier, colors = colors)
}

@Composable
internal fun WearEdgeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: EdgeButtonSize = EdgeButtonSize.Medium,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    // Square lists deliberately disable curved item scaling, but this edge action
    // follows the actual accessibility preference, just like cover transitions.
    val reduceMotion = LocalSystemReduceMotion.current ?: LocalReduceMotion.current
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        // Auto uses WearScreenLayout's overridden LocalConfiguration, including the
        // one restored by WearDialog in its separate window. The library delegates
        // round devices to AndroidX and adapts the intrinsic edge slot on squares.
        AdaptiveEdgeButton(
            onClick = onClick,
            modifier = modifier,
            buttonSize = buttonSize,
            enabled = enabled,
            content = content,
        )
    }
}
