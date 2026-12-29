package cn.guoyujie666.music.compose.wear.settings

import android.content.Context
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.PlayerBackgroundMode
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
import kotlin.math.pow

internal enum class WearScreenType(val key: String) {
    Auto("auto"),
    Round("round"),
    Square("square");

    companion object {
        fun fromKey(key: String?): WearScreenType = entries.firstOrNull { it.key == key } ?: Auto
    }
}

internal data class WearSettingsUiState(
    val screenType: WearScreenType = WearScreenType.Auto,
    val playQuality: Quality = KnownQualities._128K,
    val appVolume: Float = 1.0f,
    val audioOffloadEnabled: Boolean = false,
    val startupAutoPlay: Boolean = false,
    val savePlayTime: Boolean = true,
    val autoSkipFailedTrack: Boolean = true,
    val trialSongsAtTop: Boolean = false,
    val sourceNameType: String = "alias",
    val coverColorsEnabled: Boolean = true,
    val shareBackground: Boolean = false,
    val backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.FluidAgsl,
    val staticBlurStrength: Float = 0.5f,
    val appearanceMode: AppearanceMode = AppearanceMode.Dark,
    val langId: String? = null,
    val keepScreenOnLyrics: Boolean = false,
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
            appVolume = getAppVolume(),
            audioOffloadEnabled = isAudioOffloadEnabled(),
            autoSkipFailedTrack = prefs.getBoolean(KEY_AUTO_SKIP_FAILED, true),
            keepScreenOnLyrics = prefs.getBoolean(KEY_KEEP_SCREEN_ON_LYRICS, false),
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
                        trialSongsAtTop = setting.listAddMusicLocationType == "top",
                        startupAutoPlay = setting.startupAutoPlay,
                        savePlayTime = setting.isSavePlayTime,
                        sourceNameType = setting.sourceNameType,
                        coverColorsEnabled = setting.themeColors.coverColorsEnabled,
                        shareBackground = setting.themeColors.shareBackground,
                        backgroundMode = setting.themeColors.backgroundMode,
                        staticBlurStrength = setting.themeColors.staticBlurStrength,
                        appearanceMode = setting.appearanceMode,
                        langId = setting.langId,
                    )
                }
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

    fun getAppVolume(): Float = prefs.getFloat(KEY_APP_VOLUME, 1.0f).coerceIn(MIN_APP_VOLUME, 1.0f)

    fun setAppVolume(volume: Float) {
        val clamped = volume.coerceIn(MIN_APP_VOLUME, 1.0f)
        prefs.edit().putFloat(KEY_APP_VOLUME, clamped).apply()
        _uiState.update { it.copy(appVolume = clamped) }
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

    fun setKeepScreenOnLyrics(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON_LYRICS, enabled).apply()
        _uiState.update { it.copy(keepScreenOnLyrics = enabled) }
    }

    fun setSourceNameType(type: String) {
        updateCoreSetting { it.copy(sourceNameType = type) }
    }

    fun setCoverColorsEnabled(enabled: Boolean) {
        scope.launch {
            settingsManager.updateThemeColors { copy(coverColorsEnabled = enabled) }
        }
    }

    fun setShareBackground(enabled: Boolean) {
        scope.launch {
            settingsManager.updateThemeColors { copy(shareBackground = enabled) }
        }
    }

    fun setBackgroundMode(mode: PlayerBackgroundMode) {
        _uiState.update { it.copy(backgroundMode = mode) }
        scope.launch {
            settingsManager.updateThemeColors { copy(backgroundMode = mode) }
        }
    }

    fun setStaticBlurStrength(strength: Float) {
        val clamped = strength.coerceIn(0f, 1f)
        _uiState.update { it.copy(staticBlurStrength = clamped) }
        scope.launch {
            settingsManager.updateThemeColors { copy(staticBlurStrength = clamped) }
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
        cacheManager.setCacheLimitMb(limitMb)
        _uiState.update { it.copy(cacheLimitMb = cacheManager.cacheLimitMb()) }
        updateCoreSetting { it.copy(cacheSize = limitMb.toString()) }
        refreshCacheUsage()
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
            val current = settingsManager.getSettings()
            settingsManager.updateSettings(transform(current))
        }
    }

    companion object {
        internal const val PREFS_NAME = "wear_extra_settings"
        private const val KEY_SCREEN_TYPE = "screen_type"
        private const val KEY_APP_VOLUME = "app_volume"
        internal const val MIN_APP_VOLUME = 0.10f
        internal const val KEY_AUTO_SKIP_FAILED = "auto_skip_failed"
        internal const val KEY_SAVE_PLAY_TIME = "save_play_time"
        internal const val KEY_STARTUP_AUTO_PLAY = "startup_auto_play"
        internal const val KEY_KEEP_SCREEN_ON_LYRICS = "keep_screen_on_lyrics"

        /** Perceptual software gain curve (fraction^1.6) so lowering app volume feels smooth and effective. */
        internal fun softwareVolumeToGain(fraction: Float): Float =
            fraction.coerceIn(MIN_APP_VOLUME, 1.0f).toDouble().pow(1.6).toFloat().coerceIn(0.02f, 1.0f)
    }
}
