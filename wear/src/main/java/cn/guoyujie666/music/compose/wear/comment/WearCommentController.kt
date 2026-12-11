package cn.guoyujie666.music.compose.wear.comment

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.CommentPager
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

@Singleton
internal class WearCommentController @Inject constructor(
    private val aggregateSearch: AggregateSearch,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pager = CommentPager(
        scope = scope,
        sourceFor = { song -> aggregateSearch.getSource(song.source) },
        pageSize = 20,
    )

    val state: StateFlow<SongCommentsState> = pager.state

    fun selectSong(song: MusicInfo?) {
        pager.select(song)
    }

    fun refresh(sort: CommentSort) {
        pager.refresh(sort)
    }

    fun loadMore(sort: CommentSort) {
        pager.loadMore(sort)
    }

    fun retry(sort: CommentSort) {
        pager.retry(sort)
    }
}
