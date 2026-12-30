package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.model.MusicInfo

/** Online collections use their loaded ordering; search and local library taps keep their own behavior. */
internal fun playOnlineListSelection(
    listId: String,
    songs: List<MusicInfo>,
    index: Int,
    switchToCurrentList: Boolean,
    playInList: (String, List<MusicInfo>, Int) -> Unit,
    playSingle: (MusicInfo) -> Unit,
) {
    val song = songs.getOrNull(index) ?: return
    if (switchToCurrentList) {
        playInList(listId, songs, index)
    } else {
        playSingle(song)
    }
}
