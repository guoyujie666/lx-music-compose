package cn.guoyujie666.music.compose.wear

import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.dynamicColorScheme
import androidx.wear.compose.navigation3.rememberSwipeDismissableSceneStrategy
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.core.player.ProbedStream
import cn.guoyujie666.music.compose.wear.comment.WearCommentImagePreviewScreen
import cn.guoyujie666.music.compose.wear.comment.WearCommentScreen
import cn.guoyujie666.music.compose.wear.discover.WearDiscoverHomeScreen
import cn.guoyujie666.music.compose.wear.discover.WearLeaderboardDetailScreen
import cn.guoyujie666.music.compose.wear.discover.WearLeaderboardScreen
import cn.guoyujie666.music.compose.wear.discover.WearLeaderboardUiState
import cn.guoyujie666.music.compose.wear.discover.WearOnlinePlaylistScreen
import cn.guoyujie666.music.compose.wear.discover.WearOnlinePlaylistUiState
import cn.guoyujie666.music.compose.wear.discover.WearPlazaUiState
import cn.guoyujie666.music.compose.wear.discover.WearSearchScreen
import cn.guoyujie666.music.compose.wear.discover.WearSearchTab
import cn.guoyujie666.music.compose.wear.discover.WearSearchUiState
import cn.guoyujie666.music.compose.wear.discover.WearSongListPlazaScreen
import cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy
import cn.guoyujie666.music.compose.wear.download.WearDownloadPolicyScreen
import cn.guoyujie666.music.compose.wear.download.WearDownloadScreen
import cn.guoyujie666.music.compose.wear.download.WearDownloadUiState
import cn.guoyujie666.music.compose.wear.download.WearDownloadedFile
import cn.guoyujie666.music.compose.wear.filepicker.WearFileEntry
import cn.guoyujie666.music.compose.wear.filepicker.WearFileFilter
import cn.guoyujie666.music.compose.wear.filepicker.WearFilePickerMode
import cn.guoyujie666.music.compose.wear.filepicker.WearFilePickerScreen
import cn.guoyujie666.music.compose.wear.filepicker.WearStorageRoot
import cn.guoyujie666.music.compose.wear.library.PickPlaylistScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistActionsScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistDetailScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistDuplicatesScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistListScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistMultiSelectScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistReorderScreen
import cn.guoyujie666.music.compose.wear.library.PlaylistSortScreen
import cn.guoyujie666.music.compose.wear.library.SongDetailScreen
import cn.guoyujie666.music.compose.wear.library.WearBackupActionResult
import cn.guoyujie666.music.compose.wear.library.WearBackupKind
import cn.guoyujie666.music.compose.wear.library.WearBackupScreen
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearSortField
import cn.guoyujie666.music.compose.wear.library.WearSortOrder
import cn.guoyujie666.music.compose.wear.library.toLocalMusicInfoFallback
import cn.guoyujie666.music.compose.wear.library.toMusicInfo
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsScreen
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsSettings
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsSettingsScreen
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsUiState
import cn.guoyujie666.music.compose.wear.settings.WearAboutScreen
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.wear.settings.WearUpdateScreen
import cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearPlaybackSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import cn.guoyujie666.music.compose.wear.settings.WearSettingsHomeScreen
import cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState
import cn.guoyujie666.music.compose.wear.settings.WearSourceSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearStorageSettingsScreen
import cn.guoyujie666.music.compose.wear.sync.WearLanPairingScreen
import cn.guoyujie666.music.compose.wear.sync.WearOfflinePullScreen
import cn.guoyujie666.music.compose.wear.sync.WearSyncHomeScreen
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wear.sync.toWearPlaybackState
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wear.userapi.SourceSwitchScreen
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiScreen
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiUiState
import cn.guoyujie666.music.compose.wearsync.DiscoveredLanPeer
import cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
internal data object PlayerRoute : NavKey

@Serializable
internal data object QueueRoute : NavKey

@Serializable
internal data object LocalLibraryRoute : NavKey

@Serializable
internal data object PlayerOptionsRoute : NavKey

@Serializable
internal data object SongQualityRoute : NavKey

@Serializable
internal data object PlayerVolumeRoute : NavKey

@Serializable
internal data object SeekSpeedRoute : NavKey

@Serializable
internal data object SleepTimerRoute : NavKey

@Serializable
internal data class FilePickerRoute(
    val purpose: String = FILE_PICKER_BROWSE,
    val singleListId: String? = null,
) : NavKey

@Serializable
internal data object PlaylistListRoute : NavKey

@Serializable
internal data class PlaylistDetailRoute(val listId: String) : NavKey

@Serializable
internal data class PlaylistActionsRoute(val listId: String) : NavKey

@Serializable
internal data class PlaylistSortRoute(val listId: String) : NavKey

@Serializable
internal data class PlaylistReorderRoute(val listId: String) : NavKey

@Serializable
internal data class PlaylistMultiSelectRoute(val listId: String) : NavKey

@Serializable
internal data class PlaylistDuplicatesRoute(val listId: String) : NavKey

@Serializable
internal data class SongDetailRoute(val followPlayback: Boolean = false) : NavKey

@Serializable
internal data class PickPlaylistRoute(
    val isMove: Boolean = false,
    val sourceListId: String? = null,
) : NavKey

@Serializable
internal data object BackupRoute : NavKey

@Serializable
internal data object DiscoverHomeRoute : NavKey

@Serializable
internal data object SearchRoute : NavKey

@Serializable
internal data object PlazaRoute : NavKey

@Serializable
internal data object OnlinePlaylistRoute : NavKey

@Serializable
internal data object LeaderboardRoute : NavKey

@Serializable
internal data object LeaderboardDetailRoute : NavKey

@Serializable
internal data object UserApiRoute : NavKey

@Serializable
internal data object SourceSwitchRoute : NavKey

@Serializable
internal data object LyricsSettingsRoute : NavKey

@Serializable
internal data object CommentsRoute : NavKey

@Serializable
internal data object CommentImagePreviewRoute : NavKey

@Serializable
internal data object DownloadsRoute : NavKey

@Serializable
internal data object DownloadPolicyRoute : NavKey

@Serializable
internal data object SettingsHomeRoute : NavKey

@Serializable
internal data object PlaybackSettingsRoute : NavKey

@Serializable
internal data object SourceSettingsRoute : NavKey

@Serializable
internal data object AppearanceSettingsRoute : NavKey

@Serializable
internal data object StorageSettingsRoute : NavKey

@Serializable
internal data object AboutRoute : NavKey

@Serializable
internal data object CheckUpdatesRoute : NavKey

@Serializable
internal data object SyncHomeRoute : NavKey

@Serializable
internal data object LanPairingRoute : NavKey

@Serializable
internal data object OfflinePullRoute : NavKey

internal const val FILE_PICKER_BROWSE = "browse"
internal const val FILE_PICKER_IMPORT_BACKUP = "import_backup"
internal const val FILE_PICKER_IMPORT_SCRIPT = "import_script"
internal const val FILE_PICKER_EXPORT_ALL_DATA = "export_all_data"
internal const val FILE_PICKER_EXPORT_ALL_LISTS = "export_all_lists"
internal const val FILE_PICKER_EXPORT_SINGLE_LIST = "export_single_list"
internal const val FILE_PICKER_EXPORT_SETTINGS = "export_settings"

internal data class WearTrack(
    val title: String,
    val artist: String,
    val artworkUri: String? = null,
    val mediaId: String? = null,
)

internal data class WearPlaybackState(
    val currentTrack: WearTrack? = null,
    val currentOnlineSong: MusicInfo? = null,
    val queue: List<WearTrack> = emptyList(),
    val currentQueueIndex: Int? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val canSkipPrevious: Boolean = false,
    val canSkipNext: Boolean = false,
    val isReady: Boolean = false,
    val error: WearPlaybackError? = null,
    val currentMediaId: String? = null,
    val playMode: WearPlayMode = WearPlayMode.ListLoop,
    val playbackSpeed: Float = 1f,
    val audioOffloadEnabled: Boolean = false,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val sleepTimerDefaultMinutes: Int = 30,
    val sleepTimerFinishTrack: Boolean = false,
    val isBuffering: Boolean = false,
    val playbackErrorCode: Int? = null,
    val remoteSampleTimeMs: Long? = null,
    val seekRevision: Long = 0L,
    val currentQuality: Quality? = null,
    val isMediaReady: Boolean = false,
) {
    val progress: Float?
        get() = durationMs.takeIf { currentTrack != null && it > 0L }?.let {
            (positionMs.coerceIn(0L, it).toDouble() / it).toFloat()
        }
}

internal enum class WearPlaybackError { SessionUnavailable, ReadFailed }

internal sealed interface WearPlaybackAction {
    data object TogglePlaying : WearPlaybackAction
    data object Previous : WearPlaybackAction
    data object Next : WearPlaybackAction
    data object CyclePlayMode : WearPlaybackAction
    data class SetPlayMode(val mode: WearPlayMode) : WearPlaybackAction
    data class SeekTo(val positionMs: Long) : WearPlaybackAction
    data class SeekBy(val deltaMs: Long) : WearPlaybackAction
    data class SetSpeed(val speed: Float) : WearPlaybackAction
    data class SetAudioOffload(val enabled: Boolean) : WearPlaybackAction
    data class StartSleepTimer(val minutes: Int, val finishCurrentTrack: Boolean) : WearPlaybackAction
    data object CancelSleepTimer : WearPlaybackAction
    data class PlayQueueItem(val index: Int) : WearPlaybackAction
    data class RemoveQueueItem(val index: Int) : WearPlaybackAction
}

internal data class WearPlaylistCallbacks(
    val onCreatePlaylist: (String) -> String? = { null },
    val onRenamePlaylist: (String, String) -> Unit = { _, _ -> },
    val onDeletePlaylist: (String) -> Unit = {},
    val onToggleLove: (MusicInfo) -> Unit = {},
    val onAddSongsToPlaylist: (String, List<MusicInfo>) -> Unit = { _, _ -> },
    val onMoveSongs: (String, String, List<MusicInfo>) -> Unit = { _, _, _ -> },
    val onRemoveSong: (String, String) -> Unit = { _, _ -> },
    val onRemoveSongs: (String, Set<String>) -> Unit = { _, _ -> },
    val onSortPlaylist: (String, WearSortField, WearSortOrder) -> Unit = { _, _, _ -> },
    val onSaveReorder: (String, List<MusicInfo>) -> Unit = { _, _ -> },
    val onCleanDuplicates: (String, Set<Int>) -> Unit = { _, _ -> },
    val onPlayPlaylistSongs: (List<MusicInfo>, Int, Boolean) -> Boolean = { _, _, _ -> false },
    val onAddMusicPlayNext: (MusicInfo) -> Boolean = { false },
    val resolveArtwork: suspend (MusicInfo) -> String? = { null },
    val onPlayCoverFlowSongs: (List<MusicInfo>, Int, WearTrack, Boolean) -> Unit = { _, _, _, _ -> },
    val onRetryCoverFlow: () -> Unit = {},
    val onCancelCoverFlow: () -> Unit = {},
    val onExportBackup: (WearBackupKind, File, String?) -> Unit = { _, _, _ -> },
    val onImportBackup: (File) -> Unit = {},
)

internal data class WearPhase3State(
    val userApi: WearUserApiUiState = WearUserApiUiState(),
    val search: WearSearchUiState = WearSearchUiState(),
    val plaza: WearPlazaUiState = WearPlazaUiState(),
    val onlinePlaylist: WearOnlinePlaylistUiState = WearOnlinePlaylistUiState(),
    val leaderboard: WearLeaderboardUiState = WearLeaderboardUiState(),
    val lyrics: WearLyricsUiState = WearLyricsUiState(),
    val comments: SongCommentsState = SongCommentsState(),
    val sourceSwitchOrigin: MusicInfo? = null,
    val sourceSwitchAlternatives: List<MusicInfo> = emptyList(),
    val sourceSwitchLoading: Boolean = false,
    val knownOnlineSongs: Map<String, MusicInfo> = emptyMap(),
    val needsCustomSourcePrompt: Boolean = false,
    val openNowPlaying: Boolean = false,
    val coverFlowPending: WearCoverFlowPending? = null,
) {
    val activeUserApiName: String?
        get() = userApi.apis.firstOrNull { it.id == userApi.activeId }?.name
}

internal data class WearPhase3Callbacks(
    val onImportScriptFile: (File) -> Unit = {},
    val onImportScriptUrl: (String) -> Unit = {},
    val onSelectUserApi: (String) -> Unit = {},
    val onDeleteUserApi: (String) -> Unit = {},
    val onReleaseUserApiEngine: () -> Unit = {},
    val onDismissUserApiUpdateAlert: () -> Unit = {},
    val onDismissNoCustomSourcePrompt: () -> Unit = {},
    val onNowPlayingShown: () -> Unit = {},
    val watchPositionMs: (() -> Long?)? = null,
    val probeQuality: suspend (MusicInfo, Quality) -> ProbedStream? = { _, _ -> null },
    val onSelectSongQuality: (String, Quality, String?) -> Boolean = { _, _, _ -> false },
    val onEnsureHotSearch: () -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onClearSearch: () -> Unit = {},
    val fetchSearchSuggestions: suspend (String, String) -> List<String> = { _, _ -> emptyList() },
    val onSearchLoadMore: () -> Unit = {},
    val onSwitchSearchTab: (WearSearchTab) -> Unit = {},
    val onCycleSearchSource: () -> Unit = {},
    val onClearSearchHistory: () -> Unit = {},
    val onLoadPlaza: () -> Unit = {},
    val onPlazaLoadMore: () -> Unit = {},
    val onCyclePlazaSource: () -> Unit = {},
    val onTogglePlazaSort: () -> Unit = {},
    val onSelectPlazaTag: (String, String) -> Unit = { _, _ -> },
    val onOpenSongList: (String, String, String, String?) -> Unit = { _, _, _, _ -> },
    val onOpenSongListByInput: (String) -> Boolean = { false },
    val onToggleCollectOnlinePlaylist: () -> Unit = {},
    val onSyncCollectedOnlinePlaylist: () -> Unit = {},
    val onLoadMoreOnlinePlaylist: () -> Unit = {},
    val onLoadLeaderboards: () -> Unit = {},
    val onCycleLeaderboardSource: () -> Unit = {},
    val onOpenLeaderboardBoard: (LeaderboardItem) -> Unit = {},
    val onLoadMoreLeaderboardSongs: () -> Unit = {},
    val onUpdateLyricsSettings: ((WearLyricsSettings) -> WearLyricsSettings) -> Unit = {},
    val onSelectCommentSong: (MusicInfo?) -> Unit = {},
    val onRefreshComments: (CommentSort) -> Unit = {},
    val onLoadMoreComments: (CommentSort) -> Unit = {},
    val onRetryComments: (CommentSort) -> Unit = {},
    val onStartSourceSwitch: (MusicInfo) -> Unit = {},
    val onSelectAlternativeSource: (MusicInfo) -> Unit = {},
    val onPlaySearchSong: (List<MusicInfo>, Int) -> Unit = { _, _ -> },
    val onPlayTrialSong: (List<MusicInfo>, Int) -> Unit = { _, _ -> },
    val onPlayOnlineSongs: (List<MusicInfo>, Int) -> Unit = { _, _ -> },
    val onAddOnlinePlayNext: (MusicInfo) -> Unit = {},
)

internal data class WearPhase4State(
    val autoCheck: Boolean = true,
    val availableUpdate: ReleaseUpdate.Available? = null,
    val downloads: WearDownloadUiState = WearDownloadUiState(),
    val settings: WearSettingsUiState = WearSettingsUiState(),
    val tileLaunchTarget: String? = null,
)

internal data class WearPhase4Callbacks(
    val onAutoCheckChange: (Boolean) -> Unit = {},
    val onDismissUpdate: () -> Unit = {},
    val checkUpdates: suspend (Boolean) -> ReleaseUpdate = { ReleaseUpdate.Failed },
    val onDownloadSong: (MusicInfo) -> Unit = {},
    val onDownloadSongs: (List<MusicInfo>) -> Unit = {},
    val onCancelDownloadTask: (String) -> Unit = {},
    val onClearCompletedDownloads: () -> Unit = {},
    val onPlayDownloadedFiles: (List<WearDownloadedFile>, Int) -> Boolean = { _, _ -> false },
    val onDeleteDownloadedFile: (String) -> Unit = {},
    val onUpdateDownloadPolicy: ((WearDownloadPolicy) -> WearDownloadPolicy) -> Unit = {},
    val onRefreshStorageStats: () -> Unit = {},
    val onSelectPlayQuality: (Quality) -> Unit = {},
    val onToggleAudioOffload: (Boolean) -> Unit = {},
    val onToggleStartupAutoPlay: (Boolean) -> Unit = {},
    val onToggleSavePlayTime: (Boolean) -> Unit = {},
    val onSelectTrialPosition: (Boolean) -> Unit = {},
    val onToggleAutoSkipFailed: (Boolean) -> Unit = {},
    val onSelectSourceNameType: (String) -> Unit = {},
    val onToggleCoverColors: (Boolean) -> Unit = {},
    val onToggleShareBackground: (Boolean) -> Unit = {},
    val onToggleCoverFlow: (Boolean) -> Unit = {},
    val onToggleFluidBackground: (Boolean) -> Unit = {},
    val onSetPlayerCrownMode: (WearPlayerCrownMode) -> Unit = {},
    val onToggleBatteryPercent: (Boolean) -> Unit = {},
    val onSelectScreenType: (WearScreenType) -> Unit = {},
    val onSelectAppearanceMode: (AppearanceMode) -> Unit = {},
    val onSelectLanguage: (String?) -> Unit = {},
    val onSelectCacheLimitMb: (Int) -> Unit = {},
    val onClearPlaybackCache: () -> Unit = {},
    val onConsumeTileLaunchTarget: () -> Unit = {},
)

internal data class WearPhase5State(
    val sync: WearSyncUiState = WearSyncUiState(),
)

internal data class WearPhase5Callbacks(
    val onSelectTarget: (PlaybackTarget) -> Unit = {},
    val onCycleChannel: () -> Unit = {},
    val onToggleStrategy: () -> Unit = {},
    val onStartLanScan: () -> Unit = {},
    val onSelectPeer: (DiscoveredLanPeer) -> Unit = {},
    val onUpdateHostPort: (String, Int) -> Unit = { _, _ -> },
    val onUpdatePairingCode: (String) -> Unit = {},
    val onConnectAndVerify: () -> Unit = {},
    val onConnectLanAndVerify: () -> Unit = {},
    val onPullSync: () -> Unit = {},
    val onPushSync: () -> Unit = {},
    val onRefreshOfflineCatalog: () -> Unit = {},
    val onPullOfflineTrack: (OfflineTrackDescriptor) -> Unit = {},
    val onRemotePlaybackAction: (WearPlaybackAction) -> Unit = {},
    val onSetRemoteVolume: (Int) -> Unit = {},
)

@Composable
internal fun WearMusicApp(
    playback: WearPlaybackState,
    onPlaybackAction: (WearPlaybackAction) -> Unit,
    localLibrary: WearLocalLibraryState,
    onRefreshLibrary: () -> Unit,
    onRequestLibraryAccess: () -> Unit,
    onPlayLocalTracks: (List<WearLocalTrack>, Int, Boolean) -> Boolean,
    onAddPlayNext: (WearLocalTrack) -> Boolean = { false },
    playlistState: WearLibraryUiState = WearLibraryUiState(),
    playlistCallbacks: WearPlaylistCallbacks = WearPlaylistCallbacks(),
    phase3State: WearPhase3State = WearPhase3State(),
    phase3Callbacks: WearPhase3Callbacks = WearPhase3Callbacks(),
    phase4State: WearPhase4State = WearPhase4State(),
    phase4Callbacks: WearPhase4Callbacks = WearPhase4Callbacks(),
    phase5State: WearPhase5State = WearPhase5State(),
    phase5Callbacks: WearPhase5Callbacks = WearPhase5Callbacks(),
    lastBackupResult: WearBackupActionResult? = null,
    storageRoots: List<WearStorageRoot> = emptyList(),
    hasAllFilesAccess: Boolean = false,
    onRequestAllFilesAccess: () -> Unit = {},
    canWriteSharedFiles: Boolean = hasAllFilesAccess,
    onRequestSharedWrite: () -> Unit = onRequestAllFilesAccess,
    onFilePicked: (WearFileEntry) -> Unit = {},
    timeSource: TimeSource? = null,
) {
    val isPhoneRemote = phase5State.sync.target == PlaybackTarget.Phone
    val displayPlayback = if (isPhoneRemote) {
        remember(phase5State.sync.remotePlayback, phase5State.sync.remoteSampleTimeMs) {
            phase5State.sync.remotePlayback.toWearPlaybackState(phase5State.sync.remoteSampleTimeMs)
        }
    } else {
        playback
    }
    val pending = phase3State.coverFlowPending.takeUnless { isPhoneRemote }
    val renderedPlayback = pending?.let {
        displayPlayback.copy(currentTrack = it.track, currentMediaId = it.track.mediaId,
            currentOnlineSong = null, currentQuality = null, positionMs = 0L, durationMs = 0L,
            isPlaying = false, isBuffering = it.loading, error = null, playbackErrorCode = null,
            canSkipPrevious = false, canSkipNext = false)
    } ?: displayPlayback
    val displayedId = displayPlayback.currentMediaId ?: displayPlayback.currentTrack?.mediaId
    // Hold the tapped, decoded cover until the service acknowledges this track.
    // A missing or delayed metadata image cannot briefly show the previous cover.
    var selectedCover by remember { mutableStateOf<Pair<WearTrack, ImageBitmap>?>(null) }
    val reusableCover = selectedCover?.takeIf { (track, _) ->
        track.mediaId == renderedPlayback.currentMediaId &&
            (renderedPlayback.currentTrack?.artworkUri == null ||
                renderedPlayback.currentTrack.artworkUri == track.artworkUri)
    }
    LaunchedEffect(renderedPlayback.currentMediaId, renderedPlayback.currentTrack?.artworkUri) {
        if (reusableCover == null) selectedCover = null
    }
    WearMusicScaffold(
        playback = renderedPlayback,
        artworkPreview = reusableCover?.second,
        showBatteryPercent = phase4State.settings.showBatteryPercent,
        coverColorsEnabled = phase4State.settings.coverColorsEnabled,
        shareBackground = phase4State.settings.shareBackground,
        appearanceMode = phase4State.settings.appearanceMode,
        timeSource = timeSource,
        screenType = phase4State.settings.screenType,
        sourceNameType = phase4State.settings.sourceNameType,
    ) {
        val backStack = rememberNavBackStack(PlayerRoute)
        var openPlaylistPlayer by rememberSaveable { mutableStateOf(false) }
        var coverFlight by remember { mutableStateOf<WearCoverFlight?>(null) }
        var inlineDetailVisible by remember { mutableStateOf(false) }
        var inspectedSong by remember { mutableStateOf<MusicInfo?>(null) }
        var pendingPlaylistSongs by remember { mutableStateOf<List<MusicInfo>>(emptyList()) }
        var pendingImportFile by remember { mutableStateOf<File?>(null) }
        var previewImages by remember { mutableStateOf<List<String>>(emptyList()) }
        var previewImageIndex by remember { mutableStateOf(0) }

        fun open(route: NavKey) {
            if (backStack.last() == route) return
            coverFlight = null
            if (route == LocalLibraryRoute) onRefreshLibrary()
            if (route == StorageSettingsRoute || route == SettingsHomeRoute || route == DownloadsRoute) {
                phase4Callbacks.onRefreshStorageStats()
            }
            if (route == OfflinePullRoute) {
                phase5Callbacks.onRefreshOfflineCatalog()
            }
            backStack.add(route)
        }

        fun pop() {
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }

        fun popToPlayer() {
            while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }

        LaunchedEffect(phase3State.openNowPlaying) {
            if (phase3State.openNowPlaying) popToPlayer()
        }

        LaunchedEffect(phase4State.tileLaunchTarget) {
            when (phase4State.tileLaunchTarget) {
                LxWearTileService.TARGET_NOW_PLAYING -> {
                    popToPlayer()
                    phase4Callbacks.onConsumeTileLaunchTarget()
                }
                LxWearTileService.TARGET_FAVORITES -> {
                    popToPlayer()
                    open(PlaylistDetailRoute(ListIds.LOVE))
                    phase4Callbacks.onConsumeTileLaunchTarget()
                }
                LxWearTileService.TARGET_LOCAL -> {
                    popToPlayer()
                    open(LocalLibraryRoute)
                    phase4Callbacks.onConsumeTileLaunchTarget()
                }
                LxWearTileService.TARGET_PLAYLISTS -> {
                    popToPlayer()
                    open(PlaylistListRoute)
                    phase4Callbacks.onConsumeTileLaunchTarget()
                }
                LxWearTileService.TARGET_DOWNLOADS -> {
                    popToPlayer()
                    open(DownloadsRoute)
                    phase4Callbacks.onConsumeTileLaunchTarget()
                }
                null -> Unit
            }
        }

        fun currentTrackAsMusicInfo(): MusicInfo? {
            val current = displayPlayback.currentTrack ?: return null
            val mediaId = displayedId
            displayPlayback.currentOnlineSong?.takeIf { it.id == mediaId }?.let { return it }
            // A phone media ID (especially a MediaStore URI) is not a watch-local file.
            if (isPhoneRemote) return current.toLocalMusicInfoFallback(mediaId, localFile = false)
            val fromKnownOnline = mediaId?.let { phase3State.knownOnlineSongs[it] }
            if (fromKnownOnline != null) return fromKnownOnline
            val fromPlaylists = mediaId?.let { id ->
                playlistState.songsByListId.values.asSequence().flatten().firstOrNull { it.id == id }
            }
            if (fromPlaylists != null) return fromPlaylists
            val fromLocal = mediaId?.let { id ->
                (localLibrary as? WearLocalLibraryState.Loaded)?.tracks?.firstOrNull { it.uri.toString() == id }?.toMusicInfo()
            }
            return fromLocal ?: current.toLocalMusicInfoFallback(mediaId)
        }

        fun openCommentsFor(song: MusicInfo?) {
            phase3Callbacks.onSelectCommentSong(song)
            open(CommentsRoute)
        }

        fun openSourceSwitchFor(song: MusicInfo) {
            phase3Callbacks.onStartSourceSwitch(song)
            open(SourceSwitchRoute)
        }

        val activeAction = onPlaybackAction.takeIf { playback.isReady }
        val displayAction = if (isPhoneRemote) phase5Callbacks.onRemotePlaybackAction else activeAction
        Box(Modifier.fillMaxSize().clipToBounds()) {
        NavDisplay(
            backStack = backStack,
            popTransitionSpec = if (coverFlight != null) ({ EnterTransition.None togetherWith ExitTransition.None }) else defaultPopTransitionSpec(),
            onBack = ::pop,
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), wearBackdropDecorator),
            sceneStrategies = listOf(rememberSwipeDismissableSceneStrategy()),
            entryProvider = entryProvider {
                entry<PlayerRoute> {
                    val knownDetails = if (pending != null) pending.song
                        else if (isPhoneRemote) displayPlayback.currentOnlineSong
                        else currentTrackAsMusicInfo()
                    WearTopLevelPager(
                        playback = renderedPlayback,
                        currentSongDetails = knownDetails,
                        isCurrentSongLoved = playlistState.isLoved(knownDetails?.id),
                        onDetailPageVisible = { inlineDetailVisible = it },
                        currentSongActions = if (pending == null && knownDetails != null) {
                            WearCurrentSongDetailActions(
                                toggleLove = { playlistCallbacks.onToggleLove(knownDetails) },
                                playNext = if (!isPhoneRemote && playback.isReady) ({
                                    if (knownDetails.isLocal) playlistCallbacks.onAddMusicPlayNext(knownDetails)
                                    else phase3Callbacks.onAddOnlinePlayNext(knownDetails)
                                }) else null,
                                addToPlaylist = {
                                    pendingPlaylistSongs = listOf(knownDetails)
                                    open(PickPlaylistRoute(isMove = false, sourceListId = null))
                                },
                                comments = { openCommentsFor(knownDetails) },
                                sourceSwitch = if (!isPhoneRemote && !knownDetails.isLocal) ({
                                    openSourceSwitchFor(knownDetails)
                                }) else null,
                                download = {
                                    phase4Callbacks.onDownloadSong(knownDetails)
                                    open(DownloadsRoute)
                                },
                                quality = if (!isPhoneRemote && !knownDetails.isLocal) ({ open(SongQualityRoute) }) else null,
                            )
                        } else WearCurrentSongDetailActions(),
                        onPlaybackAction = displayAction,
                        coverFlowPending = pending,
                        onRetryCoverFlow = playlistCallbacks.onRetryCoverFlow,
                        onCancelCoverFlow = playlistCallbacks.onCancelCoverFlow,
                        onOpenLocalLibrary = { open(LocalLibraryRoute) },
                        onOpenQueue = { open(QueueRoute) },
                        onOpenFilePicker = { open(FilePickerRoute()) },
                        onOpenSleepTimer = { open(SleepTimerRoute) },
                        onOpenSeekSpeed = { open(SeekSpeedRoute) },
                        onOpenMore = { open(PlayerOptionsRoute) },
                        onOpenVolume = { open(PlayerVolumeRoute) },
                        onOpenPlaylists = { open(PlaylistListRoute) },
                        onOpenBackup = { open(BackupRoute) },
                        onOpenDiscover = { open(DiscoverHomeRoute) },
                        onOpenUserApi = { open(UserApiRoute) },
                        onOpenDownloads = { open(DownloadsRoute) },
                        onOpenSettings = { open(SettingsHomeRoute) },
                        onOpenSync = { open(SyncHomeRoute) },
                        lyricsState = if (pending != null) WearLyricsUiState() else phase3State.lyrics,
                        coverColorsEnabled = phase4State.settings.coverColorsEnabled,
                        positionProvider = if (isPhoneRemote || pending != null) null else phase3Callbacks.watchPositionMs,
                        showNowPlaying = openPlaylistPlayer || phase3State.openNowPlaying,
                        onNowPlayingShown = { openPlaylistPlayer = false; phase3Callbacks.onNowPlayingShown() },
                        playbackTarget = phase5State.sync.target,
                        playerCrownMode = phase4State.settings.playerCrownMode,
                        fluidBackgroundEnabled = phase4State.settings.fluidBackgroundEnabled,
                        playerRouteVisible = backStack.lastOrNull() == PlayerRoute && coverFlight == null,
                        remoteVolumePercent = phase5State.sync.remotePlayback.volumePercent,
                        onSetRemoteVolume = phase5Callbacks.onSetRemoteVolume,
                        playlistCount = playlistState.playlists.size,
                        downloadedCount = phase4State.downloads.downloadedFiles.size,
                        activeUserApiName = phase3State.activeUserApiName,
                    )
                }
                entry<QueueRoute> {
                    PlaybackQueueScreen(
                        playback = displayPlayback,
                        onAction = if (isPhoneRemote) null else activeAction,
                        remotePreview = isPhoneRemote,
                        onOpenLibrary = if (isPhoneRemote) null else ({ open(LocalLibraryRoute) }),
                    )
                }
                entry<PlayerOptionsRoute> {
                    val currentMusic = currentTrackAsMusicInfo()
                    PlayerOptionsScreen(
                        playback = displayPlayback,
                        onPlaybackAction = displayAction,
                        isCurrentLoved = playlistState.isLoved(currentMusic?.id),
                        onOpenQuality = if (!isPhoneRemote && currentMusic?.isLocal == false) {
                            { open(SongQualityRoute) }
                        } else null,
                        onToggleLoveCurrent = { currentMusic?.let(playlistCallbacks.onToggleLove) },
                        onAddCurrentToPlaylist = {
                            if (currentMusic != null) {
                                pendingPlaylistSongs = listOf(currentMusic)
                                open(PickPlaylistRoute(isMove = false, sourceListId = null))
                            }
                        },
                        onOpenComments = { openCommentsFor(currentMusic) },
                        onOpenSourceSwitch = {
                            if (currentMusic != null) openSourceSwitchFor(currentMusic)
                        },
                    )
                }
                entry<SongQualityRoute> {
                    val song = currentTrackAsMusicInfo()
                    if (isPhoneRemote || song == null || song.isLocal) {
                        LaunchedEffect(Unit) { if (backStack.lastOrNull() == SongQualityRoute) pop() }
                    } else {
                        SongQualityScreen(
                            song = song,
                            current = displayPlayback.currentQuality,
                            probe = phase3Callbacks.probeQuality,
                            onSelect = { quality, url ->
                                if (phase3Callbacks.onSelectSongQuality(song.id, quality, url)) {
                                    pop()
                                    true
                                } else false
                            },
                        )
                    }
                }
                entry<PlayerVolumeRoute> {
                    if (isPhoneRemote) {
                        RemotePhoneVolumeScreen(
                            volumePercent = phase5State.sync.remotePlayback.volumePercent,
                            onSetVolumePercent = phase5Callbacks.onSetRemoteVolume,
                        )
                    } else {
                        PlayerVolumeScreen()
                    }
                }
                entry<SeekSpeedRoute> {
                    PlaybackSeekSpeedScreen(
                        playback = displayPlayback,
                        onAction = displayAction,
                    )
                }
                entry<SleepTimerRoute> {
                    SleepTimerScreen(
                        playback = playback,
                        onAction = activeAction,
                    )
                }
                entry<PlaylistListRoute> {
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    val lists: @Composable ((String) -> Unit) -> Unit = { choose ->
                        PlaylistListScreen(
                            playlists = playlistState.playlists,
                            onOpenPlaylist = choose,
                            onCreatePlaylist = { name -> playlistCallbacks.onCreatePlaylist(name) },
                            onDeletePlaylist = playlistCallbacks.onDeletePlaylist,
                            onOpenBackup = { open(BackupRoute) },
                        )
                    }
                    if (phase4State.settings.coverFlowEnabled && !isPhoneRemote) {
                        WearPlaylistFlowPages(
                            library = playlistState, currentMediaId = displayedId, canPlay = true,
                            playbackQueue = displayPlayback.queue, currentQueueIndex = displayPlayback.currentQueueIndex,
                            currentOnlineSong = displayPlayback.currentOnlineSong, isPlaying = displayPlayback.isPlaying,
                            routeVisible = backStack.lastOrNull() == PlaylistListRoute,
                            onDetails = { open(PlaylistDetailRoute(it)) },
                            resolveArtwork = playlistCallbacks.resolveArtwork,
                            onPlay = { listId, songs, index, selected, flight ->
                                val song = songs.getOrNull(index)
                                if (song != null) {
                                    coverFlight = flight
                                    selectedCover = flight?.let { selected to it.bitmap }
                                    openPlaylistPlayer = true
                                    playlistCallbacks.onPlayCoverFlowSongs(songs, index, selected,
                                        song.isLocal && listId != ListIds.DEFAULT)
                                    popToPlayer()
                                }
                            },
                            lists = lists,
                        )
                    } else lists { open(PlaylistDetailRoute(it)) }
                }
                entry<PlaylistDetailRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    val summary = playlistState.summaryOf(key.listId)
                    if (summary == null) {
                        LaunchedEffect(key) { if (backStack.lastOrNull() == key) pop() }
                    } else {
                        PlaylistDetailScreen(
                            playlist = summary,
                            songs = playlistState.songsOf(key.listId),
                            resolveArtwork = playlistCallbacks.resolveArtwork,
                            currentMediaId = displayedId,
                            isPlaying = displayPlayback.isPlaying,
                            canPlay = playback.isReady,
                            onPlaySongs = { songs, index, single ->
                                val record = single && key.listId != ListIds.DEFAULT
                                val target = songs.getOrNull(index)
                                if (target != null && !target.isLocal) {
                                    if (record) phase3Callbacks.onPlayTrialSong(songs, index)
                                    else phase3Callbacks.onPlayOnlineSongs(songs, index)
                                    true
                                } else {
                                    val played = playlistCallbacks.onPlayPlaylistSongs(songs, index, record)
                                    if (played) popToPlayer()
                                    played
                                }
                            },
                            onRemoveSong = { songId -> playlistCallbacks.onRemoveSong(key.listId, songId) },
                            onOpenSongDetail = { song ->
                                inspectedSong = song
                                open(SongDetailRoute())
                            },
                            onOpenManage = { open(PlaylistActionsRoute(key.listId)) },
                            onOpenBackup = { open(BackupRoute) },
                        )
                    }
                }
                entry<PlaylistActionsRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    val summary = playlistState.summaryOf(key.listId)
                    if (summary == null) {
                        LaunchedEffect(key) { if (backStack.lastOrNull() == key) pop() }
                    } else {
                        PlaylistActionsScreen(
                            playlist = summary,
                            onOpenSort = { open(PlaylistSortRoute(key.listId)) },
                            onOpenReorder = { open(PlaylistReorderRoute(key.listId)) },
                            onOpenMultiSelect = { open(PlaylistMultiSelectRoute(key.listId)) },
                            onOpenDuplicates = { open(PlaylistDuplicatesRoute(key.listId)) },
                            onExportSingleList = {
                                open(FilePickerRoute(FILE_PICKER_EXPORT_SINGLE_LIST, singleListId = key.listId))
                            },
                            onRenamePlaylist = { newName ->
                                playlistCallbacks.onRenamePlaylist(key.listId, newName)
                            },
                            onDeletePlaylist = {
                                playlistCallbacks.onDeletePlaylist(key.listId)
                                pop()
                                if (backStack.lastOrNull() is PlaylistDetailRoute) pop()
                            },
                        )
                    }
                }
                entry<PlaylistSortRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    PlaylistSortScreen(
                        onApplySort = { field, order ->
                            playlistCallbacks.onSortPlaylist(key.listId, field, order)
                            pop()
                        },
                    )
                }
                entry<PlaylistReorderRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    PlaylistReorderScreen(
                        songs = playlistState.songsOf(key.listId),
                        onSaveOrder = { reordered ->
                            playlistCallbacks.onSaveReorder(key.listId, reordered)
                            pop()
                        },
                    )
                }
                entry<PlaylistMultiSelectRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    PlaylistMultiSelectScreen(
                        songs = playlistState.songsOf(key.listId),
                        onBatchAddToPlaylist = { selected ->
                            pendingPlaylistSongs = selected
                            open(PickPlaylistRoute(isMove = false, sourceListId = key.listId))
                        },
                        onBatchMoveToPlaylist = { selected ->
                            pendingPlaylistSongs = selected
                            open(PickPlaylistRoute(isMove = true, sourceListId = key.listId))
                        },
                        onBatchRemove = { ids ->
                            playlistCallbacks.onRemoveSongs(key.listId, ids)
                            pop()
                        },
                    )
                }
                entry<PlaylistDuplicatesRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    PlaylistDuplicatesScreen(
                        songs = playlistState.songsOf(key.listId),
                        onCleanIndices = { indices ->
                            playlistCallbacks.onCleanDuplicates(key.listId, indices)
                            pop()
                        },
                    )
                }
                entry<SongDetailRoute> { route ->
                    val song = if (route.followPlayback) currentTrackAsMusicInfo() else inspectedSong
                    if (song == null) {
                        LaunchedEffect(route, displayPlayback.isReady) {
                            if ((!route.followPlayback || displayPlayback.isReady) && backStack.lastOrNull() == route) pop()
                        }
                    } else {
                        SongDetailScreen(
                            song = song,
                            isLoved = playlistState.isLoved(song.id),
                            canPlayNext = playback.isReady && !(route.followPlayback && isPhoneRemote),
                            onToggleLove = { playlistCallbacks.onToggleLove(song) },
                            onPlayNext = {
                                if (song.isLocal) {
                                    playlistCallbacks.onAddMusicPlayNext(song)
                                } else {
                                    phase3Callbacks.onAddOnlinePlayNext(song)
                                }
                                pop()
                            },
                            onAddToPlaylist = {
                                pendingPlaylistSongs = listOf(song)
                                open(PickPlaylistRoute(isMove = false, sourceListId = null))
                            },
                            onOpenComments = { openCommentsFor(song) },
                            onOpenSourceSwitch = { openSourceSwitchFor(song) },
                            onDownloadSong = {
                                phase4Callbacks.onDownloadSong(song)
                                open(DownloadsRoute)
                            },
                        )
                    }
                }
                entry<PickPlaylistRoute> { key ->
                    if (playlistState.isLoading) {
                        WearPlaylistLoading()
                        return@entry
                    }
                    val title = stringResource(
                        if (key.isMove) R.string.batch_move_to else R.string.batch_add_to,
                    )
                    PickPlaylistScreen(
                        title = title,
                        playlists = playlistState.playlists,
                        excludeListId = if (key.isMove) key.sourceListId else null,
                        onSelectPlaylist = { targetId ->
                            if (key.isMove && key.sourceListId != null) {
                                playlistCallbacks.onMoveSongs(key.sourceListId, targetId, pendingPlaylistSongs)
                                pop()
                                if (backStack.lastOrNull() is PlaylistMultiSelectRoute) pop()
                            } else {
                                playlistCallbacks.onAddSongsToPlaylist(targetId, pendingPlaylistSongs)
                                pop()
                            }
                        },
                        onCreateAndSelect = { name ->
                            val createdId = playlistCallbacks.onCreatePlaylist(name)
                            if (createdId != null) {
                                if (key.isMove && key.sourceListId != null) {
                                    playlistCallbacks.onMoveSongs(key.sourceListId, createdId, pendingPlaylistSongs)
                                    pop()
                                    if (backStack.lastOrNull() is PlaylistMultiSelectRoute) pop()
                                } else {
                                    playlistCallbacks.onAddSongsToPlaylist(createdId, pendingPlaylistSongs)
                                    pop()
                                }
                            }
                        },
                    )
                }
                entry<BackupRoute> {
                    WearBackupScreen(
                        lastResult = lastBackupResult,
                        pendingImportFileName = pendingImportFile?.name,
                        onRequestExport = { kind ->
                            val purpose = when (kind) {
                                WearBackupKind.AllData -> FILE_PICKER_EXPORT_ALL_DATA
                                WearBackupKind.AllLists -> FILE_PICKER_EXPORT_ALL_LISTS
                                WearBackupKind.SingleList -> FILE_PICKER_EXPORT_SINGLE_LIST
                                WearBackupKind.SettingsOnly -> FILE_PICKER_EXPORT_SETTINGS
                            }
                            open(FilePickerRoute(purpose))
                        },
                        onRequestImportFile = { open(FilePickerRoute(FILE_PICKER_IMPORT_BACKUP)) },
                        onConfirmImport = {
                            val file = pendingImportFile
                            pendingImportFile = null
                            if (file != null) playlistCallbacks.onImportBackup(file)
                        },
                        onDismissImport = { pendingImportFile = null },
                    )
                }
                entry<FilePickerRoute> { key ->
                    val isExport = key.purpose != FILE_PICKER_BROWSE &&
                        key.purpose != FILE_PICKER_IMPORT_BACKUP &&
                        key.purpose != FILE_PICKER_IMPORT_SCRIPT
                    val filter = when (key.purpose) {
                        FILE_PICKER_IMPORT_BACKUP -> WearFileFilter.Backups
                        FILE_PICKER_IMPORT_SCRIPT -> WearFileFilter.Scripts
                        else -> WearFileFilter.All
                    }
                    val mode = if (isExport) WearFilePickerMode.SelectDirectory else WearFilePickerMode.SelectFile
                    val initialDir = when {
                        key.purpose == FILE_PICKER_IMPORT_SCRIPT ->
                            storageRoots.firstOrNull { it.id == "app_scripts" }?.directory
                        isExport || key.purpose == FILE_PICKER_IMPORT_BACKUP ->
                            storageRoots.firstOrNull { it.id == "app_backups" }?.directory
                        else -> null
                    }
                    WearFilePickerScreen(
                        roots = storageRoots,
                        hasAllFilesAccess = if (isExport) canWriteSharedFiles else hasAllFilesAccess,
                        filter = filter,
                        mode = mode,
                        initialDirectory = initialDir,
                        onRequestAllFilesAccess = if (isExport) onRequestSharedWrite else onRequestAllFilesAccess,
                        onFileSelected = { entry ->
                            when (key.purpose) {
                                FILE_PICKER_IMPORT_BACKUP -> {
                                    pendingImportFile = File(entry.path)
                                    pop()
                                }
                                FILE_PICKER_IMPORT_SCRIPT -> {
                                    phase3Callbacks.onImportScriptFile(File(entry.path))
                                    pop()
                                }
                                else -> onFilePicked(entry)
                            }
                        },
                        onDirectorySelected = { dir ->
                            val kind = when (key.purpose) {
                                FILE_PICKER_EXPORT_ALL_DATA -> WearBackupKind.AllData
                                FILE_PICKER_EXPORT_ALL_LISTS -> WearBackupKind.AllLists
                                FILE_PICKER_EXPORT_SINGLE_LIST -> WearBackupKind.SingleList
                                FILE_PICKER_EXPORT_SETTINGS -> WearBackupKind.SettingsOnly
                                else -> null
                            }
                            if (kind != null) {
                                playlistCallbacks.onExportBackup(kind, dir, key.singleListId)
                                pop()
                            }
                        },
                    )
                }
                entry<LocalLibraryRoute> {
                    LocalLibraryScreen(
                        library = localLibrary,
                        canPlay = playback.isReady,
                        currentMediaId = displayedId.takeUnless { isPhoneRemote },
                        isPlaying = displayPlayback.isPlaying,
                        onRequestAccess = onRequestLibraryAccess,
                        onRefresh = onRefreshLibrary,
                        onPlayTracks = { tracks, index, shuffle ->
                            if (onPlayLocalTracks(tracks, index, shuffle)) {
                                popToPlayer()
                            }
                        },
                        onPlayNext = onAddPlayNext,
                        onOpenTrackDetail = { localTrack ->
                            inspectedSong = localTrack.toMusicInfo()
                            open(SongDetailRoute())
                        },
                    )
                }
                entry<DiscoverHomeRoute> {
                    WearDiscoverHomeScreen(
                        activeUserApiName = phase3State.activeUserApiName,
                        onOpenSearch = {
                            phase3Callbacks.onEnsureHotSearch()
                            open(SearchRoute)
                        },
                        onOpenPlaza = {
                            phase3Callbacks.onLoadPlaza()
                            open(PlazaRoute)
                        },
                        onOpenLeaderboards = {
                            phase3Callbacks.onLoadLeaderboards()
                            open(LeaderboardRoute)
                        },
                        onOpenUserApi = { open(UserApiRoute) },
                    )
                }
                entry<SearchRoute> {
                    WearSearchScreen(
                        uiState = phase3State.search,
                        currentMediaId = displayedId,
                        isPlaying = displayPlayback.isPlaying,
                        onSearch = phase3Callbacks.onSearch,
                        onClearSearch = phase3Callbacks.onClearSearch,
                        fetchSuggestions = phase3Callbacks.fetchSearchSuggestions,
                        onLoadMore = phase3Callbacks.onSearchLoadMore,
                        onSwitchTab = phase3Callbacks.onSwitchSearchTab,
                        onCycleSource = phase3Callbacks.onCycleSearchSource,
                        onClearHistory = phase3Callbacks.onClearSearchHistory,
                        onPlaySong = phase3Callbacks.onPlaySearchSong,
                        onPlayNext = phase3Callbacks.onAddOnlinePlayNext,
                        onOpenSongDetail = { song ->
                            inspectedSong = song
                            open(SongDetailRoute())
                        },
                        onOpenSongList = { item ->
                            phase3Callbacks.onOpenSongList(item.source, item.id, item.name, item.pic)
                            open(OnlinePlaylistRoute)
                        },
                    )
                }
                entry<PlazaRoute> {
                    WearSongListPlazaScreen(
                        uiState = phase3State.plaza,
                        onCycleSource = phase3Callbacks.onCyclePlazaSource,
                        onToggleSort = phase3Callbacks.onTogglePlazaSort,
                        onSelectTag = phase3Callbacks.onSelectPlazaTag,
                        onOpenByIdOrUrl = { raw ->
                            if (phase3Callbacks.onOpenSongListByInput(raw)) {
                                open(OnlinePlaylistRoute)
                            }
                        },
                        onOpenSongList = { item ->
                            phase3Callbacks.onOpenSongList(item.source, item.id, item.name, item.pic)
                            open(OnlinePlaylistRoute)
                        },
                        onLoadMore = phase3Callbacks.onPlazaLoadMore,
                    )
                }
                entry<OnlinePlaylistRoute> {
                    WearOnlinePlaylistScreen(
                        uiState = phase3State.onlinePlaylist,
                        currentMediaId = displayedId,
                        isPlaying = displayPlayback.isPlaying,
                        onPlaySongs = phase3Callbacks.onPlayTrialSong,
                        onPlayNext = phase3Callbacks.onAddOnlinePlayNext,
                        onOpenSongDetail = { song ->
                            inspectedSong = song
                            open(SongDetailRoute())
                        },
                        onPlayAll = phase3Callbacks.onPlayOnlineSongs,
                        onToggleCollect = phase3Callbacks.onToggleCollectOnlinePlaylist,
                        onSyncCollected = phase3Callbacks.onSyncCollectedOnlinePlaylist,
                        onLoadMore = phase3Callbacks.onLoadMoreOnlinePlaylist,
                        onDownloadAll = {
                            phase4Callbacks.onDownloadSongs(phase3State.onlinePlaylist.songs)
                            open(DownloadsRoute)
                        },
                    )
                }
                entry<LeaderboardRoute> {
                    WearLeaderboardScreen(
                        uiState = phase3State.leaderboard,
                        onCycleSource = phase3Callbacks.onCycleLeaderboardSource,
                        onOpenBoard = { board ->
                            phase3Callbacks.onOpenLeaderboardBoard(board)
                            open(LeaderboardDetailRoute)
                        },
                    )
                }
                entry<LeaderboardDetailRoute> {
                    WearLeaderboardDetailScreen(
                        uiState = phase3State.leaderboard,
                        currentMediaId = displayedId,
                        isPlaying = displayPlayback.isPlaying,
                        onPlaySongs = phase3Callbacks.onPlayTrialSong,
                        onPlayNext = phase3Callbacks.onAddOnlinePlayNext,
                        onOpenSongDetail = { song ->
                            inspectedSong = song
                            open(SongDetailRoute())
                        },
                        onLoadMore = phase3Callbacks.onLoadMoreLeaderboardSongs,
                    )
                }
                entry<UserApiRoute> {
                    WearUserApiScreen(
                        uiState = phase3State.userApi,
                        onImportFromFile = { open(FilePickerRoute(FILE_PICKER_IMPORT_SCRIPT)) },
                        onImportFromUrl = phase3Callbacks.onImportScriptUrl,
                        onSelectSource = phase3Callbacks.onSelectUserApi,
                        onDeleteSource = phase3Callbacks.onDeleteUserApi,
                        onReleaseEngine = phase3Callbacks.onReleaseUserApiEngine,
                        onDismissUpdateAlert = phase3Callbacks.onDismissUserApiUpdateAlert,
                    )
                }
                entry<SourceSwitchRoute> {
                    val origin = phase3State.sourceSwitchOrigin
                    if (origin == null) {
                        pop()
                    } else {
                        SourceSwitchScreen(
                            originSong = origin,
                            alternatives = phase3State.sourceSwitchAlternatives,
                            isLoading = phase3State.sourceSwitchLoading,
                            onSelectAlternative = { alt ->
                                phase3Callbacks.onSelectAlternativeSource(alt)
                                popToPlayer()
                            },
                        )
                    }
                }
                entry<LyricsSettingsRoute> {
                    WearLyricsSettingsScreen(
                        settings = phase3State.lyrics.settings,
                        onUpdateSettings = phase3Callbacks.onUpdateLyricsSettings,
                    )
                }
                entry<CommentsRoute> {
                    WearCommentScreen(
                        commentsState = phase3State.comments,
                        onRefresh = phase3Callbacks.onRefreshComments,
                        onLoadMore = phase3Callbacks.onLoadMoreComments,
                        onRetry = phase3Callbacks.onRetryComments,
                        onOpenImages = { images, index ->
                            previewImages = images
                            previewImageIndex = index
                            open(CommentImagePreviewRoute)
                        },
                    )
                }
                entry<CommentImagePreviewRoute> {
                    WearCommentImagePreviewScreen(
                        images = previewImages,
                        initialIndex = previewImageIndex,
                    )
                }
                entry<DownloadsRoute> {
                    WearDownloadScreen(
                        uiState = phase4State.downloads,
                        currentMediaId = displayedId.takeUnless { isPhoneRemote },
                        isPlaying = displayPlayback.isPlaying,
                        onOpenPolicy = { open(DownloadPolicyRoute) },
                        onCancelTask = phase4Callbacks.onCancelDownloadTask,
                        onClearCompleted = phase4Callbacks.onClearCompletedDownloads,
                        onPlayDownloaded = { files, index ->
                            if (phase4Callbacks.onPlayDownloadedFiles(files, index)) {
                                popToPlayer()
                            }
                        },
                        onDeleteDownloaded = phase4Callbacks.onDeleteDownloadedFile,
                    )
                }
                entry<DownloadPolicyRoute> {
                    WearDownloadPolicyScreen(
                        policy = phase4State.downloads.policy,
                        onUpdatePolicy = phase4Callbacks.onUpdateDownloadPolicy,
                    )
                }
                entry<SettingsHomeRoute> {
                    WearSettingsHomeScreen(
                        uiState = phase4State.settings,
                        activeUserApiName = phase3State.activeUserApiName,
                        onOpenPlaybackSettings = { open(PlaybackSettingsRoute) },
                        onOpenLyricsSettings = { open(LyricsSettingsRoute) },
                        onOpenSourceSettings = { open(SourceSettingsRoute) },
                        onOpenAppearanceSettings = { open(AppearanceSettingsRoute) },
                        onOpenStorageSettings = { open(StorageSettingsRoute) },
                        onOpenAbout = { open(AboutRoute) },
                        onOpenSync = { open(SyncHomeRoute) },
                        connectedPhoneName = phase5State.sync.connectedDeviceName,
                    )
                }
                entry<PlaybackSettingsRoute> {
                    WearPlaybackSettingsScreen(
                        uiState = phase4State.settings,
                        audioOffloadEnabled = playback.audioOffloadEnabled,
                        onSelectQuality = phase4Callbacks.onSelectPlayQuality,
                        onToggleAudioOffload = phase4Callbacks.onToggleAudioOffload,
                        onToggleStartupAutoPlay = phase4Callbacks.onToggleStartupAutoPlay,
                        onToggleSavePlayTime = phase4Callbacks.onToggleSavePlayTime,
                        onSelectTrialPosition = phase4Callbacks.onSelectTrialPosition,
                        onToggleAutoSkipFailed = phase4Callbacks.onToggleAutoSkipFailed,
                        onSetPlayerCrownMode = phase4Callbacks.onSetPlayerCrownMode,
                    )
                }
                entry<SourceSettingsRoute> {
                    WearSourceSettingsScreen(
                        activeUserApiName = phase3State.activeUserApiName,
                        onOpenUserApi = { open(UserApiRoute) },
                        onSelectSourceNameType = phase4Callbacks.onSelectSourceNameType,
                    )
                }
                entry<AppearanceSettingsRoute> {
                    WearAppearanceSettingsScreen(
                        uiState = phase4State.settings,
                        onToggleCoverColors = phase4Callbacks.onToggleCoverColors,
                        onToggleShareBackground = phase4Callbacks.onToggleShareBackground,
                        onToggleCoverFlow = phase4Callbacks.onToggleCoverFlow,
                        onToggleFluidBackground = phase4Callbacks.onToggleFluidBackground,
                        onToggleBatteryPercent = phase4Callbacks.onToggleBatteryPercent,
                        onSelectScreenType = phase4Callbacks.onSelectScreenType,
                        onSelectAppearanceMode = phase4Callbacks.onSelectAppearanceMode,
                        onSelectLanguage = phase4Callbacks.onSelectLanguage,
                    )
                }
                entry<StorageSettingsRoute> {
                    WearStorageSettingsScreen(
                        uiState = phase4State.settings,
                        downloadedBytes = phase4State.downloads.totalDownloadedBytes,
                        hasAllFilesAccess = hasAllFilesAccess,
                        onSelectCacheLimitMb = phase4Callbacks.onSelectCacheLimitMb,
                        onClearCache = phase4Callbacks.onClearPlaybackCache,
                        onOpenDownloadPolicy = { open(DownloadPolicyRoute) },
                        onOpenBackup = { open(BackupRoute) },
                        onRequestAllFilesAccess = onRequestAllFilesAccess,
                    )
                }
                entry<AboutRoute> {
                    WearAboutScreen(
                        versionName = phase4State.settings.versionName,
                        onCheckUpdates = { open(CheckUpdatesRoute) },
                        autoCheck = phase4State.autoCheck,
                        onAutoCheckChange = phase4Callbacks.onAutoCheckChange,
                    )
                }
                entry<CheckUpdatesRoute> {
                    WearUpdateScreen(checkUpdates = phase4Callbacks.checkUpdates)
                }
                entry<SyncHomeRoute> {
                    WearSyncHomeScreen(
                        uiState = phase5State.sync,
                        onSelectTarget = phase5Callbacks.onSelectTarget,
                        onCycleChannel = phase5Callbacks.onCycleChannel,
                        onToggleStrategy = phase5Callbacks.onToggleStrategy,
                        onOpenLanPairing = { open(LanPairingRoute) },
                        onPullSync = phase5Callbacks.onPullSync,
                        onPushSync = phase5Callbacks.onPushSync,
                        onOpenOfflinePull = { open(OfflinePullRoute) },
                        onConnectNow = phase5Callbacks.onConnectAndVerify,
                    )
                }
                entry<LanPairingRoute> {
                    WearLanPairingScreen(
                        uiState = phase5State.sync,
                        onStartScan = phase5Callbacks.onStartLanScan,
                        onSelectPeer = phase5Callbacks.onSelectPeer,
                        onUpdateHostPort = phase5Callbacks.onUpdateHostPort,
                        onUpdatePairingCode = phase5Callbacks.onUpdatePairingCode,
                        onVerifyConnection = {
                            phase5Callbacks.onConnectLanAndVerify()
                            pop()
                        },
                    )
                }
                entry<OfflinePullRoute> {
                    WearOfflinePullScreen(
                        uiState = phase5State.sync,
                        onRefresh = phase5Callbacks.onRefreshOfflineCatalog,
                        onPullTrack = phase5Callbacks.onPullOfflineTrack,
                    )
                }
            },
        )

        BackHandler(enabled = pending != null && !inlineDetailVisible && backStack.lastOrNull() == PlayerRoute) {
            coverFlight = null
            playlistCallbacks.onCancelCoverFlow()
        }
        coverFlight?.let { flight ->
            WearCoverFlightLayer(flight) { if (coverFlight == flight) coverFlight = null }
        }
        }

        val update = phase4State.availableUpdate?.takeUnless {
            phase3State.needsCustomSourcePrompt || backStack.lastOrNull() == CheckUpdatesRoute
        }
        WearDialog(target = update, onDismissRequest = phase4Callbacks.onDismissUpdate) { available ->
            WearUpdateScreen(
                initial = available,
                onDismiss = phase4Callbacks.onDismissUpdate,
                checkUpdates = phase4Callbacks.checkUpdates,
            )
        }
        WearDialog(
            visible = phase3State.needsCustomSourcePrompt,
            onDismissRequest = phase3Callbacks.onDismissNoCustomSourcePrompt,
        ) {
            AlertDialogContent(
                title = {
                    Text(
                        stringResource(R.string.user_api_title),
                        textAlign = TextAlign.Center,
                    )
                },
                text = {
                    Text(
                        stringResource(R.string.user_api_no_builtin_note),
                        textAlign = TextAlign.Center,
                    )
                },
                confirmButton = {
                    AlertDialogDefaults.ConfirmButton(
                        onClick = {
                            phase3Callbacks.onDismissNoCustomSourcePrompt()
                            open(UserApiRoute)
                        },
                    )
                },
                dismissButton = {
                    AlertDialogDefaults.DismissButton(
                        onClick = phase3Callbacks.onDismissNoCustomSourcePrompt,
                    )
                },
            )
        }
    }
}

@Composable
private fun WearPlaylistLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.loading)) }
}

@Composable
internal fun WearTopLevelPager(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenLocalLibrary: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenSeekSpeed: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenVolume: () -> Unit,
    onOpenPlaylists: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenDiscover: () -> Unit = {},
    onOpenUserApi: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    lyricsState: WearLyricsUiState = WearLyricsUiState(),
    coverColorsEnabled: Boolean = true,
    playbackTarget: PlaybackTarget = PlaybackTarget.Watch,
    playlistCount: Int = 2,
    downloadedCount: Int = 0,
    activeUserApiName: String? = null,
    initialPage: Int = 1,
    positionProvider: (() -> Long?)? = null,
    showNowPlaying: Boolean = false,
    onNowPlayingShown: () -> Unit = {},
    coverFlowPending: WearCoverFlowPending? = null,
    onRetryCoverFlow: () -> Unit = {},
    onCancelCoverFlow: () -> Unit = {},
    playerCrownMode: WearPlayerCrownMode = WearPlayerCrownMode.AudioVolume,
    playerRouteVisible: Boolean = true,
    fluidBackgroundEnabled: Boolean = false,
    remoteVolumePercent: Int = 70,
    onSetRemoteVolume: (Int) -> Unit = {},
    currentSongDetails: MusicInfo? = null,
    isCurrentSongLoved: Boolean = false,
    onDetailPageVisible: (Boolean) -> Unit = {},
    currentSongActions: WearCurrentSongDetailActions = WearCurrentSongDetailActions(),
) {
    val appearance = LocalWearAppearance.current ?: rememberWearPlayerAppearance(playback, coverColorsEnabled)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 3 })
    LaunchedEffect(showNowPlaying) {
        if (showNowPlaying) {
            pagerState.scrollToPage(1)
            onNowPlayingShown()
        }
    }
    val horizontalAtCenter by remember(pagerState) { derivedStateOf {
        pagerState.settledPage == 1 && !pagerState.isScrollInProgress && pagerState.currentPageOffsetFraction == 0f
    } }
    WearCurrentSongPages(
        playback = playback,
        appearance = appearance,
        song = currentSongDetails,
        isPhoneRemote = playbackTarget == PlaybackTarget.Phone,
        isLoved = isCurrentSongLoved,
        active = playerRouteVisible,
        horizontalAtCenter = horizontalAtCenter,
        resetToPlayer = showNowPlaying,
        onPageVisible = onDetailPageVisible,
        actions = currentSongActions,
    ) { rowAtRest ->
        // One motion clock for the visible pager, not one per precomposed page.
        val fluid = if (fluidBackgroundEnabled) rememberWearFluidBackground(
            appearance = appearance,
            artworkKey = playback.currentTrack?.artworkUri ?: playback.currentMediaId,
            active = playback.isPlaying && playerRouteVisible && rowAtRest && pagerState.currentPage != 0,
        ) else null
        WearHorizontalPager(pagerState, userScrollEnabled = playerRouteVisible && rowAtRest) { page ->
            when (page) {
                0 -> WearHomeBrowseScreen(
                    playback = playback,
                    onOpenLocalLibrary = onOpenLocalLibrary,
                    onOpenQueue = onOpenQueue,
                    onOpenFilePicker = onOpenFilePicker,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenSeekSpeed = onOpenSeekSpeed,
                    onOpenPlaylists = onOpenPlaylists,
                    onOpenBackup = onOpenBackup,
                    onOpenDiscover = onOpenDiscover,
                    onOpenUserApi = onOpenUserApi,
                    onOpenDownloads = onOpenDownloads,
                    onOpenSettings = onOpenSettings,
                    onOpenSync = onOpenSync,
                    playbackTarget = playbackTarget,
                    playlistCount = playlistCount,
                    downloadedCount = downloadedCount,
                    activeUserApiName = activeUserApiName,
                )
                1 -> NowPlayingScreen(
                    fluid = fluid,
                    appearance = appearance,
                    playback = playback,
                    onPlaybackAction = onPlaybackAction,
                    coverFlowPending = coverFlowPending,
                    onRetryCoverFlow = onRetryCoverFlow,
                    onCancelCoverFlow = onCancelCoverFlow,
                    playerCrownMode = playerCrownMode,
                    playerCrownActive = playerRouteVisible && horizontalAtCenter && rowAtRest,
                    playbackTarget = playbackTarget,
                    remoteVolumePercent = remoteVolumePercent,
                    onSetRemoteVolume = onSetRemoteVolume,
                    onOpenMore = onOpenMore,
                    onOpenVolume = onOpenVolume,
                    onOpenLibrary = onOpenLocalLibrary,
                )
                else -> WearLyricsScreen(
                    fluid = fluid,
                    appearance = appearance,
                    playback = playback,
                    lyricsState = lyricsState,
                    positionProvider = positionProvider,
                    isVisible = pagerState.currentPage == page,
                    onPlaybackAction = onPlaybackAction.takeUnless { coverFlowPending != null },
                )
            }
        }
    }
}

private val LocalWearAppearance = androidx.compose.runtime.compositionLocalOf<WearPlayerAppearance?> { null }
internal val LocalWearBackdrop = androidx.compose.runtime.compositionLocalOf<WearPlayerAppearance?> { null }

// Draw inside each navigation scene so swipe-to-dismiss also reveals the previous page's cover.
private val wearBackdropDecorator = NavEntryDecorator<NavKey> { entry ->
    WearPageBackground { entry.Content() }
}

@Composable
internal fun WearPageBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        LocalWearBackdrop.current?.let { WearPlayerBackdrop(it, Modifier.matchParentSize()) }
        content()
    }
}

@Composable
internal fun WearMusicScaffold(
    playback: WearPlaybackState? = null,
    coverColorsEnabled: Boolean = true,
    isWatch: Boolean = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH),
    timeSource: TimeSource? = null,
    screenType: WearScreenType = WearScreenType.Auto,
    sourceNameType: String = "alias",
    appearanceMode: AppearanceMode = AppearanceMode.Dark,
    shareBackground: Boolean = false,
    artworkPreview: ImageBitmap? = null,
    showBatteryPercent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = appearanceMode.isDark(isSystemInDarkTheme())
    val resolvedTimeSource = timeSource ?: TimeTextDefaults.rememberTimeSource(TimeTextDefaults.timeFormat())
    MaterialTheme(colorScheme = dynamicColorScheme(LocalContext.current) ?: WatchColors) {
        WearScreenLayout(screenType, isWatch) {
            val appearance = playback?.let { rememberWearPlayerAppearance(it, coverColorsEnabled, dark, artworkPreview) }
            // Wear's default scheme is dark. Light mode needs a light palette even without a cover.
            val scheme = when {
                dark && (!coverColorsEnabled || appearance?.artwork?.seed == null) -> MaterialTheme.colorScheme
                appearance != null -> appearance.colors
                else -> rememberWearPlayerColors(null, dark)
            }
            MaterialTheme(colorScheme = scheme) {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    // Keep non-watch previews at watch width.
                    Box(
                        modifier = if (isWatch) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.widthIn(max = 280.dp).fillMaxSize().safeDrawingPadding().clipToBounds()
                        },
                    ) {
                        // The scaffold scrolls its time slot away with the active screen.
                        AppScaffold(timeText = {}) {
                            CompositionLocalProvider(
                                LocalWearAppearance provides appearance,
                                LocalWearBackdrop provides appearance?.takeIf { shareBackground && it.artwork != null },
                                LocalShowRealSourceNames provides (sourceNameType == "real"),
                                content = content,
                            )
                        }
                        Box(Modifier.align(Alignment.TopCenter)) {
                            WearTimeText(resolvedTimeSource, showBatteryPercent)
                        }
                    }
                }
            }
        }
    }
}

private val WatchColors = ColorScheme(
    primary = Color(0xFFB9C6FF),
    primaryDim = Color(0xFFA2B3EF),
    primaryContainer = Color(0xFF27376B),
    onPrimary = Color(0xFF142657),
    onPrimaryContainer = Color(0xFFDEE3FF),
    secondary = Color(0xFFBFC6DF),
    secondaryDim = Color(0xFFA9B0C9),
    secondaryContainer = Color(0xFF333D54),
    onSecondary = Color(0xFF263046),
    onSecondaryContainer = Color(0xFFDDE4FF),
    surfaceContainerLow = Color(0xFF161920),
    surfaceContainer = Color(0xFF1F232E),
    surfaceContainerHigh = Color(0xFF2B303D),
    onSurface = Color(0xFFE5E8F3),
    onSurfaceVariant = Color(0xFFC0C7DC),
    outline = Color(0xFF8891A7),
    outlineVariant = Color(0xFF465066),
    background = Color.Black,
    onBackground = Color(0xFFF2F3FB),
)
