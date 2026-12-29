package cn.guoyujie666.music.compose.core.player

import android.content.Context
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

internal const val SESSION_ADD_TO_PLAYLIST = "cn.guoyujie666.music.compose.ADD_TO_PLAYLIST"
internal const val SESSION_CYCLE_PLAY_MODE = "cn.guoyujie666.music.compose.CYCLE_PLAY_MODE"

@OptIn(UnstableApi::class)
internal fun phoneMediaButtonPreferences(
    context: Context,
    mode: String,
    playlistAvailable: Boolean,
): List<CommandButton> {
    val (modeIcon, modeLabel) = when (mode) {
        MusicToggleModes.RANDOM -> R.drawable.ic_media_order_shuffle to R.string.media_mode_shuffle
        MusicToggleModes.LIST -> R.drawable.list_arrow_24 to R.string.media_mode_sequential
        MusicToggleModes.SINGLE_LOOP -> R.drawable.ic_media_order_repeat_one to R.string.media_mode_repeat_one
        MusicToggleModes.NONE -> R.drawable.ic_media_order_no_switch to R.string.media_mode_no_switch
        else -> R.drawable.ic_media_order_repeat_all to R.string.media_mode_repeat_all
    }
    return listOf(
        CommandButton.Builder(CommandButton.ICON_PLAYLIST_ADD)
            .setSessionCommand(SessionCommand(SESSION_ADD_TO_PLAYLIST, Bundle.EMPTY))
            .setDisplayName(context.getString(R.string.media_add_to_playlist))
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .setEnabled(playlistAvailable)
            .build(),
        // System UI must not reinterpret sequential as a gray disabled repeat icon.
        // Explicit custom vectors have distinct silhouettes independent of tint.
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(modeIcon)
            .setSessionCommand(SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY))
            // The icon and accessible label describe the CURRENT playback mode.
            .setDisplayName(context.getString(R.string.media_play_mode, context.getString(modeLabel)))
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build(),
    )
}

internal fun phoneSessionPlaylistSong(info: PlayMusicInfo?, preparing: Boolean): MusicInfo? =
    info?.musicInfo?.takeIf { !preparing && it.id.isNotBlank() }

/** Refresh controls from the shared controller state, including in-app mode
 * changes and switches originating in other controllers. No separate mode. */
@OptIn(UnstableApi::class)
internal fun CoroutineScope.bindPhoneMediaButtonPreferences(
    context: Context,
    session: MediaSession,
    player: PlayerController,
    preparing: StateFlow<Boolean>,
    onUpdate: () -> Unit = {},
) = launch {
    combine(player.togglePlayMethod, player.currentMusicInfo, preparing) { mode, info, resolving ->
        mode to phoneSessionPlaylistSong(info, resolving)
    }.distinctUntilChanged().collect { (mode, song) ->
        session.setMediaButtonPreferences(phoneMediaButtonPreferences(context, mode, song != null))
        onUpdate()
    }
}

/** Shared by the real service's MediaLibrarySession and controller regression tests. */
@OptIn(UnstableApi::class)
internal class PhoneMediaSessionCallback(
    private val player: PlayerController,
    private val playlistSong: () -> MusicInfo?,
    private val requestPlaylist: (MusicInfo, Boolean) -> SessionResult,
) : MediaLibrarySession.Callback {
    private fun canUseExtraActions(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        controller.uid == Process.myUid() || controller.isTrusted ||
            (controller.isPackageNameVerified && session.isMediaNotificationController(controller))

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val playerCommands = Player.Commands.Builder().addAllCommands().build()
        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            .add(SessionCommand("NEXT", Bundle.EMPTY))
            .add(SessionCommand("PREV", Bundle.EMPTY))
        // Media3 uses a synthetic legacy platform controller to publish the
        // custom action layout. It is not a real caller: callback authorization
        // still checks the actual controller when an action is executed.
        val legacyProjection = controller.uid == -1 &&
            controller.packageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME
        if (canUseExtraActions(session, controller) || legacyProjection) {
            sessionCommands.add(SessionCommand(SESSION_ADD_TO_PLAYLIST, Bundle.EMPTY))
                .add(SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY))
        }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(playerCommands)
            .setAvailableSessionCommands(sessionCommands.build())
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val result = when (customCommand.customAction) {
            "NEXT" -> { player.playNext(isAuto = false); SessionResult(SessionResult.RESULT_SUCCESS) }
            "PREV" -> { player.playPrev(isAuto = false); SessionResult(SessionResult.RESULT_SUCCESS) }
            SESSION_ADD_TO_PLAYLIST -> {
                if (!canUseExtraActions(session, controller)) {
                    SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
                } else {
                    // Ignore all controller-supplied extras. Resolve the exact
                    // logical current song at the time the command is received.
                    playlistSong()?.let {
                        requestPlaylist(it, isSystemPlaylistPopupCaller(session, controller))
                    } ?: SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                }
            }
            SESSION_CYCLE_PLAY_MODE -> {
                if (!canUseExtraActions(session, controller)) {
                    SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
                } else {
                    player.cyclePlayMode()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
            else -> SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
        }
        return Futures.immediateFuture(result)
    }
}


/** Media3 resolves SystemUI to its own actual local notification controller in
 * live sessions. Never grant the background launch privilege just because a
 * caller is trusted for ordinary playback, or because its hints claim to be
 * a notification controller. */
@OptIn(UnstableApi::class)
internal fun isSystemPlaylistPopupCaller(
    session: MediaSession,
    controller: MediaSession.ControllerInfo,
): Boolean {
    if (!controller.isPackageNameVerified) return false
    if (controller.packageName == "com.android.systemui" && controller.isTrusted && controller.uid >= 0) return true
    return controller.uid == Process.myUid() &&
        session.isMediaNotificationController(controller) &&
        controller === session.mediaNotificationControllerInfo
}
