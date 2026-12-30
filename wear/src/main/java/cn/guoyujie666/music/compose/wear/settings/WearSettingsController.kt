package cn.guoyujie666.music.compose.wear.settings

import android.content.Context
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.BuildConfig
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class WearScreenType(val key: String) {
    Auto("auto"),
    Round("round"),
    Square("square");

    companion object {
        fun fromKey(key: String?): WearScreenType = entries.firstOrNull { it.key == key } ?: Auto
    }
}

internal enum class WearPlayerCrownMode(val key: String) {
    AudioVolume("volume"),
    SeekProgress("seek");

    companion object {
        fun fromKey(key: String?): WearPlayerCrownMode = entries.firstOrNull { it.key == key } ?: AudioVolume
    }
}

internal data class WearSettingsUiState(
    val screenType: WearScreenType = WearScreenType.Auto,
    val playQuality: Quality = KnownQualities._128K,
    val fastToggleSource: Boolean = true,
    val audioOffloadEnabled: Boolean = false,
    val startupAutoPlay: Boolean = false,
    val savePlayTime: Boolean = true,
    val autoSkipFailedTrack: Boolean = true,
    val trialSongsAtTop: Boolean = false,
    val sourceNameType: String = "alias",
    val coverColorsEnabled: Boolean = true,
    val shareBackground: Boolean = false,
    val coverFlowEnabled: Boolean = false,
    val fluidBackgroundEnabled: Boolean = false,
    val showBatteryPercent: Boolean = false,
    val playerCrownMode: WearPlayerCrownMode = WearPlayerCrownMode.AudioVolume,
    val appearanceMode: AppearanceMode = AppearanceMode.Dark,
    val langId: String? = null,
    val cacheLimitMb: Int = WearPlaybackCacheManager.DEFAULT_LIMIT_MB,
    val cacheUsageBytes: Long = 0L,
    val versionName: String = BuildConfig.VERSION_NAME,
)

@Singleton
internal class WearSettingsController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsManager: SettingsManager,
    private val cacheManager: WearPlaybackCacheManager,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(
        WearSettingsUiState(
            screenType = WearScreenType.fromKey(prefs.getString(KEY_SCREEN_TYPE, null)),
            audioOffloadEnabled = isAudioOffloadEnabled(),
            coverFlowEnabled = prefs.getBoolean(KEY_COVER_FLOW, false),
            fluidBackgroundEnabled = prefs.getBoolean(KEY_FLUID_BACKGROUND, false),
            showBatteryPercent = prefs.getBoolean(KEY_SHOW_BATTERY_PERCENT, false),
            playerCrownMode = WearPlayerCrownMode.fromKey(prefs.getString(KEY_PLAYER_CROWN_MODE, null)),
            autoSkipFailedTrack = prefs.getBoolean(KEY_AUTO_SKIP_FAILED, true),
            cacheLimitMb = cacheManager.cacheLimitMb(),
        ),
    )
    val uiState: StateFlow<WearSettingsUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            settingsManager.settingsFlow.collect { setting ->
                _uiState.update { cur ->
                    cur.copy(
                        playQuality = setting.playQuality,
                        fastToggleSource = setting.fastToggleSource,
                        trialSongsAtTop = setting.listAddMusicLocationType == "top",
                        startupAutoPlay = setting.startupAutoPlay,
                        savePlayTime = setting.isSavePlayTime,
                        sourceNameType = setting.sourceNameType,
                        coverColorsEnabled = setting.themeColors.coverColorsEnabled,
                        shareBackground = setting.themeColors.shareBackground,
                        appearanceMode = setting.appearanceMode,
                        langId = setting.langId,
                    )
                }
            }
        }
        scope.launch {
            cacheManager.cacheLimitFlow.collect { limit ->
                // Activity.onStart already refreshes usage. Do not scan the
                // same cache again at injection for the initial unchanged limit.
                if (limit == _uiState.value.cacheLimitMb) return@collect
                val usage = cacheManager.currentUsageBytes()
                _uiState.update { it.copy(cacheLimitMb = limit, cacheUsageBytes = usage) }
            }
        }
    }

    fun refreshCacheUsage() {
        scope.launch {
            val usage = cacheManager.currentUsageBytes()
            _uiState.update { it.copy(cacheUsageBytes = usage, cacheLimitMb = cacheManager.cacheLimitMb()) }
        }
    }

    fun setTrialSongsAtTop(enabled: Boolean) {
        updateCoreSetting { it.copy(listAddMusicLocationType = if (enabled) "top" else "bottom") }
    }

    fun setPlayQuality(quality: Quality) {
        updateCoreSetting { it.copy(playQuality = quality) }
    }

    fun setFastToggleSource(enabled: Boolean) {
        updateCoreSetting { it.copy(fastToggleSource = enabled) }
    }

    // Legacy queue snapshots encoded true even when the user never opted in.
    fun isAudioOffloadEnabled(): Boolean = prefs.getBoolean("audio_offload_opt_in", false)

    fun setAudioOffload(enabled: Boolean) {
        prefs.edit().putBoolean("audio_offload_opt_in", enabled).apply()
        _uiState.update { it.copy(audioOffloadEnabled = enabled) }
        updateCoreSetting { it.copy(isEnableAudioOffload = enabled) }
    }

    fun setStartupAutoPlay(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STARTUP_AUTO_PLAY, enabled).apply()
        updateCoreSetting { it.copy(startupAutoPlay = enabled) }
    }

    fun setSavePlayTime(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAVE_PLAY_TIME, enabled).apply()
        updateCoreSetting { it.copy(isSavePlayTime = enabled) }
    }

    fun setAutoSkipFailedTrack(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SKIP_FAILED, enabled).apply()
        _uiState.update { it.copy(autoSkipFailedTrack = enabled) }
    }

    fun setSourceNameType(type: String) {
        updateCoreSetting { it.copy(sourceNameType = type) }
    }

    fun setCoverColorsEnabled(enabled: Boolean) {
        scope.launch {
            settingsManager.updateThemeColors { copy(coverColorsEnabled = enabled) }
        }
    }

    fun setShowBatteryPercent(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_BATTERY_PERCENT, enabled).apply()
        _uiState.update { it.copy(showBatteryPercent = enabled) }
    }

    fun setFluidBackgroundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLUID_BACKGROUND, enabled).apply()
        _uiState.update { it.copy(fluidBackgroundEnabled = enabled) }
    }

    fun setCoverFlowEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COVER_FLOW, enabled).apply()
        _uiState.update { it.copy(coverFlowEnabled = enabled) }
    }

    fun setPlayerCrownMode(mode: WearPlayerCrownMode) {
        prefs.edit().putString(KEY_PLAYER_CROWN_MODE, mode.key).apply()
        _uiState.update { it.copy(playerCrownMode = mode) }
    }

    fun setShareBackground(enabled: Boolean) {
        scope.launch {
            settingsManager.updateThemeColors { copy(shareBackground = enabled) }
        }
    }

    fun setScreenType(type: WearScreenType) {
        prefs.edit().putString(KEY_SCREEN_TYPE, type.key).apply()
        _uiState.update { it.copy(screenType = type) }
    }

    fun setAppearanceMode(mode: AppearanceMode) {
        scope.launch {
            settingsManager.updateAppearanceMode(mode)
        }
    }

    fun setLanguage(langId: String?) {
        updateCoreSetting { it.copy(langId = langId) }
    }

    fun setCacheLimitMb(limitMb: Int) {
        scope.launch { cacheManager.setCacheLimitMb(limitMb) }
    }

    fun clearPlaybackCache() {
        scope.launch {
            val remaining = cacheManager.clearCache()
            _uiState.update { it.copy(cacheUsageBytes = remaining) }
        }
    }

    fun isAutoSkipFailedEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_SKIP_FAILED, true)
    fun isSavePlayTimeEnabled(): Boolean = prefs.getBoolean(KEY_SAVE_PLAY_TIME, true)
    fun isStartupAutoPlayEnabled(): Boolean = prefs.getBoolean(KEY_STARTUP_AUTO_PLAY, false)

    private fun updateCoreSetting(transform: (cn.guoyujie666.music.compose.core.model.AppSetting) -> cn.guoyujie666.music.compose.core.model.AppSetting) {
        scope.launch {
            settingsManager.transformSettings { transform(this) }
        }
    }

    companion object {
        internal const val PREFS_NAME = "wear_extra_settings"
        private const val KEY_FLUID_BACKGROUND = "fluid_player_background"
        private const val KEY_COVER_FLOW = "cover_flow_enabled"
        private const val KEY_SHOW_BATTERY_PERCENT = "show_battery_percent"
        private const val KEY_PLAYER_CROWN_MODE = "player_crown_mode"
        private const val KEY_SCREEN_TYPE = "screen_type"
        internal const val KEY_AUTO_SKIP_FAILED = "auto_skip_failed"
        internal const val KEY_SAVE_PLAY_TIME = "save_play_time"
        internal const val KEY_STARTUP_AUTO_PLAY = "startup_auto_play"
    }
}
