package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
import cn.guoyujie666.music.compose.ui.common.AddToPlaylistDialog
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.MaxPlayerCoverSize
import cn.guoyujie666.music.compose.ui.common.PlayerCover
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.playdetail.components.LyricView
import cn.guoyujie666.music.compose.ui.playdetail.components.LocalBackgroundArtwork
import cn.guoyujie666.music.compose.ui.playdetail.components.AnimatedPlayerArtworkMesh
import cn.guoyujie666.music.compose.ui.playdetail.components.PlaybackActionGroup
import cn.guoyujie666.music.compose.ui.playdetail.components.PlaybackButtonGroup
import cn.guoyujie666.music.compose.ui.playdetail.components.PlaybackSeekBar
import cn.guoyujie666.music.compose.ui.playdetail.components.seekPositionMs
import cn.guoyujie666.music.compose.ui.playdetail.components.PlayerArtworkBackdrop
import cn.guoyujie666.music.compose.ui.playdetail.components.PLAYER_PAGE_SCRIM_STRENGTH
import cn.guoyujie666.music.compose.ui.playdetail.components.playerButton
import cn.guoyujie666.music.compose.ui.playdetail.components.rememberPlayerArtwork
import cn.guoyujie666.music.compose.ui.theme.LocalThemeColors
import cn.guoyujie666.music.compose.ui.theme.LocalThemeIsDark
import cn.guoyujie666.music.compose.ui.theme.materialColorScheme
import kotlinx.coroutines.launch

@Composable
fun PlayDetailScreen(
    onBack: () -> Unit = {},
    onShowComment: () -> Unit = {},
    shareCover: Boolean = false,
    onCoverSettledChange: (Boolean) -> Unit = {},
    viewModel: PlayerViewModel = hiltViewModel(),
    onShowDesktopLyrics: (() -> Unit)? = null,
    onQueueBackActionChange: ((() -> Unit)?) -> Unit = {},
) {
    val current by viewModel.currentMusicInfo.collectAsStateWithLifecycle()
    val quality by viewModel.currentQuality.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val song = current?.musicInfo
    val track = song?.let(::trackIdentity)
    val scrubFraction = remember(track) { mutableStateOf<Float?>(null) }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSleepTimer by rememberSaveable { mutableStateOf(false) }
    var pendingPlaylistSong by remember { mutableStateOf<MusicInfo?>(null) }
    var queueVisible by rememberSaveable { mutableStateOf(false) }
    val unobscured = !showSettings && !showSleepTimer && pendingPlaylistSong == null && !queueVisible
    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val lyricsSelected = pager.settledPage == 1
    var queueSorting by rememberSaveable { mutableStateOf(false) }
    val playerSettled = !queueVisible
    val showQueue = remember { { queueVisible = true } }
    val hideQueue = remember {
        {
            if (queueSorting) queueSorting = false else queueVisible = false
        }
    }
    val latestQueueBack = rememberUpdatedState(onQueueBackActionChange)
    SideEffect { latestQueueBack.value(if (queueVisible) hideQueue else null) }
    DisposableEffect(Unit) { onDispose { latestQueueBack.value(null) } }
    // Opening a modal doesn't unmount or move the shared cover.
    val coverSettled = !lyricsSelected && !pager.isScrollInProgress
    SideEffect { onCoverSettledChange(coverSettled) }

    val appColors = MaterialTheme.colorScheme
    val darkTheme = LocalThemeIsDark.current
    val colorSettings = LocalThemeColors.current
    val artwork = if (colorSettings.dynamicBackground) LocalBackgroundArtwork.current
        else rememberPlayerArtwork(LocalPlayerCover.current?.url)
    val seed = artwork?.seed?.takeIf { colorSettings.coverColorsEnabled && !colorSettings.usesDynamicCoverColors }
    val playerColors = remember(seed, darkTheme, colorSettings.style, colorSettings.effectiveSpec, appColors) {
        if (seed == null) appColors else materialColorScheme(seed, darkTheme, colorSettings.style, colorSettings.effectiveSpec)
    }
    MaterialTheme(colorScheme = playerColors) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 540.dp && maxWidth > maxHeight
            if (colorSettings.playerMeshGradientEnabled) {
                // Explicit experimental player background takes precedence here only.
                AnimatedPlayerArtworkMesh(
                    artwork = artwork,
                    coverKey = LocalPlayerCover.current?.url,
                    playing = isPlaying,
                    visible = unobscured && playerSettled,
                    actuallyPlaying = viewModel::isActuallyPlaying,
                    modifier = Modifier.matchParentSize(),
                )
            } else if (!colorSettings.usesSharedBackground) {
                // One background behind the cover and lyric pages; never decode/blur
                // again when switching the pager. Shared mode keeps the root layer.
                PlayerArtworkBackdrop(
                    artwork,
                    modifier = Modifier.matchParentSize(),
                    scrimStrength = PLAYER_PAGE_SCRIM_STRENGTH,
                )
            }
            PlaybackQueuePager(
                allowPlayerSwipe = !lyricsSelected && unobscured && !pager.isScrollInProgress,
                showQueue = showQueue,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlayDetailHeader(
                        songName = song?.name ?: t("not_playing"),
                        singer = song?.singer ?: t("select_song_to_play"),
                        onBack = onBack,
                        onAddToPlaylist = song?.let { snapshot -> { pendingPlaylistSong = snapshot } },
                        modifier = Modifier.queueRevealSwipe(showQueue, enabled = lyricsSelected && unobscured),
                        qualityAction = {
                            if (song != null && !song.isLocal) key(track) {
                                SongQualityMenu(
                                    current = quality,
                                    probe = { viewModel.probeQuality(song, it) },
                                    onSelect = { tier, url -> viewModel.selectQuality(song, tier, url) },
                                )
                            }
                        },
                    )
                    val media: @Composable (Modifier) -> Unit = { modifier ->
                        PlayerMediaPager(
                            pager = pager,
                            onPageSelected = { page -> scope.launch { pager.animateScrollToPage(page) } },
                            track = track,
                            albumName = song?.meta?.albumName,
                            shareCover = shareCover && coverSettled,
                            lyricsVisible = (lyricsSelected || pager.targetPage == 1) && unobscured && playerSettled,
                            scrubFraction = scrubFraction,
                            viewModel = viewModel,
                            isPlaying = isPlaying,
                            modifier = modifier.testTag("playerDetailMedia"),
                        )
                    }
                    val controls: @Composable (Modifier) -> Unit = { modifier ->
                        PlayerControls(
                            viewModel = viewModel,
                            isPlaying = isPlaying,
                            waveMotionEnabled = unobscured && playerSettled,
                            // Discard in-progress scrubs when playback changes tracks.
                            track = track,
                            scrubFraction = scrubFraction,
                            onShowComment = onShowComment,
                            onShowDesktopLyrics = onShowDesktopLyrics,
                            onShowSleepTimer = { showSleepTimer = true },
                            onShowSettings = { showSettings = true },
                            modifier = modifier,
                        )
                    }
                    if (wide) {
                        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            media(Modifier.weight(1f).fillMaxHeight())
                            Box(Modifier.weight(1f).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                                controls(Modifier.widthIn(max = 440.dp))
                            }
                        }
                    } else {
                        media(Modifier.weight(1f).fillMaxWidth())
                        controls(Modifier.widthIn(max = 440.dp))
                    }
                    QueueRevealHandle(showQueue)
                }
            }
        }

        pendingPlaylistSong?.let { snapshot ->
            NowPlayingPlaylistDialog(
                song = snapshot,
                player = viewModel,
                onDismiss = { pendingPlaylistSong = null },
            )
        }
        if (showSleepTimer) SleepTimerDialog(viewModel, onDismiss = { showSleepTimer = false })
        if (showSettings) PlaySettingsSheet(viewModel = viewModel, onDismiss = { showSettings = false })
        if (queueVisible) {
            val snapshot by viewModel.playbackQueue.collectAsStateWithLifecycle()
            val rowSettings by viewModel.queueRowSettings.collectAsStateWithLifecycle()
            PlaybackQueueSheet(
                snapshot = snapshot,
                onDismiss = { queueVisible = false; queueSorting = false },
                onPlay = viewModel::playQueueEntry,
                onRemove = viewModel::removeQueueEntry,
                onMove = viewModel::moveQueueEntry,
                sorting = queueSorting,
                onSortingChange = { queueSorting = it },
                rowSettings = rowSettings,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayDetailHeader(
    songName: String,
    singer: String,
    onBack: () -> Unit,
    onAddToPlaylist: (() -> Unit)?,
    modifier: Modifier = Modifier,
    qualityAction: @Composable () -> Unit,
) {
    TopAppBar(
        modifier = modifier,
        title = {
            Column(Modifier.padding(end = 6.dp).clipToBounds()) {
                key(songName) {
                    Text(
                        songName,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Text(singer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = { AppBarBackButton(onBack) },
        actions = {
            qualityAction()
            AddCurrentToPlaylistButton(
                onClick = { onAddToPlaylist?.invoke() },
                enabled = onAddToPlaylist != null,
                modifier = Modifier.padding(end = 12.dp),
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun PlayerMediaPager(
    pager: PagerState,
    onPageSelected: (Int) -> Unit,
    track: Triple<String, String, String>?,
    albumName: String?,
    shareCover: Boolean,
    lyricsVisible: Boolean,
    scrubFraction: State<Float?>,
    isPlaying: Boolean,
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
) {
    PlayerMediaSwitcher(pager, onPageSelected, modifier) { page ->
        if (page == 0) {
            val lyricsLabel = t("show_lyrics")
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxHeight, maxWidth, MaxPlayerCoverSize)
                PlayerCover(
                    modifier = Modifier.size(side).clickable(
                        onClickLabel = lyricsLabel,
                        role = Role.Button,
                        onClick = { onPageSelected(1) },
                    ),
                    expanded = true,
                    shared = shareCover,
                    contentDescription = albumName?.takeIf(String::isNotBlank) ?: t("album_cover"),
                )
            }
        } else {
            key(track) {
                PlayerLyrics(viewModel, isPlaying, lyricsVisible, scrubFraction)
            }
        }
    }
}

/** Native swiping remains the visual affordance; a semantic action also makes
 * the alternate page reachable without an extra button or vertical row. */
@Composable
internal fun PlayerMediaSwitcher(
    pager: PagerState,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    val nextPage = 1 - pager.currentPage
    val switchLabel = t(if (nextPage == 1) "show_lyrics" else "show_album_cover")
    HorizontalPager(
        state = pager,
        modifier = modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(switchLabel) {
                onPageSelected(nextPage)
                true
            })
        },
    ) { page -> content(page) }
}

@Composable
private fun PlayerLyrics(
    viewModel: PlayerViewModel,
    isPlaying: Boolean,
    isVisible: Boolean,
    scrubFraction: State<Float?>,
) {
    val lines by viewModel.lyricLines.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val fontSize by viewModel.lyricFontSize.collectAsStateWithLifecycle()
    val translationSize by viewModel.transFontSize.collectAsStateWithLifecycle()
    val align by viewModel.lyricAlign.collectAsStateWithLifecycle()
    val allowSeek by viewModel.lyricSeekEnabled.collectAsStateWithLifecycle()
    val wordHighlight by viewModel.showWordHighlight.collectAsStateWithLifecycle()
    val wordHighlightStyle by viewModel.wordHighlightStyle.collectAsStateWithLifecycle()
    val duet by viewModel.showDuetLyric.collectAsStateWithLifecycle()
    val timedLyrics = remember(lines, wordHighlight) { wordHighlight && lines.any { !it.words.isNullOrEmpty() } }
    val dragging by remember(scrubFraction) { derivedStateOf { scrubFraction.value != null } }
    LyricView(
        lyrics = lines,
        currentTime = progress.nowPlayTime,
        seekRevision = progress.seekRevision,
        holdPlayback = timedLyrics && dragging,
        scrubTimeMs = if (timedLyrics) null else scrubFraction.value?.let { seekPositionMs(it, progress.maxPlayTime) },
        lyricFontSize = fontSize.sp,
        transFontSize = translationSize.sp,
        lyricAlign = align,
        allowSeek = allowSeek,
        showTranslation = true,
        showWordHighlight = wordHighlight,
        wordHighlightStyle = wordHighlightStyle,
        showDuetLyric = duet,
        isPlaying = isPlaying,
        isVisible = isVisible,
        positionProvider = viewModel::lyricPlaybackPosition,
        playbackSpeedProvider = viewModel::lyricPlaybackSpeed,
        diagnosticQualityProvider = { viewModel.currentQuality.value },
        onSeekToLine = viewModel::seekTo,
        modifier = Modifier.fillMaxSize(),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerControls(
    viewModel: PlayerViewModel,
    isPlaying: Boolean,
    waveMotionEnabled: Boolean,
    track: Triple<String, String, String>?,
    scrubFraction: MutableState<Float?>,
    onShowComment: () -> Unit,
    onShowDesktopLyrics: (() -> Unit)?,
    onShowSleepTimer: () -> Unit,
    onShowSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val mode by viewModel.playMode.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        key(track) {
            PlaybackSeekBar(
                progress = progress,
                isPlaying = isPlaying,
                isLoading = isLoading,
                scrubFraction = scrubFraction,
                onSeek = { position ->
                    if (!viewModel.isLoading.value && track != null && viewModel.currentMusicInfo.value?.musicInfo?.let(::trackIdentity) == track) {
                        viewModel.seekTo(position)
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                waveMotionEnabled = waveMotionEnabled,
            )
        }
        PlaybackButtonGroup(isPlaying, viewModel::playPrev, viewModel::togglePlay, viewModel::playNext)
        val comments = t("comments")
        val desktopLyrics = t("desktop_lyric")
        val settings = t("play_settings")
        val timer by viewModel.sleepTimer.collectAsStateWithLifecycle()
        val timerLabel = t("sleep_timer")
        val timerDescription = if (timer.isActive) "$timerLabel · ${sleepTimerStatus(timer)}" else timerLabel
        PlaybackActionGroup {
            playerButton(MusicToggleModes.label(mode), viewModel::cyclePlayMode) { PlaybackModeIcon(mode) }
            playerButton(comments, onShowComment) { Icon(Icons.AutoMirrored.Rounded.Comment, comments) }
            if (onShowDesktopLyrics != null) {
                playerButton(desktopLyrics, onShowDesktopLyrics) { Icon(Icons.Rounded.DesktopWindows, desktopLyrics) }
            }
            playerButton(timerDescription, onShowSleepTimer) {
                BadgedBox(badge = { if (timer.isActive) Badge() }) {
                    Icon(Icons.Rounded.Timer, timerDescription)
                }
            }
            playerButton(settings, onShowSettings) { Icon(Icons.Rounded.Settings, settings) }
        }
    }
}

private fun trackIdentity(song: MusicInfo) = Triple(song.source, song.id, song.meta.songId)

@Composable
private fun PlaybackModeIcon(mode: String) {
    val label = MusicToggleModes.label(mode)
    if (mode == MusicToggleModes.LIST) {
        Icon(painterResource(R.drawable.list_arrow_24), label)
    } else {
        val icon = when (mode) {
            MusicToggleModes.RANDOM -> Icons.Rounded.Shuffle
            MusicToggleModes.SINGLE_LOOP -> Icons.Rounded.RepeatOne
            MusicToggleModes.NONE -> Icons.Rounded.Block
            else -> Icons.Rounded.Repeat
        }
        Icon(icon, label)
    }
}

/** Keep the saved-song action separate from the temporary queue and transport controls. */
@Composable
internal fun AddCurrentToPlaylistButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilledTonalIconButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = t("now_playing_add_to_playlist"))
    }
}

@Composable
internal fun NowPlayingPlaylistDialog(
    song: MusicInfo,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
    library: UserListViewModel = hiltViewModel(),
) {
    val userLists by library.userLists.collectAsStateWithLifecycle()
    val songsVersion by library.songsVersion.collectAsStateWithLifecycle()
    val defaultListVersion by player.defaultListVersion.collectAsStateWithLifecycle()
    // Only read playlist data while the picker is open. Observe versions, never
    // playback progress; the song snapshot is independent of track changes.
    val destinations = remember(userLists, songsVersion, defaultListVersion, song.id) {
        val lists = mapOf(
            "default" to player.getDefaultList(),
            "love" to library.getSongs("love"),
        ) + userLists.associate { it.id to library.getSongs(it.id) }
        lists.mapValues { (_, songs) -> songs.size } to
            lists.filterValues { songs -> songs.any { it.id == song.id } }.keys
    }
    AddToPlaylistDialog(
        song = song,
        userLists = userLists,
        songCounts = destinations.first,
        alreadyAddedListIds = destinations.second,
        showSongName = true,
        onDismiss = onDismiss,
        onAddToList = { id ->
            // The underlying storage methods also de-duplicate by canonical song ID.
            // Default is the persisted listening list, NOT Play Later.
            if (id == "default") player.addToDefaultList(listOf(song))
            else library.addSong(id, song)
            onDismiss()
        },
        onCreateList = { library.createList(it) },
    )
}
