package cn.guoyujie666.music.compose.core.player

import cn.guoyujie666.music.compose.core.model.MusicInfo

/** Stable identity for one placement, including duplicates of the exact same recording. */
data class PlaybackQueueEntry(val key: Long, val song: MusicInfo, val listId: String = "")

/** Player-owned order. Regular is source order; shuffle chooses on advance, not in advance. */
data class PlaybackQueueSnapshot(
    val later: List<PlaybackQueueEntry> = emptyList(),
    val regular: List<PlaybackQueueEntry> = emptyList(),
    val current: PlaybackQueueEntry? = null,
)
