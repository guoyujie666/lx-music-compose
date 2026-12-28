package cn.guoyujie666.music.compose.ui.playdetail

import android.os.SystemClock
import android.view.InputDevice
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.player.PlaybackQueueEntry
import cn.guoyujie666.music.compose.core.player.PlaybackQueueSnapshot
import cn.guoyujie666.music.compose.ui.i18n.Strings
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlaybackQueueUiTest {
    @get:Rule val ui = createComposeRule()

    private fun entry(key: Long, name: String, id: String = "id:$key") =
        PlaybackQueueEntry(key, MusicInfo.local(id, name, "Artist"))

    private val a = entry(1, "Current")
    private val b = entry(2, "Normal next", "duplicate")
    private val c = entry(3, "Other placement", "duplicate")
    private val later = entry(4, "Requested later")
    private val removed = mutableListOf<Long>()
    private val selected = mutableListOf<Long>()
    private val moved = mutableListOf<Triple<Long, Boolean, Long?>>()
    private val moveAttempts = mutableListOf<Long>()
    private lateinit var touchHost: View
    private var downTime = 0L
    private var previousEventTime = 0L

    // Dispatch framework events directly to the Compose root for a gesture
    // held across explicit animation frames. Keep one downTime and real
    // ACTION_DOWN/MOVE/UP (or CANCEL); do not simulate repeated short drags.
    private fun frameworkTouch(action: Int, position: Offset) {
        ui.runOnUiThread {
            val now = maxOf(SystemClock.uptimeMillis(), previousEventTime + 1)
            if (action == MotionEvent.ACTION_DOWN) downTime = now
            previousEventTime = now
            val event = MotionEvent.obtain(downTime, now, action, position.x, position.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { touchHost.dispatchTouchEvent(event) } finally { event.recycle() }
        }
    }

    private fun flushInputFrame() {
        ui.runOnIdle { }
        ui.mainClock.advanceTimeByFrame()
        ui.waitForIdle()
        ui.mainClock.advanceTimeByFrame()
        ui.waitForIdle()
    }

    // ModalBottomSheet owns a separate Dialog window. Exercise its real
    // AndroidX Back dispatcher rather than calling an app-level close callback.
    private fun sheetHost(): View = (ui.onNodeWithTag("playbackQueueList")
        .fetchSemanticsNode().root as ViewRootForTest).view

    private fun pressQueueBack() {
        val owner = requireNotNull(sheetHost().findViewTreeOnBackPressedDispatcherOwner()) {
            "The sheet must have its own AndroidX Back dispatcher"
        }
        ui.runOnUiThread { owner.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun mount(initial: PlaybackQueueSnapshot): androidx.compose.runtime.MutableState<PlaybackQueueSnapshot> {
        val state = mutableStateOf(initial)
        ui.setContent {
            MaterialTheme {
                val media = rememberPagerState { 2 }
                val scope = rememberCoroutineScope()
                var sorting by remember { mutableStateOf(false) }
                var queueVisible by remember { mutableStateOf(false) }
                val open = remember { { queueVisible = true } }
                val dismiss = remember { { queueVisible = false; sorting = false } }
                if (queueVisible) {
                    PlaybackQueueSheet(
                        snapshot = state.value,
                        onDismiss = dismiss,
                        onPlay = { key ->
                            selected += key
                            val found = (state.value.later + state.value.regular).firstOrNull { it.key == key }
                            if (found == null) false
                            else {
                                state.value = state.value.copy(current = found, later = state.value.later.filterNot { it.key == key })
                                true
                            }
                        },
                        onRemove = { key ->
                            if (key == state.value.current?.key) false
                            else {
                                removed += key
                                state.value = state.value.copy(
                                    later = state.value.later.filterNot { it.key == key },
                                    regular = state.value.regular.filterNot { it.key == key },
                                )
                                true
                            }
                        },
                        sorting = sorting,
                        onSortingChange = { sorting = it },
                        onMove = { key, toLater, beforeKey ->
                            moveAttempts += key
                            val old = state.value
                            val source = (old.regular + old.later).firstOrNull { it.key == key }
                            if (source == null || key == old.current?.key ||
                                (toLater && old.later.none { it.key == key })) false
                            else {
                                val laterItems = old.later.filterNot { it.key == key }.toMutableList()
                                val regularItems = old.regular.filterNot { it.key == key }.toMutableList()
                                val target = if (toLater) laterItems else regularItems
                                val index = beforeKey?.let { id -> target.indexOfFirst { it.key == id } } ?: target.size
                                if (index < 0) false
                                else {
                                    target.add(index, source)
                                    moved += Triple(key, toLater, beforeKey)
                                    state.value = old.copy(later = laterItems, regular = regularItems)
                                    true
                                }
                            }
                        },
                    )
                }
                PlaybackQueuePager(
                    allowPlayerSwipe = media.settledPage == 0 && !media.isScrollInProgress,
                    showQueue = open,
                    modifier = Modifier.size(300.dp, 460.dp),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            (if (media.currentPage == 1) Modifier.queueRevealSwipe(open) else Modifier)
                                .fillMaxWidth().height(52.dp).testTag("header"),
                            contentAlignment = Alignment.Center,
                        ) { Text("Player header") }
                        PlayerMediaSwitcher(
                            pager = media,
                            onPageSelected = { scope.launch { media.animateScrollToPage(it) } },
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("media"),
                        ) { page ->
                            if (page == 0) Box(Modifier.fillMaxSize().testTag("cover"), contentAlignment = Alignment.Center) {
                                Text("Album art")
                            } else LazyColumn(Modifier.fillMaxSize().testTag("lyrics")) {
                                items((0..39).toList()) { index ->
                                    Box(Modifier.fillMaxWidth().height(48.dp)) { Text("Lyric line $index") }
                                }
                            }
                        }
                        QueueRevealHandle(open)
                    }
                }
            }
        }
        return state
    }

    private fun showBySwipe() {
        ui.onNodeWithTag("cover").performTouchInput { swipeUp(durationMillis = 250) }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        ui.onNode(isDialog()).assertExists()
    }

    private fun row(key: Long) = ui.onNodeWithTag("queueRow:$key", useUnmergedTree = true)

    @Test fun coverSwipeShowsQueueAndBackReturnsToSamePlayer() {
        mount(PlaybackQueueSnapshot(regular = listOf(a, b, c), current = a))
        ui.onNodeWithText("Album art").assertIsDisplayed()
        showBySwipe()
        ui.onNodeWithText(Strings.get("play_later")).assertDoesNotExist()
        row(a.key).assertIsDisplayed()
        pressQueueBack()
        ui.onNodeWithText(Strings.get("playback_queue")).assertDoesNotExist()
        ui.onNodeWithText("Album art").assertIsDisplayed()
    }

    @Test fun laterSectionAboveRegularAndExactSwipeRemoval() {
        val state = mount(PlaybackQueueSnapshot(later = listOf(later), regular = listOf(a, b, c), current = a))
        showBySwipe()
        val laterHeader = ui.onNodeWithText(Strings.get("play_later")).fetchSemanticsNode().boundsInRoot.top
        val regularHeader = ui.onNodeWithText(Strings.get("playback_queue_regular")).fetchSemanticsNode().boundsInRoot.top
        assertTrue(laterHeader < regularHeader)
        row(later.key).performTouchInput { swipeLeft(durationMillis = 250) }
        ui.onNodeWithText(Strings.get("play_later")).assertDoesNotExist()
        ui.onNodeWithText("Normal next").assertIsDisplayed()
        row(b.key).performTouchInput { swipeLeft(durationMillis = 250) }
        ui.runOnIdle { assertEquals(listOf(later.key, b.key), removed) }
        row(b.key).assertDoesNotExist()
        row(c.key).assertIsDisplayed()
        row(a.key).performTouchInput { swipeLeft(durationMillis = 250) }
        ui.runOnIdle {
            assertEquals(listOf(a, c), state.value.regular)
            assertEquals(listOf(later.key, b.key), removed)
            assertTrue(moved.isEmpty())
        }
    }

    @Test fun detachedCurrentShownOnceAndQueueSelectionUpdatesProtection() {
        val state = mount(PlaybackQueueSnapshot(regular = listOf(a, b), current = later))
        showBySwipe()
        ui.onAllNodesWithText(later.song.name).assertCountEquals(1)
        ui.onNodeWithText(Strings.get("playback_queue_now")).assertIsDisplayed()
        ui.onNodeWithText(b.song.name).performClick()
        ui.runOnIdle {
            assertEquals(listOf(b.key), selected)
            assertEquals(b, state.value.current)
        }
        ui.onNodeWithText(Strings.get("playback_queue_now")).assertDoesNotExist()
        row(b.key).performTouchInput { swipeLeft(durationMillis = 250) }
        ui.runOnIdle { assertTrue(removed.isEmpty()) }

        val actions = ui.onNodeWithText(a.song.name).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val remove = actions.single { it.label == Strings.get("playback_queue_remove") }
        ui.runOnIdle { assertTrue(remove.action()) }
        row(a.key).assertDoesNotExist()
    }

    @Test fun lyricScrollDoesNotOpenQueueAndHeaderSwipeReturnsToLyrics() {
        mount(PlaybackQueueSnapshot(regular = listOf(a, b), current = a))
        ui.onNodeWithTag("media").performTouchInput { swipeLeft() }
        ui.onNodeWithText("Lyric line 0").assertIsDisplayed()
        ui.onNodeWithTag("lyrics").performTouchInput { swipeUp() }
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
        ui.onNodeWithTag("header").performTouchInput {
            swipe(start = Offset(center.x, height * .85f), end = Offset(center.x, height * .05f), durationMillis = 100)
        }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        pressQueueBack()
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
        ui.onNodeWithTag("lyrics").assertIsDisplayed()
    }

    @Test fun lyricsCanUseExplicitQueueHandle() {
        mount(PlaybackQueueSnapshot(regular = listOf(a, b), current = a))
        ui.onNodeWithTag("media").performTouchInput { swipeLeft() }
        ui.onNodeWithTag("lyrics").assertIsDisplayed()
        ui.onNodeWithTag("playerQueueHandle").performClick()
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        pressQueueBack()
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
        ui.onNodeWithTag("lyrics").assertIsDisplayed()
    }

    @Test fun queueListScrollDoesNotDismissAndDownSwipeFromHeaderReturns() {
        val many = (1L..30).map { entry(it, "Song $it") }
        mount(PlaybackQueueSnapshot(regular = many, current = many.first()))
        showBySwipe()
        ui.onNodeWithTag("playbackQueueList").performTouchInput { swipeUp() }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        ui.onNodeWithTag("playbackQueueList").performTouchInput { swipeDown() }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        // A downward drag from the sheet chrome, not the underlying player,
        // dismisses the real modal surface.
        val listHeight = ui.onNodeWithTag("playbackQueueList").fetchSemanticsNode().boundsInRoot.height
        ui.onNodeWithTag("playbackQueueHeader", useUnmergedTree = true).performTouchInput {
            swipe(start = center, end = Offset(center.x, center.y + listHeight * .90f), durationMillis = 300)
        }
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
        ui.onNodeWithText("Album art").assertIsDisplayed()
    }

    private fun enterSort(key: Long) {
        row(key).performTouchInput { longClick() }
        ui.onNodeWithText(Strings.get("playback_queue_sorting")).assertIsDisplayed()
        ui.onNodeWithText(Strings.get("done")).assertIsDisplayed()
        ui.runOnIdle { assertTrue(moved.isEmpty()); assertTrue(selected.isEmpty()) }
    }

    private fun handleDrag(fromKey: Long, toKey: Long, targetFraction: Float, cancelDrag: Boolean = false) {
        val list = ui.onNodeWithTag("playbackQueueList")
        val viewport = list.fetchSemanticsNode().boundsInRoot
        val from = ui.onNodeWithTag("queueDragHandle:$fromKey", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val to = row(toKey).fetchSemanticsNode().boundsInRoot
        val start = Offset(from.center.x - viewport.left, from.center.y - viewport.top)
        val end = Offset(to.center.x - viewport.left, to.top + to.height * targetFraction - viewport.top)
        list.performTouchInput {
            down(start)
            moveTo(start + Offset(0f, if (end.y > start.y) 12f else -12f))
            moveTo(end)
            advanceEventTime(80)
            if (cancelDrag) cancel() else up()
        }
    }

    private fun heldDrag(
        fromKey: Long,
        toKey: Long,
        targetFraction: Float,
        cancelDrag: Boolean = false,
        whileHeld: () -> Unit,
    ) {
        val start = ui.onNodeWithTag("queueDragHandle:$fromKey", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center
        val target = row(toKey).fetchSemanticsNode().boundsInRoot
        val end = Offset(target.center.x, target.top + target.height * targetFraction)
        touchHost = sheetHost()
        ui.mainClock.autoAdvance = false
        var holding = false
        try {
            frameworkTouch(MotionEvent.ACTION_DOWN, start)
            holding = true
            frameworkTouch(MotionEvent.ACTION_MOVE, start + Offset(0f, if (end.y > start.y) 12f else -12f))
            frameworkTouch(MotionEvent.ACTION_MOVE, end)
            flushInputFrame()
            // Verify actual layout displacement while the pointer is held.
            ui.mainClock.advanceTimeBy(360)
            ui.waitForIdle()
            ui.onNodeWithTag("queueDragPreview", useUnmergedTree = true).assertIsDisplayed()
            whileHeld()
            frameworkTouch(if (cancelDrag) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, end)
            holding = false
            flushInputFrame()
        } finally {
            if (holding) runCatching { frameworkTouch(MotionEvent.ACTION_CANCEL, end) }
            ui.mainClock.autoAdvance = true
        }
        ui.waitForIdle()
    }

    @Test fun heldCrossGroupDragVisiblyDisplacesRegularRowsBeforeCommit() {
        val state = mount(PlaybackQueueSnapshot(later = listOf(later), regular = listOf(a, b, c), current = a))
        showBySwipe()
        enterSort(b.key)
        val initialA = row(a.key).fetchSemanticsNode().boundsInRoot.top
        heldDrag(later.key, b.key, .2f) {
            val previewA = row(a.key).fetchSemanticsNode().boundsInRoot
            assertTrue("moving a pending song into regular must displace another row before release",
                previewA.top < initialA - previewA.height / 2f)
            ui.runOnIdle {
                assertEquals(listOf(later), state.value.later)
                assertEquals(listOf(a, b, c), state.value.regular)
                assertTrue(moveAttempts.isEmpty())
            }
        }
        ui.runOnIdle {
            assertEquals(listOf(a, later, b, c), state.value.regular)
            assertTrue(state.value.later.isEmpty())
            assertEquals(listOf(Triple(later.key, false, b.key)), moved)
        }
    }

    @Test fun heldRegularDragVisiblyReordersBeforeReleaseAndCancelRollsBackPreview() {
        val state = mount(PlaybackQueueSnapshot(regular = listOf(a, b, c), current = a))
        showBySwipe()
        enterSort(b.key)
        val initialB = row(b.key).fetchSemanticsNode().boundsInRoot
        fun assertProposedOrder() {
            val previewB = row(b.key).fetchSemanticsNode().boundsInRoot
            assertTrue("neighbor shifts down while finger remains pressed",
                previewB.top > initialB.top + initialB.height / 2f)
            ui.runOnIdle {
                assertEquals(listOf(a, b, c), state.value.regular)
                assertTrue(moveAttempts.isEmpty())
            }
        }
        heldDrag(c.key, b.key, .2f, cancelDrag = true, whileHeld = ::assertProposedOrder)
        val restoredB = row(b.key).fetchSemanticsNode().boundsInRoot
        assertEquals(initialB.top, restoredB.top, 2f)
        ui.onNodeWithTag("queueDragPreview", useUnmergedTree = true).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(a, b, c), state.value.regular); assertTrue(moveAttempts.isEmpty()) }
        heldDrag(c.key, b.key, .2f, whileHeld = ::assertProposedOrder)
        ui.runOnIdle {
            assertEquals(listOf(a, c, b), state.value.regular)
            assertEquals(listOf(Triple(c.key, false, b.key)), moved)
        }
    }

    @Test fun heldLaterItemCanDropBeforeRegularSong() {
        val state = mount(PlaybackQueueSnapshot(later = listOf(later), regular = listOf(a, b, c), current = a))
        showBySwipe()
        // Enter from a different row than the one being dragged.
        enterSort(b.key)
        ui.onNodeWithTag("queueDragHandle:${a.key}", useUnmergedTree = true).assertDoesNotExist()
        handleDrag(later.key, b.key, .2f)
        ui.runOnIdle {
            assertEquals(listOf(a, later, b, c), state.value.regular)
            assertTrue(state.value.later.isEmpty())
            assertEquals(listOf(Triple(later.key, false, b.key)), moved)
            assertTrue(removed.isEmpty())
            assertTrue(selected.isEmpty())
        }
        ui.onNodeWithText(Strings.get("play_later")).assertDoesNotExist()
    }

    @Test fun heldRegularItemReordersAndCancelDoesNotCommit() {
        val state = mount(PlaybackQueueSnapshot(regular = listOf(a, b, c), current = a))
        showBySwipe()
        enterSort(b.key)
        handleDrag(c.key, b.key, .2f, cancelDrag = true)
        ui.runOnIdle {
            assertEquals(listOf(a, b, c), state.value.regular)
            assertTrue(moved.isEmpty())
        }
        handleDrag(c.key, b.key, .2f)
        ui.runOnIdle {
            assertEquals(listOf(a, c, b), state.value.regular)
            assertEquals(listOf(Triple(c.key, false, b.key)), moved)
            assertTrue(removed.isEmpty())
        }
        // Stay in the editor and immediately drag a different handle.
        handleDrag(b.key, c.key, .2f)
        ui.runOnIdle {
            assertEquals(listOf(a, b, c), state.value.regular)
            assertEquals(listOf(Triple(c.key, false, b.key), Triple(b.key, false, c.key)), moved)
        }
        ui.onNodeWithText(Strings.get("done")).performClick()
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        ui.onNodeWithTag("queueDragHandle:${b.key}", useUnmergedTree = true).assertDoesNotExist()
        row(b.key).performTouchInput { swipeLeft(durationMillis = 250) }
        ui.runOnIdle { assertEquals(listOf(b.key), removed) }
    }

    @Test fun holdingDraggedLaterSongAtBottomScrollsToInitiallyInvisibleRegularRows() {
        val regular = (101L..160L).map { entry(it, "Long queue $it") }
        val state = mount(PlaybackQueueSnapshot(later = listOf(later), regular = regular, current = regular.first()))
        showBySwipe()
        enterSort(later.key)
        row(110).assertDoesNotExist()

        val list = ui.onNodeWithTag("playbackQueueList")
        val viewport = list.fetchSemanticsNode().boundsInRoot
        val handle = ui.onNodeWithTag("queueDragHandle:${later.key}", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val start = handle.center
        val edge = Offset(viewport.center.x, viewport.bottom - 2f)
        touchHost = sheetHost()
        ui.mainClock.autoAdvance = false
        var holding = false
        try {
            frameworkTouch(MotionEvent.ACTION_DOWN, start)
            holding = true
            frameworkTouch(MotionEvent.ACTION_MOVE, start + Offset(0f, 12f))
            frameworkTouch(MotionEvent.ACTION_MOVE, edge)
            flushInputFrame()
            // Keep the finger down while advancing actual Compose frames. The
            // drag preview and insertion target must follow scrolling even when
            // the source row is no longer composed.
            ui.mainClock.advanceTimeBy(1800)
            ui.onNodeWithTag("queueDragPreview", useUnmergedTree = true).assertIsDisplayed()
            row(regular.first().key).assertDoesNotExist()
            ui.runOnIdle { assertTrue(moveAttempts.isEmpty()) }
            frameworkTouch(MotionEvent.ACTION_UP, edge)
            holding = false
            flushInputFrame()
        } finally {
            if (holding) runCatching { frameworkTouch(MotionEvent.ACTION_CANCEL, edge) }
            ui.mainClock.autoAdvance = true
        }
        ui.runOnIdle {
            val drop = moved.single()
            assertEquals(later.key, drop.first)
            assertFalse(drop.second)
            val before = requireNotNull(drop.third)
            assertTrue("drop followed the scrolled viewport: $before", before > 110L && before < 160L)
            assertTrue(state.value.later.isEmpty())
            val inserted = state.value.regular.indexOf(later)
            assertTrue(inserted > 9)
            assertEquals(before, state.value.regular[inserted + 1].key)
            assertEquals(listOf(later.key), moveAttempts)
            assertTrue(removed.isEmpty())
        }
    }

    @Test fun trackBecomingCurrentWhileHandleHeldCancelsReorderBeforeMoveCallback() {
        val state = mount(PlaybackQueueSnapshot(regular = listOf(a, b, c), current = a))
        showBySwipe()
        enterSort(b.key)
        val handle = ui.onNodeWithTag("queueDragHandle:${b.key}", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val target = row(c.key).fetchSemanticsNode().boundsInRoot
        val start = handle.center
        val end = Offset(target.center.x, target.bottom - 4f)
        touchHost = sheetHost()
        ui.mainClock.autoAdvance = false
        var holding = false
        try {
            frameworkTouch(MotionEvent.ACTION_DOWN, start)
            holding = true
            frameworkTouch(MotionEvent.ACTION_MOVE, start + Offset(0f, 12f))
            frameworkTouch(MotionEvent.ACTION_MOVE, end)
            flushInputFrame()
            ui.onNodeWithTag("queueDragPreview", useUnmergedTree = true).assertIsDisplayed()
            ui.runOnIdle { state.value = state.value.copy(current = b) }
            flushInputFrame()
            ui.onNodeWithTag("queueDragHandle:${b.key}", useUnmergedTree = true).assertDoesNotExist()
            frameworkTouch(MotionEvent.ACTION_UP, end)
            holding = false
            flushInputFrame()
        } finally {
            if (holding) runCatching { frameworkTouch(MotionEvent.ACTION_CANCEL, end) }
            ui.mainClock.autoAdvance = true
        }
        ui.runOnIdle {
            assertEquals(listOf(a, b, c), state.value.regular)
            assertEquals(b, state.value.current)
            assertTrue("must not call the move API for a newly current song", moveAttempts.isEmpty())
            assertTrue(moved.isEmpty())
            assertTrue(selected.isEmpty())
            assertTrue(removed.isEmpty())
        }
    }

    @Test fun accessibilityCanReorderLaterAndMoveIntoRegularGroup() {
        val other = entry(5, "Second request")
        val state = mount(PlaybackQueueSnapshot(later = listOf(later, other), regular = listOf(a), current = a))
        showBySwipe()
        enterSort(later.key)
        fun runAction(text: String, label: String) {
            val actions = ui.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            ui.runOnIdle { assertTrue(actions.single { it.label == Strings.get(label) }.action()) }
        }
        runAction(other.song.name, "playback_queue_move_up")
        ui.runOnIdle { assertEquals(listOf(other, later), state.value.later) }
        runAction(other.song.name, "playback_queue_move_regular")
        ui.runOnIdle {
            assertEquals(listOf(a, other), state.value.regular)
            assertEquals(listOf(later), state.value.later)
        }
        pressQueueBack()
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        ui.onNodeWithTag("queueDragHandle:${later.key}", useUnmergedTree = true).assertDoesNotExist()
        pressQueueBack()
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
        ui.onNodeWithText("Album art").assertIsDisplayed()
    }

    @Test fun mostlyHorizontalGestureSwitchesMediaNotVerticalPage() {
        mount(PlaybackQueueSnapshot(regular = listOf(a), current = a))
        ui.onNodeWithTag("media").performTouchInput {
            swipe(start = Offset(width * .85f, height * .65f), end = Offset(width * .1f, height * .5f), durationMillis = 250)
        }
        ui.onNodeWithTag("lyrics").assertIsDisplayed()
        ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
    }
}
