package cn.guoyujie666.music.compose.wear.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearActivity

/**
 * Publishes a Wear OS Ongoing Activity indicator on the watch face while music is playing,
 * giving the user a single-tap return path to [WearActivity].
 */
internal class WearOngoingActivityHelper(private val context: Context) {
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    init {
        ensureChannel()
    }

    fun update(trackTitle: String?, isPlaying: Boolean) {
        if (!isPlaying || trackTitle.isNullOrBlank()) {
            clear()
            return
        }
        val nm = notificationManager ?: return
        runCatching {
            ensureChannel()
            val touchIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_ONGOING,
                Intent(context, WearActivity::class.java)
                    .putExtra(LxWearTileService.EXTRA_TILE_TARGET, LxWearTileService.TARGET_NOW_PLAYING)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val statusText = context.getString(R.string.ongoing_playing, trackTitle)
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(trackTitle)
                .setContentText(context.getString(R.string.now_playing))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(touchIntent)

            val ongoingStatus = Status.Builder()
                .addTemplate(statusText)
                .build()

            val ongoingActivity = OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
                .setStaticIcon(R.drawable.ic_launcher_foreground)
                .setTouchIntent(touchIntent)
                .setStatus(ongoingStatus)
                .build()
            ongoingActivity.apply(context)
            nm.notify(NOTIFICATION_ID, builder.build())
        }.onFailure {
            Log.d(TAG, "OngoingActivity publish skipped: ${it.message}")
        }
    }

    fun clear() {
        runCatching {
            notificationManager?.cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureChannel() {
        val nm = notificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.now_playing),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "WearOngoingActivity"
        private const val CHANNEL_ID = "wear_music_ongoing_activity"
        private const val NOTIFICATION_ID = 4092
        private const val REQUEST_CODE_ONGOING = 4093
    }
}
