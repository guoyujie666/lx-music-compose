package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.lazy.LazyListItemInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryDragTest {
    @Test fun draggedRowCrossesTheNextOrPreviousSlotAtTheMidpoint() {
        val items = listOf(row("first", 0), row("dragged", 1), row("last", 2))
        val moving = LibraryDrag("dragged", 1, 1, top = 70f, height = 68)

        assertEquals("dragged", moving.copy(top = 104f).target(items)?.key)
        assertEquals("last", moving.copy(top = 106f).target(items)?.key)
        assertEquals("dragged", moving.copy(top = 36f).target(items)?.key)
        assertEquals("first", moving.copy(top = 34f).target(items)?.key)
    }

    @Test fun dragWaitsForTheListToMeasureTheNewOrder() {
        val moving = LibraryDrag("dragged", originalIndex = 0, index = 1, top = 75f, height = 68)

        assertNull(moving.target(listOf(row("dragged", 0), row("other", 1))))
        assertEquals("dragged", moving.target(listOf(row("other", 0), row("dragged", 1)))?.key)
    }

    @Test fun edgeScrollingFollowsTheDragAndGrowsTowardTheEdges() {
        val held = LibraryDrag("dragged", 0, 0, top = 0f, height = 40)
        val moving = held.copy(hasMoved = true)
        fun fraction(drag: LibraryDrag) = drag.edgeScrollFraction(0, 300, 60f)

        assertEquals(0f, fraction(held), 0f)
        assertEquals(-1f, fraction(moving.copy(top = -20f)), 0f)
        assertEquals(-0.5f, fraction(moving.copy(top = 10f)), 0f)
        assertEquals(0f, fraction(moving.copy(top = 130f)), 0f)
        assertEquals(0.5f, fraction(moving.copy(top = 250f)), 0f)
        assertEquals(1f, fraction(moving.copy(top = 315f)), 0f)
    }

    private fun row(id: String, position: Int): LazyListItemInfo = object : LazyListItemInfo {
        override val key: Any = id
        override val index: Int = position
        override val offset: Int = position * 70
        override val size: Int = 68
        override val contentType: Any? = null
    }
}
