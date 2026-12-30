package cn.guoyujie666.music.compose.core.setting

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.guoyujie666.music.compose.core.R
import cn.guoyujie666.music.compose.core.model.PlayerCoverAnimation
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.AppUiScale
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.BackGestureSettings
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.model.ThemeColorSource
import cn.guoyujie666.music.compose.core.model.ThemeColorSpec
import cn.guoyujie666.music.compose.core.model.ThemeColorStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lx_settings",
    produceMigrations = { listOf(AppearancePreferenceMigration) },
)

/**
 * Settings persistence manager using DataStore.
 *
 * Ported from AsyncStorage-based settings in the RN app.
 * Uses Preferences DataStore (key-value) to maintain backward compatibility
 * with the flat key structure of AppSetting.
 *
 * Migration note: When upgrading from the RN app, a one-time migration
 * reads AsyncStorage @setting_v1 and writes to DataStore.
 */
@Singleton
class SettingsManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        // Preference keys matching the original flat dotted keys
        private val KEY_VERSION = stringPreferencesKey("version")
        private val KEY_APP_FONT_SIZE = stringPreferencesKey(AppFontSize.SETTING_KEY)
        private val KEY_APP_UI_SCALE = intPreferencesKey(AppUiScale.SETTING_KEY)
        private val KEY_THEME_SOURCE = stringPreferencesKey("appearance.colors.source")
        private val KEY_THEME_STYLE = stringPreferencesKey("appearance.colors.style")
        private val KEY_THEME_SPEC = stringPreferencesKey("appearance.colors.spec")
        private val KEY_COVER_COLORS = booleanPreferencesKey("appearance.colors.cover")
        private val KEY_DYNAMIC_BACKGROUND = booleanPreferencesKey("appearance.colors.dynamicBackground")
        private val KEY_DYNAMIC_COVER_COLORS = booleanPreferencesKey("appearance.colors.dynamicCoverColors")
        private val KEY_PLAYER_MESH_GRADIENT = booleanPreferencesKey("appearance.colors.playerMeshGradientEnabled")
        private val KEY_SHARE_BACKGROUND = booleanPreferencesKey("appearance.colors.shareBackground")
        private val KEY_PLAYER_COVER_ANIMATION = stringPreferencesKey("appearance.playerCoverAnimation")
        private val KEY_PREDICTIVE_BACK = booleanPreferencesKey("common.backGestures.predictiveBackEnabled")
        private val KEY_HORIZONTAL_BACK = booleanPreferencesKey("common.backGestures.horizontalBackEnabled")
        private val defaultBackGestures = BackGestureSettings()
        private val KEY_LANG_ID = stringPreferencesKey("common.langId")
        private val KEY_API_SOURCE = stringPreferencesKey("common.apiSource")
        private val KEY_SOURCE_NAME_TYPE = stringPreferencesKey("common.sourceNameType")
        private val KEY_SHARE_TYPE = stringPreferencesKey("common.shareType")
        private val KEY_IS_AGREE_PACT = booleanPreferencesKey("common.isAgreePact")
        private val KEY_AUTO_HIDE_PLAY_BAR = booleanPreferencesKey("common.autoHidePlayBar")
        private val KEY_DRAWER_LAYOUT_POSITION = stringPreferencesKey("common.drawerLayoutPosition")
        private val KEY_HOME_PAGE_SCROLL = booleanPreferencesKey("common.homePageScroll")
        private val KEY_ALLOW_PROGRESS_BAR_SEEK = booleanPreferencesKey("common.allowProgressBarSeek")
        private val KEY_SHOW_BACK_BTN = booleanPreferencesKey("common.showBackBtn")
        private val KEY_SHOW_EXIT_BTN = booleanPreferencesKey("common.showExitBtn")
        private val KEY_USE_SYSTEM_FILE_SELECTOR = booleanPreferencesKey("common.useSystemFileSelector")
        private val KEY_ALWAYS_KEEP_STATUSBAR_HEIGHT = booleanPreferencesKey("common.alwaysKeepStatusbarHeight")

        // Player
        private val KEY_STARTUP_AUTO_PLAY = booleanPreferencesKey("player.startupAutoPlay")
        private val KEY_STARTUP_PUSH_PLAY_DETAIL = booleanPreferencesKey("player.startupPushPlayDetailScreen")
        private val KEY_TOGGLE_PLAY_METHOD = stringPreferencesKey("player.togglePlayMethod")
        private val KEY_PLAY_QUALITY = stringPreferencesKey("player.playQuality")
        private val KEY_FAST_TOGGLE_SOURCE = booleanPreferencesKey("player.fastToggleSource")
        private val KEY_NETWORK_PLAY_QUALITY = booleanPreferencesKey("player.networkPlayQualityEnabled")
        private val KEY_WIFI_PLAY_QUALITY = stringPreferencesKey("player.wifiPlayQuality")
        private val KEY_MOBILE_PLAY_QUALITY = stringPreferencesKey("player.mobilePlayQuality")
        private val KEY_IS_SAVE_PLAY_TIME = booleanPreferencesKey("player.isSavePlayTime")
        private val KEY_VOLUME = floatPreferencesKey("player.volume")
        private val KEY_PLAYBACK_RATE = floatPreferencesKey("player.playbackRate")
        private val KEY_CACHE_SIZE = stringPreferencesKey("player.cacheSize")
        private val KEY_TIMEOUT_EXIT = stringPreferencesKey("player.timeoutExit")
        private val KEY_TIMEOUT_EXIT_PLAYED = booleanPreferencesKey("player.timeoutExitPlayed")
        private val KEY_IS_AUTO_CLEAN_PLAYED_LIST = booleanPreferencesKey("player.isAutoCleanPlayedList")
        private val KEY_IS_HANDLE_AUDIO_FOCUS = booleanPreferencesKey("player.isHandleAudioFocus")
        private val KEY_IS_ENABLE_AUDIO_OFFLOAD = booleanPreferencesKey("player.isEnableAudioOffload")
        private val KEY_IS_SHOW_LYRIC_TRANSLATION = booleanPreferencesKey("player.isShowLyricTranslation")
        private val KEY_IS_SHOW_LYRIC_ROMA = booleanPreferencesKey("player.isShowLyricRoma")
        private val KEY_IS_SHOW_NOTIFICATION_IMAGE = booleanPreferencesKey("player.isShowNotificationImage")
        private val KEY_IS_S2T = booleanPreferencesKey("player.isS2t")
        private val KEY_IS_SHOW_BLUETOOTH_LYRIC = booleanPreferencesKey("player.isShowBluetoothLyric")
        private val KEY_IS_SHOW_BLUETOOTH_FULL_LYRIC = booleanPreferencesKey("player.isShowBluetoothFullLyric")
        private val KEY_IS_SHOW_SUPER_LYRIC = booleanPreferencesKey("player.isShowSuperLyric")

        // Play Detail
        private val KEY_PLAYDETAIL_STYLE_ALIGN = stringPreferencesKey("playDetail.style.align")
        private val KEY_PLAYDETAIL_VERTICAL_LRC_FONT_SIZE = intPreferencesKey("playDetail.vertical.style.lrcFontSize")
        private val KEY_PLAYDETAIL_HORIZONTAL_LRC_FONT_SIZE = intPreferencesKey("playDetail.horizontal.style.lrcFontSize")
        private val KEY_PLAYDETAIL_IS_SHOW_LYRIC_PROGRESS = booleanPreferencesKey("playDetail.isShowLyricProgressSetting")
        private val KEY_PLAYDETAIL_LYRIC_FONT_SIZE = intPreferencesKey("playDetail.lyricFontSize")
        private val KEY_PLAYDETAIL_TRANS_FONT_SIZE = intPreferencesKey("playDetail.transFontSize")
        private val KEY_PLAYDETAIL_LYRIC_ALIGN = stringPreferencesKey("playDetail.lyricAlign")
        private val KEY_PLAYDETAIL_LYRIC_SEEK = booleanPreferencesKey("playDetail.lyricSeek")
        private val KEY_PLAYDETAIL_WORD_HIGHLIGHT = booleanPreferencesKey("playDetail.wordHighlight")
        private val KEY_PLAYDETAIL_WORD_HIGHLIGHT_STYLE = stringPreferencesKey("playDetail.wordHighlightStyle")
        private val KEY_PLAYDETAIL_DUET_LYRIC = booleanPreferencesKey("playDetail.duetLyric")

        // Desktop Lyric
        private val KEY_DESKTOP_LYRIC_ENABLE = booleanPreferencesKey("desktopLyric.enable")
        private val KEY_DESKTOP_LYRIC_IS_LOCK = booleanPreferencesKey("desktopLyric.isLock")
        private val KEY_DESKTOP_LYRIC_WIDTH = intPreferencesKey("desktopLyric.width")
        private val KEY_DESKTOP_LYRIC_MAX_LINE_NUM = intPreferencesKey("desktopLyric.maxLineNum")
        private val KEY_DESKTOP_LYRIC_IS_SINGLE_LINE = booleanPreferencesKey("desktopLyric.isSingleLine")
        private val KEY_DESKTOP_LYRIC_SHOW_TOGGLE_ANIMA = booleanPreferencesKey("desktopLyric.showToggleAnima")
        private val KEY_DESKTOP_LYRIC_FONT_SIZE = intPreferencesKey("desktopLyric.style.fontSize")
        private val KEY_DESKTOP_LYRIC_OPACITY = floatPreferencesKey("desktopLyric.style.opacity")
        private val KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY = floatPreferencesKey("desktopLyric.style.backgroundOpacity")
        private val KEY_DESKTOP_LYRIC_WORD_HIGHLIGHT = booleanPreferencesKey("desktopLyric.wordHighlight")
        private val KEY_DESKTOP_LYRIC_UNPLAY_COLOR = stringPreferencesKey("desktopLyric.style.lyricUnplayColor")
        private val KEY_DESKTOP_LYRIC_PLAYED_COLOR = stringPreferencesKey("desktopLyric.style.lyricPlayedColor")
        private val KEY_DESKTOP_LYRIC_SHADOW_COLOR = stringPreferencesKey("desktopLyric.style.lyricShadowColor")

        // Search
        private val KEY_SEARCH_IS_SHOW_HOT = booleanPreferencesKey("search.isShowHotSearch")
        private val KEY_SEARCH_IS_SHOW_HISTORY = booleanPreferencesKey("search.isShowHistorySearch")
        private val KEY_SEARCH_HISTORY_LIST = stringPreferencesKey("search.historyList")
        private val KEY_SEARCH_SOURCE = stringPreferencesKey("search.source")

        // Player save/restore
        private val KEY_SAVED_PLAY_INFO = stringPreferencesKey("player.savedPlayInfo")

        // List
        private val KEY_PLAYLIST_GRID_COLUMNS = intPreferencesKey("list.playlistGridColumns")
        private val KEY_LIST_IS_CLICK_PLAY = booleanPreferencesKey("list.isClickPlayList")
        private val KEY_LIST_IS_SHOW_SOURCE = booleanPreferencesKey("list.isShowSource")
        private val KEY_LIST_IS_SHOW_ALBUM_NAME = booleanPreferencesKey("list.isShowAlbumName")
        private val KEY_LIST_IS_SHOW_INTERVAL = booleanPreferencesKey("list.isShowInterval")
        private val KEY_LIST_IS_SAVE_SCROLL = booleanPreferencesKey("list.isSaveScrollLocation")
        private val KEY_LIST_ADD_MUSIC_LOCATION = stringPreferencesKey("list.addMusicLocationType")

        // Download
        private val KEY_DOWNLOAD_FILE_NAME = stringPreferencesKey("download.fileName")

        // Sync
        private val KEY_SYNC_ENABLE = booleanPreferencesKey("sync.enable")
        private val KEY_SYNC_IP = stringPreferencesKey("sync.ipAddress")
        private val KEY_SYNC_PORT = stringPreferencesKey("sync.port")
        private val KEY_SYNC_HISTORY = stringPreferencesKey("sync.history")
    }

    /**
     * Observe the full settings as a Flow.
     */
    val settingsFlow: Flow<AppSetting> = context.dataStore.data.map(::readSettings)

    val appearanceModeFlow: Flow<AppearanceMode> = context.dataStore.data
        .map(::readAppearanceMode)
        .distinctUntilChanged()

    private fun readAppearanceMode(prefs: Preferences): AppearanceMode {
        val saved = prefs[APPEARANCE_MODE_KEY]
        if (saved == null && context.resources.getBoolean(R.bool.default_dark_appearance)) return AppearanceMode.Dark
        return AppearanceMode.fromStorage(saved)
    }

    val backGesturesFlow: Flow<BackGestureSettings> = context.dataStore.data
        .map(::readBackGestures)
        .distinctUntilChanged()

    val appFontSizeFlow: Flow<AppFontSize> = context.dataStore.data
        .map { AppFontSize.fromStorage(it[KEY_APP_FONT_SIZE]) }
        .distinctUntilChanged()

    val appUiScaleFlow: Flow<Int> = context.dataStore.data
        .map { AppUiScale.normalize(it[KEY_APP_UI_SCALE]) }
        .distinctUntilChanged()

    val themeColorsFlow: Flow<ThemeColorSettings> = context.dataStore.data
        .map(::readThemeColors)
        .distinctUntilChanged()

    private fun readThemeColors(prefs: Preferences) = ThemeColorSettings(
        source = ThemeColorSource.entries.firstOrNull { it.name == prefs[KEY_THEME_SOURCE] } ?: ThemeColorSource.System,
        style = ThemeColorStyle.entries.firstOrNull { it.name == prefs[KEY_THEME_STYLE] } ?: ThemeColorStyle.TonalSpot,
        spec = ThemeColorSpec.entries.firstOrNull { it.name == prefs[KEY_THEME_SPEC] } ?: ThemeColorSpec.SPEC_2025,
        coverColorsEnabled = prefs[KEY_COVER_COLORS] ?: true,
        dynamicBackground = prefs[KEY_DYNAMIC_BACKGROUND] ?: false,
        dynamicCoverColors = prefs[KEY_DYNAMIC_COVER_COLORS] ?: false,
        playerMeshGradientEnabled = prefs[KEY_PLAYER_MESH_GRADIENT] ?: false,
        shareBackground = prefs[KEY_SHARE_BACKGROUND] ?: false,
    )

    private fun readBackGestures(prefs: Preferences) = BackGestureSettings(
        predictiveBackEnabled = prefs[KEY_PREDICTIVE_BACK] ?: defaultBackGestures.predictiveBackEnabled,
        horizontalBackEnabled = prefs[KEY_HORIZONTAL_BACK] ?: defaultBackGestures.horizontalBackEnabled,
    )

    private fun readSettings(prefs: Preferences): AppSetting =
        AppSetting(
            version = prefs[KEY_VERSION] ?: "2.0.0",
            appearanceMode = readAppearanceMode(prefs),
            appFontSize = AppFontSize.fromStorage(prefs[KEY_APP_FONT_SIZE]),
            appUiScalePercent = AppUiScale.normalize(prefs[KEY_APP_UI_SCALE]),
            playerCoverAnimation = PlayerCoverAnimation.entries.firstOrNull {
                it.name == prefs[KEY_PLAYER_COVER_ANIMATION]
            } ?: PlayerCoverAnimation.Zoom,
            backGestures = readBackGestures(prefs),
            themeColors = readThemeColors(prefs),
            langId = prefs[KEY_LANG_ID],
            apiSource = prefs[KEY_API_SOURCE] ?: KnownSources.KW,
            sourceNameType = prefs[KEY_SOURCE_NAME_TYPE] ?: "alias",
            shareType = prefs[KEY_SHARE_TYPE] ?: "system",
            isAgreePact = prefs[KEY_IS_AGREE_PACT] ?: false,
            autoHidePlayBar = prefs[KEY_AUTO_HIDE_PLAY_BAR] ?: true,
            drawerLayoutPosition = prefs[KEY_DRAWER_LAYOUT_POSITION] ?: "left",
            homePageScroll = prefs[KEY_HOME_PAGE_SCROLL] ?: true,
            allowProgressBarSeek = prefs[KEY_ALLOW_PROGRESS_BAR_SEEK] ?: false,
            showBackBtn = prefs[KEY_SHOW_BACK_BTN] ?: false,
            showExitBtn = prefs[KEY_SHOW_EXIT_BTN] ?: false,
            useSystemFileSelector = prefs[KEY_USE_SYSTEM_FILE_SELECTOR] ?: false,
            alwaysKeepStatusbarHeight = prefs[KEY_ALWAYS_KEEP_STATUSBAR_HEIGHT] ?: false,

            startupAutoPlay = prefs[KEY_STARTUP_AUTO_PLAY] ?: false,
            startupPushPlayDetailScreen = prefs[KEY_STARTUP_PUSH_PLAY_DETAIL] ?: false,
            togglePlayMethod = prefs[KEY_TOGGLE_PLAY_METHOD] ?: "listLoop",
            playQuality = prefs[KEY_PLAY_QUALITY] ?: KnownQualities._128K,
            fastToggleSource = prefs[KEY_FAST_TOGGLE_SOURCE] ?: true,
            networkPlayQualityEnabled = prefs[KEY_NETWORK_PLAY_QUALITY] ?: false,
            wifiPlayQuality = prefs[KEY_WIFI_PLAY_QUALITY],
            mobilePlayQuality = prefs[KEY_MOBILE_PLAY_QUALITY],
            isSavePlayTime = prefs[KEY_IS_SAVE_PLAY_TIME] ?: true,
            volume = prefs[KEY_VOLUME] ?: 1f,
            playbackRate = prefs[KEY_PLAYBACK_RATE] ?: 1f,
            cacheSize = prefs[KEY_CACHE_SIZE] ?: "500",
            timeoutExit = prefs[KEY_TIMEOUT_EXIT] ?: "",
            timeoutExitPlayed = prefs[KEY_TIMEOUT_EXIT_PLAYED] ?: false,
            isAutoCleanPlayedList = prefs[KEY_IS_AUTO_CLEAN_PLAYED_LIST] ?: false,
            isHandleAudioFocus = prefs[KEY_IS_HANDLE_AUDIO_FOCUS] ?: true,
            isEnableAudioOffload = prefs[KEY_IS_ENABLE_AUDIO_OFFLOAD] ?: false,
            isShowLyricTranslation = prefs[KEY_IS_SHOW_LYRIC_TRANSLATION] ?: true,
            isShowLyricRoma = prefs[KEY_IS_SHOW_LYRIC_ROMA] ?: false,
            isShowNotificationImage = prefs[KEY_IS_SHOW_NOTIFICATION_IMAGE] ?: true,
            isS2t = prefs[KEY_IS_S2T] ?: false,
            isShowBluetoothLyric = prefs[KEY_IS_SHOW_BLUETOOTH_LYRIC] ?: false,
            isShowBluetoothFullLyric = prefs[KEY_IS_SHOW_BLUETOOTH_FULL_LYRIC] ?: false,
            isShowSuperLyric = prefs[KEY_IS_SHOW_SUPER_LYRIC] ?: false,

            playDetailStyleAlign = prefs[KEY_PLAYDETAIL_STYLE_ALIGN] ?: "center",
            playDetailVerticalLrcFontSize = prefs[KEY_PLAYDETAIL_VERTICAL_LRC_FONT_SIZE] ?: 14,
            playDetailHorizontalLrcFontSize = prefs[KEY_PLAYDETAIL_HORIZONTAL_LRC_FONT_SIZE] ?: 18,
            playDetailIsShowLyricProgressSetting = prefs[KEY_PLAYDETAIL_IS_SHOW_LYRIC_PROGRESS] ?: true,
            lyricFontSize = prefs[KEY_PLAYDETAIL_LYRIC_FONT_SIZE] ?: 16,
            transFontSize = prefs[KEY_PLAYDETAIL_TRANS_FONT_SIZE] ?: 12,
            lyricAlign = prefs[KEY_PLAYDETAIL_LYRIC_ALIGN] ?: "center",
            lyricSeekEnabled = prefs[KEY_PLAYDETAIL_LYRIC_SEEK] ?: false,
            showDuetLyric = prefs[KEY_PLAYDETAIL_DUET_LYRIC] ?: true,
            showWordHighlight = prefs[KEY_PLAYDETAIL_WORD_HIGHLIGHT] ?: true,
            wordHighlightStyle = LyricWordHighlightStyles.normalize(
                prefs[KEY_PLAYDETAIL_WORD_HIGHLIGHT_STYLE] ?: LyricWordHighlightStyles.DEFAULT
            ),

            desktopLyricEnable = prefs[KEY_DESKTOP_LYRIC_ENABLE] ?: false,
            desktopLyricIsLock = prefs[KEY_DESKTOP_LYRIC_IS_LOCK] ?: false,
            desktopLyricWidth = prefs[KEY_DESKTOP_LYRIC_WIDTH] ?: 300,
            desktopLyricMaxLineNum = prefs[KEY_DESKTOP_LYRIC_MAX_LINE_NUM] ?: 5,
            desktopLyricIsSingleLine = prefs[KEY_DESKTOP_LYRIC_IS_SINGLE_LINE] ?: false,
            desktopLyricShowToggleAnima = prefs[KEY_DESKTOP_LYRIC_SHOW_TOGGLE_ANIMA] ?: false,
            desktopLyricFontSize = prefs[KEY_DESKTOP_LYRIC_FONT_SIZE] ?: 24,
            desktopLyricOpacity = prefs[KEY_DESKTOP_LYRIC_OPACITY] ?: 1f,
            desktopLyricBackgroundOpacity = prefs[KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY] ?: (189f / 255f),
            desktopLyricWordHighlight = prefs[KEY_DESKTOP_LYRIC_WORD_HIGHLIGHT] ?: false,
            desktopLyricUnplayColor = prefs[KEY_DESKTOP_LYRIC_UNPLAY_COLOR] ?: "#FFFFFF",
            desktopLyricPlayedColor = prefs[KEY_DESKTOP_LYRIC_PLAYED_COLOR] ?: "#4CAF50",
            desktopLyricShadowColor = prefs[KEY_DESKTOP_LYRIC_SHADOW_COLOR] ?: "#000000",

            searchIsShowHotSearch = prefs[KEY_SEARCH_IS_SHOW_HOT] ?: false,
            searchIsShowHistorySearch = prefs[KEY_SEARCH_IS_SHOW_HISTORY] ?: false,
            searchHistoryList = prefs[KEY_SEARCH_HISTORY_LIST] ?: "",
            searchSource = prefs[KEY_SEARCH_SOURCE] ?: "all",

            listIsClickPlayList = prefs[KEY_LIST_IS_CLICK_PLAY] ?: false,
            listIsShowSource = prefs[KEY_LIST_IS_SHOW_SOURCE] ?: false,
            listPlaylistGridColumns = normalizePlaylistGridColumns(prefs[KEY_PLAYLIST_GRID_COLUMNS]),
            listIsShowAlbumName = prefs[KEY_LIST_IS_SHOW_ALBUM_NAME] ?: false,
            listIsShowInterval = prefs[KEY_LIST_IS_SHOW_INTERVAL] ?: false,
            listIsSaveScrollLocation = prefs[KEY_LIST_IS_SAVE_SCROLL] ?: false,
            listAddMusicLocationType = storedListPosition(prefs[KEY_LIST_ADD_MUSIC_LOCATION]),

            downloadFileName = prefs[KEY_DOWNLOAD_FILE_NAME] ?: "歌名 - 歌手",
            syncEnable = prefs[KEY_SYNC_ENABLE] ?: false,
            syncIpAddress = prefs[KEY_SYNC_IP] ?: "",
            syncPort = prefs[KEY_SYNC_PORT] ?: "8088",
            syncHistory = syncHistoryEntries(prefs[KEY_SYNC_HISTORY].orEmpty()).joinToString(";")
        )

    /** Get current settings as a one-shot snapshot */
    suspend fun getSettings(): AppSetting = settingsFlow.first()

    /** Only the last duration and option are remembered; an active timer is process-local. */
    internal suspend fun updateSleepTimerPreferences(minutes: Int, finishCurrentTrack: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_TIMEOUT_EXIT] = minutes.toString()
            prefs[KEY_TIMEOUT_EXIT_PLAYED] = finishCurrentTrack
        }
    }

    suspend fun updateAppearanceMode(mode: AppearanceMode) {
        context.dataStore.edit { it[APPEARANCE_MODE_KEY] = mode.storageValue }
    }

    suspend fun updateAppFontSize(size: AppFontSize) {
        context.dataStore.edit { it[KEY_APP_FONT_SIZE] = size.storageValue }
    }

    suspend fun updateAppUiScale(percent: Int) {
        context.dataStore.edit { it[KEY_APP_UI_SCALE] = AppUiScale.normalize(percent) }
    }

    suspend fun updateThemeColors(block: ThemeColorSettings.() -> ThemeColorSettings) {
        context.dataStore.edit { prefs -> writeThemeColors(prefs, readThemeColors(prefs).block()) }
    }

    private fun writeThemeColors(prefs: MutablePreferences, settings: ThemeColorSettings) {
        prefs[KEY_THEME_SOURCE] = settings.source.name
        prefs[KEY_THEME_STYLE] = settings.style.name
        prefs[KEY_THEME_SPEC] = settings.spec.name
        prefs[KEY_COVER_COLORS] = settings.coverColorsEnabled
        prefs[KEY_DYNAMIC_BACKGROUND] = settings.dynamicBackground
        prefs[KEY_DYNAMIC_COVER_COLORS] = settings.dynamicCoverColors
        prefs[KEY_PLAYER_MESH_GRADIENT] = settings.playerMeshGradientEnabled
        prefs[KEY_SHARE_BACKGROUND] = settings.shareBackground
    }

    suspend fun updatePlayerCoverAnimation(animation: PlayerCoverAnimation) {
        context.dataStore.edit { it[KEY_PLAYER_COVER_ANIMATION] = animation.name }
    }

    suspend fun updateBackGestures(block: BackGestureSettings.() -> BackGestureSettings) {
        context.dataStore.edit { prefs -> writeBackGestures(prefs, readBackGestures(prefs).block()) }
    }

    private fun writeBackGestures(prefs: MutablePreferences, settings: BackGestureSettings) {
        prefs[KEY_PREDICTIVE_BACK] = settings.predictiveBackEnabled
        prefs[KEY_HORIZONTAL_BACK] = settings.horizontalBackEnabled
    }

    suspend fun updateSearchSource(source: String) {
        context.dataStore.edit { it[KEY_SEARCH_SOURCE] = source }
    }

    suspend fun updateSearchHistory(transform: (String) -> String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SEARCH_HISTORY_LIST] = transform(prefs[KEY_SEARCH_HISTORY_LIST].orEmpty())
        }
    }

    suspend fun updatePlaybackCacheSize(sizeMb: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_CACHE_SIZE] = sizeMb.coerceIn(0, 2048).toString()
        }
    }

    /** Appearance and gesture preferences use independent transactions. */
    suspend fun updateSettings(update: AppSetting) = context.dataStore.edit { prefs ->
        writeSettings(prefs, update)
    }

    /** Merge a field change against the current persisted value under the DataStore edit lock. */
    suspend fun transformSettings(block: AppSetting.() -> AppSetting) = context.dataStore.edit { prefs ->
        writeSettings(prefs, readSettings(prefs).block())
    }

    suspend fun updatePlaylistGridColumns(columns: Int) = context.dataStore.edit { prefs ->
        prefs[KEY_PLAYLIST_GRID_COLUMNS] = normalizePlaylistGridColumns(columns)
    }

    suspend fun restoreSettings(update: AppSetting) = context.dataStore.edit { prefs ->
        prefs[KEY_PLAYLIST_GRID_COLUMNS] = normalizePlaylistGridColumns(update.listPlaylistGridColumns)
        prefs[APPEARANCE_MODE_KEY] = update.appearanceMode.storageValue
        prefs[KEY_APP_FONT_SIZE] = update.appFontSize.storageValue
        prefs[KEY_APP_UI_SCALE] = AppUiScale.normalize(update.appUiScalePercent)
        prefs[KEY_PLAYER_COVER_ANIMATION] = update.playerCoverAnimation.name
        writeBackGestures(prefs, update.backGestures)
        writeThemeColors(prefs, update.themeColors)
        writeSettings(prefs, update)
    }

    private fun writeSettings(prefs: MutablePreferences, update: AppSetting) {
        prefs[KEY_VERSION] = update.version
        update.langId?.let { prefs[KEY_LANG_ID] = it } ?: prefs.remove(KEY_LANG_ID)
        prefs[KEY_API_SOURCE] = update.apiSource
        prefs[KEY_SOURCE_NAME_TYPE] = update.sourceNameType
        prefs[KEY_SHARE_TYPE] = update.shareType
        prefs[KEY_IS_AGREE_PACT] = update.isAgreePact
        prefs[KEY_AUTO_HIDE_PLAY_BAR] = update.autoHidePlayBar
        prefs[KEY_DRAWER_LAYOUT_POSITION] = update.drawerLayoutPosition
        prefs[KEY_HOME_PAGE_SCROLL] = update.homePageScroll
        prefs[KEY_ALLOW_PROGRESS_BAR_SEEK] = update.allowProgressBarSeek
        prefs[KEY_SHOW_BACK_BTN] = update.showBackBtn
        prefs[KEY_SHOW_EXIT_BTN] = update.showExitBtn
        prefs[KEY_USE_SYSTEM_FILE_SELECTOR] = update.useSystemFileSelector
        prefs[KEY_ALWAYS_KEEP_STATUSBAR_HEIGHT] = update.alwaysKeepStatusbarHeight

        prefs[KEY_STARTUP_AUTO_PLAY] = update.startupAutoPlay
        prefs[KEY_STARTUP_PUSH_PLAY_DETAIL] = update.startupPushPlayDetailScreen
        prefs[KEY_TOGGLE_PLAY_METHOD] = update.togglePlayMethod
        prefs[KEY_PLAY_QUALITY] = update.playQuality
        prefs[KEY_FAST_TOGGLE_SOURCE] = update.fastToggleSource
        prefs[KEY_NETWORK_PLAY_QUALITY] = update.networkPlayQualityEnabled
        update.wifiPlayQuality?.let { prefs[KEY_WIFI_PLAY_QUALITY] = it } ?: prefs.remove(KEY_WIFI_PLAY_QUALITY)
        update.mobilePlayQuality?.let { prefs[KEY_MOBILE_PLAY_QUALITY] = it } ?: prefs.remove(KEY_MOBILE_PLAY_QUALITY)
        prefs[KEY_IS_SAVE_PLAY_TIME] = update.isSavePlayTime
        prefs[KEY_VOLUME] = update.volume
        prefs[KEY_PLAYBACK_RATE] = update.playbackRate
        prefs[KEY_CACHE_SIZE] = update.cacheSize
        prefs[KEY_TIMEOUT_EXIT] = update.timeoutExit
        prefs[KEY_TIMEOUT_EXIT_PLAYED] = update.timeoutExitPlayed
        prefs[KEY_IS_AUTO_CLEAN_PLAYED_LIST] = update.isAutoCleanPlayedList
        prefs[KEY_IS_HANDLE_AUDIO_FOCUS] = update.isHandleAudioFocus
        prefs[KEY_IS_ENABLE_AUDIO_OFFLOAD] = update.isEnableAudioOffload
        prefs[KEY_IS_SHOW_LYRIC_TRANSLATION] = update.isShowLyricTranslation
        prefs[KEY_IS_SHOW_LYRIC_ROMA] = update.isShowLyricRoma
        prefs[KEY_IS_SHOW_NOTIFICATION_IMAGE] = update.isShowNotificationImage
        prefs[KEY_IS_S2T] = update.isS2t
        prefs[KEY_IS_SHOW_BLUETOOTH_LYRIC] = update.isShowBluetoothLyric
        prefs[KEY_IS_SHOW_BLUETOOTH_FULL_LYRIC] = update.isShowBluetoothFullLyric
        prefs[KEY_IS_SHOW_SUPER_LYRIC] = update.isShowSuperLyric

        prefs[KEY_PLAYDETAIL_STYLE_ALIGN] = update.playDetailStyleAlign
        prefs[KEY_PLAYDETAIL_VERTICAL_LRC_FONT_SIZE] = update.playDetailVerticalLrcFontSize
        prefs[KEY_PLAYDETAIL_HORIZONTAL_LRC_FONT_SIZE] = update.playDetailHorizontalLrcFontSize
        prefs[KEY_PLAYDETAIL_IS_SHOW_LYRIC_PROGRESS] = update.playDetailIsShowLyricProgressSetting
        prefs[KEY_PLAYDETAIL_LYRIC_FONT_SIZE] = update.lyricFontSize
        prefs[KEY_PLAYDETAIL_TRANS_FONT_SIZE] = update.transFontSize
        prefs[KEY_PLAYDETAIL_LYRIC_ALIGN] = update.lyricAlign
        prefs[KEY_PLAYDETAIL_LYRIC_SEEK] = update.lyricSeekEnabled
        prefs[KEY_PLAYDETAIL_DUET_LYRIC] = update.showDuetLyric
        prefs[KEY_PLAYDETAIL_WORD_HIGHLIGHT] = update.showWordHighlight
        prefs[KEY_PLAYDETAIL_WORD_HIGHLIGHT_STYLE] = LyricWordHighlightStyles.normalize(update.wordHighlightStyle)

        writeDesktopLyricSettings(prefs, update)

        prefs[KEY_SEARCH_IS_SHOW_HOT] = update.searchIsShowHotSearch
        prefs[KEY_SEARCH_IS_SHOW_HISTORY] = update.searchIsShowHistorySearch
        prefs[KEY_SEARCH_HISTORY_LIST] = update.searchHistoryList
        prefs[KEY_SEARCH_SOURCE] = update.searchSource

        prefs[KEY_LIST_IS_CLICK_PLAY] = update.listIsClickPlayList
        prefs[KEY_LIST_IS_SHOW_SOURCE] = update.listIsShowSource
        prefs[KEY_LIST_IS_SHOW_ALBUM_NAME] = update.listIsShowAlbumName
        prefs[KEY_LIST_IS_SHOW_INTERVAL] = update.listIsShowInterval
        prefs[KEY_LIST_IS_SAVE_SCROLL] = update.listIsSaveScrollLocation
        prefs[KEY_LIST_ADD_MUSIC_LOCATION] = storedListPosition(update.listAddMusicLocationType)

        prefs[KEY_DOWNLOAD_FILE_NAME] = update.downloadFileName
        prefs[KEY_SYNC_ENABLE] = update.syncEnable
        prefs[KEY_SYNC_IP] = update.syncIpAddress
        prefs[KEY_SYNC_PORT] = update.syncPort
        prefs[KEY_SYNC_HISTORY] = syncHistoryEntries(update.syncHistory).joinToString(";")
    }

    /** Apply desktop lyric edits to the latest preferences without overwriting other settings. */
    suspend fun updateDesktopLyricSettings(block: AppSetting.() -> AppSetting) = context.dataStore.edit { prefs ->
        writeDesktopLyricSettings(prefs, readSettings(prefs).block())
    }

    private fun writeDesktopLyricSettings(prefs: androidx.datastore.preferences.core.MutablePreferences, update: AppSetting) {
        prefs[KEY_DESKTOP_LYRIC_ENABLE] = update.desktopLyricEnable
        prefs[KEY_DESKTOP_LYRIC_IS_LOCK] = update.desktopLyricIsLock
        prefs[KEY_DESKTOP_LYRIC_WIDTH] = update.desktopLyricWidth
        prefs[KEY_DESKTOP_LYRIC_MAX_LINE_NUM] = update.desktopLyricMaxLineNum
        prefs[KEY_DESKTOP_LYRIC_IS_SINGLE_LINE] = update.desktopLyricIsSingleLine
        prefs[KEY_DESKTOP_LYRIC_SHOW_TOGGLE_ANIMA] = update.desktopLyricShowToggleAnima
        prefs[KEY_DESKTOP_LYRIC_FONT_SIZE] = update.desktopLyricFontSize
        prefs[KEY_DESKTOP_LYRIC_OPACITY] = update.desktopLyricOpacity
        prefs[KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY] = update.desktopLyricBackgroundOpacity
        prefs[KEY_DESKTOP_LYRIC_WORD_HIGHLIGHT] = update.desktopLyricWordHighlight
        prefs[KEY_DESKTOP_LYRIC_UNPLAY_COLOR] = update.desktopLyricUnplayColor
        prefs[KEY_DESKTOP_LYRIC_PLAYED_COLOR] = update.desktopLyricPlayedColor
        prefs[KEY_DESKTOP_LYRIC_SHADOW_COLOR] = update.desktopLyricShadowColor
    }
}
