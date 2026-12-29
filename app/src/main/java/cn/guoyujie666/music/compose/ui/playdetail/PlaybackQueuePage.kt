package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SheetValue
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import cn.guoyujie666.music.compose.ui.theme.LocalAppUiScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.player.PlaybackQueueEntry
import cn.guoyujie666.music.compose.ui.home.tabs.LibrarySongRow
import cn.guoyujie666.music.compose.ui.common.PlayerModalBottomSheet
import cn.guoyujie666.music.compose.core.player.PlaybackQueueSnapshot
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.launch

/** Open the modal from available vertical gestures without moving the player.
 * The cover can open it directly; lyrics retain native vertical scroll. */
@Composable
internal fun PlaybackQueuePager(
    allowPlayerSwipe: Boolean,
    showQueue: () -> Unit,
    modifier: Modifier = Modifier,
    player: @Composable () -> Unit,
) {
    val label = t("playback_queue_open")
    Box(
        modifier.testTag("playerQueuePager")
            .queueRevealSwipe(showQueue, enabled = allowPlayerSwipe)
            .semantics { customActions = listOf(CustomAccessibilityAction(label) { showQueue(); true }) },
    ) { player() }
}

/** A stable, direction-locked recognizer. In Main pass descendants get first
 * refusal; never steal cover/lyric paging, seek or normal scrolling. */
@Composable
internal fun Modifier.queueRevealSwipe(open: () -> Unit, enabled: Boolean = true): Modifier {
    val latestOpen = rememberUpdatedState(open)
    val latestEnabled = rememberUpdatedState(enabled)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            if (!latestEnabled.value) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            var vertical = false
            while (true) {
                val event = awaitPointerEvent(if (vertical) PointerEventPass.Initial else PointerEventPass.Main)
                if (event.changes.any { it.id != down.id && it.pressed }) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed) break
                val delta = change.position - down.position
                if (!vertical && (abs(delta.x) > slop || abs(delta.y) > slop)) {
                    // Once horizontal/downward, never reclassify the gesture.
                    if (abs(delta.x) >= abs(delta.y) || delta.y >= 0f) break
                    vertical = true
                }
                if (vertical) change.consume()
                if (!change.pressed) {
                    if (vertical && event.type == PointerEventType.Release && delta.y < -24.dp.toPx()) {
                        latestOpen.value()
                    }
                    break
                }
            }
        }
    }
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

private data class QueueDrag(
    val key: Long,
    val y: Float,
    val rowHeight: Int,
    val base: PlaybackQueueSnapshot,
    val moved: Boolean = false,
    val drop: QueueDrop? = null,
)
private data class QueueDrop(val toLater: Boolean, val beforeKey: Long?)

/** Built once for each immutable list replacement, not on pointer events. */
private class QueueGroupIndex(val entries: List<PlaybackQueueEntry>) {
    private val indices = entries.withIndex().associate { it.value.key to it.index }

    fun indexOf(key: Long): Int = indices[key] ?: -1
    fun contains(key: Any?): Boolean = key is Long && indices.containsKey(key)
    fun entry(key: Long): PlaybackQueueEntry? = entries.getOrNull(indexOf(key))
    fun firstAtOrAfter(index: Int, excluding: Long): Long? =
        entries.getOrNull(index)?.let { if (it.key == excluding) entries.getOrNull(index + 1)?.key else it.key }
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
    val placeholder = visible.firstOrNull { it.key == drag.key }
    if (drag.drop != null && placeholder != null && y in placeholder.offset.toFloat()..(placeholder.offset + placeholder.size).toFloat()) {
        return drag.drop
    }
    val regularHeader = visible.firstOrNull { it.key == "regular-label" }
    val closest = visible.filterNot { it.key == drag.key }.minByOrNull { abs(it.offset + it.size / 2f - y) }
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
internal fun PlaybackQueueSheet(
    snapshot: PlaybackQueueSnapshot,
    onDismiss: () -> Unit,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    onMove: (Long, Boolean, Long?) -> Boolean = { _, _, _ -> false },
    sorting: Boolean = false,
    onSortingChange: (Boolean) -> Unit = {},
    rowSettings: AppSetting = AppSetting(),
) {
    val editing = rememberUpdatedState(sorting)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = {
        it != SheetValue.Hidden || !editing.value
    })
    PlayerModalBottomSheet(
        onDismiss = { if (sorting) onSortingChange(false) else onDismiss() },
        sheetState = sheetState,
        gesturesEnabled = !sorting,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !sorting),
        modifier = Modifier.testTag("playbackQueueSheet"),
        handleTag = "playbackQueueSheetHandle",
    ) {
        // The sheet lives in its own Android ComponentDialog. Register on its
        // view-tree dispatcher, rather than the activity/navigation dispatcher.
        val dialogOwner = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()
        if (dialogOwner != null) {
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides dialogOwner) {
                BackHandler(enabled = sorting) { onSortingChange(false) }
            }
        }
        PlaybackQueuePage(
            snapshot = snapshot,
            onPlay = onPlay,
            onRemove = onRemove,
            onMove = onMove,
            sorting = sorting,
            onSortingChange = onSortingChange,
            rowSettings = rowSettings,
            modifier = Modifier.height((LocalConfiguration.current.screenHeightDp * .72f * 100f / LocalAppUiScale.current).dp),
        )
    }
}

/** A visual, reversible working order. Player state changes only on release. */
private fun previewOrder(base: PlaybackQueueSnapshot, drag: QueueDrag?, drop: QueueDrop?): PlaybackQueueSnapshot {
    if (drag == null || drop == null) return base
    val source = (base.later + base.regular).firstOrNull { it.key == drag.key } ?: return base
    val later = base.later.filterNot { it.key == drag.key }.toMutableList()
    val regular = base.regular.filterNot { it.key == drag.key }.toMutableList()
    val destination = if (drop.toLater) later else regular
    val at = drop.beforeKey?.let { key -> destination.indexOfFirst { it.key == key } } ?: destination.size
    if (at < 0) return base
    destination.add(at, source)
    return base.copy(later = later, regular = regular)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlaybackQueuePage(
    snapshot: PlaybackQueueSnapshot,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    onMove: (Long, Boolean, Long?) -> Boolean,
    sorting: Boolean,
    onSortingChange: (Boolean) -> Unit,
    rowSettings: AppSetting,
    modifier: Modifier = Modifier,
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
    val latestSnapshot = rememberUpdatedState(snapshot)
    // Any external queue change cancels this preview, including a track advance.
    val activeDrag = drag?.takeIf { sorting && it.base == snapshot && index.canMove(it.key) }
    val drop = activeDrag?.drop
    val dragKey = activeDrag?.key
    val visual = remember(snapshot, dragKey, drop) { previewOrder(snapshot, activeDrag, drop) }
    val visualLater = remember(visual.later) { QueueGroupIndex(visual.later) }
    val visualRegular = remember(visual.regular) { QueueGroupIndex(visual.regular) }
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
            drag = QueueDrag(key, start.position.y, row.size, latestSnapshot.value)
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
                    if (active.base != latestSnapshot.value || !latest.value.canMove(active.key)) break
                    val moving = active.moved || abs(change.position.y - start.position.y) >= touchSlop
                    val updated = active.copy(y = change.position.y, moved = moving)
                    val candidate = if (moving && (updated.y != active.y || !active.moved)) {
                        resolveQueueDrop(latest.value, updated, state.layoutInfo)
                    } else active.drop
                    drag = updated.copy(drop = candidate)
                    change.consume()
                    if (!change.pressed) {
                        if (updated.moved && event.type == PointerEventType.Release) {
                            candidate?.let { destination ->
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
            if (item.base != latestSnapshot.value || !latest.value.canMove(item.key)) break
            if (delta != 0f && state.scrollBy(delta) != 0f) {
                // Re-evaluate only after actual movement; never churn the queue
                // every frame while the finger is stationary.
                drag?.takeIf { it.base == latestSnapshot.value }?.let { currentDrag ->
                    drag = currentDrag.copy(drop = resolveQueueDrop(latest.value, currentDrag, state.layoutInfo))
                }
            }
        }
    }
    Column(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 12.dp)
                .testTag("playbackQueueHeader"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                t(if (sorting) "playback_queue_sorting" else "playback_queue"),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (sorting) TextButton(onClick = { onSortingChange(false) }) { Text(t("done")) }
        }
        // Keep the pointer owner above the lazy rows so rearranging or scrolling
        // them can't cancel the gesture. The held row becomes a transparent
        // placeholder at its live destination; stable-key siblings move aside.
        Box(Modifier.weight(1f).fillMaxWidth().then(reorderGesture)) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().testTag("playbackQueueList"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                if (detachedCurrent != null) {
                    item(key = "now-label") { QueueHeading(t("playback_queue_now")) }
                    item(key = detachedCurrent.key) {
                        QueueRow(detachedCurrent, true, 0, 1, rowSettings, onPlay, onRemove)
                    }
                }
                // Keep the origin heading during transfer, allowing a drag
                // to reverse into the priority section. It disappears on drop.
                if (visual.later.isNotEmpty() || (activeDrag != null && snapshot.later.isNotEmpty())) {
                    item(key = "later-label") { QueueHeading(t("play_later")) }
                    items(visual.later, key = { it.key }, contentType = { "song" }) { entry ->
                        val placement = if (dragKey == entry.key) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                        QueueGroupRow(entry, visualLater, true, current?.key, activeDrag, sorting,
                            { onSortingChange(true) }, onPlay, onRemove, onMove, rowSettings, placement)
                    }
                }
                item(key = "regular-label") {
                    QueueHeading(t("playback_queue_regular"), if (dragKey == null) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                }
                items(visual.regular, key = { it.key }, contentType = { "song" }) { entry ->
                    val placement = if (dragKey == entry.key) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                    QueueGroupRow(entry, visualRegular, false, current?.key, activeDrag, sorting,
                        { onSortingChange(true) }, onPlay, onRemove, onMove, rowSettings, placement)
                }
                if (visual.regular.isEmpty() && visual.later.isEmpty() && detachedCurrent == null) {
                    item(key = "empty-state") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(t("playback_queue_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            val held = activeDrag?.let { index.entry(it.key) }
            if (activeDrag != null && held != null) {
                val position = (activeDrag.y - activeDrag.rowHeight / 2f).roundToInt()
                    .coerceIn(0, (state.layoutInfo.viewportSize.height - activeDrag.rowHeight).coerceAtLeast(0))
                val group = if (visualLater.contains(held.key)) visualLater else visualRegular
                LibrarySongRow(
                    song = held.song, index = group.indexOf(held.key), segmentIndex = 0, segmentCount = 1,
                    showAlbum = rowSettings.listIsShowAlbumName,
                    showSource = rowSettings.listIsShowSource,
                    showDuration = rowSettings.listIsShowInterval,
                    current = false, onClick = null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).offset { IntOffset(0, position) }
                        .zIndex(1f).alpha(.94f).clearAndSetSemantics { testTag = "queueDragPreview" },
                    dragHandle = {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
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
    sorting: Boolean,
    onEnterSorting: () -> Unit,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    onMove: (Long, Boolean, Long?) -> Boolean,
    rowSettings: AppSetting,
    modifier: Modifier = Modifier,
) {
    val index = group.indexOf(entry.key)
    val upLabel = t("playback_queue_move_up")
    val downLabel = t("playback_queue_move_down")
    val regularLabel = t("playback_queue_move_regular")
    QueueRow(
        entry, currentKey == entry.key, index, group.entries.size, rowSettings, onPlay, onRemove,
        modifier = modifier,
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
            if (toLater) add(CustomAccessibilityAction(regularLabel) { onMove(entry.key, false, null) })
        },
    )
}

@Composable
private fun QueueHeading(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QueueRow(
    entry: PlaybackQueueEntry,
    current: Boolean,
    index: Int,
    count: Int,
    rowSettings: AppSetting,
    onPlay: (Long) -> Boolean,
    onRemove: (Long) -> Boolean,
    modifier: Modifier = Modifier,
    dragging: Boolean = false,
    dragActive: Boolean = false,
    sorting: Boolean = false,
    onEnterSorting: (() -> Unit)? = null,
    moves: List<CustomAccessibilityAction> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    val removeLabel = t("playback_queue_remove")
    val sortLabel = t("playback_queue_sorting")
    val remove = rememberUpdatedState(onRemove)
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeToDismissBoxState()
    val rowShape = ListItemDefaults.segmentedShapes(index, count).shape
    SwipeToDismissBox(
        state = dismiss,
        modifier = modifier.fillMaxWidth().clip(rowShape).alpha(if (dragging) 0f else 1f).testTag("queueRow:${entry.key}"),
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
        LibrarySongRow(
            song = entry.song, index = index, segmentIndex = index, segmentCount = count,
            showAlbum = rowSettings.listIsShowAlbumName,
            showSource = rowSettings.listIsShowSource,
            showDuration = rowSettings.listIsShowInterval,
            current = current,
            onClick = if (current || sorting || dragActive) null else ({ onPlay(entry.key) }),
            modifier = Modifier.then(
                if (current) Modifier else Modifier.semantics(mergeDescendants = sorting) {
                    customActions = if (dragActive) emptyList() else if (sorting) moves
                        else listOf(CustomAccessibilityAction(removeLabel) { remove.value(entry.key) }) +
                            listOfNotNull(onEnterSorting?.let { enter -> CustomAccessibilityAction(sortLabel) { enter(); true } })
                }
            ),
            dragHandle = if (sorting && !current) ({
                Box(Modifier.size(44.dp).testTag("queueDragHandle:${entry.key}"), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.DragHandle, t("playback_queue_drag_handle"), tint = scheme.onSurfaceVariant)
                }
            }) else null,
        )
    }
}
