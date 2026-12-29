package cn.guoyujie666.music.compose.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import cn.guoyujie666.music.compose.core.model.AppSetting
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class NetworkPlaybackQualityTest {
    @Test fun legacySettingsAndInvalidTiersUseValidGlobalDefault() {
        val legacy = Json.decodeFromString(AppSetting.serializer(), """{"player.playQuality":"flac"}""")
        assertFalse(legacy.networkPlayQualityEnabled)
        assertEquals("flac", legacy.preferredPlaybackQuality(PlaybackNetwork.Wifi))
        assertEquals("flac", legacy.preferredPlaybackQuality(PlaybackNetwork.Mobile))
        val enabled = legacy.withNetworkPlaybackQuality(true)
        assertEquals("flac", enabled.wifiPlayQuality)
        assertEquals("flac", enabled.mobilePlayQuality)
        val configured = enabled.copy(wifiPlayQuality = "flac24bit", mobilePlayQuality = "192k")
        assertEquals("flac24bit", configured.preferredPlaybackQuality(PlaybackNetwork.Wifi))
        assertEquals("192k", configured.preferredPlaybackQuality(PlaybackNetwork.Mobile))
        assertEquals("flac", configured.preferredPlaybackQuality(PlaybackNetwork.Other))
        val off = configured.withNetworkPlaybackQuality(false)
        assertEquals("flac", off.preferredPlaybackQuality(PlaybackNetwork.Mobile))
        assertEquals(configured, off.withNetworkPlaybackQuality(true))
        val encoded = Json.encodeToString(AppSetting.serializer(), configured)
        assertEquals(configured, Json.decodeFromString(AppSetting.serializer(), encoded))
        val invalid = configured.copy(wifiPlayQuality = "unknown", mobilePlayQuality = null, playQuality = "invalid")
        assertEquals("128k", invalid.preferredPlaybackQuality(PlaybackNetwork.Wifi))
        assertEquals("128k", invalid.preferredPlaybackQuality(PlaybackNetwork.Mobile))
    }

    @Test fun defaultNetworkClassificationHandlesVpnMixedAndUnavailableTransports() {
        val context = mockk<Context>()
        val manager = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns manager
        every { manager.activeNetwork } returns network
        every { manager.getNetworkCapabilities(network) } returns capabilities
        var transports = setOf(NetworkCapabilities.TRANSPORT_WIFI)
        every { capabilities.hasTransport(any()) } answers { firstArg<Int>() in transports }
        assertEquals(PlaybackNetwork.Wifi, currentPlaybackNetwork(context))
        transports = setOf(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(PlaybackNetwork.Mobile, currentPlaybackNetwork(context))
        transports = setOf(NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(PlaybackNetwork.Wifi, currentPlaybackNetwork(context))
        transports = setOf(NetworkCapabilities.TRANSPORT_VPN)
        assertEquals(PlaybackNetwork.Other, currentPlaybackNetwork(context))
        every { manager.activeNetwork } returns null
        assertEquals(PlaybackNetwork.Other, currentPlaybackNetwork(context))
        every { manager.activeNetwork } throws SecurityException("denied")
        assertEquals(PlaybackNetwork.Other, currentPlaybackNetwork(context))
    }
}
