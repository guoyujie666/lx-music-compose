package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPager
import cn.guoyujie666.music.compose.core.music.CommentResult
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SearchResult
import cn.guoyujie666.music.compose.core.music.SongListDetailResult
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.core.music.SongListTag
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.music.TipSearchResult
import cn.guoyujie666.music.compose.core.music.sources.KgSource
import cn.guoyujie666.music.compose.core.music.sources.KwSource
import cn.guoyujie666.music.compose.core.music.sources.MgSource
import cn.guoyujie666.music.compose.core.music.sources.TxSource
import cn.guoyujie666.music.compose.core.music.sources.WySource
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.wear.discover.formatPlayCount
import cn.guoyujie666.music.compose.wear.discover.nextOnlinePlatform
import cn.guoyujie666.music.compose.wear.discover.nextSearchSource
import cn.guoyujie666.music.compose.wear.discover.parseSongListInput
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import cn.guoyujie666.music.compose.wear.userapi.parseUserApiScriptHeader
import cn.guoyujie666.music.compose.wear.userapi.scoreCrossSourceMatch
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class Phase3FeaturesTest {

    @Test
    fun parseUserApiScriptHeaderExtractsMetadataAndFallsBackToFilename() {
        val script = """
            /**
             * @name 六音测试音源
             * @description 社区自定义脚本
             * @version 2.3.1
             * @author LXUser
             * @homepage https://example.com/lx
             */
            globalThis.lx.send('inited', { sources: {} })
        """.trimIndent()
        val parsed = parseUserApiScriptHeader(script, "fallback.js")
        assertEquals("六音测试音源", parsed.name)
        assertEquals("社区自定义脚本", parsed.description)
        assertEquals("2.3.1", parsed.version)
        assertEquals("LXUser", parsed.author)
        assertEquals("https://example.com/lx", parsed.homepage)

        val fallback = parseUserApiScriptHeader("console.log('hi')", "my_custom_source.js")
        assertEquals("my_custom_source", fallback.name)
        assertEquals("1.0.0", fallback.version)
    }

    @Test
    fun scoreCrossSourceMatchRanksExactMatchesHighestAndExcludesSelf() {
        val origin = onlineSong("wy_1", KnownSources.WY, "Blue Hour", "LX Sessions", "Midnight")
        val sameSong = origin.copy()
        val exactOther = onlineSong("tx_1", KnownSources.TX, "Blue Hour", "LX Sessions", "Midnight")
        val titleOnly = onlineSong("kg_1", KnownSources.KG, "Blue Hour (Live)", "Other Singer", "")
        val unrelated = onlineSong("kw_1", KnownSources.KW, "Completely Different", "Someone Else", "")

        assertEquals(-1, scoreCrossSourceMatch(origin, sameSong))
        assertEquals(110, scoreCrossSourceMatch(origin, exactOther))
        assertTrue(scoreCrossSourceMatch(origin, exactOther) > scoreCrossSourceMatch(origin, titleOnly))
        assertEquals(0, scoreCrossSourceMatch(origin, unrelated))
    }

    @Test
    fun parseSongListInputRecognizesAllPlatformUrlsAndRawIds() {
        assertEquals(
            KnownSources.WY to "2829883282",
            parseSongListInput("https://music.163.com/#/playlist?id=2829883282", KnownSources.KW),
        )
        assertEquals(
            KnownSources.TX to "8912345678",
            parseSongListInput("https://y.qq.com/n/ryqq/playlist/8912345678", KnownSources.WY),
        )
        assertEquals(
            KnownSources.KG to "collection_3_123456",
            parseSongListInput("https://www.kugou.com/yy/special/single/collection_3_123456.html", KnownSources.WY),
        )
        assertEquals(
            KnownSources.KW to "1082685104",
            parseSongListInput("https://www.kuwo.cn/playlist_detail/1082685104", KnownSources.WY),
        )
        assertEquals(
            KnownSources.MG to "192837465",
            parseSongListInput("https://music.migu.cn/v3/music/playlist/192837465", KnownSources.WY),
        )
        assertEquals(
            KnownSources.TX to "778899",
            parseSongListInput("778899", KnownSources.TX),
        )
        assertNull(parseSongListInput("   ", KnownSources.WY))
    }

    @Test
    fun discoverFormattersAndSourceCyclingWorkAsExpected() {
        assertEquals("999", formatPlayCount(999))
        assertEquals("1.5万", formatPlayCount(15_200))
        assertEquals("2.4亿", formatPlayCount(240_000_000))

        assertEquals(KnownSources.allOnline.first(), nextSearchSource(KnownSources.ALL))
        assertEquals(KnownSources.ALL, nextSearchSource(KnownSources.allOnline.last()))
        assertEquals(KnownSources.allOnline[1], nextOnlinePlatform(KnownSources.allOnline.first()))
        assertEquals(KnownSources.allOnline.first(), nextOnlinePlatform(KnownSources.allOnline.last()))
    }

    @Test
    fun resolvePlayableItemRefusesOnlinePlaybackWithoutCustomSource(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val httpClient = HttpClient(OkHttp)
        try {
            val registry = SourceRegistry()
            val eventBus = EventBus()
            val aggregate = AggregateSearch(
                kwSource = KwSource(),
                kgSource = KgSource(),
                txSource = TxSource(),
                wySource = WySource(),
                mgSource = MgSource(),
                sourceRegistry = registry,
            )
            val userApiManager = UserApiManager(context, eventBus, registry, httpClient)
            userApiManager.apiList.value.forEach { userApiManager.removeApi(it.id) }
            val controller = WearUserApiController(userApiManager, registry, aggregate, httpClient)

            val online = onlineSong("wy_test", KnownSources.WY, "Blue Hour", "LX Sessions")
            val result = controller.resolvePlayableItem(online)
            assertEquals(WearResolveUrlResult.NoCustomSource, result)
        } finally {
            httpClient.close()
        }
    }

    @Test
    fun lyricsParserAndHighlightTimingHandleWordTimingAndTranslation() {
        val parser = LrcParser()
        val parsed = parser.parse(
            lrc = "[00:01.00]Blue hour fades\n[00:05.00]City lights awake",
            tLrc = "[00:01.00]蓝调时刻渐褪\n[00:05.00]城市灯火苏醒",
            lxLrc = "[00:01.00]<0,500>Blue <500,500>hour <1000,800>fades\n[00:05.00]<0,600>City <600,600>lights <1200,800>awake",
        )
        assertEquals(2, parsed.lines.size)
        assertEquals("蓝调时刻渐褪", parsed.lines[0].translation)
        assertEquals(3, parsed.lines[0].words?.size)
        assertEquals(0, LyricHighlightTiming.lineIndexAt(parsed.lines, 1_500L))
        assertEquals(1, LyricHighlightTiming.lineIndexAt(parsed.lines, 5_500L))
        val midWord = LyricHighlightTiming.fadeFractionAt(750L, 500L, 500L)
        assertTrue(midWord in 0.4f..0.6f)
    }

    @Test
    fun commentPagerLoadsHotAndNewAndDeduplicates(): Unit = runBlocking {
        val fakeSource = object : MusicSource {
            override val sourceId: String = KnownSources.WY
            override val sourceName: String = "Fake WY"
            override val isEnabled: Boolean = true
            override val supportedQualities: List<String> = emptyList()
            override val supportsSongList: Boolean = false
            override val supportsLeaderboard: Boolean = false
            override val supportsComments: Boolean = true

            override suspend fun searchMusic(keyword: String, page: Int, limit: Int): Result<SearchResult> =
                Result.success(SearchResult())

            override suspend fun tipSearch(keyword: String): Result<TipSearchResult> =
                Result.success(TipSearchResult())

            override suspend fun hotSearch(): Result<List<String>> = Result.success(emptyList())
            override suspend fun getSongListTags(): Result<List<SongListTag>> = Result.success(emptyList())
            override suspend fun getSongList(sortId: String, tagId: String, page: Int): Result<List<SongListItem>> =
                Result.success(emptyList())

            override suspend fun getSongListDetail(listId: String, page: Int, limit: Int): Result<SongListDetailResult> =
                Result.success(SongListDetailResult())

            override suspend fun searchSongList(keyword: String, page: Int): Result<List<SongListItem>> =
                Result.success(emptyList())

            override suspend fun getLeaderboards(): Result<List<LeaderboardItem>> = Result.success(emptyList())
            override suspend fun getLeaderboardDetail(boardId: String, page: Int, limit: Int): Result<SearchResult> =
                Result.success(SearchResult())

            override suspend fun getMusicUrl(musicInfo: MusicInfo, quality: String): Result<String> =
                Result.failure(UnsupportedOperationException("No built-in URL"))

            override suspend fun getLyric(musicInfo: MusicInfo): Result<LyricInfo> = Result.success(LyricInfo())
            override suspend fun getPic(musicInfo: MusicInfo): Result<String> = Result.success("")

            override suspend fun getHotComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
                Result.success(
                    CommentResult(
                        list = listOf(
                            CommentItem(id = "h1", userName = "Alice", content = "很好听", likes = 42),
                            CommentItem(id = "h1", userName = "Alice", content = "很好听", likes = 42),
                        ),
                        total = 1,
                        page = 1,
                        hasMore = false,
                    ),
                )

            override suspend fun getNewComments(musicInfo: MusicInfo, page: Int, limit: Int): Result<CommentResult> =
                Result.success(
                    CommentResult(
                        list = listOf(
                            CommentItem(id = "n1", userName = "Bob", content = "刚听到这首", likes = 3),
                        ),
                        total = 1,
                        page = 1,
                        hasMore = false,
                    ),
                )
        }

        val pager = CommentPager(
            scope = this,
            sourceFor = { fakeSource },
            pageSize = 20,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val song = onlineSong("wy_99", KnownSources.WY, "Blue Hour", "LX Sessions")
        pager.select(song)
        pager.refresh(CommentSort.HOT)
        pager.refresh(CommentSort.NEW)
        delay(50)

        assertTrue(pager.state.value.hot.loaded)
        assertEquals(1, pager.state.value.hot.items.size)
        assertEquals("Alice", pager.state.value.hot.items.first().userName)
        assertTrue(pager.state.value.newest.loaded)
        assertFalse(pager.state.value.newest.hasMore)
        assertEquals("Bob", pager.state.value.newest.items.first().userName)
    }

    private fun onlineSong(
        id: String,
        source: String,
        name: String,
        singer: String,
        album: String = "",
    ): MusicInfo = MusicInfo(
        id = id,
        name = name,
        singer = singer,
        source = source,
        interval = "03:30",
        meta = MusicInfoMetaOnline(songId = id, albumName = album),
    )
}
