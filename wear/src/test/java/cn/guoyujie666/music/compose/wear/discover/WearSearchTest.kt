package cn.guoyujie666.music.compose.wear.discover

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.wear.WearMusicScaffold
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearSearchTest {
    @get:Rule val compose = createComposeRule()

    private fun showSearch(state: MutableState<WearSearchUiState>) {
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearSearchScreen(
                    uiState = state.value, currentMediaId = null, isPlaying = false,
                    onSearch = { error("Unexpected submission: $it") }, onClearSearch = { state.value = state.value.withoutQuery() },
                    fetchSuggestions = { _, _ -> emptyList() },
                    onLoadMore = {}, onSwitchTab = {}, onCycleSource = {}, onClearHistory = {},
                    onPlaySong = { _, _ -> }, onPlayNext = {}, onOpenSongDetail = {}, onOpenSongList = {},
                )
            }
        }
    }

    @Test
    fun cancellingDraftLeavesPreviousSearchIntact() {
        val initial = WearSearchUiState(query = "Blue", searched = true, history = listOf("Blue"))
        val state = mutableStateOf(initial)
        showSearch(state)
        compose.onNodeWithText("Blue").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Morning")
        compose.onNodeWithText("取消").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Blue").assertExists()
        assertEquals(initial, state.value)
    }

    @Test
    fun clearingWhileLoadingReturnsToHistoryAndHotSearchWithoutChangingFilters() {
        val state = mutableStateOf(
            WearSearchUiState(
                query = "Blue", source = KnownSources.WY, tab = WearSearchTab.SongLists,
                history = listOf("Blue"), hotKeywords = listOf("Midnight"),
                listResults = listOf(SongListItem("1", "Old playlist")),
                searched = true, page = 2, hasMore = true, isLoading = true,
            ),
        )
        showSearch(state)
        compose.onNodeWithContentDescription("清空搜索词").performClick().assertDoesNotExist()
        assertEquals(
            WearSearchUiState(
                source = KnownSources.WY, tab = WearSearchTab.SongLists,
                history = listOf("Blue"), hotKeywords = listOf("Midnight"),
            ),
            state.value,
        )
        compose.onNodeWithText("点击输入搜索词").assertExists()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Blue"))
        list.performScrollToNode(hasText("Midnight"))
    }

    @Test
    fun suggestionsPrioritizeLocalMatchesAndRemoveBlanksDuplicatesAndTheQuery() {
        val state = WearSearchUiState(
            history = listOf("Blue Hour", "Different"),
            hotKeywords = listOf("BLUE HOUR", "Blue Moon"),
        )
        val online = listOf(" blue ", "", "  ", "Blue Moon", "Blue Sky ", "B", "C", "D")
        assertEquals(listOf("Blue Hour", "Blue Moon", "Blue Sky", "B", "C"), state.suggestionsFor(" Blue ", online))
        assertTrue(state.suggestionsFor("  ", online).isEmpty())
    }

    @Test
    fun rapidTypingOnlyOffersCurrentSuggestionsAndTapSubmitsOnce() {
        val submitted = mutableListOf<String>()
        val requests = mutableListOf<String>()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearSearchInputDialog(
                    uiState = WearSearchUiState(source = KnownSources.TX),
                    fetchSuggestions = { source, term ->
                        requests += "$source:$term"
                        if (term == "Old") delay(1_000)
                        listOf("$term Song")
                    },
                    onDismiss = {},
                    onSearch = submitted::add,
                )
            }
        }
        compose.mainClock.advanceTimeBy(600)
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("Old")
        compose.mainClock.advanceTimeUntil(2_000) { requests.isNotEmpty() }
        field.performTextReplacement("Ne")
        compose.mainClock.advanceTimeByFrame()
        field.performTextReplacement("New")
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(listOf("tx:Old", "tx:New"), requests)
        compose.onNodeWithText("Old Song").assertDoesNotExist()
        compose.onNodeWithText("New Song").performClick()
        assertEquals(listOf("New Song"), submitted)
    }

    @Test
    fun keyboardSearchSubmitsTrimmedTextWithoutWaitingForSuggestions() {
        val submitted = mutableListOf<String>()
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearSearchInputDialog(
                    uiState = WearSearchUiState(),
                    fetchSuggestions = { _, _ -> emptyList() },
                    onDismiss = {},
                    onSearch = submitted::add,
                )
            }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("  ")
        field.performImeAction()
        assertTrue(submitted.isEmpty())
        field.performTextReplacement("  Morning  ")
        field.performImeAction()
        assertEquals(listOf("Morning"), submitted)
    }
}
