package cn.guoyujie666.music.compose.core.player

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.NotificationChannel
import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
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
    private val retiredAdd = SessionCommand("cn.guoyujie666.music.compose.ADD_TO_PLAYLIST", Bundle.EMPTY)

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

    @Test fun realMediaControllerExposesOnlyOrderActionAndCyclesSharedMode() {
        val player = mockk<PlayerController>(relaxed = true)
        val modes = MutableStateFlow(MusicToggleModes.LIST_LOOP)
        every { player.togglePlayMethod } returns modes
        every { player.cyclePlayMode() } answers { modes.value = MusicToggleModes.next(modes.value) }

        val callback = PhoneMediaSessionCallback(player)
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString())
            .setMediaButtonPreferences(phoneMediaButtonPreferences(context, modes.value))
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.bindPhoneMediaButtonPreferences(context, session, player)
        var controller: MediaController? = null
        try {
            val client = await(MediaController.Builder(context, session.token).buildAsync())
            controller = client
            val cycle = SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY)
            assertFalse(client.isSessionCommandAvailable(retiredAdd))
            assertTrue(client.isSessionCommandAvailable(cycle))
            assertTrue(client.isSessionCommandAvailable(SessionCommand("NEXT", Bundle.EMPTY)))
            assertTrue(client.isSessionCommandAvailable(SessionCommand("PREV", Bundle.EMPTY)))
            assertTrue(client.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
            assertTrue(client.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(client.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            fun button() = session.mediaButtonPreferences.single()
            assertEquals(SESSION_CYCLE_PLAY_MODE, button().sessionCommand?.customAction)
            assertEquals(listOf(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW), button().slots.asList())

            // Follow shared state rather than keeping a parallel order counter.
            for (expected in MusicToggleModes.all.drop(1) + MusicToggleModes.LIST_LOOP) {
                assertEquals(SessionResult.RESULT_SUCCESS, await(client.sendCustomCommand(cycle, Bundle.EMPTY)).resultCode)
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(expected, modes.value)
                val expectedButton = phoneMediaButtonPreferences(context, expected).single()
                assertEquals(expectedButton.iconResId, button().iconResId)
                assertEquals(expectedButton.displayName, button().displayName)
            }
            modes.value = MusicToggleModes.SINGLE_LOOP
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(R.drawable.ic_media_order_repeat_one, button().iconResId)
            assertNotEquals(SessionResult.RESULT_SUCCESS, await(client.sendCustomCommand(retiredAdd, Bundle.EMPTY)).resultCode)
            verify(exactly = 0) { player.addToDefaultList(any()) }
            verify(exactly = MusicToggleModes.all.size) { player.cyclePlayMode() }
        } finally {
            scope.cancel()
            controller?.release()
            session.release()
            stub.release()
        }
    }

    @Test fun retiredActionIsUnsupportedEvenForTrustedSystemUiAndUntrustedCannotChangeMode() {
        val player = mockk<PlayerController>(relaxed = true)
        val callback = PhoneMediaSessionCallback(player)
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString()).build()
        try {
            val stranger = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "other.example", 1234, 56789, 1, 1, false, Bundle.EMPTY, true,
            )
            val systemUi = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                "com.android.systemui", 812, 1000, 0, 0, true, Bundle.EMPTY, true,
            )
            val cycle = SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY)
            assertFalse(callback.onConnect(session, stranger).availableSessionCommands.contains(retiredAdd))
            assertFalse(callback.onConnect(session, stranger).availableSessionCommands.contains(cycle))
            assertTrue(callback.onConnect(session, stranger).availableSessionCommands.contains(SessionCommand("NEXT", Bundle.EMPTY)))
            assertFalse(callback.onConnect(session, systemUi).availableSessionCommands.contains(retiredAdd))
            assertTrue(callback.onConnect(session, systemUi).availableSessionCommands.contains(cycle))
            assertEquals(SessionResult.RESULT_ERROR_NOT_SUPPORTED, callback.onCustomCommand(session, systemUi, retiredAdd, Bundle.EMPTY).get().resultCode)
            assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, callback.onCustomCommand(session, stranger, cycle, Bundle.EMPTY).get().resultCode)
            assertEquals(SessionResult.RESULT_SUCCESS, callback.onCustomCommand(session, systemUi, cycle, Bundle.EMPTY).get().resultCode)
            verify(exactly = 1) { player.cyclePlayMode() }
            assertNull(shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity)
        } finally {
            session.release()
            stub.release()
        }
    }

    @Test fun eachModePublishesDistinctEnabledCustomVectorThroughMedia3LegacyProjection() {
        val player = mockk<PlayerController>(relaxed = true)
        val callback = PhoneMediaSessionCallback(player)
        val stub = StubPlayer()
        val session = MediaLibrarySession.Builder(context, stub, callback)
            .setId(UUID.randomUUID().toString())
            .setMediaButtonPreferences(phoneMediaButtonPreferences(context, MusicToggleModes.LIST_LOOP))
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
            assertFalse(notificationController.isSessionCommandAvailable(retiredAdd))
            assertTrue(notificationController.isSessionCommandAvailable(SessionCommand(SESSION_CYCLE_PLAY_MODE, Bundle.EMPTY)))
            val resources = mutableListOf<Int>()
            for (mode in MusicToggleModes.all) {
                val buttons = phoneMediaButtonPreferences(context, mode)
                val button = buttons.single()
                assertTrue(button.isEnabled)
                assertEquals(CommandButton.ICON_UNDEFINED, button.icon)
                assertNotEquals(0, button.iconResId)
                assertNotNull(context.getDrawable(button.iconResId))
                session.setMediaButtonPreferences(buttons)
                shadowOf(Looper.getMainLooper()).idle()
                val projected = project.invoke(legacy, wrapper) as androidx.media3.session.legacy.PlaybackStateCompat
                val native = projected.playbackState
                val custom = native.customActions.single()
                assertEquals(SESSION_CYCLE_PLAY_MODE, custom.action)
                assertEquals(button.iconResId, custom.icon)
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

    @Test fun upgradeCleanupRemovesOnlyRetiredPickerNotificationsAndAppOwnedChoice() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = application.getSystemService(NotificationManager::class.java)
        val oldChannels = listOf("lx_music_playlist_picker", "lx_music_playlist_picker_prompt")
        val activeChannel = MusicPlaybackService.CHANNEL_ID
        (oldChannels + activeChannel).forEach { id ->
            manager.createNotificationChannel(NotificationChannel(id, id, NotificationManager.IMPORTANCE_LOW))
        }
        manager.notify(2314, NotificationCompat.Builder(application, oldChannels.last())
            .setSmallIcon(android.R.drawable.ic_dialog_info).build())
        manager.notify(MusicPlaybackService.NOTIFICATION_ID, NotificationCompat.Builder(application, activeChannel)
            .setSmallIcon(android.R.drawable.ic_dialog_info).build())
        application.getSharedPreferences("media_playlist_popup", Context.MODE_PRIVATE)
            .edit().putString("user_choice", "OPTED_IN").commit()
        application.getSharedPreferences("unrelated_fixture", Context.MODE_PRIVATE)
            .edit().putString("keep", "value").commit()

        removeRetiredPlaylistPickerArtifacts(application)

        oldChannels.forEach { assertNull(manager.getNotificationChannel(it)) }
        assertNull(shadowOf(manager).getNotification(2314))
        assertNotNull(manager.getNotificationChannel(activeChannel))
        assertNotNull(shadowOf(manager).getNotification(MusicPlaybackService.NOTIFICATION_ID))
        assertNull(application.getSharedPreferences("media_playlist_popup", Context.MODE_PRIVATE).getString("user_choice", null))
        assertEquals("value", application.getSharedPreferences("unrelated_fixture", Context.MODE_PRIVATE).getString("keep", null))
        assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,
            application.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
    }
}
