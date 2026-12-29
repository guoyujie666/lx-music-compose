package cn.guoyujie666.music.compose.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality

/** The active default network, not the state of the Wi-Fi or mobile-data toggle. */
enum class PlaybackNetwork { Wifi, Mobile, Other }

fun AppSetting.preferredPlaybackQuality(network: PlaybackNetwork): Quality {
    val global = playQuality.takeIf { it in playbackQualityOptions } ?: KnownQualities._128K
    if (!networkPlayQualityEnabled) return global
    return when (network) {
        PlaybackNetwork.Wifi -> wifiPlayQuality
        PlaybackNetwork.Mobile -> mobilePlayQuality
        PlaybackNetwork.Other -> null
    }?.takeIf { it in playbackQualityOptions } ?: global
}

/** First enable inherits today's global preference; disabling keeps both choices. */
fun AppSetting.withNetworkPlaybackQuality(enabled: Boolean): AppSetting {
    if (!enabled) return copy(networkPlayQualityEnabled = false)
    val active = copy(networkPlayQualityEnabled = true)
    return active.copy(
        wifiPlayQuality = active.preferredPlaybackQuality(PlaybackNetwork.Wifi),
        mobilePlayQuality = active.preferredPlaybackQuality(PlaybackNetwork.Mobile),
    )
}

internal fun currentPlaybackNetwork(context: Context): PlaybackNetwork {
    val capabilities = try {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        manager?.activeNetwork?.let { manager.getNetworkCapabilities(it) }
    } catch (_: SecurityException) {
        // Network state unavailable: honor the normal global preference.
        null
    } ?: return PlaybackNetwork.Other

    // A VPN may report its underlying transport(s). If both are present,
    // prefer mobile to avoid accidentally exceeding the mobile-data tier.
    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> PlaybackNetwork.Mobile
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> PlaybackNetwork.Wifi
        else -> PlaybackNetwork.Other
    }
}
