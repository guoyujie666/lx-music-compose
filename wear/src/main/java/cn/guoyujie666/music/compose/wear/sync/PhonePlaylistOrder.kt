package cn.guoyujie666.music.compose.wear.sync

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaList
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy

internal fun songsInPhoneOrder(
    phone: List<MusicInfo>,
    watch: List<MusicInfo>,
    strategy: SyncMergeStrategy,
): List<MusicInfo> {
    val incoming = phone.canonicalizeSodaList()
    if (strategy == SyncMergeStrategy.Overwrite || watch.isEmpty()) return incoming
    // The phone owns the order. Keep watch-local file references and watch-only songs.
    val local = watch.canonicalizeSodaList()
    val localFiles = local.filter { it.isLocal }.associateBy { it.id }
    val incomingIds = incoming.mapTo(hashSetOf()) { it.id }
    return buildList {
        incoming.forEach { add(localFiles[it.id] ?: it) }
        local.filterTo(this) { it.id !in incomingIds }
    }
}
