package cn.guoyujie666.music.compose.wear.library

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearLocalTrack
import cn.guoyujie666.music.compose.wear.WearTrack
import cn.guoyujie666.music.compose.wear.formatDurationMmSs
import kotlin.random.Random

internal data class WearPlaylistSummary(
    val id: String,
    val name: String,
    val songCount: Int,
    val isBuiltIn: Boolean,
    val coverUri: String? = null,
    val source: String? = null,
)

internal enum class WearSortField {
    Title,
    Artist,
    Album,
    Duration,
    Source,
}

internal enum class WearSortOrder {
    Ascending,
    Descending,
    Shuffle,
}

internal data class DuplicateSongEntry(
    val song: MusicInfo,
    val indexInList: Int,
    val keepByDefault: Boolean,
)

internal data class DuplicateSongGroup(
    val key: String,
    val displayTitle: String,
    val displayArtist: String,
    val entries: List<DuplicateSongEntry>,
)

internal enum class WearBackupKind {
    AllData,
    AllLists,
    SingleList,
    SettingsOnly,
}

internal data class WearBackupActionResult(
    val success: Boolean,
    val fileName: String? = null,
    val importedListsCount: Int = 0,
    val importedSettings: Boolean = false,
    val errorDetail: String? = null,
)

internal data class WearLibraryUiState(
    val playlists: List<WearPlaylistSummary> = emptyList(),
    val songsByListId: Map<String, List<MusicInfo>> = emptyMap(),
    val lovedSongIds: Set<String> = emptySet(),
) {
    fun songsOf(listId: String): List<MusicInfo> = songsByListId[listId].orEmpty()

    fun summaryOf(listId: String): WearPlaylistSummary? = playlists.firstOrNull { it.id == listId }

    fun isLoved(songId: String?): Boolean = songId != null && songId in lovedSongIds
}

internal fun isBuiltInListId(listId: String): Boolean =
    listId == ListIds.DEFAULT || listId == ListIds.LOVE

internal fun parseIntervalSeconds(interval: String?): Long {
    val raw = interval?.trim().orEmpty()
    if (raw.isEmpty()) return 0L
    val parts = raw.split(':').mapNotNull { it.trim().toLongOrNull() }
    return when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        1 -> parts[0]
        else -> 0L
    }.coerceAtLeast(0L)
}

internal fun sortPlaylistSongs(
    songs: List<MusicInfo>,
    field: WearSortField,
    order: WearSortOrder,
    random: Random = Random.Default,
): List<MusicInfo> {
    if (songs.size <= 1) return songs
    if (order == WearSortOrder.Shuffle) return songs.shuffled(random)
    val comparator = when (field) {
        WearSortField.Title -> compareBy<MusicInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.singer.trim() }
        WearSortField.Artist -> compareBy<MusicInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.singer.trim() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }
        WearSortField.Album -> compareBy<MusicInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.meta.albumName.trim() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }
        WearSortField.Duration -> compareBy<MusicInfo> { parseIntervalSeconds(it.interval) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }
        WearSortField.Source -> compareBy<MusicInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.source.trim() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }
    }
    val sorted = songs.sortedWith(comparator)
    return if (order == WearSortOrder.Descending) sorted.asReversed() else sorted
}

internal fun moveSongStep(songs: List<MusicInfo>, index: Int, delta: Int): Pair<List<MusicInfo>, Int> {
    if (index !in songs.indices || delta == 0) return songs to index
    val target = (index + delta).coerceIn(0, songs.lastIndex)
    if (target == index) return songs to index
    val mutable = songs.toMutableList()
    val moved = mutable.removeAt(index)
    mutable.add(target, moved)
    return mutable to target
}

internal fun moveSongToTop(songs: List<MusicInfo>, index: Int): Pair<List<MusicInfo>, Int> {
    if (index !in songs.indices || index == 0) return songs to index
    val mutable = songs.toMutableList()
    val moved = mutable.removeAt(index)
    mutable.add(0, moved)
    return mutable to 0
}

internal fun moveSongToBottom(songs: List<MusicInfo>, index: Int): Pair<List<MusicInfo>, Int> {
    if (index !in songs.indices || index == songs.lastIndex) return songs to index
    val mutable = songs.toMutableList()
    val moved = mutable.removeAt(index)
    mutable.add(moved)
    return mutable to mutable.lastIndex
}

internal fun normalizeDuplicateKey(song: MusicInfo): String {
    val name = song.name.trim().lowercase().replace(Regex("\\s+"), " ")
    val singer = song.singer.trim().lowercase().replace(Regex("\\s+"), " ")
    return "$name||$singer"
}

internal fun findDuplicateSongs(songs: List<MusicInfo>): List<DuplicateSongGroup> {
    val indexed = songs.mapIndexed { index, song -> index to song }
    return indexed
        .groupBy { (_, song) -> normalizeDuplicateKey(song) }
        .entries
        .filter { (_, items) -> items.size > 1 }
        .map { (key, items) ->
            val first = items.first().second
            DuplicateSongGroup(
                key = key,
                displayTitle = first.name,
                displayArtist = first.singer,
                entries = items.mapIndexed { pos, (originalIndex, song) ->
                    DuplicateSongEntry(
                        song = song,
                        indexInList = originalIndex,
                        keepByDefault = pos == 0,
                    )
                },
            )
        }
}

internal fun removeDuplicateIndices(songs: List<MusicInfo>, indicesToRemove: Set<Int>): List<MusicInfo> {
    if (indicesToRemove.isEmpty()) return songs
    return songs.filterIndexed { index, _ -> index !in indicesToRemove }
}

internal fun filterPlaylistSongs(songs: List<MusicInfo>, query: String): List<MusicInfo> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return songs
    return songs.filter { song ->
        song.name.lowercase().contains(needle) ||
            song.singer.lowercase().contains(needle) ||
            song.meta.albumName.lowercase().contains(needle)
    }
}

internal fun MusicInfo.artworkUriOrNull(): String? = when (val m = meta) {
    is MusicInfoMetaLocal -> m.picUrl?.takeIf(String::isNotBlank) ?: m.filePath.takeIf(String::isNotBlank)
    is MusicInfoMetaOnline -> m.picUrl?.takeIf(String::isNotBlank)
}

internal fun MusicInfo.toWearTrack(): WearTrack = WearTrack(
    title = name,
    artist = singer,
    artworkUri = artworkUriOrNull(),
    mediaId = id,
)

/**
 * Converts a local [MusicInfo] to a playable [MediaItem].
 * Online tracks require a user-imported JS source (Phase 3), so they return null here.
 */
internal fun MusicInfo.toPlayableMediaItem(): MediaItem? {
    val localMeta = meta as? MusicInfoMetaLocal ?: return null
    val path = localMeta.filePath.trim()
    if (path.isEmpty()) return null
    val uri = if (path.startsWith("content://") || path.startsWith("file://")) {
        Uri.parse(path)
    } else {
        Uri.parse("file://$path")
    }
    val artwork = artworkUriOrNull()?.let(Uri::parse) ?: uri
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(singer)
                .setAlbumTitle(localMeta.albumName)
                .setArtworkUri(artwork)
                .build(),
        )
        .build()
}

internal fun WearLocalTrack.toMusicInfo(): MusicInfo {
    val uriStr = uri.toString()
    return MusicInfo(
        id = uriStr,
        name = track.title,
        singer = track.artist,
        source = KnownSources.LOCAL,
        interval = durationMs.takeIf { it > 0L }?.let(::formatDurationMmSs),
        meta = MusicInfoMetaLocal(
            songId = uriStr,
            albumName = album,
            picUrl = track.artworkUri ?: uriStr,
            filePath = uriStr,
            ext = "",
        ),
    )
}

internal fun WearTrack.toLocalMusicInfoFallback(mediaIdOverride: String? = null): MusicInfo {
    val resolvedId = (mediaIdOverride ?: mediaId ?: artworkUri ?: title).ifBlank { "local_track" }
    val path = resolvedId.takeIf { it.startsWith("content://") || it.startsWith("file://") || it.startsWith("/") }.orEmpty()
    return MusicInfo(
        id = resolvedId,
        name = title,
        singer = artist,
        source = KnownSources.LOCAL,
        interval = null,
        meta = MusicInfoMetaLocal(
            songId = resolvedId,
            albumName = "",
            picUrl = artworkUri,
            filePath = path,
            ext = "",
        ),
    )
}

internal fun sourceLabelRes(source: String): Int = when (source.lowercase()) {
    KnownSources.LOCAL -> R.string.source_local
    KnownSources.KW -> R.string.source_kw
    KnownSources.KG -> R.string.source_kg
    KnownSources.TX -> R.string.source_tx
    KnownSources.WY -> R.string.source_wy
    KnownSources.MG -> R.string.source_mg
    else -> R.string.source_other
}
