package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.model.KnownSources
import android.content.Context
import cn.guoyujie666.music.compose.BuildConfig
import cn.guoyujie666.music.compose.core.update.UpdateManager
import cn.guoyujie666.music.compose.core.update.ReleaseTarget
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.model.PlayerCoverAnimation
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.BackGestureSettings
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.backup.BackupManager
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.player.ExoPlayerManager
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricOverlay
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val updates: UpdateManager,
    private val settingsManager: SettingsManager,
    private val userApiManager: UserApiManager,
    val backupManager: BackupManager,
    private val playerController: PlayerController,
    private val exoPlayerManager: ExoPlayerManager,
    private val desktopLyrics: DesktopLyricOverlay,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private var _cacheSizeStr = MutableStateFlow("计算中...")
    val cacheSizeStr: StateFlow<String> = _cacheSizeStr
    private val _playbackCacheSizeStr = MutableStateFlow("…")
    val playbackCacheSizeStr: StateFlow<String> = _playbackCacheSizeStr.asStateFlow()

    init {
        refreshCacheSize()
    }

    suspend fun checkForUpdate(useProxy: Boolean) =
        updates.checkManually(ReleaseTarget.Phone, BuildConfig.VERSION_CODE.toLong(), useProxy)

    fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val size = computeCacheSize()
            withContext(Dispatchers.Main) {
                _cacheSizeStr.value = formatSize(size)
            }
        }
    }

    suspend fun refreshPlaybackCacheUsage() {
        _playbackCacheSizeStr.value = formatSize(exoPlayerManager.playbackCacheUsageBytes())
    }

    fun clearCaches() {
        viewModelScope.launch(Dispatchers.IO) {
            // Clear media cache (ExoPlayer SimpleCache)
            exoPlayerManager.clearPlaybackCache()
            // Clear cover image cache
            val coversDir = java.io.File(context.cacheDir, "covers")
            if (coversDir.exists()) coversDir.deleteRecursively()
            // Clear URL/lyric cache only
            context.getSharedPreferences("lx_cache", Context.MODE_PRIVATE).edit().clear().apply()
            // lx_play_state: only clear position, preserve default_list (试听列表) + lastMusic/lastPic
            val ps = context.getSharedPreferences("lx_play_state", Context.MODE_PRIVATE)
            val savedId = ps.getString("listId", null)
            val savedIdx = ps.getInt("index", 0)
            val savedDefaultList = ps.getString("default_list", null)
            val savedLastMusic = ps.getString("lastMusic", null)
            val savedLastPic = ps.getString("lastPic", null)
            val savedMusicList = ps.getString("musicList", null)
            ps.edit().clear().apply()
            ps.edit().apply {
                if (savedId != null) putString("listId", savedId).putInt("index", savedIdx)
                if (savedDefaultList != null) putString("default_list", savedDefaultList)
                if (savedLastMusic != null) putString("lastMusic", savedLastMusic)
                if (savedLastPic != null) putString("lastPic", savedLastPic)
                if (savedMusicList != null) putString("musicList", savedMusicList)
                apply()
            }
            refreshCacheSize()
            refreshPlaybackCacheUsage()
        }
    }

    private suspend fun computeCacheSize(): Long {
        var total = 0L
        fun dirSize(dir: java.io.File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().sumOf { if (it.isFile) it.length() else 0L }
        }
        total += exoPlayerManager.playbackCacheUsageBytes()
        total += dirSize(java.io.File(context.cacheDir, "covers"))
        return total
    }

    private val _settings = MutableStateFlow(
        runCatching { kotlinx.coroutines.runBlocking { settingsManager.getSettings() } }.getOrDefault(AppSetting())
    )
    val settings: StateFlow<AppSetting> = _settings.asStateFlow()

    init {
        cn.guoyujie666.music.compose.ui.common.globalSourceNameType = _settings.value.sourceNameType
        viewModelScope.launch {
            settingsManager.settingsFlow.collect { s ->
                _settings.value = s
                cn.guoyujie666.music.compose.ui.common.globalSourceNameType = s.sourceNameType
            }
        }
    }

    /**
     * All available source IDs including built-in sources and loaded user APIs.
     */
    val availableSources: StateFlow<List<String>> = combine(
        userApiManager.apiList,
        userApiManager.status
    ) { apiList, status ->
        val builtIn = KnownSources.allOnline
        val userSources = apiList.map { "user_api_${it.id}" }
        builtIn + userSources
    }.stateIn(viewModelScope, SharingStarted.Lazily, KnownSources.allOnline)

    val sodaActions: StateFlow<Set<String>> = combine(userApiManager.apiList, userApiManager.status) { _, _ ->
        userApiManager.activeSodaActions()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), userApiManager.activeSodaActions())

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${"%.1f".format(bytes / 1024.0)} KB"
        else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
    }

    fun update(block: AppSetting.() -> AppSetting) {
        val updated = block(settings.value)
        viewModelScope.launch {
            settingsManager.transformSettings(block)
        }
        // Propagate settings
        cn.guoyujie666.music.compose.ui.common.globalSourceNameType = updated.sourceNameType
        if (updated.isShowBluetoothLyric != settings.value.isShowBluetoothLyric) {
            playerController.bluetoothLyricEnabled = updated.isShowBluetoothLyric
        }
    }

    fun updatePlaylistGridColumns(columns: Int) {
        viewModelScope.launch { settingsManager.updatePlaylistGridColumns(columns) }
    }

    fun updatePlaybackCacheSize(sizeMb: String) {
        val size = sizeMb.toIntOrNull() ?: return
        viewModelScope.launch {
            settingsManager.updatePlaybackCacheSize(size)
        }
    }

    fun updateAppearanceMode(mode: AppearanceMode) {
        viewModelScope.launch { settingsManager.updateAppearanceMode(mode) }
    }

    fun updateAppUiScale(percent: Int) {
        viewModelScope.launch { settingsManager.updateAppUiScale(percent) }
    }

    fun updateAppFontSize(size: AppFontSize) {
        viewModelScope.launch { settingsManager.updateAppFontSize(size) }
    }

    fun updateThemeColors(block: ThemeColorSettings.() -> ThemeColorSettings) {
        viewModelScope.launch { settingsManager.updateThemeColors(block) }
    }

    fun updatePlayerCoverAnimation(animation: PlayerCoverAnimation) {
        viewModelScope.launch { settingsManager.updatePlayerCoverAnimation(animation) }
    }

    fun updateBackGestures(block: BackGestureSettings.() -> BackGestureSettings) {
        viewModelScope.launch { settingsManager.updateBackGestures(block) }
    }

    fun reopenDesktopLyric() = desktopLyrics.reopenAndResetPosition()

    fun updateDesktopLyric(block: AppSetting.() -> AppSetting) {
        viewModelScope.launch { settingsManager.updateDesktopLyricSettings(block) }
    }

    /** Replace current settings with imported ones. */
    fun applyImportedSettings(imported: AppSetting) {
        viewModelScope.launch {
            settingsManager.restoreSettings(imported)
        }
        cn.guoyujie666.music.compose.ui.common.globalSourceNameType = imported.sourceNameType
        playerController.bluetoothLyricEnabled = imported.isShowBluetoothLyric
    }
}
