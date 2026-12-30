package cn.guoyujie666.music.compose

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.update.ReleaseTarget
import cn.guoyujie666.music.compose.core.update.UpdateManager
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

data class MainUiState(
    val isAppInitialized: Boolean = false,
    val fontSize: Float = 14f
)

@HiltViewModel
class MainViewModel @Inject constructor(
    val updates: UpdateManager,
    settingsManager: SettingsManager,
    player: PlayerController,
    private val userApiManager: UserApiManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val appearanceMode = settingsManager.appearanceModeFlow
    val appFontSize = settingsManager.appFontSizeFlow
    val appUiScale = settingsManager.appUiScaleFlow
    val backGestures = settingsManager.backGesturesFlow
    val themeColors = settingsManager.themeColorsFlow
    val currentMusicInfo = player.currentMusicInfo
    val albumArt = player.albumArt
    val userApiAlert: StateFlow<UserApiUpdateAlert?> = userApiManager.updateAlert

    init {
        userApiManager.autoLoadActive()
    }

    fun setAppInitialized() {
        _uiState.value = _uiState.value.copy(isAppInitialized = true)
    }

    fun onForeground() {
        updates.onForeground(viewModelScope, ReleaseTarget.Phone, BuildConfig.VERSION_CODE.toLong())
    }

    fun tryOriginalLinkUpdate(alert: UserApiUpdateAlert) = userApiManager.tryOriginalLinkUpdate(alert)

    fun dismissUpdateAlert() {
        userApiManager.dismissUpdateAlert()
    }
}
