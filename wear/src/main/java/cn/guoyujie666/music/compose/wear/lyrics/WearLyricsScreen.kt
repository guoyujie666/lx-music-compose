package cn.guoyujie666.music.compose.wear.lyrics

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed as transformingItemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.LocalWearBackdrop
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearPlaybackAction
import cn.guoyujie666.music.compose.wear.WearPlaybackState
import cn.guoyujie666.music.compose.wear.WearPlayerAppearance
import cn.guoyujie666.music.compose.wear.WearPlayerBackdrop
import cn.guoyujie666.music.compose.wear.rememberWearPlayerAppearance
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val LYRIC_BROWSE_IDLE_RETURN_MS = 3_000L
private const val LYRIC_TRACK_OMEGA_NORMAL = 5.6f
private const val LYRIC_TRACK_OMEGA_RETURN = 4.4f

private class LyricProgrammaticScrollGuard {
    @Volatile
    var active: Boolean = false
}

@Composable
internal fun WearLyricsScreen(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    positionProvider: (() -> Long?)? = null,
    isVisible: Boolean = true,
    keepScreenOn: Boolean = false,
    appearance: WearPlayerAppearance = rememberWearPlayerAppearance(playback),
    drawBackdrop: Boolean = true,
    onOpenLyricSource: (() -> Unit)? = null,
) {
    val hostView = LocalView.current
    val shouldKeepScreenOn = keepScreenOn && isVisible
    DisposableEffect(hostView, shouldKeepScreenOn) {
        if (shouldKeepScreenOn) {
            hostView.keepScreenOn = true
        }
        onDispose {
            if (shouldKeepScreenOn) {
                hostView.keepScreenOn = false
            }
        }
    }
    MaterialTheme(colorScheme = appearance.colors) {
        Box(Modifier.fillMaxSize()) {
            if (drawBackdrop && LocalWearBackdrop.current == null) {
                WearPlayerBackdrop(appearance, Modifier.matchParentSize(), lyrics = true)
            } else {
                // Lightweight readability veil over the shared pager/global backdrop (0 extra shaders).
                Box(
                    Modifier
                        .matchParentSize()
                        .background(appearance.colors.background.copy(alpha = 0.28f)),
                )
            }
            WearLyricsContent(playback, lyricsState, onPlaybackAction, positionProvider, isVisible, onOpenLyricSource)
        }
    }
}

@Composable
private fun WearLyricsContent(
    playback: WearPlaybackState,
    lyricsState: WearLyricsUiState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    positionProvider: (() -> Long?)?,
    isVisible: Boolean,
    onOpenLyricSource: (() -> Unit)? = null,
) {
    val lines = lyricsState.parsed?.lines.orEmpty()
    val settings = lyricsState.settings

    if (playback.currentTrack == null) {
        ScreenScaffold(modifier = Modifier.testTag("wear-lyrics-page")) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.primaryDim,
                )
                Text(
                    text = stringResource(R.string.lyrics_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.lyrics_no_track),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    // Never key clock/listState on seekRevision or isVisible: recreating LazyListState flashes the page.
    val contentKey = remember(playback.currentTrack.mediaId, lyricsState.songId, lines) {
        Triple(playback.currentTrack.mediaId, lyricsState.songId, lines)
    }
    val clock = remember(contentKey) {
        mutableLongStateOf(if (isVisible) positionProvider?.invoke() ?: playback.positionMs else playback.positionMs)
    }
    val isTimed = lyricsState.isTimed
    val activeLineIndex by remember(clock, lines, isTimed) {
        derivedStateOf { if (isTimed) LyricHighlightTiming.lineIndexAt(lines, clock.longValue) else -1 }
    }
    val listState = if (isTimed) {
        remember(contentKey) { LazyListState(firstVisibleItemIndex = activeLineIndex.coerceAtLeast(0)) }
    } else {
        rememberLazyListState()
    }

    val hasActiveWords = settings.wordHighlight && isTimed && activeLineIndex in lines.indices
    val latestProvider by rememberUpdatedState(positionProvider)
    val latestActiveLine by rememberUpdatedState(activeLineIndex)
    val latestIsTimed by rememberUpdatedState(isTimed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sampleTime = playback.remoteSampleTimeMs
    val advancing = playback.isPlaying && !playback.isBuffering && playback.playbackSpeed > 0f
    val anchor = remember(
        contentKey,
        playback.positionMs,
        playback.seekRevision,
        advancing,
        playback.playbackSpeed,
        playback.durationMs,
        sampleTime,
    ) {
        WearLyricAnchor(
            playback.positionMs,
            sampleTime ?: SystemClock.elapsedRealtime(),
            if (advancing) playback.playbackSpeed else 0f,
            playback.durationMs,
            remote = sampleTime != null,
        )
    }
    LaunchedEffect(clock, anchor, isTimed, isVisible, lifecycle, hasActiveWords) {
        if (!isVisible || !isTimed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                clock.longValue = anchor.positionAt(SystemClock.elapsedRealtime(), latestProvider?.invoke())
                if (!advancing) break
                delay(if (hasActiveWords) 16L else 90L)
            }
        }
    }

    // User-browsing state is keyed ONLY on contentKey (never on isVisible!) so slight pager jitter
    // while swiping vertically on a round watch can never reset browsing or cause forced snap-back.
    var browsing by remember(contentKey) { mutableStateOf(false) }
    var returningFromBrowse by remember(contentKey) { mutableStateOf(false) }
    var userScrollToken by remember(contentKey) { mutableLongStateOf(0L) }
    var pointerTouching by remember(contentKey) { mutableStateOf(false) }
    var hasInitialCentered by remember(contentKey) { mutableStateOf(false) }
    val scrollGuard = remember(contentKey) { LyricProgrammaticScrollGuard() }
    val crownFocus = remember { FocusRequester() }
    val rotaryScope = rememberCoroutineScope()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()

    val enterUserBrowse = remember(contentKey) {
        {
            if (latestIsTimed) {
                browsing = true
                returningFromBrowse = false
                userScrollToken += 1L
            }
        }
    }

    // Request rotary crown focus whenever the lyrics page becomes visible.
    LaunchedEffect(isVisible, contentKey) {
        if (isVisible) {
            runCatching { crownFocus.requestFocus() }
        } else {
            // Only clear manual browsing after genuinely leaving the lyrics page.
            delay(400L)
            browsing = false
            returningFromBrowse = false
        }
    }

    // External seeks (e.g. from Now Playing / phone / tap-to-seek) smoothly return to the new line.
    LaunchedEffect(playback.seekRevision) {
        if (playback.seekRevision > 0L && isTimed) {
            browsing = false
            returningFromBrowse = false
            clock.longValue = latestProvider?.invoke() ?: playback.positionMs
        }
    }

    // Drag gesture via LazyListState interactionSource.
    LaunchedEffect(isDragged) {
        if (isDragged) enterUserBrowse()
    }

    // Catch any non-programmatic scroll (touch fling, rotary, accessibility) reliably.
    LaunchedEffect(contentKey, isTimed) {
        if (!isTimed) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }.collect { inProgress ->
            if (inProgress && !scrollGuard.active) {
                enterUserBrowse()
            }
        }
    }

    // Only auto-return from manual browsing when actively playing and user has completely stopped interacting.
    // When paused, NEVER snap back so the user can freely read and select any line.
    val isUserInteracting = pointerTouching || isDragged || listState.isScrollInProgress
    val canAutoReturn = shouldAutoReturnFromBrowse(
        browsing = browsing,
        isPlaying = advancing,
        isUserScrolling = isUserInteracting,
    )
    LaunchedEffect(contentKey, canAutoReturn, userScrollToken) {
        if (!canAutoReturn) return@LaunchedEffect
        delay(LYRIC_BROWSE_IDLE_RETURN_MS)
        returningFromBrowse = true
        browsing = false
    }

    val viewportHeight by remember(listState) {
        derivedStateOf { listState.layoutInfo.viewportSize.height }
    }

    // Continuous frame-driven critically-damped physics centering engine.
    // Deliberately NOT keyed on activeLineIndex so rapid line changes preserve scroll velocity
    // and never stutter, brake, or jump abruptly.
    LaunchedEffect(contentKey, isTimed, isVisible, browsing, lyricsState.isLoading, viewportHeight) {
        if (!isTimed || !isVisible || browsing || lyricsState.isLoading || viewportHeight == 0 || lines.isEmpty()) {
            return@LaunchedEffect
        }
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it == lines.size }

        // Initial instant placement on first frame of a song so we don't sweep from index 0.
        if (!hasInitialCentered) {
            val initialTarget = latestActiveLine.coerceIn(0, lines.lastIndex)
            scrollGuard.active = true
            try {
                listState.scrollToItem(initialTarget)
                withFrameNanos { }
                val layout = listState.layoutInfo
                val row = layout.visibleItemsInfo.firstOrNull { it.index == initialTarget }
                if (row != null) {
                    val delta = lyricLazyCenterDelta(
                        row.offset,
                        row.size,
                        layout.viewportStartOffset,
                        layout.viewportEndOffset,
                    )
                    if (abs(delta) > 1f) {
                        listState.scroll(MutatePriority.Default) { scrollBy(delta) }
                    }
                }
                hasInitialCentered = true
            } catch (cancel: CancellationException) {
                if (currentCoroutineContext().isActive) {
                    enterUserBrowse()
                } else {
                    throw cancel
                }
            } finally {
                scrollGuard.active = false
            }
            if (browsing) return@LaunchedEffect
        }

        // Track active line changes continuously with critically damped spring physics.
        snapshotFlow { latestActiveLine }
            .distinctUntilChanged()
            .collect { requestedTarget ->
                if (browsing || requestedTarget !in lines.indices) return@collect
                val isReturning = returningFromBrowse
                val omega = if (isReturning) LYRIC_TRACK_OMEGA_RETURN else LYRIC_TRACK_OMEGA_NORMAL
                scrollGuard.active = true
                try {
                    var velocity = 0f
                    var lastNanos = 0L
                    var settled = false
                    while (!settled && !browsing && currentCoroutineContext().isActive) {
                        val liveTarget = latestActiveLine
                        if (liveTarget !in lines.indices) break
                        val preLayout = listState.layoutInfo
                        val preRow = preLayout.visibleItemsInfo.firstOrNull { it.index == liveTarget }
                        if (preRow == null) {
                            val firstIdx = listState.firstVisibleItemIndex
                            val indexGap = liveTarget - firstIdx
                            if (abs(indexGap) > 10) {
                                // Long jump (e.g. returning from far away): position 4 lines before target,
                                // then glide smoothly through the final lines into center.
                                val approachIdx = (liveTarget - 4 * indexGap.sign).coerceIn(0, lines.lastIndex)
                                listState.scrollToItem(approachIdx)
                                velocity = 0f
                                lastNanos = 0L
                            }
                        } else {
                            val initialDelta = lyricLazyCenterDelta(
                                preRow.offset,
                                preRow.size,
                                preLayout.viewportStartOffset,
                                preLayout.viewportEndOffset,
                            )
                            if (abs(initialDelta) <= 1.2f) {
                                settled = true
                                break
                            }
                        }

                        listState.scroll(MutatePriority.Default) {
                            while (!browsing && currentCoroutineContext().isActive) {
                                val frameNanos = withFrameNanos { it }
                                val dt = if (lastNanos == 0L) {
                                    0.016f
                                } else {
                                    ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
                                }
                                lastNanos = frameNanos

                                val target = latestActiveLine
                                if (target !in lines.indices) {
                                    settled = true
                                    break
                                }
                                val layout = listState.layoutInfo
                                val row = layout.visibleItemsInfo.firstOrNull { it.index == target }
                                if (row == null) {
                                    val firstIdx = listState.firstVisibleItemIndex
                                    val dir = if (target > firstIdx) 1f else -1f
                                    val cruiseSpeed = (layout.viewportSize.height * 2.1f).coerceAtLeast(360f)
                                    velocity = velocity + (dir * cruiseSpeed - velocity) * (1f - kotlin.math.exp((-8f * dt).toDouble()).toFloat())
                                    val step = velocity * dt
                                    val consumed = scrollBy(step)
                                    if (abs(consumed) < 0.05f && abs(step) > 0.5f) {
                                        settled = true
                                        break
                                    }
                                    continue
                                }

                                val delta = lyricLazyCenterDelta(
                                    itemOffset = row.offset,
                                    itemSize = row.size,
                                    viewportStartOffset = layout.viewportStartOffset,
                                    viewportEndOffset = layout.viewportEndOffset,
                                )
                                if (abs(delta) <= 0.75f && abs(velocity) < 14f) {
                                    if (abs(delta) > 0.1f) scrollBy(delta)
                                    settled = true
                                    break
                                }

                                val springStep = lyricSpringTrackStep(
                                    deltaPx = delta,
                                    velocityPxPerSec = velocity,
                                    dtSec = dt,
                                    omega = omega,
                                )
                                velocity = springStep.nextVelocityPxPerSec
                                val consumed = scrollBy(springStep.stepPx)
                                // Hit top/bottom overscroll boundary.
                                if (abs(consumed) < 0.05f && abs(springStep.stepPx) > 0.5f) {
                                    settled = true
                                    break
                                }
                            }
                        }
                    }
                    if (isReturning && !browsing) {
                        returningFromBrowse = false
                    }
                } catch (cancel: CancellationException) {
                    if (currentCoroutineContext().isActive) {
                        // MutatorMutex preempted our Default-priority scroll because user touched or turned crown.
                        enterUserBrowse()
                    } else {
                        throw cancel
                    }
                } finally {
                    scrollGuard.active = false
                }
            }
    }

    // Keep the watch clock visible while auto-following lyrics; allow scroll-away only while browsing.
    val allowClockScrollAway by rememberUpdatedState(!isTimed || browsing)
    val scrollInfo = remember(listState) {
        val listInfo = ScrollInfoProvider(listState)
        object : ScrollInfoProvider by listInfo {
            override val isScrollAwayValid: Boolean
                get() = allowClockScrollAway && listInfo.isScrollAwayValid
        }
    }

    ScreenScaffold(
        modifier = Modifier
            .testTag("wear-lyrics-page")
            .onRotaryScrollEvent { event ->
                val px = event.verticalScrollPixels
                if (px != 0f) {
                    enterUserBrowse()
                    rotaryScope.launch {
                        listState.scroll(MutatePriority.UserInput) { scrollBy(px) }
                    }
                    true
                } else {
                    false
                }
            }
            .focusRequester(crownFocus)
            .focusable(),
        scrollInfoProvider = scrollInfo,
        scrollIndicator = { CaptureAwareScrollIndicator(listState) },
    ) { padding ->
        val edgeSpace = with(LocalDensity.current) { (viewportHeight / 2f).toDp() - 16.dp }.coerceAtLeast(36.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Passive touch detector on Initial pass: detects vertical drags immediately without
                // ever consuming events from LazyColumn, HorizontalPager, or tap-to-seek.
                .pointerInput(contentKey, isTimed) {
                    if (!isTimed) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pointerTouching = true
                        val startPos = down.position
                        var notifiedDrag = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val anyPressed = event.changes.any { it.pressed }
                                if (!anyPressed) break
                                if (!notifiedDrag) {
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                                    val dy = abs(change.position.y - startPos.y)
                                    val dx = abs(change.position.x - startPos.x)
                                    if (dy > 6f && dy >= dx * 0.8f) {
                                        notifiedDrag = true
                                        enterUserBrowse()
                                    }
                                }
                            }
                        } finally {
                            pointerTouching = false
                        }
                    }
                }
                // Smooth vertical edge fade-in / fade-out mask over the fluid backdrop.
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.05f to Color.Transparent,
                            0.19f to Color.Black,
                            0.81f to Color.Black,
                            0.95f to Color.Transparent,
                            1.00f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            LazyColumn(
                state = listState,
                contentPadding = if (isTimed && viewportHeight > 0) {
                    PaddingValues(
                        top = maxOf(padding.calculateTopPadding(), edgeSpace),
                        bottom = maxOf(padding.calculateBottomPadding(), edgeSpace),
                    )
                } else {
                    padding
                },
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    lyricsState.isLoading -> {
                        item(key = "lyrics_loading") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text(
                                    text = stringResource(R.string.lyrics_loading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    lines.isEmpty() -> {
                        item(key = "lyrics_empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.lyrics_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                if (onOpenLyricSource != null) {
                                    FilledTonalButton(
                                        onClick = onOpenLyricSource,
                                        modifier = Modifier.fillMaxWidth(),
                                        icon = { Icon(Icons.Rounded.Lyrics, contentDescription = null) },
                                        label = { Text(stringResource(R.string.lyric_source_title), maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        itemsIndexed(lines, key = { idx, line -> "${line.timeMs}_$idx" }) { index, line ->
                            val isActive = index == activeLineIndex
                            val nextLineTimeMs = lines.getOrNull(index + 1)?.timeMs?.takeIf { it != Long.MAX_VALUE }
                            val targetAlpha = lyricLineTargetAlpha(index, activeLineIndex, isTimed, browsing)
                            val targetScale = lyricLineTargetScale(index, activeLineIndex, isTimed, browsing)
                            val animatedAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = spring(dampingRatio = 0.94f, stiffness = 180f),
                                label = "lyricLineAlpha",
                            )
                            val animatedScale by animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = spring(dampingRatio = 0.90f, stiffness = 180f),
                                label = "lyricLineScale",
                            )
                            WearLyricLineItem(
                                line = line,
                                nextLineTimeMs = nextLineTimeMs,
                                isTimed = isTimed,
                                isActive = isActive,
                                isSung = LyricHighlightTiming.isSungLine(index, activeLineIndex, settings.wordHighlight),
                                clock = clock,
                                settings = settings,
                                onTap = if (isTimed && settings.tapToSeek && onPlaybackAction != null) {
                                    {
                                        val targetMs = line.timeMs.coerceAtLeast(0L)
                                        browsing = false
                                        returningFromBrowse = false
                                        clock.longValue = targetMs
                                        onPlaybackAction(WearPlaybackAction.SeekTo(targetMs))
                                    }
                                } else null,
                                modifier = Modifier.graphicsLayer {
                                    alpha = animatedAlpha
                                    scaleX = animatedScale
                                    scaleY = animatedScale
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WearLyricLineItem(
    line: LyricLine,
    nextLineTimeMs: Long?,
    isTimed: Boolean,
    isActive: Boolean,
    isSung: Boolean,
    clock: LongState,
    settings: WearLyricsSettings,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    val highlighted = isActive || isSung
    val mainSp = if (line.isBackgroundVocal) (settings.fontSize.mainSp - 2.5f).coerceAtLeast(10.5f) else settings.fontSize.mainSp
    val effectiveActiveColor = if (line.isBackgroundVocal) activeColor.copy(alpha = 0.84f) else activeColor
    val effectiveInactiveColor = if (line.isBackgroundVocal) inactiveColor.copy(alpha = 0.64f) else inactiveColor
    val targetTextColor = if (highlighted) effectiveActiveColor else effectiveInactiveColor
    val animatedTextColor by animateColorAsState(
        targetValue = targetTextColor,
        animationSpec = tween(durationMillis = 320),
        label = "lyricMainColor",
    )
    val targetSubColor = if (highlighted) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
    }
    val animatedSubColor by animateColorAsState(
        targetValue = targetSubColor,
        animationSpec = tween(durationMillis = 320),
        label = "lyricSubColor",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tapScale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(90), label = "lyricTapScale")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .scale(tapScale)
            .then(
                if (onTap != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onTap,
                    )
                } else Modifier,
            )
            .padding(horizontal = 22.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // Keep FontWeight and lineHeight identical between active (word-by-word) and inactive states
        // so activating/deactivating a line NEVER triggers text reflow or vertical layout jitter.
        if (isActive && isTimed && settings.wordHighlight && !line.isBackgroundVocal) {
            WearWordLyricLine(
                line = line,
                nextLineTimeMs = nextLineTimeMs,
                clock = clock,
                fontSize = settings.fontSize,
                dimColor = effectiveInactiveColor,
                activeColor = effectiveActiveColor,
                style = settings.highlightStyle,
            )
        } else {
            Text(
                text = line.text,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = mainSp.sp,
                lineHeight = (mainSp + 5f).sp,
                fontWeight = FontWeight.Bold,
                color = animatedTextColor,
                textAlign = TextAlign.Center,
            )
        }

        if (settings.showTranslation && !line.translation.isNullOrBlank()) {
            Text(
                text = line.translation!!,
                fontSize = settings.fontSize.subSp.sp,
                lineHeight = (settings.fontSize.subSp + 3f).sp,
                fontWeight = FontWeight.Medium,
                color = animatedSubColor,
                textAlign = TextAlign.Center,
            )
        }

        if (settings.showRomaji && !line.romaji.isNullOrBlank()) {
            Text(
                text = line.romaji!!,
                fontSize = settings.fontSize.subSp.sp,
                lineHeight = (settings.fontSize.subSp + 3f).sp,
                fontWeight = FontWeight.Normal,
                color = animatedSubColor.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun WearLyricsSettingsScreen(
    settings: WearLyricsSettings,
    onUpdateSettings: ((WearLyricsSettings) -> WearLyricsSettings) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-lyrics-settings"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.lyrics_settings_title)) }
            }
            item {
                SwitchButton(
                    checked = settings.wordHighlight,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wordHighlight = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_word_highlight), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (settings.wordHighlight) {
                transformingItemsIndexed(
                    listOf(LyricWordHighlightStyles.FADE, LyricWordHighlightStyles.SWEEP),
                    key = { _, style -> "word_$style" },
                ) { _, style ->
                    val label = if (style == LyricWordHighlightStyles.SWEEP) R.string.lyrics_sweep else R.string.lyrics_fade
                    RadioButton(
                        selected = settings.highlightStyle == style,
                        onSelect = { onUpdateSettings { it.copy(highlightStyle = style) } },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            item {
                SwitchButton(
                    checked = settings.showTranslation,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showTranslation = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_translation), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = settings.showRomaji,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showRomaji = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_romaji), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = settings.tapToSeek,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(tapToSeek = v) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.lyrics_tap_seek), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.lyrics_font_size)) }
            }
            transformingItemsIndexed(WearLyricFontSize.entries, key = { _, f -> f.name }) { _, option ->
                val labelRes = when (option) {
                    WearLyricFontSize.Small -> R.string.font_small
                    WearLyricFontSize.Medium -> R.string.font_medium
                    WearLyricFontSize.Large -> R.string.font_large
                }
                RadioButton(
                    selected = settings.fontSize == option,
                    onSelect = { onUpdateSettings { it.copy(fontSize = option) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(labelRes), maxLines = 1) },
                )
            }
        }
    }
}
