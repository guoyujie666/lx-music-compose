package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.player.PlaybackNetwork
import cn.guoyujie666.music.compose.core.player.playbackQualityOptions
import cn.guoyujie666.music.compose.core.player.preferredPlaybackQuality
import cn.guoyujie666.music.compose.core.player.withNetworkPlaybackQuality
import cn.guoyujie666.music.compose.ui.common.SettingsGroupScope
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.i18n.playbackQualityDisplayName

internal fun SettingsGroupScope.playbackQualityRows(
    settings: AppSetting,
    update: (AppSetting.() -> AppSetting) -> Unit,
) {
    val choices = playbackQualityOptions.map { it to playbackQualityDisplayName(it) }
    choice(
        Strings.get(if (settings.networkPlayQualityEnabled) "setting_default_playback_quality" else "setting_playback_quality"),
        choices, settings.preferredPlaybackQuality(PlaybackNetwork.Other),
    ) { quality -> update { copy(playQuality = quality) } }
    toggle(
        Strings.get("setting_network_playback_quality"),
        Strings.get("setting_network_playback_quality_desc"),
        settings.networkPlayQualityEnabled,
    ) { enabled -> update { withNetworkPlaybackQuality(enabled) } }
    if (settings.networkPlayQualityEnabled) {
        choice(
            Strings.get("setting_wifi_playback_quality"),
            choices, settings.preferredPlaybackQuality(PlaybackNetwork.Wifi),
        ) { quality -> update { copy(wifiPlayQuality = quality) } }
        choice(
            Strings.get("setting_mobile_playback_quality"),
            choices, settings.preferredPlaybackQuality(PlaybackNetwork.Mobile),
        ) { quality -> update { copy(mobilePlayQuality = quality) } }
    }
    toggle(
        Strings.get("setting_fast_toggle_source"),
        Strings.get("setting_fast_toggle_source_desc"),
        settings.fastToggleSource,
    ) { enabled -> update { copy(fastToggleSource = enabled) } }
}
