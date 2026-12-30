package cn.guoyujie666.music.compose.wear.discover

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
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
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.MusicQualityType
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.onlineSearchQualityBadge
import cn.guoyujie666.music.compose.wear.aggregateSearchSourceBadge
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

    private fun result(title: String, vararg formats: String): MusicInfo =
        MusicInfo(
            id = title, name = title, singer = "Artist", source = KnownSources.WY,
            meta = MusicInfoMetaOnline(title, "", qualitys = formats.map { MusicQualityType(it) }),
        )

    @Test
    fun advertisedSearchQualityMatchesPhoneHighestTierAndNames() {
        assertEquals(R.string.online_quality_24bit, result("A", "320k", "flac24bit", "flac").onlineSearchQualityBadge()?.labelRes)
        for (format in listOf("flac", "ape", "wav")) {
            assertEquals(R.string.local_quality_sq, result("B", "320k", format).onlineSearchQualityBadge()?.labelRes)
        }
        assertEquals(R.string.local_quality_hq, result("C", "128k", "320k", "192k").onlineSearchQualityBadge()?.labelRes)
        assertEquals(null, result("D", "128k", "192k", "unknown").onlineSearchQualityBadge())
        assertEquals(null, result("E").onlineSearchQualityBadge())
    }

    @Test
    @Config(qualifiers = "zh-rCN-w240dp-h640dp-notround-xhdpi")
    fun actualSongSearchRowsDisplayPhoneLabelsAndPlayOriginalResult() {
        val rows = listOf(
            result("Advertised 24-bit", "320k", "flac24bit", "flac"),
            result("Advertised lossless", "wav", "320k"),
            result("Advertised high quality", "192k", "320k"),
            result("Advertised standard", "128k", "192k"),
            result("No advertised quality"),
        )
        var played: MusicInfo? = null
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearSearchScreen(
                    uiState = WearSearchUiState(query = "Quality", searched = true, songResults = rows),
                    currentMediaId = null, isPlaying = false, onSearch = {}, onClearSearch = {},
                    fetchSuggestions = { _, _ -> error("No suggestion request") },
                    onLoadMore = {}, onSwitchTab = {}, onCycleSource = {}, onClearHistory = {},
                    onPlaySong = { results, index -> played = results[index] },
                    onPlayNext = {}, onOpenSongDetail = {}, onOpenSongList = {},
                )
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        for ((song, quality) in rows.take(3).zip(listOf("24bit", "SQ", "HQ"))) {
            val match = hasText(song.name) and hasText(quality)
            list.performScrollToNode(match)
            compose.onNode(match).assertExists()
        }
        for (song in rows.drop(3)) {
            list.performScrollToNode(hasText(song.name))
            compose.onNodeWithText(song.name).assertExists()
            for (label in listOf("24bit", "Hi-Res", "SQ", "HQ", "STD")) {
                compose.onNode(hasText(song.name) and hasText(label)).assertDoesNotExist()
            }
        }
        list.performScrollToNode(hasText(rows.first().name))
        compose.onNodeWithText(rows.first().name).performClick()
        compose.runOnIdle { assertEquals(rows.first(), played) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w240dp-h640dp-notround-xhdpi")
    fun sodaMissingScriptShowsNoticeOnlyWhileCapabilityIsUnavailable() {
        val state = mutableStateOf(WearSearchUiState(source = KnownSources.SD, needsSodaScript = true))
        val notice = "请在设置中导入并启用支持汽水音乐及此功能的自定义音源脚本。"
        showSearch(state)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(notice))
        compose.onNodeWithText(notice).assertExists()
        compose.runOnIdle { state.value = state.value.copy(needsSodaScript = false) }
        compose.onNodeWithText(notice).assertDoesNotExist()
        compose.runOnIdle {
            state.value = state.value.copy(source = KnownSources.ALL, needsSodaScript = false)
        }
        compose.onNodeWithText(notice).assertDoesNotExist()
    }

    @Test
    fun sourceLabelsMatchPhoneOnlyForAggregateSearch() {
        val sources = KnownSources.allOnline.zip(listOf("KW", "KG", "QQ", "WY", "MG", "SD"))
        for ((source, label) in sources) {
            assertEquals(label, aggregateSearchSourceBadge(KnownSources.ALL, source))
            assertEquals(null, aggregateSearchSourceBadge(source, source))
        }
        for (source in listOf("", KnownSources.ALL, KnownSources.LOCAL, "unknown")) {
            assertEquals(null, aggregateSearchSourceBadge(KnownSources.ALL, source))
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h400dp-notround-xhdpi")
    fun aggregateSongRowsShowBothBadgesAndSingleSourceHidesOnlyProvider() {
        val rows = KnownSources.allOnline.map { source ->
            result("Long song name from $source", "flac24bit").copy(source = source)
        }
        val state = mutableStateOf(WearSearchUiState(query = "Song", searched = true, songResults = rows))
        showSearch(state)
        val list = compose.onNode(hasScrollToIndexAction())
        for ((song, label) in rows.zip(listOf("KW", "KG", "QQ", "WY", "MG", "SD"))) {
            val match = hasText(song.name) and hasText(label) and hasText("24bit")
            list.performScrollToNode(match)
            compose.onNode(match).assertExists()
        }
        val song = rows.first()
        compose.runOnIdle {
            state.value = state.value.copy(source = song.source, songResults = listOf(song))
        }
        list.performScrollToNode(hasText(song.name))
        compose.onNode(hasText(song.name) and hasText("24bit")).assertExists()
        compose.onNode(hasText(song.name) and hasText("KW")).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h400dp-notround-xhdpi")
    fun aggregatePlaylistShowsProviderEvenWithoutAuthorAndHidesForSingleSource() {
        val item = SongListItem("playlist", "Sample playlist", source = KnownSources.TX)
        val state = mutableStateOf(WearSearchUiState(
            query = "Playlist", searched = true, listResults = listOf(item),
            tab = WearSearchTab.SongLists,
        ))
        showSearch(state)
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText(item.name))
        compose.onNode(hasText(item.name) and hasText("QQ")).assertExists()
        compose.runOnIdle { state.value = state.value.copy(source = KnownSources.TX) }
        compose.onNodeWithText(item.name).assertExists()
        compose.onNode(hasText(item.name) and hasText("QQ")).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w227dp-h227dp-round-xhdpi")
    fun roundAggregateSourceBadgePreview() {
        val rows = listOf(
            result("星光", "flac24bit").copy(source = KnownSources.TX, singer = "示例歌手"),
            result("微风", "flac").copy(source = KnownSources.WY, singer = "示例歌手"),
            result("远方", "320k").copy(source = KnownSources.KW, singer = "示例歌手"),
        )
        showSearch(mutableStateOf(WearSearchUiState(query = "示例", searched = true, songResults = rows)))
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(3)
        compose.onNode(hasText("星光") and hasText("QQ") and hasText("24bit")).assertExists()
        val evidence = java.io.File("build/reports/source-badge/round-search.png")
        evidence.parentFile?.mkdirs()
        evidence.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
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
