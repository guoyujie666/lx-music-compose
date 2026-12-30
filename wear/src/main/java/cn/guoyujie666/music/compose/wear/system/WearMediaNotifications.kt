package cn.guoyujie666.music.compose.wear.system

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearActivity

private const val LEGACY_ONGOING_NOTIFICATION_ID = 4092
private const val LEGACY_ONGOING_CHANNEL_ID = "wear_music_ongoing_activity"

/**
 * MediaSessionService owns the single playback notification. Wear OS derives
 * its media ongoing activity from this notification and the session activity.
 * Never publish a second notification for the same playback.
 */
@OptIn(UnstableApi::class)
internal fun createWearMediaNotificationProvider(context: Context): DefaultMediaNotificationProvider {
    // Upgrades may still have the old independently posted ongoing activity.
    runCatching {
        context.getSystemService(NotificationManager::class.java)?.let {
            it.cancel(LEGACY_ONGOING_NOTIFICATION_ID)
            it.deleteNotificationChannel(LEGACY_ONGOING_CHANNEL_ID)
        }
    }.onFailure {
        Log.d("WearMusicNotification", "Legacy notification cleanup skipped", it)
    }
    return DefaultMediaNotificationProvider.Builder(context)
        .setChannelId("wear_music_playback")
        .setChannelName(R.string.now_playing)
        .build().apply {
            setSmallIcon(R.drawable.ic_launcher_foreground)
        }
}

internal fun wearPlaybackSessionActivity(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, WearActivity::class.java)
            .putExtra(LxWearTileService.EXTRA_TILE_TARGET, LxWearTileService.TARGET_NOW_PLAYING)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
