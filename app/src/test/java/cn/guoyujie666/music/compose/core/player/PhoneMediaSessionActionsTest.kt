package cn.guoyujie666.music.compose.core.player

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS", application = Application::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PhoneMediaSessionActionsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val first = MusicInfo.local("first", "First song", "Artist", filePath = "/first.mp3")
    private val second = MusicInfo.local("second", "Second song", "Artist", filePath = "/second.mp3")

    private class StubPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .build()
        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    }

    private fun <T> await(future: ListenableFuture<T>): T {
        // Drive the main/application looper while Media3 exchanges its local
        // binder connect/custom-command/acknowledgement messages.
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!future.isDone && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
        return future.get(1, TimeUnit.SECONDS)
    }

    @Test fun realMediaControllerDispatchesSharedModeAndCapturesActualSong() {
        val player = mockk<PlayerController>(relaxed = true)
        val modes = MutableStateFlow(MusicToggleModes.LIST_LOOP)
        val current = MutableStateFlow<PlayMusicInfo?>(PlayMusicInfo(first, "default"))
        val preparing = MutableStateFlow(false)
        val requests = mutableListOf<MusicInfo>()
        every { player.togglePlayMethod } returns modes
        every { player.currentMusicInfo } returns current
        every { player.cyclePlayMode() } answers { modes.value = MusicToggleModes.next(modes.value) }

        val callback = PhoneMediaSessionCallback(
            player,
            playlistSong = { phoneSessionPlaylistSong(current.value, preparing.value) },
            requestPlaylist = { song, systemCaller -> assertFalse(systemCaller); requests.add(song); SessionResult(SessionResult.RESULT_SUCCESS) },
        )
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString())
            .setMediaButtonPreferences(phoneMediaButtonPreferences(context, modes.value, true))
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.bindPhoneMediaButtonPreferences(context, session, player, preparing)
        var controller: MediaController? = null
        try {
            val client = await(MediaController.Builder(context, session.token).buildAsync())
            controller = client
            val add = SessionCommand(SESSION_ADD_TO_PLAYLIST, Bundle.EMPTY)
            val cycle = SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY)
            assertTrue(client.isSessionCommandAvailable(add))
            assertTrue(client.isSessionCommandAvailable(cycle))
            assertTrue(client.isSessionCommandAvailable(SessionCommand("NEXT", Bundle.EMPTY)))
            assertTrue(client.isSessionCommandAvailable(SessionCommand("PREV", Bundle.EMPTY)))
            assertTrue(client.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
            assertTrue(client.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(client.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            fun button(action: String) = session.mediaButtonPreferences.first { it.sessionCommand?.customAction == action }
            assertEquals(CommandButton.ICON_PLAYLIST_ADD, button(SESSION_ADD_TO_PLAYLIST).icon)
            assertEquals(CommandButton.SLOT_BACK_SECONDARY, button(SESSION_ADD_TO_PLAYLIST).slots[0])
            assertEquals(CommandButton.SLOT_FORWARD_SECONDARY, button(SESSION_CYCLE_PLAY_MODE).slots[0])

            // Follow the current mode on the session, including changes made
            // by the app, rather than keeping a parallel shuffle/repeat counter.
            for (expected in MusicToggleModes.all.drop(1) + MusicToggleModes.LIST_LOOP) {
                assertEquals(SessionResult.RESULT_SUCCESS, await(client.sendCustomCommand(cycle, Bundle.EMPTY)).resultCode)
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(expected, modes.value)
                val expectedButton = phoneMediaButtonPreferences(context, expected, true).last()
                assertEquals(expectedButton.iconResId, button(SESSION_CYCLE_PLAY_MODE).iconResId)
                assertEquals(expectedButton.displayName, button(SESSION_CYCLE_PLAY_MODE).displayName)
            }
            modes.value = MusicToggleModes.SINGLE_LOOP
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(R.drawable.ic_media_order_repeat_one, button(SESSION_CYCLE_PLAY_MODE).iconResId)

            // Controller extras must not select a foreign track. Capture the
            // actual active logical song before the next stream is selected.
            val foreign = Bundle().apply { putString(MediaPlaylistPickerAction.SNAPSHOT_EXTRA, "foreign") }
            assertEquals(SessionResult.RESULT_SUCCESS, await(client.sendCustomCommand(add, foreign)).resultCode)
            current.value = PlayMusicInfo(second, "default")
            preparing.value = true
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(button(SESSION_ADD_TO_PLAYLIST).isEnabled)
            assertEquals(SessionResult.RESULT_ERROR_INVALID_STATE, await(client.sendCustomCommand(add, foreign)).resultCode)
            preparing.value = false
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(button(SESSION_ADD_TO_PLAYLIST).isEnabled)
            assertEquals(SessionResult.RESULT_SUCCESS, await(client.sendCustomCommand(add, foreign)).resultCode)
            assertEquals(listOf(first, second), requests)
            verify(exactly = 0) { player.addToDefaultList(any()) }
            verify(exactly = MusicToggleModes.all.size) { player.cyclePlayMode() }
        } finally {
            scope.cancel()
            controller?.release()
            session.release()
            stub.release()
        }
    }

    @Test fun untrustedControllerCannotOpenPickerOrChangeMode() {
        val player = mockk<PlayerController>(relaxed = true)
        var requested = false
        val callback = PhoneMediaSessionCallback(player, { first }, { _, _ -> requested = true; SessionResult(SessionResult.RESULT_SUCCESS) })
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString()).build()
        try {
            val stranger = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "other.example", 1234, 56789, 1, 1, false, Bundle.EMPTY, true,
            )
            val add = SessionCommand(SESSION_ADD_TO_PLAYLIST, Bundle.EMPTY)
            val cycle = SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY)
            val result = callback.onConnect(session, stranger)
            assertFalse(result.availableSessionCommands.contains(add))
            assertFalse(result.availableSessionCommands.contains(cycle))
            assertTrue(result.availableSessionCommands.contains(SessionCommand("NEXT", Bundle.EMPTY)))
            assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, callback.onCustomCommand(session, stranger, add, Bundle.EMPTY).get().resultCode)
            assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, callback.onCustomCommand(session, stranger, cycle, Bundle.EMPTY).get().resultCode)
            assertFalse(requested)
            verify(exactly = 0) { player.cyclePlayMode() }
        } finally {
            session.release()
            stub.release()
        }
    }

    @Test fun notificationAddUsesDirectImmutableActivityAndPreservesCapturedTrack() {
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, object : MediaLibrarySession.Callback {})
            .setId(UUID.randomUUID().toString()).build()
        try {
            val delegate = mockk<MediaNotification.ActionFactory>()
            val buttons = phoneMediaButtonPreferences(context, MusicToggleModes.LIST_LOOP, true)
            var active = first
            val factory = PlaylistPickerNotificationActions(context, delegate) { active }
            val firstAction = factory.createCustomActionFromCustomCommandButton(session, buttons.first())
            active = second
            val secondAction = factory.createCustomActionFromCustomCommandButton(session, buttons.first())
            val firstIntent = shadowOf(requireNotNull(firstAction.actionIntent)).savedIntent
            val secondIntent = shadowOf(requireNotNull(secondAction.actionIntent)).savedIntent
            assertTrue(shadowOf(firstAction.actionIntent!!).isActivity)
            assertTrue(firstAction.actionIntent!!.isImmutable)
            assertEquals(MediaPlaylistPickerActivity::class.java.name, firstIntent.component?.className)
            assertNotEquals(firstIntent.data, secondIntent.data)
            assertEquals(first, MediaPlaylistPickerAction.readSnapshot(firstIntent))
            assertEquals(second, MediaPlaylistPickerAction.readSnapshot(secondIntent))
            assertNull(MediaPlaylistPickerAction.readSnapshot(Intent(firstIntent).putExtra(MediaPlaylistPickerAction.SNAPSHOT_EXTRA, "foreign")))
            assertFalse(context.packageManager.getActivityInfo(firstIntent.component!!, 0).exported)
            val delegated = mockk<NotificationCompat.Action>()
            every { delegate.createCustomActionFromCustomCommandButton(session, buttons.last()) } returns delegated
            assertSame(delegated, factory.createCustomActionFromCustomCommandButton(session, buttons.last()))
            assertNull(factory.createCustomActionFromCustomCommandButton(session,
                phoneMediaButtonPreferences(context, MusicToggleModes.LIST_LOOP, false).first()).actionIntent)
        } finally {
            session.release()
            stub.release()
        }
    }

    @Test fun eachModePublishesDistinctEnabledCustomVectorThroughMedia3LegacyProjection() {
        val player = mockk<PlayerController>(relaxed = true)
        val callback = PhoneMediaSessionCallback(player, { first }, { _, _ -> SessionResult(SessionResult.RESULT_SUCCESS) })
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString())
            .setMediaButtonPreferences(phoneMediaButtonPreferences(context, MusicToggleModes.LIST_LOOP, true))
            .build()
        var notificationController: MediaController? = null
        try {
            // The actual MediaNotificationManager controller uses this exact
            // connection hint. The real connection projects callback-granted
            // custom commands into the platform session, as the service does.
            notificationController = await(MediaController.Builder(context, session.token)
                .setConnectionHints(Bundle().apply { putBoolean("androidx.media3.session.MediaNotificationManager", true) })
                .buildAsync())
            shadowOf(Looper.getMainLooper()).idle()
            // Robolectric ShadowMediaController.getPlaybackState only returns its
            // local test-set field, not the MediaSession token's real binder state.
            // Exercise the actual Media3 1.11.1 legacy projection immediately
            // before it publishes to the Android session instead; do not inject
            // synthetic icons/state into that shadow.
            val impl = MediaSession::class.java.getDeclaredField("impl").apply {
                isAccessible = true
            }.get(session)
            val implClass = Class.forName("androidx.media3.session.MediaSessionImpl")
            val legacy = implClass.getDeclaredField("sessionLegacyStub").apply {
                isAccessible = true
            }.get(impl)
            val wrapper = implClass.getDeclaredMethod("getPlayerWrapper").apply {
                isAccessible = true
            }.invoke(impl)
            val project = legacy.javaClass.getDeclaredMethod(
                "createPlaybackStateCompat", wrapper.javaClass,
            ).apply { isAccessible = true }
            assertTrue(isSystemPlaylistPopupCaller(session, requireNotNull(session.mediaNotificationControllerInfo)))
            val impersonatedProxy = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                context.packageName, 813, android.os.Process.myUid(), 1, 1, true,
                Bundle().apply { putBoolean("androidx.media3.session.MediaNotificationManager", true) }, true,
            )
            assertFalse(isSystemPlaylistPopupCaller(session, impersonatedProxy))
            val resources = mutableListOf<Int>()
            for (mode in MusicToggleModes.all) {
                val buttons = phoneMediaButtonPreferences(context, mode, true)
                val button = buttons.last()
                assertTrue(button.isEnabled)
                assertEquals(CommandButton.ICON_UNDEFINED, button.icon)
                assertNotEquals(0, button.iconResId)
                assertNotNull(context.getDrawable(button.iconResId))
                session.setMediaButtonPreferences(buttons)
                shadowOf(Looper.getMainLooper()).idle()
                val projected = project.invoke(legacy, wrapper) as androidx.media3.session.legacy.PlaybackStateCompat
                val native = projected.playbackState
                val custom = native.customActions.firstOrNull { it.action == SESSION_CYCLE_PLAY_MODE }
                assertNotNull("Media3 legacy projected custom action for $mode", custom)
                assertEquals(button.iconResId, custom!!.icon)
                assertEquals(button.displayName, custom.name)
                resources += custom.icon
            }
            assertEquals(MusicToggleModes.all.size, resources.toSet().size)
            assertEquals(R.drawable.list_arrow_24, resources[MusicToggleModes.all.indexOf(MusicToggleModes.LIST)])
        } finally {
            notificationController?.release()
            session.release()
            stub.release()
        }
    }

    @Test fun trustedSystemControllerCommandUsesPickerPromptAndUntrustedImpersonatorIsRejected() {
        val player = mockk<PlayerController>(relaxed = true)
        val callback = PhoneMediaSessionCallback(player, { first }) { song, systemCaller ->
            assertTrue(systemCaller)
            MediaPlaylistPickerAction.requestUserSelection(context, song)
        }
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString()).build()
        val application = ApplicationProvider.getApplicationContext<Application>()
        val manager = application.getSystemService(NotificationManager::class.java)
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        try {
            val systemUi = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "com.android.systemui", 812, 1000, 0, 0, true, Bundle.EMPTY, true,
            )
            val impostor = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "com.android.systemui", 812, 12345, 0, 0, false, Bundle.EMPTY, false,
            )
            val otherTrusted = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "other.trusted.app", 813, 12346, 1, 1, true, Bundle.EMPTY, true,
            )
            assertTrue(isSystemPlaylistPopupCaller(session, systemUi))
            assertFalse(isSystemPlaylistPopupCaller(session, impostor))
            assertFalse(isSystemPlaylistPopupCaller(session, otherTrusted))
            val command = SessionCommand(SESSION_ADD_TO_PLAYLIST, Bundle.EMPTY)
            assertTrue(callback.onConnect(session, systemUi).availableSessionCommands.contains(command))
            assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED,
                callback.onCustomCommand(session, impostor, command, Bundle.EMPTY).get().resultCode)
            assertEquals(SessionResult.RESULT_SUCCESS,
                callback.onCustomCommand(session, systemUi, command, Bundle.EMPTY).get().resultCode)
            val posted = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
            assertEquals(first, MediaPlaylistPickerAction.readSnapshot(shadowOf(posted.contentIntent).savedIntent))
        } finally {
            manager.cancel(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
            MediaPlaylistPickerAction.takeDeferredPicker()
            session.release()
            stub.release()
        }
    }

    @Test fun customCommandFallbackIsASeparateUserTappableNotificationAndHonorsPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val manager = application.getSystemService(NotificationManager::class.java)
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, MediaPlaylistPickerAction.requestUserSelection(context, first).resultCode)
        assertNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        // The exact requested track survives notification denial; opening the
        // normal app can consume it once, even if playback has since changed.
        assertEquals(first, MediaPlaylistPickerAction.readSnapshot(MediaPlaylistPickerAction.takeDeferredPicker()))
        assertNull(MediaPlaylistPickerAction.takeDeferredPicker())

        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val result = MediaPlaylistPickerAction.requestUserSelection(context, first)
        assertEquals(SessionResult.RESULT_SUCCESS, result.resultCode)
        val notification = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        assertNotEquals(MusicPlaybackService.NOTIFICATION_ID, MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
        assertTrue(notification.flags and android.app.Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals(0, notification.flags and android.app.Notification.FLAG_ONGOING_EVENT)
        val pending = notification.contentIntent
        assertTrue(shadowOf(pending).isActivity)
        assertTrue(pending.isImmutable)
        assertEquals(first, MediaPlaylistPickerAction.readSnapshot(shadowOf(pending).savedIntent))
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(MediaPlaylistPickerAction.PICKER_CHANNEL_ID).importance)
        MediaPlaylistPickerAction.clearDeferredPicker(shadowOf(pending).savedIntent)
        assertNull(MediaPlaylistPickerAction.takeDeferredPicker())
        manager.cancel(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
    }
}
