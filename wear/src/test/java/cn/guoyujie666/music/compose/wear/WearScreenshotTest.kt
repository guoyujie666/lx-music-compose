package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioManager
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.TimeSource
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.wear.discover.WearSearchInputDialog
import cn.guoyujie666.music.compose.wear.discover.WearSearchUiState
import cn.guoyujie666.music.compose.wear.filepicker.WearFileEntry
import cn.guoyujie666.music.compose.wear.filepicker.WearFileFilter
import cn.guoyujie666.music.compose.wear.filepicker.WearFilePickerMode
import cn.guoyujie666.music.compose.wear.filepicker.WearFilePickerScreen
import cn.guoyujie666.music.compose.wear.filepicker.WearStorageRoot
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w227dp-h227dp-round-xhdpi")
class WearScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val fixedTimeSource = object : TimeSource {
        @Composable
        override fun currentTime(): String = "10:10"
    }

    private val coverBlueHour = createSampleCover(0xFF1A3A7E.toInt(), 0xFF63A4FF.toInt(), 0xFFFFD166.toInt())
    private val coverNightDrive = createSampleCover(0xFF3B1C5A.toInt(), 0xFFE94560.toInt(), 0xFFFF9F68.toInt())
    private val coverGoldenDusk = createSampleCover(0xFF14453D.toInt(), 0xFF43AA8B.toInt(), 0xFFF9C74F.toInt())

    private val sampleArtworks: Map<String, ImageBitmap> = mapOf(
        "content://media/external/audio/media/1" to coverBlueHour,
        "content://media/external/audio/media/2" to coverNightDrive,
        "https://example.com/art/blue_hour.jpg" to coverBlueHour,
        "https://example.com/art/night_drive.jpg" to coverNightDrive,
        "https://example.com/art/golden_dusk.jpg" to coverGoldenDusk,
    )

    private val sampleTracks = listOf(
        WearTrack(
            title = "Blue Hour",
            artist = "LX Sessions",
            artworkUri = "content://media/external/audio/media/1",
            mediaId = "content://media/external/audio/media/1",
        ),
        WearTrack(
            title = "Night Drive",
            artist = "LX Sessions",
            artworkUri = "content://media/external/audio/media/2",
            mediaId = "content://media/external/audio/media/2",
        ),
        WearTrack(
            title = "First Light",
            artist = "LX Sessions",
            artworkUri = null,
            mediaId = "content://media/external/audio/media/3",
        ),
    )

    private val sampleLocalTracks = listOf(
        WearLocalTrack(Uri.parse("content://media/external/audio/media/1"), sampleTracks[0], album = "Midnight", folder = "Running"),
        WearLocalTrack(Uri.parse("content://media/external/audio/media/2"), sampleTracks[1], album = "Midnight", folder = "Running"),
        WearLocalTrack(Uri.parse("content://media/external/audio/media/3"), sampleTracks[2], album = "Dawn", folder = "Commute"),
    )

    private val activePlayback = WearPlaybackState(
        currentTrack = sampleTracks.first(),
        currentQueueIndex = 0,
        currentMediaId = sampleTracks.first().mediaId,
        queue = sampleTracks,
        isPlaying = true,
        positionMs = 87_000L,
        durationMs = 210_000L,
        canSkipPrevious = false,
        canSkipNext = true,
        isReady = true,
        playMode = WearPlayMode.ListLoop,
        playbackSpeed = 1.0f,
        audioOffloadEnabled = true,
    )

    private fun createSampleCover(topColor: Int, bottomColor: Int, accentColor: Int, size: Int = 256): ImageBitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), topColor, bottomColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)
        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawCircle(size * 0.65f, size * 0.36f, size * 0.18f, sunPaint)
        val hillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x550B1020 }
        canvas.drawCircle(size * 0.35f, size * 0.95f, size * 0.55f, hillPaint)
        return bmp.asImageBitmap()
    }

    private fun captureWear(
        name: String,
        sourceNameType: String = "alias",
        beforeCapture: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalWearArtworkOverride provides { uri -> uri?.let(sampleArtworks::get) }) {
                val screen = if (LocalConfiguration.current.isScreenRound) Modifier.clip(CircleShape) else Modifier
                Box(Modifier.fillMaxSize().then(screen)) {
                    WearMusicScaffold(isWatch = true, timeSource = fixedTimeSource, sourceNameType = sourceNameType) {
                        content()
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(320L)
        beforeCapture()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/$name.png")
    }

    @Test
    fun p1_01_browseHome() = captureWear("p1_01_browse_home") {
        WearTopLevelPager(
            playback = activePlayback.copy(sleepTimer = SleepTimerState.CountingDown(1540L)),
            onPlaybackAction = {},
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
            onOpenMore = {},
            onOpenVolume = {},
            initialPage = 0,
        )
    }

    @Test
    fun p1_02_nowPlayingActive() = captureWear("p1_02_now_playing_active") {
        WearTopLevelPager(
            playback = activePlayback,
            onPlaybackAction = {},
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
            onOpenMore = {},
            onOpenVolume = {},
            initialPage = 1,
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
    fun squareLyricsPager() = captureWear("square_lyrics_pager") {
        val parsed = cn.guoyujie666.music.compose.core.lyric.LrcParser().parse(
            lrc = """
                [01:08.00]街角的灯依次亮起
                [01:11.00]风吹过屋顶
                [01:14.00]远处最后一班列车
                [01:17.00]带走了白昼的声音
                [01:20.00]漫步在午夜的微光中
                [01:26.00]蓝调时刻渐隐天际
                [01:32.00]城市灯火悄然点亮
                [01:38.00]回声在夜色里飘荡
                [01:44.00]从桥上看向远方
                [01:50.00]星光落进了江心
                [01:56.00]我沿着河岸慢慢走
            """.trimIndent(),
        )
        WearTopLevelPager(
            playback = activePlayback,
            onPlaybackAction = {},
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
            onOpenMore = {},
            onOpenVolume = {},
            lyricsState = cn.guoyujie666.music.compose.wear.lyrics.WearLyricsUiState(
                songId = "blue_hour",
                parsed = parsed,
            ),
            initialPage = 2,
        )
    }

    @Test
    fun p1_03_nowPlayingEmpty() = captureWear("p1_03_now_playing_empty") {
        NowPlayingScreen(
            playback = WearPlaybackState(),
            onPlaybackAction = null,
            onOpenMore = {},
            onOpenVolume = {},
            onOpenLibrary = {},
        )
    }

    @Test
    fun p1_04_nowPlayingPaused() = captureWear("p1_04_now_playing_paused") {
        NowPlayingScreen(
            playback = activePlayback.copy(isPlaying = false),
            onPlaybackAction = {},
            onOpenMore = {},
            onOpenVolume = {},
            onOpenLibrary = {},
        )
    }

    @Test
    fun p1_05_lyricsPlaceholder() = captureWear("p1_05_lyrics_placeholder") {
        WearTopLevelPager(
            playback = activePlayback,
            onPlaybackAction = {},
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
            onOpenMore = {},
            onOpenVolume = {},
            initialPage = 2,
        )
    }

    @Test
    fun p1_06_playerOptions() = captureWear("p1_06_player_options") {
        PlayerOptionsScreen(
            playback = activePlayback.copy(playMode = WearPlayMode.Random),
            onPlaybackAction = {},
        )
    }

    @Test
    fun p1_07_playerVolume() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * 2) / 3, 0)
        captureWear("p1_07_player_volume") {
            PlayerVolumeScreen()
        }
    }

    @Test
    fun p1_08_seekSpeed() = captureWear("p1_08_seek_speed") {
        PlaybackSeekSpeedScreen(
            playback = activePlayback.copy(playbackSpeed = 1.25f),
            onAction = {},
        )
    }

    @Test
    fun p1_09_sleepTimerIdle() = captureWear("p1_09_sleep_timer_idle") {
        SleepTimerScreen(
            playback = activePlayback,
            onAction = {},
        )
    }

    @Test
    fun p1_10_sleepTimerActive() = captureWear("p1_10_sleep_timer_active") {
        SleepTimerScreen(
            playback = activePlayback.copy(sleepTimer = SleepTimerState.CountingDown(1485L)),
            onAction = {},
        )
    }

    @Test
    fun p1_11_playbackQueueLoaded() = captureWear("p1_11_playback_queue_loaded") {
        PlaybackQueueScreen(
            playback = activePlayback,
            onAction = {},
            onOpenLibrary = {},
        )
    }

    @Test
    fun p1_12_playbackQueueEmpty() = captureWear("p1_12_playback_queue_empty") {
        PlaybackQueueScreen(
            playback = WearPlaybackState(isReady = true),
            onAction = {},
            onOpenLibrary = {},
        )
    }

    @Test
    fun p1_13_localLibraryAll() = captureWear("p1_13_local_library_all") {
        LocalLibraryScreen(
            library = WearLocalLibraryState.Loaded(sampleLocalTracks),
            canPlay = true,
            currentMediaId = sampleTracks.first().mediaId,
            isPlaying = true,
            onRequestAccess = {},
            onRefresh = {},
            onPlayTracks = { _, _, _ -> },
        )
    }

    @Test
    fun p1_14_localLibraryGrouped() = captureWear("p1_14_local_library_grouped") {
        LocalLibraryScreen(
            library = WearLocalLibraryState.Loaded(sampleLocalTracks),
            canPlay = true,
            onRequestAccess = {},
            onRefresh = {},
            onPlayTracks = { _, _, _ -> },
            initialGroupMode = WearLocalGroupMode.Album,
        )
    }

    @Test
    fun p1_15_localLibraryPermission() = captureWear("p1_15_local_library_permission") {
        LocalLibraryScreen(
            library = WearLocalLibraryState.PermissionRequired,
            canPlay = true,
            onRequestAccess = {},
            onRefresh = {},
            onPlayTracks = { _, _, _ -> },
        )
    }

    @Test
    fun p1_16_filePickerRoots() = captureWear("p1_16_file_picker_roots") {
        val roots = listOf(
            WearStorageRoot("app_music", "Music", File("/app/Music")),
            WearStorageRoot("app_scripts", "Scripts", File("/app/Scripts")),
            WearStorageRoot("app_backups", "Backups", File("/app/Backups")),
            WearStorageRoot("shared_download", "Download", File("/sdcard/Download"), requiresAllFilesAccess = true),
        )
        WearFilePickerScreen(
            roots = roots,
            hasAllFilesAccess = false,
            filter = WearFileFilter.All,
            mode = WearFilePickerMode.SelectFile,
        )
    }

    @Test
    fun p1_17_filePickerDirectory() = captureWear("p1_17_file_picker_directory") {
        val dir = File("/app/Scripts")
        val roots = listOf(WearStorageRoot("app_scripts", "Scripts", dir))
        val fakeEntries = listOf(
            WearFileEntry("custom", "/app/Scripts/custom", isDirectory = true),
            WearFileEntry("lx-source-v2.js", "/app/Scripts/lx-source-v2.js", isDirectory = false, sizeBytes = 18_432L),
            WearFileEntry("playlists.lxmc", "/app/Scripts/playlists.lxmc", isDirectory = false, sizeBytes = 245_760L),
        )
        WearFilePickerScreen(
            roots = roots,
            hasAllFilesAccess = true,
            initialDirectory = dir,
            listEntries = { _, _, _ -> fakeEntries },
        )
    }

    @Test
    fun p1_18_localLibrarySwipeRevealed() = captureWear("p1_18_local_library_swipe_revealed") {
        LocalLibraryScreen(
            library = WearLocalLibraryState.Loaded(sampleLocalTracks),
            canPlay = true,
            currentMediaId = sampleTracks.first().mediaId,
            isPlaying = true,
            onRequestAccess = {},
            onRefresh = {},
            onPlayTracks = { _, _, _ -> },
            onOpenTrackDetail = {},
            initialRevealedIndex = 0,
        )
    }

    @Test
    fun p1_19_queueSwipeRevealed() = captureWear("p1_19_queue_swipe_revealed") {
        PlaybackQueueScreen(
            playback = activePlayback,
            onAction = {},
            onOpenLibrary = {},
            initialRevealedIndex = 0,
        )
    }

    @Test
    fun p1_20_playbackQueuePaused() = captureWear("p1_20_playback_queue_paused") {
        PlaybackQueueScreen(
            playback = activePlayback.copy(isPlaying = false),
            onAction = {},
            onOpenLibrary = {},
        )
    }

    // ── Phase 2: Playlists, Editing, Sorting, Multi-select, Duplicates & Backup ──

    private val samplePlaylistSongs = listOf(
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "content://media/external/audio/media/1",
            name = "Blue Hour",
            singer = "LX Sessions",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.LOCAL,
            interval = "03:30",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal(
                songId = "1",
                albumName = "Midnight",
                picUrl = "content://media/external/audio/media/1",
                filePath = "content://media/external/audio/media/1",
            ),
        ),
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "content://media/external/audio/media/2",
            name = "Night Drive",
            singer = "LX Sessions",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
            interval = "04:05",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline(
                songId = "2",
                albumName = "OutRun",
                picUrl = "content://media/external/audio/media/2",
            ),
        ),
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "content://media/external/audio/media/3",
            name = "First Light",
            singer = "Aurora",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.TX,
            interval = "03:18",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline(
                songId = "3",
                albumName = "Dawn",
                picUrl = null,
            ),
        ),
    )

    private val samplePlaylists = listOf(
        cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary(
            id = cn.guoyujie666.music.compose.core.model.ListIds.DEFAULT,
            name = "试听列表",
            songCount = 3,
            isBuiltIn = true,
            coverUri = "content://media/external/audio/media/1",
        ),
        cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary(
            id = cn.guoyujie666.music.compose.core.model.ListIds.LOVE,
            name = "我的收藏",
            songCount = 12,
            isBuiltIn = true,
            coverUri = "content://media/external/audio/media/2",
        ),
        cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary(
            id = "user_running",
            name = "夜跑精选",
            songCount = 8,
            isBuiltIn = false,
            coverUri = "content://media/external/audio/media/1",
        ),
    )

    @Test
    fun p2_01_playlistList() = captureWear("p2_01_playlist_list") {
        cn.guoyujie666.music.compose.wear.library.PlaylistListScreen(
            playlists = samplePlaylists,
            onOpenPlaylist = {},
            onCreatePlaylist = {},
            onDeletePlaylist = {},
            onOpenBackup = {},
        )
    }

    @Test
    fun p2_02_playlistDetail() = captureWear("p2_02_playlist_detail") {
        cn.guoyujie666.music.compose.wear.library.PlaylistDetailScreen(
            playlist = samplePlaylists[2],
            songs = samplePlaylistSongs,
            currentMediaId = samplePlaylistSongs.first().id,
            isPlaying = true,
            canPlay = true,
            onPlaySongs = { _, _, _ -> true },
            onRemoveSong = {},
            onOpenSongDetail = {},
            onOpenManage = {},
            onOpenBackup = {},
        )
    }

    @Test
    fun p2_03_playlistDetailEmpty() = captureWear("p2_03_playlist_detail_empty") {
        cn.guoyujie666.music.compose.wear.library.PlaylistDetailScreen(
            playlist = samplePlaylists[2].copy(songCount = 0),
            songs = emptyList(),
            currentMediaId = null,
            isPlaying = false,
            canPlay = true,
            onPlaySongs = { _, _, _ -> false },
            onRemoveSong = {},
            onOpenSongDetail = {},
            onOpenManage = {},
            onOpenBackup = {},
        )
    }

    @Test
    fun p2_04_playlistActions() = captureWear("p2_04_playlist_actions") {
        cn.guoyujie666.music.compose.wear.library.PlaylistActionsScreen(
            playlist = samplePlaylists[2],
            onOpenSort = {},
            onOpenReorder = {},
            onOpenMultiSelect = {},
            onOpenDuplicates = {},
            onExportSingleList = {},
            onRenamePlaylist = {},
            onDeletePlaylist = {},
        )
    }

    @Test
    fun p2_05_playlistSort() = captureWear("p2_05_playlist_sort") {
        cn.guoyujie666.music.compose.wear.library.PlaylistSortScreen(
            initialField = cn.guoyujie666.music.compose.wear.library.WearSortField.Artist,
            initialOrder = cn.guoyujie666.music.compose.wear.library.WearSortOrder.Ascending,
            onApplySort = { _, _ -> },
        )
    }

    @Test
    fun p2_06_playlistReorder() = captureWear("p2_06_playlist_reorder") {
        cn.guoyujie666.music.compose.wear.library.PlaylistReorderScreen(
            songs = samplePlaylistSongs,
            initialSelectedIndex = 1,
            onSaveOrder = {},
        )
    }

    @Test
    fun p2_07_playlistMultiSelect() = captureWear("p2_07_playlist_multiselect") {
        cn.guoyujie666.music.compose.wear.library.PlaylistMultiSelectScreen(
            songs = samplePlaylistSongs,
            initialSelectedIds = setOf(samplePlaylistSongs[0].id, samplePlaylistSongs[1].id),
            onBatchAddToPlaylist = {},
            onBatchMoveToPlaylist = {},
            onBatchRemove = {},
        )
    }

    @Test
    fun p2_08_playlistDuplicates() = captureWear("p2_08_playlist_duplicates") {
        val withDup = samplePlaylistSongs + samplePlaylistSongs[0].copy(
            id = "dup_blue_hour",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.KG,
        )
        cn.guoyujie666.music.compose.wear.library.PlaylistDuplicatesScreen(
            songs = withDup,
            onCleanIndices = {},
        )
    }

    @Test
    fun p2_09_songDetail() = captureWear("p2_09_song_detail") {
        cn.guoyujie666.music.compose.wear.library.SongDetailScreen(
            song = samplePlaylistSongs[0],
            isLoved = true,
            canPlayNext = true,
            onToggleLove = {},
            onPlayNext = {},
            onAddToPlaylist = {},
        )
    }

    @Test
    fun p2_10_backupRestore() = captureWear("p2_10_backup_restore") {
        cn.guoyujie666.music.compose.wear.library.WearBackupScreen(
            lastResult = cn.guoyujie666.music.compose.wear.library.WearBackupActionResult(
                success = true,
                fileName = "lx_music_playlists_20261209.lxmc",
            ),
            onRequestExport = {},
            onRequestImportFile = {},
        )
    }

    @Test
    fun p2_11_backupImportConfirm() = captureWear("p2_11_backup_import_confirm") {
        cn.guoyujie666.music.compose.wear.library.WearBackupScreen(
            lastResult = null,
            pendingImportFileName = "lx_music_all_data.lxmc",
            onRequestExport = {},
            onRequestImportFile = {},
        )
    }

    // ---- Phase 3: Custom Sources, Online Discover, Lyrics & Comments ----

    private val sampleOnlineSongs = listOf(
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "wy_blue_hour",
            name = "Blue Hour",
            singer = "LX Sessions",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
            interval = "03:30",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline(
                songId = "wy_blue_hour",
                albumName = "Midnight",
                picUrl = "https://example.com/art/blue_hour.jpg",
            ),
        ),
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "tx_night_drive",
            name = "Night Drive",
            singer = "LX Sessions",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.TX,
            interval = "04:12",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline(
                songId = "tx_night_drive",
                albumName = "Afterglow",
                picUrl = "https://example.com/art/night_drive.jpg",
            ),
        ),
        cn.guoyujie666.music.compose.core.model.MusicInfo(
            id = "kg_golden_dusk",
            name = "Golden Dusk",
            singer = "Aurora Trio",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.KG,
            interval = "03:48",
            meta = cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline(
                songId = "kg_golden_dusk",
                albumName = "Horizon",
                picUrl = "https://example.com/art/golden_dusk.jpg",
            ),
        ),
    )

    private val samplePlazaLists = listOf(
        cn.guoyujie666.music.compose.core.music.SongListItem(
            id = "pl_1",
            name = "深夜电台精选",
            pic = "https://example.com/art/blue_hour.jpg",
            playCount = 1_280_000L,
            author = "LX 编辑部",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
        ),
        cn.guoyujie666.music.compose.core.music.SongListItem(
            id = "pl_2",
            name = "城市夜跑节拍",
            pic = "https://example.com/art/night_drive.jpg",
            playCount = 452_000L,
            author = "Run Club",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
        ),
        cn.guoyujie666.music.compose.core.music.SongListItem(
            id = "pl_3",
            name = "轻电子氛围集",
            pic = "https://example.com/art/golden_dusk.jpg",
            playCount = 89_500L,
            author = "Ambient Lab",
            source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
        ),
    )

    @Test
    fun p3_01_discoverHome() = captureWear("p3_01_discover_home") {
        cn.guoyujie666.music.compose.wear.discover.WearDiscoverHomeScreen(
            activeUserApiName = "六音自定义源",
            onOpenSearch = {},
            onOpenPlaza = {},
            onOpenLeaderboards = {},
            onOpenUserApi = {},
        )
    }

    @Test
    fun p3_02_searchSongs() = captureWear("p3_02_search_songs") {
        sampleSearch(cn.guoyujie666.music.compose.core.model.KnownSources.ALL)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
    fun squareSearchRealSource() = captureWear("square_search_real_source", sourceNameType = "real") {
        sampleSearch(cn.guoyujie666.music.compose.core.model.KnownSources.WY)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
    fun squareSearchSuggestions() = captureWear("square_search_suggestions") {
        WearSearchInputDialog(
            uiState = WearSearchUiState(query = "夜", history = listOf("夜曲")),
            fetchSuggestions = { _, _ -> listOf("夜空中最亮的星", "夜的第七章") },
            onDismiss = {},
            onSearch = {},
        )
    }

    @Composable
    private fun sampleSearch(source: String) {
        cn.guoyujie666.music.compose.wear.discover.WearSearchScreen(
            uiState = cn.guoyujie666.music.compose.wear.discover.WearSearchUiState(
                query = "Blue Hour",
                tab = cn.guoyujie666.music.compose.wear.discover.WearSearchTab.Songs,
                source = source,
                songResults = sampleOnlineSongs,
                hasMore = true,
                searched = true,
            ),
            currentMediaId = sampleOnlineSongs.first().id,
            isPlaying = true,
            onSearch = {},
            onClearSearch = {},
            fetchSuggestions = { _, _ -> emptyList() },
            onLoadMore = {},
            onSwitchTab = {},
            onCycleSource = {},
            onClearHistory = {},
            onPlaySong = { _, _ -> },
            onPlayNext = {},
            onOpenSongDetail = {},
            onOpenSongList = {},
        )
    }

    @Test
    fun p3_03_plaza() = captureWear("p3_03_plaza") {
        cn.guoyujie666.music.compose.wear.discover.WearSongListPlazaScreen(
            uiState = cn.guoyujie666.music.compose.wear.discover.WearPlazaUiState(
                source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
                sortId = "hot",
                selectedTagId = "华语",
                selectedTagName = "华语",
                items = samplePlazaLists,
                hasMore = true,
            ),
            onCycleSource = {},
            onToggleSort = {},
            onSelectTag = { _, _ -> },
            onOpenByIdOrUrl = {},
            onOpenSongList = {},
            onLoadMore = {},
        )
    }

    @Test
    fun p3_04_onlinePlaylist() = captureWear("p3_04_online_playlist") {
        cn.guoyujie666.music.compose.wear.discover.WearOnlinePlaylistScreen(
            uiState = cn.guoyujie666.music.compose.wear.discover.WearOnlinePlaylistUiState(
                source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
                listId = "pl_1",
                info = cn.guoyujie666.music.compose.core.music.SongListDetailInfo(
                    name = "深夜电台精选",
                    pic = "https://example.com/art/blue_hour.jpg",
                    author = "LX 编辑部",
                    playCount = 1_280_000L,
                ),
                songs = sampleOnlineSongs,
                isCollected = true,
                hasMore = true,
            ),
            currentMediaId = sampleOnlineSongs.first().id,
            isPlaying = true,
            onPlaySongs = { _, _ -> },
            onPlayNext = {},
            onOpenSongDetail = {},
            onPlayAll = { _, _ -> },
            onToggleCollect = {},
            onSyncCollected = {},
            onLoadMore = {},
        )
    }

    @Test
    fun p3_05_leaderboards() = captureWear("p3_05_leaderboards") {
        cn.guoyujie666.music.compose.wear.discover.WearLeaderboardScreen(
            uiState = cn.guoyujie666.music.compose.wear.discover.WearLeaderboardUiState(
                source = cn.guoyujie666.music.compose.core.model.KnownSources.WY,
                boards = listOf(
                    cn.guoyujie666.music.compose.core.music.LeaderboardItem(
                        id = "3778678",
                        name = "热歌榜",
                        pic = "https://example.com/art/blue_hour.jpg",
                    ),
                    cn.guoyujie666.music.compose.core.music.LeaderboardItem(
                        id = "3779629",
                        name = "新歌榜",
                        pic = "https://example.com/art/night_drive.jpg",
                    ),
                    cn.guoyujie666.music.compose.core.music.LeaderboardItem(
                        id = "19723756",
                        name = "飙升榜",
                        pic = "https://example.com/art/golden_dusk.jpg",
                    ),
                ),
            ),
            onCycleSource = {},
            onOpenBoard = {},
        )
    }

    @Test
    fun p3_06_userApiManage() = captureWear("p3_06_user_api_manage") {
        val api1 = cn.guoyujie666.music.compose.core.model.UserApiInfo(
            id = "api_1",
            name = "六音自定义源",
            version = "2.1.0",
            author = "Community",
        )
        val api2 = cn.guoyujie666.music.compose.core.model.UserApiInfo(
            id = "api_2",
            name = "备用测试音源",
            version = "1.0.3",
            author = "LX",
        )
        cn.guoyujie666.music.compose.wear.userapi.WearUserApiScreen(
            uiState = cn.guoyujie666.music.compose.wear.userapi.WearUserApiUiState(
                apis = listOf(api1, api2),
                activeId = api1.id,
                status = cn.guoyujie666.music.compose.core.model.UserApiStatus(
                    status = true,
                    apiInfo = api1,
                ),
                isEngineLoaded = true,
            ),
            onImportFromFile = {},
            onImportFromUrl = {},
            onSelectSource = {},
            onDeleteSource = {},
            onReleaseEngine = {},
            onDismissUpdateAlert = {},
        )
    }

    @Test
    fun p3_07_sourceSwitch() = captureWear("p3_07_source_switch") {
        cn.guoyujie666.music.compose.wear.userapi.SourceSwitchScreen(
            originSong = sampleOnlineSongs[0],
            alternatives = listOf(sampleOnlineSongs[1], sampleOnlineSongs[2]),
            isLoading = false,
            onSelectAlternative = {},
        )
    }

    @Test
    fun p3_08_lyricsActive() = captureWear("p3_08_lyrics_active") {
        val parsed = cn.guoyujie666.music.compose.core.lyric.LrcParser().parse(
            lrc = "[01:20.00]Walking through the midnight glow\n" +
                "[01:26.00]Blue hour fades into the sky\n" +
                "[01:32.00]City lights begin to shine\n" +
                "[01:38.00]Echoes drifting through the night",
            tLrc = "[01:20.00]漫步在午夜的微光中\n" +
                "[01:26.00]蓝调时刻渐隐天际\n" +
                "[01:32.00]城市灯火悄然点亮\n" +
                "[01:38.00]回声在夜色里飘荡",
            lxLrc = "[01:26.00]<0,500>Blue <500,600>hour <1100,700>fades <1800,700>into <2500,600>the <3100,900>sky",
        )
        cn.guoyujie666.music.compose.wear.lyrics.WearLyricsScreen(
            playback = activePlayback.copy(positionMs = 87_500L),
            positionProvider = { 87_500L },
            lyricsState = cn.guoyujie666.music.compose.wear.lyrics.WearLyricsUiState(
                songId = "wy:wy_blue_hour",
                parsed = parsed,
                settings = cn.guoyujie666.music.compose.wear.lyrics.WearLyricsSettings(
                    wordHighlight = true,
                    showTranslation = true,
                    showRomaji = false,
                    tapToSeek = true,
                ),
            ),
            onPlaybackAction = {},
        )
    }

    @Test
    fun p3_09_lyricsSettings() = captureWear("p3_09_lyrics_settings") {
        cn.guoyujie666.music.compose.wear.lyrics.WearLyricsSettingsScreen(
            settings = cn.guoyujie666.music.compose.wear.lyrics.WearLyricsSettings(
                wordHighlight = true,
                showTranslation = true,
                showRomaji = false,
                tapToSeek = true,
                fontSize = cn.guoyujie666.music.compose.wear.lyrics.WearLyricFontSize.Medium,
            ),
            onUpdateSettings = {},
        )
    }

    @Test
    fun p3_10_commentsHot() = captureWear("p3_10_comments_hot") { SampleComments() }

    @Test
    fun p3_12_commentReplies() = captureWear("p3_12_comment_replies", beforeCapture = {
        composeRule.onNodeWithText("星河漫游者").performClick()
        composeRule.mainClock.advanceTimeBy(320L)
        composeRule.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-comments-hot")))
            .performScrollToIndex(2)
        composeRule.mainClock.advanceTimeBy(500L)
    }) { SampleComments() }

    @Composable
    private fun SampleComments() {
        val hotComments = listOf(
            cn.guoyujie666.music.compose.core.music.CommentItem(
                id = "c1",
                userName = "星河漫游者",
                content = "戴着手表夜跑听到前奏响起的那一刻，整个街道都亮了起来！",
                time = "2小时前",
                likes = 1286,
                location = "上海",
                images = listOf(
                    "https://example.com/art/blue_hour.jpg",
                    "https://example.com/art/night_drive.jpg",
                ),
                replies = listOf(
                    cn.guoyujie666.music.compose.core.music.CommentItem(
                        id = "r1",
                        userName = "晚风",
                        content = "同感，这首的鼓点太适合配速了。",
                        time = "1小时前",
                        location = "杭州",
                        images = listOf("https://example.com/art/golden_dusk.jpg"),
                        likes = 24,
                    ),
                ),
                replyCount = 1,
            ),
            cn.guoyujie666.music.compose.core.music.CommentItem(
                id = "c2",
                userName = "LoFi 旅人",
                content = "编曲层次很细腻，耳机里低频特别舒服。",
                time = "昨天",
                likes = 342,
                location = "杭州",
            ),
        )
        cn.guoyujie666.music.compose.wear.comment.WearCommentScreen(
            commentsState = cn.guoyujie666.music.compose.core.music.SongCommentsState(
                musicInfo = sampleOnlineSongs[0],
                hot = cn.guoyujie666.music.compose.core.music.CommentPageState(
                    items = hotComments,
                    total = 2,
                    page = 1,
                    hasMore = false,
                    loaded = true,
                ),
            ),
            onRefresh = {},
            onLoadMore = {},
            onRetry = {},
            onOpenImages = { _, _ -> },
        )
    }

    @Test
    fun p3_11_commentImagePreview() = captureWear("p3_11_comment_image_preview") {
        cn.guoyujie666.music.compose.wear.comment.WearCommentImagePreviewScreen(
            images = listOf(
                "https://example.com/art/blue_hour.jpg",
                "https://example.com/art/night_drive.jpg",
            ),
            initialIndex = 0,
            initialScale = 1.5f,
        )
    }

    // ---- Phase 4: Offline Downloads, Cache & Settings ----

    @Test
    fun p4_01_downloadsActive() = captureWear("p4_01_downloads_active") {
        val activeTask = cn.guoyujie666.music.compose.wear.download.WearDownloadTaskItem(
            id = "dl_1",
            song = sampleOnlineSongs[0],
            quality = cn.guoyujie666.music.compose.core.model.KnownQualities._320K,
            fileName = "Blue Hour - LX Sessions.mp3",
            filePath = "/data/Downloads/Blue Hour - LX Sessions.mp3",
            status = cn.guoyujie666.music.compose.core.model.DownloadTaskStatuses.RUN,
            progress = 0.64f,
            downloadedBytes = 5_400_000L,
            totalBytes = 8_400_000L,
        )
        val offlineFile = cn.guoyujie666.music.compose.wear.download.WearDownloadedFile(
            name = "Night Drive - LX Sessions.mp3",
            title = "Night Drive",
            artist = "LX Sessions",
            filePath = "/data/Downloads/Night Drive - LX Sessions.mp3",
            sizeBytes = 6_850_000L,
            lastModifiedMs = 1_700_000_000_000L,
        )
        cn.guoyujie666.music.compose.wear.download.WearDownloadScreen(
            uiState = cn.guoyujie666.music.compose.wear.download.WearDownloadUiState(
                tasks = listOf(activeTask),
                downloadedFiles = listOf(offlineFile),
                policy = cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy(
                    quality = cn.guoyujie666.music.compose.core.model.KnownQualities._320K,
                    wifiOnly = true,
                    chargingOnly = false,
                ),
                totalDownloadedBytes = offlineFile.sizeBytes,
            ),
            currentMediaId = null,
            isPlaying = false,
            onOpenPolicy = {},
            onCancelTask = {},
            onClearCompleted = {},
            onPlayDownloaded = { _, _ -> },
            onDeleteDownloaded = {},
        )
    }

    @Test
    fun p4_02_downloadsEmpty() = captureWear("p4_02_downloads_empty") {
        cn.guoyujie666.music.compose.wear.download.WearDownloadScreen(
            uiState = cn.guoyujie666.music.compose.wear.download.WearDownloadUiState(),
            currentMediaId = null,
            isPlaying = false,
            onOpenPolicy = {},
            onCancelTask = {},
            onClearCompleted = {},
            onPlayDownloaded = { _, _ -> },
            onDeleteDownloaded = {},
        )
    }

    @Test
    fun p4_03_downloadPolicy() = captureWear("p4_03_download_policy") {
        cn.guoyujie666.music.compose.wear.download.WearDownloadPolicyScreen(
            policy = cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy(
                quality = cn.guoyujie666.music.compose.core.model.KnownQualities._128K,
                wifiOnly = true,
                chargingOnly = false,
            ),
            onUpdatePolicy = {},
        )
    }

    private val sampleSettingsState = cn.guoyujie666.music.compose.wear.settings.WearSettingsUiState(
        playQuality = cn.guoyujie666.music.compose.core.model.KnownQualities._320K,
        audioOffloadEnabled = true,
        startupAutoPlay = false,
        savePlayTime = true,
        autoSkipFailedTrack = true,
        sourceNameType = "alias",
        coverColorsEnabled = true,
        appearanceMode = cn.guoyujie666.music.compose.core.model.AppearanceMode.Dark,
        langId = null,
        cacheLimitMb = 250,
        cacheUsageBytes = 42_600_000L,
    )

    @Test
    fun p4_04_settingsHome() = captureWear("p4_04_settings_home") {
        cn.guoyujie666.music.compose.wear.settings.WearSettingsHomeScreen(
            uiState = sampleSettingsState,
            activeUserApiName = "六音自定义源",
            onOpenPlaybackSettings = {},
            onOpenLyricsSettings = {},
            onOpenSourceSettings = {},
            onOpenAppearanceSettings = {},
            onOpenStorageSettings = {},
            onOpenAbout = {},
        )
    }

    @Test
    fun p4_05_settingsPlayback() = captureWear("p4_05_settings_playback") {
        cn.guoyujie666.music.compose.wear.settings.WearPlaybackSettingsScreen(
            uiState = sampleSettingsState,
            audioOffloadEnabled = true,
            onSelectQuality = {},
            onToggleAudioOffload = {},
            onToggleStartupAutoPlay = {},
            onToggleSavePlayTime = {},
            onSelectTrialPosition = {},
            onToggleAutoSkipFailed = {},
        )
    }

    @Test
    fun p4_06_settingsSources() = captureWear("p4_06_settings_sources") {
        cn.guoyujie666.music.compose.wear.settings.WearSourceSettingsScreen(
            activeUserApiName = "六音自定义源",
            onOpenUserApi = {},
            onSelectSourceNameType = {},
        )
    }

    @Test
    fun p4_07_settingsAppearance() = captureWear("p4_07_settings_appearance") {
        cn.guoyujie666.music.compose.wear.settings.WearAppearanceSettingsScreen(
            uiState = sampleSettingsState,
            onToggleCoverColors = {},
            onSelectScreenType = {},
            onSelectAppearanceMode = {},
            onSelectLanguage = {},
        )
    }

    @Test
    fun p4_08_settingsStorage() = captureWear("p4_08_settings_storage") {
        cn.guoyujie666.music.compose.wear.settings.WearStorageSettingsScreen(
            uiState = sampleSettingsState,
            downloadedBytes = 18_900_000L,
            hasAllFilesAccess = true,
            onSelectCacheLimitMb = {},
            onClearCache = {},
            onOpenDownloadPolicy = {},
            onOpenBackup = {},
            onRequestAllFilesAccess = {},
        )
    }

    @Test
    fun p4_09_settingsAbout() = captureWear("p4_09_settings_about") {
        cn.guoyujie666.music.compose.wear.settings.WearAboutScreen(
            versionName = "2.0.1",
            onCheckUpdates = {},
        )
    }

    @Test
    fun p4_10_wearUpdate() = captureWear("p4_10_wear_update") {
        cn.guoyujie666.music.compose.wear.settings.WearUpdateScreen {
            cn.guoyujie666.music.compose.core.update.ReleaseUpdate.Available(
                version = "2.0.2",
                notes = "评论回复支持查看配图。\n修复图片预览时无法侧滑返回的问题。",
                downloadUrl = "https://example.com/LX-Wear-universal.apk",
                versionCode = 100005,
            )
        }
    }

    // -------------------------------------------------------------------------
    // Phase 5: Phone Companion Sync, Dual-Mode & GMS-Free LAN Pairing
    // -------------------------------------------------------------------------

    @Test
    fun p5_01_syncHomeConnected() = captureWear("p5_01_sync_home_connected") {
        cn.guoyujie666.music.compose.wear.sync.WearSyncHomeScreen(
            uiState = cn.guoyujie666.music.compose.wear.sync.WearSyncUiState(
                target = cn.guoyujie666.music.compose.wearsync.PlaybackTarget.Phone,
                preferredChannel = cn.guoyujie666.music.compose.wearsync.WearTransportKind.Auto,
                activeChannel = cn.guoyujie666.music.compose.wearsync.WearTransportKind.Lan,
                connectedDeviceName = "Pixel 9 Pro",
                lanHost = "192.168.1.24",
                lanPort = 23339,
                pairingCode = "654321",
                syncStrategy = cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy.Merge,
                statusMessage = "歌单与音源已同步",
            ),
            onSelectTarget = {},
            onCycleChannel = {},
            onToggleStrategy = {},
            onOpenLanPairing = {},
            onPullSync = {},
            onPushSync = {},
            onOpenOfflinePull = {},
            onConnectNow = {},
        )
    }

    @Test
    fun p5_02_lanPairing() = captureWear("p5_02_lan_pairing") {
        cn.guoyujie666.music.compose.wear.sync.WearLanPairingScreen(
            uiState = cn.guoyujie666.music.compose.wear.sync.WearSyncUiState(
                lanHost = "192.168.1.24",
                lanPort = 23339,
                pairingCode = "654321",
                discoveredPeers = listOf(
                    cn.guoyujie666.music.compose.wearsync.DiscoveredLanPeer(
                        name = "LX-Music-Pixel",
                        host = "192.168.1.24",
                        port = 23339,
                    ),
                ),
            ),
            onStartScan = {},
            onSelectPeer = {},
            onUpdateHostPort = { _, _ -> },
            onUpdatePairingCode = {},
            onVerifyConnection = {},
        )
    }

    @Test
    fun p5_03_offlinePull() = captureWear("p5_03_offline_pull") {
        cn.guoyujie666.music.compose.wear.sync.WearOfflinePullScreen(
            uiState = cn.guoyujie666.music.compose.wear.sync.WearSyncUiState(
                connectedDeviceName = "Pixel 9 Pro",
                transferProgress = 0.60f,
                phoneOfflineCatalog = listOf(
                    cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor(
                        id = "track_1",
                        title = "Blue Hour",
                        artist = "LX Sessions",
                        fileName = "Blue Hour - LX Sessions.flac",
                        sizeBytes = 28_400_000L,
                        sha256Hex = "abc",
                    ),
                    cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor(
                        id = "track_2",
                        title = "Midnight Runner",
                        artist = "Neon Pulse",
                        fileName = "Midnight Runner - Neon Pulse.mp3",
                        sizeBytes = 9_600_000L,
                        sha256Hex = "def",
                    ),
                ),
            ),
            onRefresh = {},
            onPullTrack = {},
        )
    }

    @Test
    fun p5_04_remotePhoneVolume() = captureWear("p5_04_remote_phone_volume") {
        RemotePhoneVolumeScreen(
            volumePercent = 75,
            onSetVolumePercent = {},
        )
    }

    @Test
    fun p5_05_browseHomePhoneRemote() = captureWear("p5_05_browse_home_phone_remote") {
        WearTopLevelPager(
            playback = activePlayback,
            onPlaybackAction = {},
            onOpenLocalLibrary = {},
            onOpenQueue = {},
            onOpenFilePicker = {},
            onOpenSleepTimer = {},
            onOpenSeekSpeed = {},
            onOpenMore = {},
            onOpenVolume = {},
            playbackTarget = cn.guoyujie666.music.compose.wearsync.PlaybackTarget.Phone,
            initialPage = 0,
        )
    }
}
