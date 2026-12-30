package cn.guoyujie666.music.compose.wear.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.wear.WearActivity
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class WearMediaNotificationsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val nm = requireNotNull(context.getSystemService(NotificationManager::class.java))

    @Test fun clearsOnlyTheLegacyNotificationAndDoesNotPublishAnExtra() {
        nm.createNotificationChannel(NotificationChannel("wear_music_ongoing_activity", "Old playback", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("unrelated", "Other", NotificationManager.IMPORTANCE_LOW))
        nm.notify(4092, NotificationCompat.Builder(context, "wear_music_ongoing_activity").setSmallIcon(android.R.drawable.ic_media_play).build())
        nm.notify(123, NotificationCompat.Builder(context, "unrelated").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        assertEquals(setOf(4092, 123), nm.activeNotifications.map { it.id }.toSet())

        repeat(2) { createWearMediaNotificationProvider(context) }
        assertEquals(setOf(123), nm.activeNotifications.map { it.id }.toSet())
        assertNull(nm.getNotificationChannel("wear_music_ongoing_activity"))
        assertNotNull(nm.getNotificationChannel("unrelated"))
    }

    @Test fun sessionActivityOpensThePlayerDirectly() {
        val target = shadowOf(wearPlaybackSessionActivity(context)).savedIntent
        assertEquals(WearActivity::class.java.name, target.component?.className)
        assertEquals(LxWearTileService.TARGET_NOW_PLAYING, target.getStringExtra(LxWearTileService.EXTRA_TILE_TARGET))
        assertTrue(target.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(target.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test fun realMedia3ProviderReusesOneNotificationForTrackChanges() {
        val provider = createWearMediaNotificationProvider(context)
        val player = ExoPlayer.Builder(context).build()
        val session = MediaSession.Builder(context, player)
            .setSessionActivity(wearPlaybackSessionActivity(context))
            .build()
        try {
            for (title in listOf("Test track 1", "Test track 2")) {
                // No prepare or play; only synthetic metadata is provided to the notification.
                player.setMediaItem(MediaItem.Builder().setMediaId(title)
                    .setUri("file:///test-only.wav")
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("Test artist").build())
                    .build())
                val notification = provider.createNotification(session, ImmutableList.of(), TestActions(session.sessionActivity!!)) {}
                assertEquals("wear_music_playback", notification.notification.channelId)
                assertEquals(title, notification.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
                assertEquals("Test artist", notification.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
                assertNotNull(notification.notification.contentIntent)
                assertTrue(notification.notification.actions?.isNotEmpty() == true)
                nm.notify(notification.notificationId, notification.notification)
                assertEquals(listOf(notification.notificationId), nm.activeNotifications.map { it.id })
                assertFalse(nm.activeNotifications.any { it.id == 4092 })
            }
        } finally {
            session.release()
            player.release()
        }
    }

    private class TestActions(private val target: PendingIntent) : MediaNotification.ActionFactory {
        override fun createMediaAction(session: MediaSession, icon: IconCompat, title: CharSequence, command: Int) =
            NotificationCompat.Action.Builder(icon, title, target).build()
        override fun createCustomAction(session: MediaSession, icon: IconCompat, title: CharSequence, action: String, extras: Bundle) =
            NotificationCompat.Action.Builder(icon, title, target).build()
        override fun createCustomActionFromCustomCommandButton(session: MediaSession, commandButton: CommandButton): NotificationCompat.Action =
            error("No custom commands in this fixture")
        override fun createMediaActionPendingIntent(session: MediaSession, command: Int): PendingIntent = target
    }
}
