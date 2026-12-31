@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import cn.guoyujie666.music.compose.wearsync.needsLanDeviceNamePermission
import cn.guoyujie666.music.compose.wearsync.markFirstLanDeviceNamePermissionRequest
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import cn.guoyujie666.music.compose.core.update.REPOSITORY
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.UpdateChannel
import cn.guoyujie666.music.compose.core.update.UpdateInstaller
import cn.guoyujie666.music.compose.core.update.UpdateState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.setting.rememberSyncAddress
import cn.guoyujie666.music.compose.core.setting.removeSyncAddress
import cn.guoyujie666.music.compose.core.setting.ServerSyncAddress
import cn.guoyujie666.music.compose.core.setting.verifyServerSyncReachability
import cn.guoyujie666.music.compose.core.setting.serverSyncAddress
import cn.guoyujie666.music.compose.core.setting.syncHistoryEntries
import cn.guoyujie666.music.compose.ui.common.ExpressiveFormField
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.common.SettingsHeading
import cn.guoyujie666.music.compose.ui.common.SettingsBottomSheet
import cn.guoyujie666.music.compose.BuildConfig
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricRuntime
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricStage
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricStatus
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.playdetail.PlaySettingsContent
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.navigation.LocalNavigator
import cn.guoyujie666.music.compose.ui.navigation.Navigator
import cn.guoyujie666.music.compose.ui.navigation.SettingsDetailRoute
import cn.guoyujie666.music.compose.wearsync.PhoneWearSyncViewModel
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy

private data class SettingsEntry(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val description: String? = null,
)

private val settingsGroups = listOf(
    "常规" to listOf(
        SettingsEntry("basic", "基本设置", Icons.Rounded.Tune),
        SettingsEntry("theme", "外观和主题", Icons.Rounded.Palette),
        SettingsEntry("player", "播放设置", Icons.Rounded.MusicNote),
        SettingsEntry("desktopLyric", "桌面歌词", Icons.Rounded.Lyrics),
    ),
    "内容" to listOf(
        SettingsEntry("search", "搜索设置", Icons.Rounded.Search),
        SettingsEntry("list", "列表设置", Icons.Rounded.Menu),
    ),
    "数据" to listOf(
        SettingsEntry("sync", "同步设置", Icons.Rounded.CloudSync, "手表同步、服务器同步"),
        SettingsEntry("backup", "备份与恢复", Icons.Rounded.Backup),
    ),
    "更多" to listOf(
        SettingsEntry("other", "其他", Icons.Rounded.Settings),
        SettingsEntry("about", "关于", Icons.Rounded.Info),
    ),
)

private val settingsTitles = settingsGroups.flatMap { it.second }.associate { it.route to it.title }

@Composable
fun SettingsTab(navigator: Navigator, modifier: Modifier = Modifier) {
    SettingsPage(title = "设置", modifier = modifier) {
        settingsGroups.forEach { (title, entries) ->
            SettingsGroup(title) {
                entries.forEach { entry ->
                    action(entry.title, entry.description, leadingIcon = entry.icon) {
                        navigator.push(SettingsDetailRoute(entry.route))
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsCategoryDetail(category: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    if (category == "libraries") {
        OpenSourceLibrariesScreen(onBack = onBack, modifier = modifier)
        return
    }
    val viewModel: SettingsViewModel = hiltViewModel()
    // Restore the former watch settings route on the combined sync page.
    val route = if (category == "wear") "sync" else category
    SettingsPage(
        title = settingsTitles[route] ?: "设置",
        modifier = modifier,
        onBack = onBack,
    ) {
        when (route) {
            "basic" -> BasicSettings(viewModel)
            "theme" -> ThemeSettings(viewModel)
            "player" -> PlayerSettings(viewModel)
            "desktopLyric" -> DesktopLyricSettings(viewModel)
            "search" -> SearchSettings(viewModel)
            "list" -> ListSettings(viewModel)
            "sync" -> SyncSettings(viewModel)
            "backup" -> BackupSettings(viewModel)
            "other" -> OtherSettings(viewModel)
            "about" -> AboutSettings(viewModel)
            else -> BasicSettings(viewModel)
        }
    }
}

private val languageChoices = listOf(
    null to "跟随系统",
    "zh-cn" to "中文（简体）",
    "zh-tw" to "中文（繁體）",
    "en-us" to "English (US)",
)

@Composable
private fun BasicSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var sourceManager by rememberSaveable { mutableStateOf(false) }
    val language = settings.langId.takeIf { id -> languageChoices.any { it.first == id } }

    SettingsGroup("外观") {
        choice("语言", languageChoices, language) { viewModel.update { copy(langId = it) } }
    }
    SettingsGroup("音源") {
        toggle("显示真实来源名", "使用原始平台名称代替别名", settings.sourceNameType == "real") {
            viewModel.update { copy(sourceNameType = if (it) "real" else "alias") }
        }
        action("管理自定义音源", "导入、删除自定义音源脚本") { sourceManager = true }
    }
    SettingsGroup("布局") {
        toggle("允许滚动切换标签", "滑动切换标签页", settings.homePageScroll) {
            viewModel.update { copy(homePageScroll = it) }
        }
        toggle("自动隐藏播放条", "键盘弹出时隐藏", settings.autoHidePlayBar) {
            viewModel.update { copy(autoHidePlayBar = it) }
        }
        toggle("允许进度条拖动", checked = settings.allowProgressBarSeek) {
            viewModel.update { copy(allowProgressBarSeek = it) }
        }
    }
    if (sourceManager) SettingsSourceSheet(onDismiss = { sourceManager = false })
}

private val cacheChoices = listOf("0" to "关闭") + listOf("100", "200", "500", "1000", "2000").map { it to "$it MB" }

@Composable
private fun PlayerSettings(viewModel: SettingsViewModel, playerViewModel: PlayerViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playbackCacheUsage by viewModel.playbackCacheSizeStr.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        while (true) {
            viewModel.refreshPlaybackCacheUsage()
            delay(1_500L)
        }
    }
    val audioOffloadTitle = t("setting_audio_offload")
    val audioOffloadDescription = t("setting_audio_offload_desc")
    SettingsGroup("播放") {
        playbackQualityRows(settings, viewModel::update)
        toggle("启动后自动播放", checked = settings.startupAutoPlay) { viewModel.update { copy(startupAutoPlay = it) } }
        toggle("保存播放时长", "从上次位置继续播放", settings.isSavePlayTime) { viewModel.update { copy(isSavePlayTime = it) } }
        val cacheLimitLabel = if (settings.cacheSize == "0") "关闭" else "${settings.cacheSize} MB"
        choice("播放缓存上限", cacheChoices, settings.cacheSize, valueLabel = "$cacheLimitLabel\n已用 $playbackCacheUsage") {
            viewModel.updatePlaybackCacheSize(it)
        }
    }
    SettingsGroup("功能") {
        toggle("音频焦点", checked = settings.isHandleAudioFocus) { viewModel.update { copy(isHandleAudioFocus = it) } }
        toggle(audioOffloadTitle, audioOffloadDescription, settings.isEnableAudioOffload) { viewModel.update { copy(isEnableAudioOffload = it) } }
        toggle("歌词翻译", checked = settings.isShowLyricTranslation) { viewModel.update { copy(isShowLyricTranslation = it) } }
        toggle("通知栏显示封面", checked = settings.isShowNotificationImage) { viewModel.update { copy(isShowNotificationImage = it) } }
        toggle("自动清空已播放列表", checked = settings.isAutoCleanPlayedList) { viewModel.update { copy(isAutoCleanPlayedList = it) } }
        toggle("蓝牙歌词", "蓝牙设备上显示当前歌词", settings.isShowBluetoothLyric) { viewModel.update { copy(isShowBluetoothLyric = it) } }
        superLyricSettingsRow(settings, viewModel::update)
    }
    PlaySettingsContent(playerViewModel, playbackTitle = t("playback_adjustments"))
}

@Composable
private fun DesktopLyricSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val status by DesktopLyricRuntime.states.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissionHint = t("setting_desktop_permission_missing")
    var permissionPending by rememberSaveable { mutableStateOf(false) }
    var hasPermission by remember(context) { mutableStateOf(Settings.canDrawOverlays(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasPermission = Settings.canDrawOverlays(context)
        if (permissionPending) {
            permissionPending = false
            viewModel.updateDesktopLyric { copy(desktopLyricEnable = hasPermission) }
            if (!hasPermission) Toast.makeText(context, permissionHint, Toast.LENGTH_SHORT).show()
        }
    }
    LifecycleResumeEffect(context) {
        hasPermission = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }

    val wordHighlightTitle = t("setting_desktop_word_highlight")
    val wordHighlightDescription = t("setting_desktop_word_highlight_desc")
    SettingsGroup("桌面歌词") {
        toggle("启用桌面歌词", checked = settings.desktopLyricEnable && hasPermission) { enabled ->
            hasPermission = Settings.canDrawOverlays(context)
            if (!enabled || hasPermission) {
                viewModel.updateDesktopLyric { copy(desktopLyricEnable = enabled) }
            } else {
                permissionPending = true
                val action = Settings.ACTION_MANAGE_OVERLAY_PERMISSION
                try {
                    permissionLauncher.launch(Intent(action, Uri.fromParts("package", context.packageName, null)))
                } catch (_: ActivityNotFoundException) {
                    try {
                        permissionLauncher.launch(Intent(action))
                    } catch (_: ActivityNotFoundException) {
                        permissionPending = false
                        Toast.makeText(context, permissionHint, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        toggle("锁定", checked = settings.desktopLyricIsLock) {
            viewModel.updateDesktopLyric { copy(desktopLyricIsLock = it) }
        }
        toggle("单行模式", checked = settings.desktopLyricIsSingleLine) {
            viewModel.updateDesktopLyric { copy(desktopLyricIsSingleLine = it) }
        }
        toggle("切换动画", checked = settings.desktopLyricShowToggleAnima) {
            viewModel.updateDesktopLyric { copy(desktopLyricShowToggleAnima = it) }
        }
        toggle(wordHighlightTitle, wordHighlightDescription, settings.desktopLyricWordHighlight) {
            viewModel.updateDesktopLyric { copy(desktopLyricWordHighlight = it) }
        }
    }
    if (settings.desktopLyricEnable) {
        DesktopLyricStatusPanel(status, hasPermission, permissionHint, viewModel::reopenDesktopLyric)
    }
    val backgroundOpacityTitle = t("setting_desktop_background_opacity")
    SettingsGroup("样式") {
        slider("最大行数", settings.desktopLyricMaxLineNum.toFloat(), settings.desktopLyricMaxLineNum.toString(), 1f..15f) {
            viewModel.updateDesktopLyric { copy(desktopLyricMaxLineNum = it.toInt()) }
        }
        slider("窗口宽度", settings.desktopLyricWidth.toFloat(), settings.desktopLyricWidth.toString(), 100f..800f) {
            viewModel.updateDesktopLyric { copy(desktopLyricWidth = it.toInt()) }
        }
        slider("字体大小", settings.desktopLyricFontSize.toFloat(), settings.desktopLyricFontSize.toString(), 12f..48f) {
            viewModel.updateDesktopLyric { copy(desktopLyricFontSize = it.toInt()) }
        }
        slider("不透明度", settings.desktopLyricOpacity, "${(settings.desktopLyricOpacity * 100).toInt().coerceIn(10, 100)}%", 0.1f..1f) {
            viewModel.updateDesktopLyric { copy(desktopLyricOpacity = it) }
        }
        slider(
            backgroundOpacityTitle,
            settings.desktopLyricBackgroundOpacity,
            "${(settings.desktopLyricBackgroundOpacity * 100).toInt().coerceIn(0, 100)}%",
            0f..1f,
        ) {
            viewModel.updateDesktopLyric { copy(desktopLyricBackgroundOpacity = it) }
        }
    }
}

@Composable
private fun DesktopLyricStatusPanel(
    status: DesktopLyricStatus,
    hasPermission: Boolean,
    permissionHint: String,
    onReopen: () -> Unit
) {
    val label = when {
        !hasPermission -> permissionHint
        status is DesktopLyricStatus.Failed -> {
            if (status.stage == DesktopLyricStage.PERMISSION) permissionHint
            else {
                val code = listOfNotNull(status.stage.code, status.exception).joinToString(" / ")
                t("setting_desktop_status_failed", "code" to code)
            }
        }
        status == DesktopLyricStatus.Drawn -> t("setting_desktop_status_drawn")
        status == DesktopLyricStatus.NotDrawn -> t("setting_desktop_status_not_drawn")
        status == DesktopLyricStatus.Starting -> t("setting_desktop_status_starting")
        else -> t("setting_desktop_status_inactive")
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (hasPermission && status !is DesktopLyricStatus.Failed) colors.onSurfaceVariant else colors.error
        )
        if (hasPermission) {
            TextButton(onClick = onReopen) { Text(t("setting_desktop_reopen")) }
        }
    }
}

@Composable
private fun SearchSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    SettingsGroup("显示") {
        toggle("显示热门搜索", checked = settings.searchIsShowHotSearch) { viewModel.update { copy(searchIsShowHotSearch = it) } }
        toggle("显示搜索历史", checked = settings.searchIsShowHistorySearch) { viewModel.update { copy(searchIsShowHistorySearch = it) } }
    }
}

private val listLocationChoices = listOf("top" to "顶部", "bottom" to "底部")

@Composable
private fun ListSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    SettingsGroup("显示") {
        toggle("点击列表中的歌曲时自动切换到当前列表", "仅对 “歌单” 和 “排行榜” 有效", settings.listIsClickPlayList) {
            viewModel.update { copy(listIsClickPlayList = it) }
        }
        toggle("显示音源标识", checked = settings.listIsShowSource) { viewModel.update { copy(listIsShowSource = it) } }
        toggle("显示歌曲专辑名", checked = settings.listIsShowAlbumName) { viewModel.update { copy(listIsShowAlbumName = it) } }
        toggle("显示歌曲时长", checked = settings.listIsShowInterval) { viewModel.update { copy(listIsShowInterval = it) } }
        toggle("保存滚动位置", checked = settings.listIsSaveScrollLocation) { viewModel.update { copy(listIsSaveScrollLocation = it) } }
    }
    SettingsGroup("歌单") {
        choice("歌单每行数量", listOf(0 to "自适应", 2 to "两个", 3 to "三个"),
            settings.listPlaylistGridColumns, onSelect = viewModel::updatePlaylistGridColumns)
    }
    SettingsGroup("添加歌曲") {
        choice("位置", listLocationChoices, settings.listAddMusicLocationType) {
            viewModel.update { copy(listAddMusicLocationType = it) }
        }
    }
}

@Composable
private fun SyncSettings(viewModel: SettingsViewModel) {
    var showWatch by rememberSaveable { mutableStateOf(true) }
    val tabState = rememberSaveableStateHolder()
    PrimaryTabRow(selectedTabIndex = if (showWatch) 0 else 1) {
        Tab(selected = showWatch, onClick = { showWatch = true }, text = { Text("手表同步") })
        Tab(selected = !showWatch, onClick = { showWatch = false }, text = { Text("服务器同步") })
    }
    tabState.SaveableStateProvider(showWatch) {
        if (showWatch) WearCompanionSettings() else ServerSyncSettings(viewModel)
    }
}

@Composable
private fun ServerSyncSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    ServerSyncSettingsContent(settings, update = viewModel::update)
}

@Composable
internal fun ServerSyncSettingsContent(
    settings: AppSetting,
    verifyAddress: suspend (ServerSyncAddress) -> Boolean = ::verifyServerSyncReachability,
    update: (AppSetting.() -> AppSetting) -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var ip by rememberSaveable { mutableStateOf(settings.syncIpAddress) }
    var port by rememberSaveable { mutableStateOf(settings.syncPort) }
    val validAddress = serverSyncAddress(ip, port)
    var connectionStatus by remember { mutableStateOf("未连接") }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(settings.syncEnable, validAddress, retry) {
        val endpoint = validAddress
        if (!settings.syncEnable || endpoint == null) {
            connectionStatus = "未连接"
            return@LaunchedEffect
        }
        connectionStatus = "正在验证服务器…"
        delay(550)
        val reachable = verifyAddress(endpoint)
        connectionStatus = if (reachable) "服务器可达（尚未建立数据同步会话）" else "连接失败，请检查地址和网络"
        if (reachable) {
            update {
                if (syncEnable && serverSyncAddress(syncIpAddress, syncPort) == endpoint) {
                    copy(syncHistory = rememberSyncAddress(syncHistory, endpoint.url))
                } else this
            }
        }
    }
    SettingsGroup("开关") {
        toggle("启用同步", "跨设备同步歌单", settings.syncEnable) { enabled ->
            val currentIp = ip
            val currentPort = port
            update { copy(syncEnable = enabled, syncIpAddress = currentIp.trim(), syncPort = currentPort) }
        }
    }
    SettingsHeading("配置")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        val ipValid = isSyncAddressValid(ip)
        ExpressiveFormField(
            value = ip,
            onValueChange = {
                ip = it
                update { copy(syncIpAddress = it.trim()) }
            },
            label = "IP 地址",
            shape = ListItemDefaults.segmentedShapes(index = 0, count = 2).shape,
            isError = !ipValid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
        val portValid = port.toIntOrNull() in 1..65535
        ExpressiveFormField(
            value = port,
            onValueChange = {
                val filtered = it.filter(Char::isDigit).take(5)
                port = filtered
                update { copy(syncPort = filtered) }
            },
            label = "端口号",
            shape = ListItemDefaults.segmentedShapes(index = 1, count = 2).shape,
            isError = !portValid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
        Text(
            when {
                !ipValid && !portValid -> "请输入有效 IPv4 地址，端口范围为 1–65535"
                !ipValid -> "请输入有效 IPv4 地址"
                !portValid -> "端口范围为 1–65535"
                else -> "同步服务器的 IPv4 地址及端口"
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = if (ipValid && portValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val history = remember(settings.syncHistory) { syncHistoryEntries(settings.syncHistory) }
    SettingsGroup("地址记录") {
        if (history.isEmpty()) info("暂无记录", "服务器验证成功后自动保存")
        history.forEach { address ->
            val uri = address.toUri()
            val host = uri.host
            val newPort = (uri.port.takeIf { it > 0 } ?: 8088).toString()
            removable(address, if (host == settings.syncIpAddress && newPort == settings.syncPort) "当前地址" else null,
                "删除历史地址 $address",
                onDelete = { update { copy(syncHistory = removeSyncAddress(syncHistory, address)) } }) {
                if (host != null) {
                    ip = host
                    port = newPort
                    focusManager.clearFocus()
                    update { copy(syncIpAddress = host, syncPort = newPort) }
                }
            }
        }
    }
    val deviceAddress = remember { localIpv4Address() }
    SettingsGroup("信息") {
        info("服务器状态", connectionStatus)
        if (settings.syncEnable && validAddress != null && connectionStatus.startsWith("连接失败")) {
            action("重试连接") { retry++ }
        }
        action(
            title = "当前设备地址",
            description = deviceAddress ?: "未连接到局域网",
            leadingIcon = Icons.Rounded.ContentCopy,
        ) {
            if (deviceAddress != null) {
                context.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("同步地址", "http://$deviceAddress:$port"))
                Toast.makeText(context, "已复制当前设备地址", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** First site-local IPv4 address of an active interface, e.g. the Wi-Fi LAN address. */
private fun localIpv4Address(): String? = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }
        ?.hostAddress
}.getOrNull()

private fun isSyncAddressValid(address: String): Boolean =
    address.isBlank() || serverSyncAddress(address, "8088") != null

@Composable
private fun BackupSettings(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val playerViewModel: PlayerViewModel = hiltViewModel()
    var pendingImport by rememberSaveable { mutableStateOf("") }
    var confirmDialog by rememberSaveable { mutableStateOf(false) }

    val exportSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let {
            val ok = viewModel.backupManager.exportSettings(it, viewModel.settings.value)
            Toast.makeText(context, if (ok) "设置已导出" else "导出失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }
    val exportListLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let {
            val ok = viewModel.backupManager.exportAllLists(it, playerViewModel.getDefaultList())
            Toast.makeText(context, if (ok) "歌单已导出" else "导出失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }
    val exportAllLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let {
            val ok = viewModel.backupManager.exportAllData(it, viewModel.settings.value, playerViewModel.getDefaultList())
            Toast.makeText(context, if (ok) "所有数据已导出" else "导出失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }
    val importSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val imported = viewModel.backupManager.importSettings(it)
            if (imported != null) {
                viewModel.applyImportedSettings(imported)
                Toast.makeText(context, "设置已导入", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(context, "导入失败：文件格式不正确", Toast.LENGTH_SHORT).show()
        }
    }
    val importListLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val imported = viewModel.backupManager.importLists(it)
            imported?.defaultListSongs?.let(playerViewModel::addToDefaultList)
            Toast.makeText(context, if (imported != null) "歌单已导入" else "导入失败：文件格式不正确", Toast.LENGTH_SHORT).show()
        }
    }
    val importAllLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val imported = viewModel.backupManager.importAll(it)
            if (imported.first != null) viewModel.applyImportedSettings(imported.first!!)
            imported.second?.defaultListSongs?.let(playerViewModel::addToDefaultList)
            Toast.makeText(context, if (imported.first != null || imported.second != null) "所有数据已导入" else "导入失败：文件格式不正确", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsGroup("备份") {
        action("导出设置", "保存设置到文件") {
            exportSettingsLauncher.launch("lx-settings-${System.currentTimeMillis()}.lxmc")
        }
        action("导出歌单", "保存歌单到文件") {
            exportListLauncher.launch("lx-playlists-${System.currentTimeMillis()}.lxmc")
        }
        action("导出所有数据", "保存所有数据到文件") {
            exportAllLauncher.launch("lx-all-data-${System.currentTimeMillis()}.lxmc")
        }
    }
    SettingsGroup("恢复") {
        action("导入设置", "从文件读取设置") { pendingImport = "settings"; confirmDialog = true }
        action("导入歌单", "从文件读取歌单") { pendingImport = "lists"; confirmDialog = true }
        action("导入所有数据", "从文件读取所有数据") { pendingImport = "all"; confirmDialog = true }
    }
    if (confirmDialog) {
        val importTitle = when (pendingImport) {
            "settings" -> "导入设置？"
            "lists" -> "导入歌单？"
            else -> "导入所有数据？"
        }
        SettingsMessageDialog(
            title = importTitle,
            message = "备份文件中的内容可能覆盖同名数据。导入后无法撤销。",
            onDismiss = { confirmDialog = false },
            confirmButton = {
                TextButton(onClick = {
                    val types = arrayOf("application/octet-stream", "application/json", "*/*")
                    when (pendingImport) {
                        "settings" -> importSettingsLauncher.launch(types)
                        "lists" -> importListLauncher.launch(types)
                        "all" -> importAllLauncher.launch(types)
                    }
                    confirmDialog = false
                }) { Text("选择文件") }
            },
            dismissButton = { TextButton(onClick = { confirmDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun OtherSettings(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val cacheSize by viewModel.cacheSizeStr.collectAsStateWithLifecycle()
    var clearDialog by rememberSaveable { mutableStateOf(false) }
    var showDislikeSheet by rememberSaveable { mutableStateOf(false) }
    SettingsGroup("工具") {
        action("管理不喜欢列表", "查看和编辑不喜欢的歌曲") { showDislikeSheet = true }
        action("清理资源缓存", "缓存大小：$cacheSize") { clearDialog = true }
    }
    if (showDislikeSheet) {
        SettingsBottomSheet(title = "不喜欢列表", onDismiss = { showDislikeSheet = false }) {
            Text(
                "暂无不喜欢的歌曲",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
    if (clearDialog) SettingsMessageDialog(
        title = "清理资源缓存？",
        message = "当前缓存：$cacheSize\n缓存清理不会删除歌单和播放记录。",
        onDismiss = { clearDialog = false },
        icon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        confirmButton = {
            TextButton(onClick = {
                viewModel.clearCaches()
                clearDialog = false
                Toast.makeText(context, "资源缓存已清理", Toast.LENGTH_SHORT).show()
            }) { Text("清理", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("取消") } },
    )
}

@Composable
private fun AboutSettings(viewModel: SettingsViewModel) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(top = 44.dp, bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(88.dp).clip(MaterialTheme.shapes.extraLarge)
                .background(colorResource(R.color.ic_launcher_background)),
        )
        Text("LX Music Compose", style = MaterialTheme.typography.headlineMedium)
        Text(
            "${BuildConfig.VERSION_NAME} [${BuildConfig.VERSION_CODE}]",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    var checkUpdate by rememberSaveable { mutableStateOf(false) }
    var confirmCrash by remember { mutableStateOf(false) }
    if (confirmCrash) {
        SettingsMessageDialog(
            title = "崩溃测试",
            message = "将触发一次真实崩溃，播放会中断。随后可在崩溃堆栈页复制设备、系统和堆栈信息。",
            onDismiss = { confirmCrash = false },
            confirmButton = {
                TextButton(onClick = {
                    confirmCrash = false
                    CrashReports.triggerTestCrash()
                }) { Text("触发崩溃", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmCrash = false }) { Text("取消") } },
        )
    }
    val autoCheck by viewModel.updates.enabled.collectAsStateWithLifecycle()
    val channel by viewModel.updates.channel.collectAsStateWithLifecycle()
    if (checkUpdate) {
        PhoneUpdateDialog(viewModel::checkForUpdate, onDismiss = { checkUpdate = false }, channel = channel)
    }
    val repository = REPOSITORY
    SettingsGroup {
        action("项目仓库", "guoyujie666/lx-music-compose") { openUrl(context, repository) }
        choice("更新渠道", listOf(UpdateChannel.Stable to "正式版", UpdateChannel.Ci to "CI 构建"), channel,
            onSelect = viewModel.updates::setChannel)
        action("检查更新", if (channel == UpdateChannel.Ci) "检查最新 CI 构建" else "检查最新正式版") { checkUpdate = true }
        toggle("自动检查更新", "打开应用时每天检查一次，发现新版本时提醒", autoCheck, viewModel.updates::setEnabled)
        action("查看贡献者信息") { openUrl(context, "$repository/graphs/contributors") }
        action("开源库", "第三方依赖与开源许可证") { navigator.push(SettingsDetailRoute("libraries")) }
    }
    SettingsGroup("问题诊断") {
        action("崩溃堆栈", "查看、复制或清空本机最近的崩溃记录") { CrashActivity.open(context) }
        action("崩溃测试", "触发真实崩溃，验证堆栈页") { confirmCrash = true }
    }
}

@Composable
internal fun PhoneUpdateDialog(check: suspend (Boolean) -> ReleaseUpdate, onDismiss: () -> Unit,
    channel: UpdateChannel = UpdateChannel.Stable) {
    var proxy by rememberSaveable { mutableStateOf(false) }
    var result by remember { mutableStateOf<ReleaseUpdate>(ReleaseUpdate.Checking) }
    LaunchedEffect(proxy) { result = check(proxy) }
    PhoneUpdateResult(result, onDismiss, proxy, channel) {
        result = ReleaseUpdate.Checking
        proxy = !proxy
    }
}

@Composable
internal fun PhoneUpdateResult(
    update: ReleaseUpdate,
    onDismiss: () -> Unit,
    proxy: Boolean = false,
    channel: UpdateChannel = UpdateChannel.Stable,
    onRetry: () -> Unit = {},
) {
    val message = when (update) {
        ReleaseUpdate.Checking -> if (proxy) "正在通过 GH-Proxy 检查更新…" else "正在检查更新…"
        ReleaseUpdate.Current -> "当前已是最新版本。"
        ReleaseUpdate.NoRelease -> if (channel == UpdateChannel.Ci) "暂无适用于本机的手机端 CI 构建。" else "暂无适用于本机的手机端正式版。"
        ReleaseUpdate.Failed -> if (proxy) "检查失败，请稍后重试。" else "连接失败，可通过 GH-Proxy 重试。"
        is ReleaseUpdate.Available -> return PhoneAvailableUpdate(update, onDismiss)
    }
    SettingsMessageDialog(
        title = "检查更新",
        message = message,
        onDismiss = onDismiss,
        confirmButton = {
            when (update) {
                ReleaseUpdate.Failed -> TextButton(onClick = onRetry) {
                    Text(if (proxy) "直连重试" else "通过 GH-Proxy 重试")
                }
                else -> TextButton(onClick = onDismiss) {
                    Text(if (update == ReleaseUpdate.Checking) "取消" else "知道了")
                }
            }
        },
        dismissButton = if (update == ReleaseUpdate.Failed) {
            { TextButton(onClick = onDismiss) { Text("关闭") } }
        } else null,
    )
}

@Composable
private fun PhoneAvailableUpdate(update: ReleaseUpdate.Available, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val installer = viewModel(key = update.downloadUrl) { UpdateInstaller(context, update) }
    val state by installer.state.collectAsStateWithLifecycle()
    val progress = state as? UpdateState.Downloading
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (update.channel == UpdateChannel.Ci) "发现 CI 构建 ${update.version}" else "发现新版本 ${update.version}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("当前版本 ${BuildConfig.VERSION_NAME}")
                if (state != UpdateState.Idle) {
                    Text(state.message(context), color = MaterialTheme.colorScheme.primary)
                }
                if (progress != null) {
                    val fraction = progress.fraction
                    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                }
                Text(
                    update.notes.ifBlank { "此版本未提供更新日志。" },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            when (state) {
                UpdateState.Idle, UpdateState.Failed, UpdateState.Invalid -> {
                    TextButton(onClick = { installer.download(true) }) { Text("GH-Proxy 下载") }
                    TextButton(onClick = { installer.download(false) }) { Text("直连下载") }
                }
                is UpdateState.Downloading -> TextButton(onClick = installer::cancel) { Text("取消下载") }
                else -> TextButton(onClick = { installer.install(context) }) { Text("安装更新") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun WearCompanionSettings() {
    val syncViewModel: PhoneWearSyncViewModel = hiltViewModel()
    val state by syncViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var needsNamePermission by remember { mutableStateOf(needsLanDeviceNamePermission(context)) }
    val namePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        needsNamePermission = needsLanDeviceNamePermission(context)
    }
    LifecycleResumeEffect(Unit) {
        needsNamePermission = needsLanDeviceNamePermission(context)
        syncViewModel.refreshInventory()
        onPauseOrDispose { syncViewModel.stopDiscovery() }
    }
    LaunchedEffect(state.lanEnabled, state.pairingPrompt, needsNamePermission) {
        if (state.lanEnabled && state.pairingPrompt == null && needsNamePermission &&
            markFirstLanDeviceNamePermissionRequest(context)) {
            namePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    SettingsGroup("局域网连接") {
        toggle(
            "局域网配对",
            "手机与手表连接同一 Wi-Fi，选择设备后在双端确认配对。",
            state.lanEnabled,
        ) { syncViewModel.toggleLanServer(it) }

        if (state.lanEnabled && needsNamePermission) {
            action("读取完整设备名称", "授权附近设备权限，仅用于读取本机名称，不影响 Wi-Fi 同步") {
                namePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        val strategies = listOf(
            SyncMergeStrategy.Merge to "合并（保留双方歌单与自定义音源）",
            SyncMergeStrategy.Overwrite to "覆盖（以推送端为准）",
        )
        choice(
            "同步策略",
            strategies,
            state.syncStrategy,
            valueLabel = if (state.syncStrategy == SyncMergeStrategy.Overwrite) "覆盖" else "合并",
        ) { syncViewModel.setSyncStrategy(it) }
    }

    if (!state.peerConnected) SettingsGroup("附近设备") {
        if (!state.lanEnabled) {
            info("发现已关闭", "开启局域网配对以发现手表")
        } else if (state.discoveredPeers.isEmpty()) {
            if (state.discoveryAddress.isBlank()) {
                info("等待局域网连接", "请确认手机和手表均已连接同一 Wi-Fi")
            } else {
                info("正在寻找手表", "本机地址：${state.discoveryAddress}，请打开手表配对页面")
            }
        } else {
            state.discoveredPeers.forEach { peer ->
                action(peer.name, peer.host) { syncViewModel.selectPeer(peer) }
            }
        }
    }
    SettingsGroup("连接与同步信息") {
        info("连接状态", if (state.peerConnected) "已连接" else "未连接")
        info("已配对设备", state.pairedName.ifBlank { if (state.lanEnabled) "等待配对" else "未开启" })
        if (state.lanEnabled) info("局域网地址",
            state.discoveryAddress.ifBlank { if (state.peerConnected) state.lanHost else "" }
                .takeIf { it.isNotBlank() && it != "127.0.0.1" }?.let { "$it:${state.lanPort}" } ?: "等待 Wi-Fi 地址")
        info("自定义音源", "${state.customSourceCount} 个")
        info("离线音频", "${state.offlineAudioCount} 首")
        if (state.lastEvent.isNotBlank()) info("最近事件", state.lastEvent)
        if (state.pairedName.isNotBlank()) action("解除配对") { syncViewModel.forgetPeer() }
    }
    state.pairingPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { syncViewModel.confirmPairing(prompt.id, false) },
            title = { Text("与 ${prompt.name} 配对") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("确认手表显示相同的配对码：")
                    Text(prompt.code, style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary)
                    if (prompt.confirmed) Text("已确认，等待手表…")
                }
            },
            confirmButton = {
                TextButton(enabled = !prompt.confirmed, onClick = { syncViewModel.confirmPairing(prompt.id, true) }) {
                    Text("确认")
                }
            },
            dismissButton = { TextButton(onClick = { syncViewModel.confirmPairing(prompt.id, false) }) { Text("取消") } },
        )
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show() }
}
