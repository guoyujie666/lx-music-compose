package cn.guoyujie666.music.compose.core.player

import cn.guoyujie666.music.compose.core.lyric.LyricLine

/** Parsed lyrics for one specific controller request, not a mutable current-track label. */
data class PlaybackLyricDocument(
    val requestId: Long,
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val lines: List<LyricLine>,
)
