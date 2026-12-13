package cn.guoyujie666.music.compose.wear.sync

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy

internal fun songsInPhoneOrder(
    phone: List<MusicInfo>,
    watch: List<MusicInfo>,
    strategy: SyncMergeStrategy,
): List<MusicInfo> {
    if (strategy == SyncMergeStrategy.Overwrite || watch.isEmpty()) return phone
    // The phone owns the order. Keep watch-local file references and watch-only songs.
    val localFiles = watch.filter { it.isLocal }.associateBy { it.id }
    val incomingIds = phone.mapTo(hashSetOf()) { it.id }
    return buildList {
        phone.forEach { add(localFiles[it.id] ?: it) }
        watch.filterTo(this) { it.id !in incomingIds }
    }
}
