package cn.guoyujie666.music.compose.core.player

import androidx.media3.common.Player

/** Media3 prohibits BUFFERING with an empty playlist; don't manufacture media items. */
internal fun projectPreparingBuffering(preparing: Boolean, timelineHasItem: Boolean, playbackState: Int): Boolean =
    preparing && timelineHasItem && (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED)

internal enum class PreparationNotificationAction { SHOW, KEEP, DELEGATE }

/** A stale asynchronous notification-controller state must not tear down the only FGS. */
internal fun preparationNotificationAction(
    preparing: Boolean,
    foregroundRequired: Boolean,
    temporaryForeground: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
): PreparationNotificationAction = when {
    // Even foregroundRequired=true can be Media3's grace interval or projected
    // BUFFERING for the old item; its internal notification controller may still
    // see an empty/idle timeline and remove the only foreground notification.
    preparing -> PreparationNotificationAction.SHOW
    temporaryForeground && !foregroundRequired && playWhenReady &&
        (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) -> PreparationNotificationAction.KEEP
    else -> PreparationNotificationAction.DELEGATE
}
