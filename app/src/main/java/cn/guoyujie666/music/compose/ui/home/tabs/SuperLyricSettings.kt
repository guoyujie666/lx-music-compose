package cn.guoyujie666.music.compose.ui.home.tabs

import android.os.Build
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.ui.common.SettingsGroupScope
import cn.guoyujie666.music.compose.ui.i18n.Strings

internal fun SettingsGroupScope.superLyricSettingsRow(
    settings: AppSetting,
    update: (AppSetting.() -> AppSetting) -> Unit,
    sdk: Int = Build.VERSION.SDK_INT,
) {
    if (sdk >= Build.VERSION_CODES.O) {
        toggle(
            Strings.get("setting_super_lyric"),
            Strings.get("setting_super_lyric_desc"),
            settings.isShowSuperLyric,
        ) { enabled -> update { copy(isShowSuperLyric = enabled) } }
    }
}
