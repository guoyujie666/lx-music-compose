package cn.guoyujie666.music.compose

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import cn.guoyujie666.music.compose.core.model.BackGestureSettings
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.rememberPlayerCover
import cn.guoyujie666.music.compose.ui.navigation.AppNavigation
import cn.guoyujie666.music.compose.ui.home.tabs.PhoneUpdateResult
import cn.guoyujie666.music.compose.ui.playdetail.components.LocalBackgroundArtwork
import cn.guoyujie666.music.compose.ui.playdetail.components.PlayerArtworkBackdrop
import cn.guoyujie666.music.compose.ui.playdetail.components.rememberPlayerArtwork
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LxMusicApp(viewModel: MainViewModel, onDarkThemeChanged: (Boolean) -> Unit) {
    val uiState by viewModel.uiState.collectAsState()
    val alert by viewModel.userApiAlert.collectAsState()
    val update by viewModel.updates.available.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Wait for the saved appearance to avoid showing navigation in the wrong palette on startup.
    val mode by viewModel.appearanceMode.collectAsStateWithLifecycle(initialValue = null)
    val backGestures by viewModel.backGestures.collectAsStateWithLifecycle(initialValue = BackGestureSettings())
    val themeColors by viewModel.themeColors.collectAsStateWithLifecycle(initialValue = null)
    val fontSize by viewModel.appFontSize.collectAsStateWithLifecycle(initialValue = null)
    val uiScale by viewModel.appUiScale.collectAsStateWithLifecycle(initialValue = null)
    val darkTheme = mode?.isDark(systemDark = isSystemInDarkTheme()) ?: return
    val colorSettings = themeColors ?: return
    val appFontSize = fontSize ?: return
    val appUiScale = uiScale ?: return
    SideEffect { onDarkThemeChanged(darkTheme) }

    val cover = if (uiState.isAppInitialized) {
        val current by viewModel.currentMusicInfo.collectAsStateWithLifecycle()
        val albumArt by viewModel.albumArt.collectAsStateWithLifecycle()
        val url = current?.musicInfo?.let {
            albumArt?.takeIf(String::isNotBlank) ?: it.meta.picUrl?.takeIf(String::isNotBlank)
        }
        rememberPlayerCover(url)
    } else null
    val artwork = if (colorSettings.dynamicBackground) rememberPlayerArtwork(cover?.url) else null
    LxMusicTheme(darkTheme = darkTheme, colorSettings = colorSettings, artworkSeed = artwork?.seed, appFontSize = appFontSize, uiScalePercent = appUiScale) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            if (uiState.isAppInitialized) {
                CompositionLocalProvider(LocalBackgroundArtwork provides artwork, LocalPlayerCover provides cover) {
                    // Keep the navigation host in the same slot when either option changes.
                    Box(Modifier.fillMaxSize()) {
                        if (colorSettings.usesSharedBackground) {
                            PlayerArtworkBackdrop(artwork, Modifier.matchParentSize())
                        }
                        AppNavigation(backGestures)
                    }
                }
            } else {
                SplashScreen(onComplete = { viewModel.setAppInitialized() })
            }
        }

        if (uiState.isAppInitialized && alert == null) {
            update?.let { PhoneUpdateResult(it, onDismiss = viewModel.updates::dismiss) }
        }
        alert?.let { a ->
            UserApiUpdateDialog(
                alert = a,
                onTryOriginalLink = { viewModel.tryOriginalLinkUpdate(a) },
                onOpenUpdateLink = {
                    a.updateUrl?.let { url ->
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
                        viewModel.dismissUpdateAlert()
                    }
                },
                onDismiss = viewModel::dismissUpdateAlert,
            )
        }
    }
}

@Composable
internal fun UserApiUpdateDialog(
    alert: UserApiUpdateAlert,
    onTryOriginalLink: () -> Unit,
    onOpenUpdateLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!alert.isUpdating) onDismiss() },
        title = { Text(if (alert.isError) "音源初始化失败 - ${alert.name}" else "音源更新 - ${alert.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(alert.log, style = MaterialTheme.typography.bodyMedium)
                if (alert.isUpdating) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在原链接更新…", style = MaterialTheme.typography.bodySmall)
                }
                alert.updateAttemptMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (!alert.isError && alert.canUpdateFromOriginalUrl) {
                    TextButton(onClick = onTryOriginalLink, enabled = !alert.isUpdating) { Text("尝试原链接更新") }
                }
                if (alert.updateUrl != null) {
                    TextButton(onClick = onOpenUpdateLink, enabled = !alert.isUpdating) { Text("更新") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !alert.isUpdating) { Text("关闭") }
        },
    )
}

@Composable
private fun SplashScreen(onComplete: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onComplete() }
}
