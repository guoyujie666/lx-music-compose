package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import cn.guoyujie666.music.compose.core.player.PlaybackQueueEntry
import cn.guoyujie666.music.compose.core.player.PlaybackQueueSnapshot
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.launch

/**
 * The player and queue share one vertical page stack and one navigation owner.
 * Lyrics need their own vertical scrolling, so in lyrics mode the header and
 * explicit reveal handle are the swipe targets instead of the lyric viewport.
 */
@Composable
internal fun PlaybackQueuePager(
    pager: PagerState,
    allowPlayerSwipe: Boolean,
    showQueue: () -> Unit,
    hideQueue: () -> Unit,
    modifier: Modifier = Modifier,
    onBackActionChange: ((() -> Unit)?) -> Unit = {},
    queueCanSwipe: Boolean = true,
    queue: @Composable () -> Unit,
    player: @Composable () -> Unit,
) {
    val showingQueue = pager.settledPage == 1
    val queueEngaged = pager.currentPage == 1 || pager.targetPage == 1 || showingQueue
    val currentBackAction = rememberUpdatedState(onBackActionChange)
    SideEffect { currentBackAction.value(if (queueEngaged) hideQueue else null) }
    DisposableEffect(Unit) { onDispose { currentBackAction.value(null) } }
    val label = t(if (showingQueue && !queueCanSwipe) "done" else if (showingQueue) "playback_queue_close" else "playback_queue_open")
    VerticalPager(
        state = pager,
        // Keep the player composed while advancing to the queue and vice versa.
        beyondViewportPageCount = 1,
        userScrollEnabled = if (queueEngaged) queueCanSwipe else allowPlayerSwipe,
        modifier = modifier.testTag("playerQueuePager").semantics {
            customActions = listOf(CustomAccessibilityAction(label) {
                if (showingQueue) hideQueue() else showQueue()
                true
            })
        },
    ) { page ->
        if (page == 0) player() else queue()
    }
}

/** Dedicated non-scrolling gesture surface for the lyrics page. */
internal fun Modifier.queueRevealSwipe(open: () -> Unit): Modifier = pointerInput(open) {
    var vertical = 0f
    detectVerticalDragGestures(
        onDragStart = { vertical = 0f },
        onVerticalDrag = { change, amount -> change.consume(); vertical += amount },
        onDragEnd = { if (vertical < -24.dp.toPx()) open() },
        onDragCancel = { vertical = 0f },
    )
}

@Composable
internal fun QueueRevealHandle(open: () -> Unit) {
    val label = t("playback_queue_open")
    Box(
        Modifier.width(96.dp).height(28.dp)
            .clip(RoundedCornerShape(20.dp))
            .queueRevealSwipe(open)
            .clickable(role = Role.Button, onClickLabel = label, onClick = open)
            .testTag("playerQueueHandle"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.KeyboardArrowUp, label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class QueueDrag(val key: Long, val y: Float, val rowHeight: Int, val moved: Boolean = false)
private data class QueueDrop(val toLater: Boolean, val beforeKey: Long?)

/** Built once for each immutable list replacement, not on pointer events. */
private class QueueGroupIndex(val entries: List<PlaybackQueueEntry>) {
    private val indices = entries.withIndex().associate { it.value.key to it.index }

    fun indexOf(key: Long): Int = indices[key] ?: -1
    fun contains(key: Any?): Boolean = key is Long && indices.containsKey(key)
    fun entry(key: Long): PlaybackQueueEntry? = entries.getOrNull(indexOf(key))
    fun firstAtOrAfter(index: Int, excluding: Long): Long? =
        entries.getOrNull(index)?.let { if (it.key == excluding) entries.getOrNull(index + 1)?.key else it.key }
    fun lastExcept(excluding: Long?): Long? =
        entries.lastOrNull()?.let { if (it.key == excluding) entries.getOrNull(entries.lastIndex - 1)?.key else it.key }
}

private class QueueIndex(val later: QueueGroupIndex, val regular: QueueGroupIndex, val currentKey: Long?) {
    fun contains(key: Long) = later.contains(key) || regular.contains(key)
    fun canMove(key: Long) = currentKey != key && contains(key)
    fun entry(key: Long): PlaybackQueueEntry? = later.entry(key) ?: regular.entry(key)
}

/** Layout coordinates are local to the list; placement IDs, not song IDs or
 * mutable indices, are used through scroll, duplicate songs and track changes.
 * Each lookup is O(visible rows), regardless of total queue length. */
private fun resolveQueueDrop(index: QueueIndex, drag: QueueDrag, layout: LazyListLayoutInfo): QueueDrop? {
    if (!index.canMove(drag.key)) return null
    val fromLater = index.later.contains(drag.key)
    val y = drag.y + layout.viewportStartOffset
    val visible = layout.visibleItemsInfo
    val regularHeader = visible.firstOrNull { it.key == "regular-label" }
    val closest = visible.minByOrNull { abs(it.offset + it.size / 2f - y) }
    val toLater = fromLater && when {
        regularHeader != null -> y < regularHeader.offset
        closest == null -> true
        closest.key == "empty-state" -> false
        else -> !index.regular.contains(closest.key)
    }
    val target = if (toLater) index.later else index.regular
    var lastVisibleGroupIndex = -1
    for (row in visible) {
        val key = row.key as? Long ?: continue
        if (key == drag.key) continue
        val groupIndex = target.indexOf(key)
        if (groupIndex < 0) continue
        if (y < row.offset + row.size / 2f) return QueueDrop(toLater, key)
        lastVisibleGroupIndex = groupIndex
    }
    // There can be more rows below the last visible row. Resolve its actual
    // adjacent entry in the group without constructing a filtered copy.
    return QueueDrop(toLater, target.firstAtOrAfter(lastVisibleGroupIndex + 1, drag.key))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackQueuePage(
    snapshot: PlaybackQueueSnapshot,
    onBack: () -> Unit,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    onMove: (Long, Boolean, Long?) -> Boolean = { _, _, _ -> false },
    sorting: Boolean = false,
    onSortingChange: (Boolean) -> Unit = {},
) {
    val current = snapshot.current
    val laterIndex = remember(snapshot.later) { QueueGroupIndex(snapshot.later) }
    val regularIndex = remember(snapshot.regular) { QueueGroupIndex(snapshot.regular) }
    val index = remember(laterIndex, regularIndex, current?.key) { QueueIndex(laterIndex, regularIndex, current?.key) }
    val detachedCurrent = current?.takeUnless { index.contains(it.key) }
    val latest = rememberUpdatedState(index)
    val move = rememberUpdatedState(onMove)
    val setSorting = rememberUpdatedState(onSortingChange)
    val direction = LocalLayoutDirection.current
    val state = rememberLazyListState()
    var drag by remember { mutableStateOf<QueueDrag?>(null) }
    val activeDrag = drag
    val drop = activeDrag?.let { resolveQueueDrop(index, it, state.layoutInfo) }
    // Normal long press enters a persistent editor, but never starts a drag.
    // In the editor only the end handle of a non-current row begins a direct
    // drag; elsewhere the list retains ordinary scrolling rather than playing.
    val reorderGesture = Modifier.pointerInput(state, sorting, direction) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val start = if (sorting) down else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val layout = state.layoutInfo
            val listY = start.position.y + layout.viewportStartOffset
            val row = layout.visibleItemsInfo.firstOrNull { item ->
                item.key is Long && listY >= item.offset && listY < item.offset + item.size
            } ?: return@awaitEachGesture
            val key = row.key as Long
            val initial = latest.value
            if (!initial.canMove(key)) return@awaitEachGesture
            if (!sorting) {
                start.consume()
                setSorting.value(true)
                return@awaitEachGesture
            }
            // The row handle occupies its trailing slot (44dp), with 16dp
            // list insets and 16dp ListItem padding on both layout directions.
            val endDistance = if (direction == LayoutDirection.Ltr) size.width - start.position.x else start.position.x
            if (endDistance !in 16.dp.toPx()..82.dp.toPx()) return@awaitEachGesture
            drag = QueueDrag(key, start.position.y, row.size)
            start.consume()
            val touchSlop = viewConfiguration.touchSlop
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.id != start.id && it.pressed }) break
                    val change = event.changes.firstOrNull { it.id == start.id } ?: break
                    if (change.isConsumed) break
                    val active = drag ?: break
                    // A song can advance or disappear while holding the pointer.
                    if (!latest.value.canMove(active.key)) break
                    val updated = active.copy(y = change.position.y,
                        moved = active.moved || abs(change.position.y - start.position.y) >= touchSlop)
                    drag = updated
                    change.consume()
                    if (!change.pressed) {
                        if (updated.moved && event.type == PointerEventType.Release) {
                            resolveQueueDrop(latest.value, updated, state.layoutInfo)?.let { destination ->
                                move.value(key, destination.toLater, destination.beforeKey)
                            }
                        }
                        break
                    }
                }
            } finally {
                drag = null
            }
        }
    }
    val edge = with(LocalDensity.current) { 52.dp.toPx() }
    val speed = with(LocalDensity.current) { 14.dp.toPx() }
    LaunchedEffect(activeDrag != null, state, edge, speed) {
        if (activeDrag == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val item = drag ?: break
            if (!item.moved) continue
            val height = state.layoutInfo.viewportSize.height
            val delta = when {
                item.y < edge -> -speed * ((edge - item.y) / edge).coerceIn(0f, 1f)
                item.y > height - edge -> speed * ((item.y - (height - edge)) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (delta != 0f) state.scrollBy(delta)
        }
    }
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        ),
    ) {
        TopAppBar(
            title = { Text(t(if (sorting) "playback_queue_sorting" else "playback_queue")) },
            navigationIcon = { AppBarBackButton(onBack) },
            actions = {
                if (sorting) TextButton(onClick = { onSortingChange(false) }) { Text(t("done")) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        // Hold the pointer on a stable ancestor, not on the lazy list's
        // scrollable modifier chain. Taking ownership must survive recomposition,
        // and moving the source row outside the viewport must not cancel it.
        // The ancestor consumes drag changes in Initial; scrolling therefore
        // stays available elsewhere without replacing its pointer handler.
        Box(Modifier.weight(1f).fillMaxWidth().then(reorderGesture)) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().testTag("playbackQueueList"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (detachedCurrent != null) {
                    item(key = "now-label") { QueueHeading(t("playback_queue_now")) }
                    item(key = detachedCurrent.key) {
                        QueueRow(detachedCurrent, current = true, onPlay, onRemove)
                    }
                }
                if (snapshot.later.isNotEmpty()) {
                    item(key = "later-label") {
                        QueueHeading(t("play_later"), markAfter = drop != null && drop.toLater && drop.beforeKey == null &&
                            laterIndex.lastExcept(activeDrag?.key) == null)
                    }
                    items(snapshot.later, key = { it.key }) { entry ->
                        QueueGroupRow(entry, laterIndex, true, current?.key, activeDrag, drop, sorting, { onSortingChange(true) }, onPlay, onRemove, onMove)
                    }
                }
                item(key = "regular-label") {
                    QueueHeading(t("playback_queue_regular"), markAfter = drop != null && !drop.toLater && drop.beforeKey == null &&
                        regularIndex.lastExcept(activeDrag?.key) == null)
                }
                items(snapshot.regular, key = { it.key }) { entry ->
                    QueueGroupRow(entry, regularIndex, false, current?.key, activeDrag, drop, sorting, { onSortingChange(true) }, onPlay, onRemove, onMove)
                }
                if (snapshot.regular.isEmpty() && snapshot.later.isEmpty() && detachedCurrent == null) {
                    item(key = "empty-state") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(t("playback_queue_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            val held = activeDrag?.let { index.entry(it.key) }
            if (activeDrag != null && held != null && held.key != current?.key) {
                val position = (activeDrag.y - activeDrag.rowHeight / 2f).roundToInt()
                    .coerceIn(0, (state.layoutInfo.viewportSize.height - activeDrag.rowHeight).coerceAtLeast(0))
                ListItem(
                    headlineContent = { Text(held.song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(t("playback_queue_dragging")) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).offset { IntOffset(0, position) }
                        .zIndex(1f).clip(RoundedCornerShape(18.dp)).alpha(.94f)
                        .clearAndSetSemantics { testTag = "queueDragPreview" },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                )
            }
        }
    }
}

@Composable
private fun QueueGroupRow(
    entry: PlaybackQueueEntry,
    group: QueueGroupIndex,
    toLater: Boolean,
    currentKey: Long?,
    drag: QueueDrag?,
    drop: QueueDrop?,
    sorting: Boolean,
    onEnterSorting: () -> Unit,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    onMove: (Long, Boolean, Long?) -> Boolean,
) {
    val index = group.indexOf(entry.key)
    val upLabel = t("playback_queue_move_up")
    val downLabel = t("playback_queue_move_down")
    val regularLabel = t("playback_queue_move_regular")
    val markBefore = drop != null && drop.toLater == toLater && drop.beforeKey == entry.key
    val markAfter = drop != null && drop.toLater == toLater && drop.beforeKey == null &&
        group.lastExcept(drag?.key) == entry.key
    Box(Modifier.fillMaxWidth()) {
        QueueRow(
            entry, currentKey == entry.key, onPlay, onRemove,
            dragging = drag?.key == entry.key,
            dragActive = drag != null,
            sorting = sorting,
            onEnterSorting = onEnterSorting,
            moves = buildList {
                if (index > 0) add(CustomAccessibilityAction(upLabel) {
                    onMove(entry.key, toLater, group.entries[index - 1].key)
                })
                if (index in 0 until group.entries.lastIndex) add(CustomAccessibilityAction(downLabel) {
                    onMove(entry.key, toLater, group.entries.getOrNull(index + 2)?.key)
                })
                if (toLater) add(CustomAccessibilityAction(regularLabel) {
                    onMove(entry.key, false, null)
                })
            },
        )
        if (markBefore || markAfter) DropMarker(Modifier.align(if (markBefore) Alignment.TopCenter else Alignment.BottomCenter))
    }
}

@Composable
private fun DropMarker(modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
}

@Composable
private fun QueueHeading(label: String, markAfter: Boolean = false) {
    Box(Modifier.fillMaxWidth()) {
        Text(
            label,
            Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        if (markAfter) DropMarker(Modifier.align(Alignment.BottomCenter))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueRow(
    entry: PlaybackQueueEntry,
    current: Boolean,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    dragging: Boolean = false,
    dragActive: Boolean = false,
    sorting: Boolean = false,
    onEnterSorting: (() -> Unit)? = null,
    moves: List<CustomAccessibilityAction> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    val removeLabel = t("playback_queue_remove")
    val currentLabel = t("library_current_song")
    val sortLabel = t("playback_queue_sorting")
    val remove = rememberUpdatedState(onRemove)
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeToDismissBoxState()
    val rowShape = RoundedCornerShape(18.dp)
    SwipeToDismissBox(
        state = dismiss,
        modifier = Modifier.fillMaxWidth().clip(rowShape).alpha(if (dragging) .3f else 1f).testTag("queueRow:${entry.key}"),
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !current,
        gesturesEnabled = !current && !dragActive && !sorting,
        onDismiss = { direction ->
            if (direction == SwipeToDismissBoxValue.EndToStart) {
                // The player rejects stale keys and the running track. Reset if
                // playback advanced during this gesture; never delete the wrong row.
                if (!remove.value(entry.key)) scope.launch { dismiss.reset() }
            }
        },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(scheme.errorContainer).padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = scheme.onErrorContainer)
            }
        },
    ) {
        ListItem(
            headlineContent = { Text(entry.song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(entry.song.singer, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = if (current) ({
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(28.dp))
            }) else null,
            trailingContent = if (sorting && !current) ({
                Box(Modifier.size(44.dp).testTag("queueDragHandle:${entry.key}"), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.DragHandle, t("playback_queue_drag_handle"), tint = scheme.onSurfaceVariant)
                }
            }) else entry.song.interval?.let { duration ->
                { Text(duration, style = MaterialTheme.typography.labelSmall) }
            },
            modifier = Modifier.fillMaxWidth().then(
                if (current) Modifier.semantics { stateDescription = currentLabel }
                else Modifier.then(if (sorting) Modifier else Modifier.clickable(enabled = !dragActive) { onPlay(entry.key) })
                    .semantics(mergeDescendants = sorting) {
                        customActions = if (dragActive) emptyList() else if (sorting) moves
                            else listOf(CustomAccessibilityAction(removeLabel) { remove.value(entry.key) }) +
                                listOfNotNull(onEnterSorting?.let { enter -> CustomAccessibilityAction(sortLabel) { enter(); true } })
                    }
            ),
            colors = ListItemDefaults.colors(
                containerColor = if (current) scheme.primaryContainer else scheme.surfaceContainer,
                headlineColor = if (current) scheme.onPrimaryContainer else scheme.onSurface,
                supportingColor = if (current) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                leadingIconColor = if (current) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            ),
        )
    }
}
