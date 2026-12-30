package cn.guoyujie666.music.compose.ui.home.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlayInfo
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.core.model.PlayerStatus
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playerController: PlayerController,
    private val settingsManager: SettingsManager
) : ViewModel() {
    // Both playback settings entry points observe the same DataStore stream.
    // Each edit targets a single field against the latest persisted snapshot.
    private val defaults = AppSetting()
    private val playSettings = settingsManager.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, defaults)

    private fun <T> setting(initial: T, getter: (AppSetting) -> T) =
        playSettings.map(getter)
            .stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    internal val queueRowSettings = playSettings

    val lyricFontSize = setting(defaults.lyricFontSize) { it.lyricFontSize }
    val transFontSize = setting(defaults.transFontSize) { it.transFontSize }
    val lyricAlign = setting(defaults.lyricAlign) { it.lyricAlign }
    val lyricSeekEnabled = setting(defaults.lyricSeekEnabled) { it.lyricSeekEnabled }
    val showWordHighlight = setting(defaults.showWordHighlight) { it.showWordHighlight }
    val wordHighlightStyle = setting(LyricWordHighlightStyles.normalize(defaults.wordHighlightStyle)) {
        LyricWordHighlightStyles.normalize(it.wordHighlightStyle)
    }
    val showDuetLyric = setting(defaults.showDuetLyric) { it.showDuetLyric }

    private fun savePlaySetting(block: AppSetting.() -> AppSetting) {
        viewModelScope.launch { settingsManager.transformSettings(block) }
    }

    fun setLyricFontSize(v: Int) = savePlaySetting { copy(lyricFontSize = v.coerceIn(10, 24)) }
    fun setTransFontSize(v: Int) = savePlaySetting { copy(transFontSize = v.coerceIn(8, 20)) }
    fun setLyricAlign(v: String) = savePlaySetting { copy(lyricAlign = v.takeIf { it == "left" || it == "right" } ?: "center") }
    fun setLyricSeekEnabled(v: Boolean) = savePlaySetting { copy(lyricSeekEnabled = v) }
    fun setShowWordHighlight(v: Boolean) = savePlaySetting { copy(showWordHighlight = v) }
    fun setWordHighlightStyle(v: String) = savePlaySetting { copy(wordHighlightStyle = LyricWordHighlightStyles.normalize(v)) }
    fun setShowDuetLyric(v: Boolean) = savePlaySetting { copy(showDuetLyric = v) }
    fun setBluetoothLyric(v: Boolean) {
        playerController.bluetoothLyricEnabled = v
    }
    /** Replace a song in the default list (试听列表) with one from a different source. */
    fun replaceInDefaultList(oldSong: MusicInfo, newSong: MusicInfo) {
        val list = playerController.getDefaultList().toMutableList()
        val idx = list.indexOfFirst { it.id == oldSong.id }
        list.removeAll { it.id == oldSong.id }
        list.add(idx.coerceIn(0, list.size), newSong)
        playerController.replaceDefaultList(list)
        // If the old song was playing, switch playback to the new song
        if (playerController.currentMusicInfo.value?.musicInfo?.id == oldSong.id) {
            viewModelScope.launch {
                playerController.playListById(
                    playerController.currentMusicInfo.value?.listId ?: "default",
                    newSong.id
                )
            }
        }
    }

    val isPlaying: StateFlow<Boolean> = playerController.isPlaying
    val isLoading: StateFlow<Boolean> = playerController.isLoading
    val sleepTimer = playerController.sleepTimer
    val sleepTimerPreferences = playerController.sleepTimerPreferences

    fun startSleepTimer(minutes: Int, finishCurrentTrack: Boolean): Boolean =
        playerController.startSleepTimer(minutes, finishCurrentTrack)

    fun cancelSleepTimer() = playerController.cancelSleepTimer()

    val currentMusicInfo: StateFlow<PlayMusicInfo?> = playerController.currentMusicInfo
    val playbackQueue = playerController.playbackQueue
    fun removeQueueEntry(key: Long): Boolean = playerController.removeQueueEntry(key)
    fun playQueueEntry(key: Long): Boolean = playerController.playQueueEntry(key)
    fun moveQueueEntry(key: Long, toLater: Boolean, beforeKey: Long?): Boolean =
        playerController.moveQueueEntry(key, toLater, beforeKey)

    val currentQuality = playerController.currentQuality
    suspend fun probeQuality(song: MusicInfo, quality: String) = playerController.probeQuality(song, quality)
    fun selectQuality(song: MusicInfo, quality: String, url: String?) = playerController.selectQuality(song, quality, url)
    val progress: StateFlow<PlaybackProgress> = playerController.progress
    val volume: StateFlow<Float> = playerController.volume
    val playbackRate: StateFlow<Float> = playerController.playbackRate
    val playMode: StateFlow<String> = playerController.togglePlayMethod
    val status: StateFlow<PlayerStatus> = playerController.status
    val playInfo: StateFlow<PlayInfo> = playerController.playInfo
    val defaultListVersion: StateFlow<Long> = playerController.defaultListVersion
    val lyricLines: StateFlow<List<LyricLine>> = playerController.lyricLines
    val comments = playerController.comments
    fun fetchComments() = playerController.fetchComments()
    fun loadMoreComments(sort: cn.guoyujie666.music.compose.core.music.CommentSort) = playerController.loadMoreComments(sort)
    fun retryComments(sort: cn.guoyujie666.music.compose.core.music.CommentSort) = playerController.retryComments(sort)

    // === Playback Control ===
    fun playList(listId: String, list: List<MusicInfo>, index: Int = 0) =
        playerController.playList(listId, list, index)

    fun playListById(listId: String, musicId: String) =
        playerController.playListById(listId, musicId)

    fun playSong(song: MusicInfo) = playerController.playFromDefault(song)
    fun playOnlineListSong(listId: String, songs: List<MusicInfo>, index: Int, switchToCurrentList: Boolean) =
        playOnlineListSelection(listId, songs, index, switchToCurrentList, ::playInList, ::playSong)
    fun playInList(listId: String, list: List<MusicInfo>, index: Int) = playerController.playInList(listId, list, index)
    fun getDefaultList(): List<MusicInfo> = playerController.getDefaultList()
    fun onListSongsRemoved(listId: String, ids: Set<String>) = playerController.onListSongsRemoved(listId, ids)
    fun removeFromDefaultList(ids: Set<String>) = playerController.removeFromDefaultList(ids)
    fun addToDefaultList(songs: List<MusicInfo>) = playerController.addToDefaultList(songs)
    fun sortDefaultList(songs: List<MusicInfo>) = playerController.replaceDefaultList(songs)

    fun togglePlay() = playerController.togglePlay()
    fun cyclePlayMode() = playerController.cyclePlayMode()
    fun play() = playerController.play()
    fun pause() = playerController.pause()
    fun stop() = playerController.stop()
    fun playNext() = playerController.playNext(isAuto = false)
    fun playPrev() = playerController.playPrev(isAuto = false)
    fun seekTo(positionMs: Long) = playerController.seekTo(positionMs)
    fun lyricPlaybackPosition(): Long = playerController.lyricPlaybackPosition()
    fun lyricPlaybackSpeed(): Float = playerController.lyricPlaybackSpeed()
    fun isActuallyPlaying(): Boolean = lyricPlaybackSpeed() > 0f
    fun setVolume(vol: Float) = playerController.setVolume(vol)
    fun setPlaybackRate(rate: Float) = playerController.setPlaybackRate(rate)

    // === Playlist Management ===
    fun addToTempPlayList(musicInfo: MusicInfo, listId: String? = null) =
        playerController.addToTempPlayList(musicInfo, listId)

    fun dislikeCurrentMusic() = playerController.dislikeCurrentMusic()

    // === Cleanup ===
    // NOTE: Do NOT call playerController.destroy() here.
    // destroy() stops playback, which would kill music when navigating back.
    // PlayerController is a singleton — it lives for the app's lifetime.
}
