package cn.guoyujie666.music.compose.wear

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.dynamicColorScheme
import androidx.wear.compose.navigation3.rememberSwipeDismissableSceneStrategy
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
internal data object PlayerVolumeRoute : NavKey

internal data class WearTrack(val title: String, val artist: String)

internal data class WearPlaybackState(
    val currentTrack: WearTrack? = null,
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
    val repeatMode: WearRepeatMode = WearRepeatMode.Off,
) {
    val progress: Float?
        get() = durationMs.takeIf { currentTrack != null && it > 0L }?.let {
            (positionMs.coerceIn(0L, it).toDouble() / it).toFloat()
        }
}

internal enum class WearPlaybackError { SessionUnavailable, ReadFailed, ConnectAudioOutput }

internal enum class WearRepeatMode {
    Off, All, One;

    fun next(): WearRepeatMode = when (this) {
        Off -> All
        All -> One
        One -> Off
    }
}

internal sealed interface WearPlaybackAction {
    data object TogglePlaying : WearPlaybackAction
    data object Previous : WearPlaybackAction
    data object Next : WearPlaybackAction
    data object CycleRepeat : WearPlaybackAction
    data class PlayQueueItem(val index: Int) : WearPlaybackAction
}

@Composable
internal fun WearMusicApp(
    playback: WearPlaybackState,
    onPlaybackAction: (WearPlaybackAction) -> Unit,
    localLibrary: WearLocalLibraryState,
    onRefreshLibrary: () -> Unit,
    onRequestLibraryAccess: () -> Unit,
    onPlayLocalTrack: (Int) -> Boolean,
) {
    WearMusicScaffold {
        val backStack = rememberNavBackStack(PlayerRoute)
        fun open(route: NavKey) {
            if (backStack.last() == route) return
            if (route == LocalLibraryRoute) onRefreshLibrary()
            backStack.add(route)
        }
        NavDisplay(
            backStack = backStack,
            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            sceneStrategies = listOf(rememberSwipeDismissableSceneStrategy()),
            entryProvider = entryProvider {
                entry<PlayerRoute> {
                    NowPlayingScreen(
                        playback = playback,
                        onPlaybackAction = onPlaybackAction.takeIf { playback.isReady },
                        onOpenMore = { open(PlayerOptionsRoute) },
                        onOpenVolume = { open(PlayerVolumeRoute) },
                        onOpenLibrary = { open(LocalLibraryRoute) },
                    )
                }
                entry<QueueRoute> {
                    PlaybackQueueScreen(playback, onPlaybackAction.takeIf { playback.isReady }) { open(LocalLibraryRoute) }
                }
                entry<PlayerOptionsRoute> {
                    PlayerOptionsScreen(onOpenQueue = { open(QueueRoute) }, onOpenLibrary = { open(LocalLibraryRoute) })
                }
                entry<PlayerVolumeRoute> {
                    PlayerVolumeScreen()
                }
                entry<LocalLibraryRoute> {
                    LocalLibraryScreen(
                        library = localLibrary,
                        canPlay = playback.isReady,
                        onRequestAccess = onRequestLibraryAccess,
                        onRefresh = onRefreshLibrary,
                        onPlayTrack = { index ->
                            if (onPlayLocalTrack(index)) {
                                while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            }
                        },
                    )
                }
            },
        )
    }
}

internal val LocalWatchWindow = staticCompositionLocalOf { true }

@Composable
internal fun WearMusicScaffold(
    isWatch: Boolean = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = dynamicColorScheme(LocalContext.current) ?: WatchColors) {
        CompositionLocalProvider(LocalWatchWindow provides isWatch) {
            AppScaffold(timeText = {
                TimeText(modifier = if (isWatch) Modifier else Modifier.safeDrawingPadding())
            }) {
                content()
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
