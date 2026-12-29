package cn.guoyujie666.music.compose.core.player

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.model.MusicInfo
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keep the notification action an actual Activity PendingIntent. A notification
 * action must never reach a service/receiver that starts an Activity indirectly.
 * The target is not exported and the PendingIntent is immutable.
 */
internal object MediaPlaylistPickerAction {
    internal const val PICKER_NOTIFICATION_ID = 2314
    // V26 used a low, silent channel. Android will not upgrade an existing
    // channel importance; an explicitly tapped action needs its own prompt channel.
    internal const val PICKER_CHANNEL_ID = "lx_music_playlist_picker_prompt"
    private const val REQUEST_TIMEOUT_MS = 120_000L
    private data class DeferredPicker(val intent: Intent, val expiresAt: Long, var readyForForeground: Boolean)
    private const val DIRECT_FALLBACK_DELAY_MS = 1_000L
    private var deferredPicker: DeferredPicker? = null
    private var latestRequestData: Uri? = null
    private val deferredVersion = MutableStateFlow(0L)
    internal val deferredPickerRequests = deferredVersion.asStateFlow()
    internal const val SNAPSHOT_EXTRA = "cn.guoyujie666.music.compose.MEDIA_PLAYLIST_SNAPSHOT"
    internal const val PICKER_PENDING_INTENT_EXTRA = "cn.guoyujie666.music.compose.MEDIA_PLAYLIST_PENDING_INTENT"
    private const val PICKER_ACTION = "cn.guoyujie666.music.compose.PICK_PLAYLIST"
    private const val FALLBACK_EXTRA = "cn.guoyujie666.music.compose.MEDIA_PLAYLIST_FALLBACK"
    private const val MAX_SNAPSHOT_BYTES = 128 * 1024

    private fun snapshotKey(snapshot: String): String = MessageDigest.getInstance("SHA-256")
        .digest(snapshot.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    internal fun pickerIntent(context: Context, song: MusicInfo, fallback: Boolean): Intent? {
        if (song.id.isBlank()) return null
        val snapshot = runCatching { Json.encodeToString(MusicInfo.serializer(), song) }.getOrNull() ?: return null
        if (snapshot.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) return null
        // PendingIntent identity includes data, not extras. A later notification
        // with a different track must not replace an already-created snapshot.
        return Intent(context, MediaPlaylistPickerActivity::class.java)
            .setAction(PICKER_ACTION)
            .setData(Uri.parse("lxmusic-picker://session/${if (fallback) "prompt" else "direct"}/${snapshotKey(snapshot)}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(SNAPSHOT_EXTRA, snapshot)
            .putExtra(FALLBACK_EXTRA, fallback)
    }

    internal fun readSnapshot(intent: Intent?): MusicInfo? {
        if (intent?.action != PICKER_ACTION) return null
        val snapshot = intent.getStringExtra(SNAPSHOT_EXTRA) ?: return null
        if (snapshot.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) return null
        if (intent.data?.lastPathSegment != snapshotKey(snapshot)) return null
        return runCatching { Json.decodeFromString(MusicInfo.serializer(), snapshot) }.getOrNull()
            ?.takeIf { it.id.isNotBlank() }
    }

    internal fun isFallback(intent: Intent): Boolean = intent.getBooleanExtra(FALLBACK_EXTRA, false)

    fun pendingIntent(context: Context, song: MusicInfo, fallback: Boolean = false): PendingIntent? {
        val intent = pickerIntent(context, song, fallback) ?: return null
        return pendingIntentForRequest(context, intent, fallback)
    }

    private fun pendingIntentForRequest(context: Context, intent: Intent, fallback: Boolean): PendingIntent {
        val flags = PendingIntent.FLAG_IMMUTABLE or
            (if (fallback) PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT else PendingIntent.FLAG_UPDATE_CURRENT)
        return PendingIntent.getActivity(context, 0, intent, flags)
    }

    // Only a trusted session callback sets this private, process-local request.
    // If normal notifications aren't allowed, the regular media-card/app launch
    // can still fulfill it. No persistent sensitive data or automatic BAL launch.
    @Synchronized
    internal fun takeDeferredPicker(): Intent? {
        val request = deferredPicker
        if (request == null || !request.readyForForeground) return null
        deferredPicker = null
        return request.takeIf { it.expiresAt > SystemClock.elapsedRealtime() }?.intent
    }

    @Synchronized
    internal fun clearDeferredPicker(intent: Intent): Boolean {
        val latest = latestRequestData
        // Explicit provider actions do not carry a request nonce; if the same
        // track was requested, opening that picker also resolves the request.
        val matching = latest == intent.data ||
            (intent.data?.getQueryParameter("request") == null && latest?.lastPathSegment == intent.data?.lastPathSegment)
        if (matching) {
            deferredPicker = null
            latestRequestData = null
        }
        return matching || latest == null
    }

    @Synchronized
    private fun deferPicker(intent: Intent, waitForDirect: Boolean): DeferredPicker {
        val request = DeferredPicker(intent, SystemClock.elapsedRealtime() + REQUEST_TIMEOUT_MS, !waitForDirect)
        deferredPicker = request
        latestRequestData = intent.data
        if (!waitForDirect) deferredVersion.value += 1L
        Handler(Looper.getMainLooper()).postDelayed({
            synchronized(this) {
                if (deferredPicker === request) deferredPicker = null
                if (latestRequestData == request.intent.data) latestRequestData = null
            }
        }, REQUEST_TIMEOUT_MS)
        return request
    }

    @Synchronized
    private fun releaseDirectWait(request: DeferredPicker): Boolean {
        if (deferredPicker !== request) return false
        request.readyForForeground = true
        deferredVersion.value += 1L
        return true
    }

    internal fun canPostPickerNotification(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 26 ||
                context.getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(PICKER_CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE)

    /**
     * Android 13+ system media controls can invoke a session custom command
     * rather than the provider's notification Action. In that case surface a
     * legitimate user-tappable activity PendingIntent in a separate visible
     * notification. On Xiaomi only, the user's explicit app choice and system
     * permission may allow a normal Activity launch for the trusted SystemUI
     * custom command. This is never a notification PendingIntent trampoline.
     */
    fun requestUserSelection(context: Context, song: MusicInfo, systemCaller: Boolean = false): SessionResult {
        val intent = pickerIntent(context, song, fallback = true)
            ?: return SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
        // Request-specific identity prevents an old picker from clearing a
        // newer prompt even if both happen to refer to the same song.
        intent.data = intent.data?.buildUpon()?.appendQueryParameter("request", UUID.randomUUID().toString())?.build()
        val tryDirect = systemCaller && XiaomiBackgroundPlaylistPopup.mayRequestBackgroundPopup(context)
        val request = deferPicker(intent, waitForDirect = tryDirect)
        if (tryDirect) {
            try {
                // User opts in via the official Xiaomi permission editor.
                // Android/HyperOS enforces whether this is permitted; no hidden
                // AppOps query, special BAL options, overlay, or bypass.
                context.startActivity(intent)
                Handler(Looper.getMainLooper()).postDelayed({
                    // Some ROMs silently suppress background launch. If the
                    // picker has not actually arrived, allow normal foreground
                    // delivery and post the existing actionable fallback.
                    if (releaseDirectWait(request)) postFallback(context, intent)
                }, DIRECT_FALLBACK_DELAY_MS)
                // Accepted for delivery, not a claim that system permission
                // was granted or the Activity is already visible.
                return SessionResult(SessionResult.RESULT_SUCCESS)
            } catch (_: SecurityException) {
                if (!releaseDirectWait(request)) return SessionResult(SessionResult.RESULT_SUCCESS)
            } catch (_: android.content.ActivityNotFoundException) {
                if (!releaseDirectWait(request)) return SessionResult(SessionResult.RESULT_SUCCESS)
            }
        }
        return postFallback(context, intent)
    }

    private fun postFallback(context: Context, intent: Intent): SessionResult {
        // Suppress an old delayed fallback after picker arrival or newer tap.
        synchronized(this) {
            if (latestRequestData != intent.data) return SessionResult(SessionResult.RESULT_SUCCESS)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(PICKER_CHANNEL_ID, context.getString(R.string.media_playlist_channel),
                    NotificationManager.IMPORTANCE_HIGH).apply {
                        setSound(null, null)
                        enableVibration(false)
                        lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    },
            )
        }
        if (!canPostPickerNotification(context)) {
            return SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
        }
        val pending = pendingIntentForRequest(context, intent, fallback = true)
        val notification = NotificationCompat.Builder(context, PICKER_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.media_add_to_playlist))
            .setContentText(context.getString(R.string.media_playlist_prompt))
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            // Generic text contains no song title, playlist or personal data.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(REQUEST_TIMEOUT_MS)
            .build()
        return try {
            manager.notify(PICKER_NOTIFICATION_ID, notification)
            SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply { putParcelable(PICKER_PENDING_INTENT_EXTRA, pending) })
        } catch (_: SecurityException) {
            SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
        }
    }
}

@OptIn(UnstableApi::class)
internal class PlaylistPickerNotificationActions(
    private val context: Context,
    private val delegate: MediaNotification.ActionFactory,
    private val song: () -> MusicInfo?,
) : MediaNotification.ActionFactory by delegate {
    override fun createCustomActionFromCustomCommandButton(
        mediaSession: MediaSession,
        commandButton: CommandButton,
    ): NotificationCompat.Action {
        if (commandButton.sessionCommand?.customAction != SESSION_ADD_TO_PLAYLIST) {
            return delegate.createCustomActionFromCustomCommandButton(mediaSession, commandButton)
        }
        val pending = if (commandButton.isEnabled) {
            song()?.let { MediaPlaylistPickerAction.pendingIntent(context, it) }
        } else null
        return NotificationCompat.Action.Builder(
            IconCompat.createWithResource(context, commandButton.iconResId),
            commandButton.displayName,
            pending,
        ).build()
    }
}
