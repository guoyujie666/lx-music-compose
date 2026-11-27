@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package cn.guoyujie666.music.compose.ui.home.tabs

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricRuntime
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricStage
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricStatus
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.modals.UserApiSourceManager
import cn.guoyujie666.music.compose.ui.navigation.Navigator
import cn.guoyujie666.music.compose.ui.navigation.SettingsDetailRoute

private data class SettingsEntry(val route: String, val title: String, val icon: ImageVector)

private val settingsEntries = listOf(
    SettingsEntry("basic", "基本设置", Icons.Rounded.Tune),
    SettingsEntry("player", "播放设置", Icons.Rounded.MusicNote),
    SettingsEntry("desktopLyric", "桌面歌词", Icons.Rounded.Lyrics),
    SettingsEntry("search", "搜索设置", Icons.Rounded.Search),
    SettingsEntry("list", "列表设置", Icons.Rounded.Menu),
    SettingsEntry("sync", "同步设置", Icons.Rounded.CloudSync),
    SettingsEntry("backup", "备份与恢复", Icons.Rounded.Backup),
    SettingsEntry("other", "其他", Icons.Rounded.Settings),
    SettingsEntry("about", "关于", Icons.Rounded.Info),
    SettingsEntry("basic", "基本设置", Icons.Rounded.Tune)
)

@Composable
fun SettingsTab(navigator: Navigator, modifier: Modifier = Modifier) {
    SettingsRoot(modifier) { navigator.push(SettingsDetailRoute(it)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsRoot(modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("设置", style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.SansSerif) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SettingGroup {
                settingsEntries.forEachIndexed { index, entry ->
                    SettingsNavigationRow(entry, groupPosition(index, settingsEntries.size)) {
                        onSelect(entry.route)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsCategoryDetail(category: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: SettingsViewModel = hiltViewModel()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(settingsTitle(category), style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.SansSerif)
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(bottom = 32.dp)
        ) {
            when (category) {
                "basic" -> BasicSettings(viewModel)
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
}

private fun settingsTitle(category: String) = when (category) {
    "basic" -> "基本设置"; "player" -> "播放设置"; "desktopLyric" -> "桌面歌词"
    "search" -> "搜索设置"; "list" -> "列表设置"; "sync" -> "同步设置"
    "backup" -> "备份与恢复"; "other" -> "其他"; "about" -> "关于"; else -> "设置"
}

@Composable
private fun BasicSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    var languageDialog by rememberSaveable { mutableStateOf(false) }
    var sourceManager by rememberSaveable { mutableStateOf(false) }

    SectionLabel("外观")
    SettingGroup {
        SwitchRow("自动切换主题", "跟随系统深色模式", settings.isAutoTheme, GroupPosition.First) {
            viewModel.update { copy(isAutoTheme = it) }
        }
        DropdownActionRow(
            "语言",
            when (settings.langId) {
                null, "zh-cn" -> "中文（简体）"; "zh-tw" -> "中文（繁體）"
                "en-us" -> "English (US)"; else -> "跟随系统"
            },
            Icons.Rounded.ArrowDropDown,
            GroupPosition.Last
        ) { languageDialog = true }
    }
    SectionLabel("音源")
    SettingGroup {
        SwitchRow("显示真实来源名", "使用原始平台名称代替别名", settings.sourceNameType == "real", GroupPosition.First) {
            viewModel.update { copy(sourceNameType = if (it) "real" else "alias") }
        }
        DropdownActionRow("管理自定义音源", "导入、删除自定义音源脚本", Icons.Rounded.ChevronRight, GroupPosition.Last) {
            sourceManager = true
        }
    }
    SectionLabel("布局")
    SettingGroup {
        SwitchRow("允许滚动切换标签", "滑动切换标签页", settings.homePageScroll, GroupPosition.First) {
            viewModel.update { copy(homePageScroll = it) }
        }
        SwitchRow("自动隐藏播放条", "键盘弹出时隐藏", settings.autoHidePlayBar, GroupPosition.Middle) {
            viewModel.update { copy(autoHidePlayBar = it) }
        }
        SwitchRow("允许进度条拖动", checked = settings.allowProgressBarSeek, position = GroupPosition.Last) {
            viewModel.update { copy(allowProgressBarSeek = it) }
        }
    }
    if (languageDialog) LanguageDialog(
        settings.langId,
        { viewModel.update { copy(langId = it) }; languageDialog = false },
        { languageDialog = false }
    )
    if (sourceManager) UserApiSourceManager(onDismiss = { sourceManager = false })
}

@Composable
private fun LanguageDialog(selected: String?, onSelect: (String?) -> Unit, onDismiss: () -> Unit) {
    val choices = listOf(null to "跟随系统", "zh-cn" to "中文（简体）", "zh-tw" to "中文（繁體）", "en-us" to "English (US)")
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(12.dp),
        title = { Text("选择语言") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                choices.forEach { (id, label) ->
                    Surface(
                        onClick = { onSelect(id) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected == id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (selected == id) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}

@Composable
private fun PlayerSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    var qualityMenu by remember { mutableStateOf(false) }
    var cacheMenu by remember { mutableStateOf(false) }
    SectionLabel("播放")
    SettingGroup {
        Box {
            DropdownActionRow("播放音质", settings.playQuality, Icons.Rounded.ArrowDropDown, GroupPosition.First) { qualityMenu = true }
            DropdownMenu(qualityMenu, { qualityMenu = false }) {
                listOf("128k", "192k", "320k", "flac", "flac24bit").forEach { quality ->
                    DropdownMenuItem(
                        text = { Text(quality) },
                        leadingIcon = if (settings.playQuality == quality) ({ Icon(Icons.Rounded.Check, null) }) else null,
                        onClick = { viewModel.update { copy(playQuality = quality) }; qualityMenu = false }
                    )
                }
            }
        }
        SwitchRow("启动后自动播放", checked = settings.startupAutoPlay, position = GroupPosition.Middle) {
            viewModel.update { copy(startupAutoPlay = it) }
        }
        SwitchRow("保存播放时长", "从上次位置继续播放", settings.isSavePlayTime, GroupPosition.Middle) {
            viewModel.update { copy(isSavePlayTime = it) }
        }
        Box {
            DropdownActionRow("缓存大小", "${settings.cacheSize}MB", Icons.Rounded.ArrowDropDown, GroupPosition.Last) { cacheMenu = true }
            DropdownMenu(cacheMenu, { cacheMenu = false }) {
                listOf("100", "200", "500", "1000", "2000").forEach { size ->
                    DropdownMenuItem(
                        text = { Text("${size}MB") },
                        leadingIcon = if (settings.cacheSize == size) ({ Icon(Icons.Rounded.Check, null) }) else null,
                        onClick = { viewModel.update { copy(cacheSize = size) }; cacheMenu = false }
                    )
                }
            }
        }
    }
    SectionLabel("功能")
    SettingGroup {
        SwitchRow("音频焦点", checked = settings.isHandleAudioFocus, position = GroupPosition.First) { viewModel.update { copy(isHandleAudioFocus = it) } }
        SwitchRow(
            t("setting_audio_offload"),
            t("setting_audio_offload_desc"),
            settings.isEnableAudioOffload,
            GroupPosition.Middle
        ) { viewModel.update { copy(isEnableAudioOffload = it) } }
        SwitchRow("歌词翻译", checked = settings.isShowLyricTranslation, position = GroupPosition.Middle) { viewModel.update { copy(isShowLyricTranslation = it) } }
        SwitchRow("通知栏显示封面", checked = settings.isShowNotificationImage, position = GroupPosition.Middle) { viewModel.update { copy(isShowNotificationImage = it) } }
        SwitchRow("自动清空已播放列表", checked = settings.isAutoCleanPlayedList, position = GroupPosition.Middle) { viewModel.update { copy(isAutoCleanPlayedList = it) } }
        SwitchRow("蓝牙歌词", "蓝牙设备上显示当前歌词", settings.isShowBluetoothLyric, GroupPosition.Last) { viewModel.update { copy(isShowBluetoothLyric = it) } }
    }
}

@Composable
private fun DesktopLyricSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    val status by DesktopLyricRuntime.states.collectAsState()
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

    SectionLabel("桌面歌词")
    SettingGroup {
        SwitchRow("启用", checked = settings.desktopLyricEnable && hasPermission, position = GroupPosition.First) { enabled ->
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
        SwitchRow("锁定", checked = settings.desktopLyricIsLock, position = GroupPosition.Middle) {
            viewModel.updateDesktopLyric { copy(desktopLyricIsLock = it) }
        }
        SwitchRow("单行模式", checked = settings.desktopLyricIsSingleLine, position = GroupPosition.Middle) {
            viewModel.updateDesktopLyric { copy(desktopLyricIsSingleLine = it) }
        }
        SwitchRow("切换动画", checked = settings.desktopLyricShowToggleAnima, position = GroupPosition.Middle) {
            viewModel.updateDesktopLyric { copy(desktopLyricShowToggleAnima = it) }
        }
        SwitchRow(
            t("setting_desktop_word_highlight"),
            t("setting_desktop_word_highlight_desc"),
            settings.desktopLyricWordHighlight,
            GroupPosition.Last
        ) { viewModel.updateDesktopLyric { copy(desktopLyricWordHighlight = it) } }
    }
    if (settings.desktopLyricEnable) {
        DesktopLyricStatusPanel(status, hasPermission, permissionHint, viewModel::reopenDesktopLyric)
    }
    SectionLabel("样式")
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                SliderSettingRow("最大行数", settings.desktopLyricMaxLineNum.toFloat(), settings.desktopLyricMaxLineNum.toString(), 1f..15f) {
                    viewModel.updateDesktopLyric { copy(desktopLyricMaxLineNum = it.toInt()) }
                }
                SliderSettingRow("窗口宽度", settings.desktopLyricWidth.toFloat(), settings.desktopLyricWidth.toString(), 100f..800f) {
                    viewModel.updateDesktopLyric { copy(desktopLyricWidth = it.toInt()) }
                }
                SliderSettingRow("字体大小", settings.desktopLyricFontSize.toFloat(), settings.desktopLyricFontSize.toString(), 12f..48f) {
                    viewModel.updateDesktopLyric { copy(desktopLyricFontSize = it.toInt()) }
                }
                SliderSettingRow("不透明度", settings.desktopLyricOpacity, "${(settings.desktopLyricOpacity * 100).toInt().coerceIn(10, 100)}%", 0.1f..1f) {
                    viewModel.updateDesktopLyric { copy(desktopLyricOpacity = it) }
                }
                SliderSettingRow(
                    t("setting_desktop_background_opacity"),
                    settings.desktopLyricBackgroundOpacity,
                    "${(settings.desktopLyricBackgroundOpacity * 100).toInt().coerceIn(0, 100)}%",
                    0f..1f
                ) {
                    viewModel.updateDesktopLyric { copy(desktopLyricBackgroundOpacity = it) }
                }
            }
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
            style = MaterialTheme.typography.bodySmall,
            color = if (hasPermission && status !is DesktopLyricStatus.Failed) colors.onSurfaceVariant else colors.error
        )
        if (hasPermission) {
            TextButton(onClick = onReopen) { Text(t("setting_desktop_reopen")) }
        }
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    value: Float,
    display: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp))
        Spacer(Modifier.width(12.dp))
        Text(
            display,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        thumb = {
            Box(Modifier.size(width = 4.dp, height = 44.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
        },
        track = { state ->
            SliderDefaults.Track(
                sliderState = state,
                modifier = Modifier.height(16.dp),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer
                )
            )
        }
    )
}

@Composable
private fun SearchSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    SectionLabel("搜索设置")
    SettingGroup {
        SwitchRow("显示热门搜索", checked = settings.searchIsShowHotSearch, position = GroupPosition.First) { viewModel.update { copy(searchIsShowHotSearch = it) } }
        SwitchRow("显示搜索历史", checked = settings.searchIsShowHistorySearch, position = GroupPosition.Last) { viewModel.update { copy(searchIsShowHistorySearch = it) } }
    }
}

@Composable
private fun ListSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    SectionLabel("显示")
    SettingGroup {
        SwitchRow("点击列表中的歌曲时自动切换到当前列表", "仅对 “歌单” 和 “排行榜” 有效", settings.listIsClickPlayList, GroupPosition.First) { viewModel.update { copy(listIsClickPlayList = it) } }
        SwitchRow("显示音源标识", checked = settings.listIsShowSource, position = GroupPosition.Middle) { viewModel.update { copy(listIsShowSource = it) } }
        SwitchRow("显示歌曲专辑名", checked = settings.listIsShowAlbumName, position = GroupPosition.Middle) { viewModel.update { copy(listIsShowAlbumName = it) } }
        SwitchRow("显示歌曲时长", checked = settings.listIsShowInterval, position = GroupPosition.Middle) { viewModel.update { copy(listIsShowInterval = it) } }
        SwitchRow("保存滚动位置", checked = settings.listIsSaveScrollLocation, position = GroupPosition.Last) { viewModel.update { copy(listIsSaveScrollLocation = it) } }
    }
    SectionLabel("添加歌曲")
    val options = listOf("top", "bottom", "none")
    val labels = listOf("顶部", "底部", "无标签")
    ExposedDropdownSetting("位置", labels[options.indexOf(settings.listAddMusicLocationType).coerceAtLeast(0)], labels) {
        viewModel.update { copy(listAddMusicLocationType = options[labels.indexOf(it)]) }
    }
}

@Composable
private fun ExposedDropdownSetting(label: String, selected: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { expanded = it }, Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            selected, {}, readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, "展开选项") },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        DropdownMenu(expanded, { expanded = false }, Modifier.width(280.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(4.dp))) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    leadingIcon = if (option == selected) ({ Icon(Icons.Rounded.Check, null) }) else null,
                    onClick = { onSelect(option); expanded = false },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
    }
}

@Composable
private fun SyncSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    var ip by rememberSaveable(settings.syncIpAddress) { mutableStateOf(settings.syncIpAddress) }
    var port by rememberSaveable(settings.syncPort) { mutableStateOf(settings.syncPort) }
    var selectedHistory by rememberSaveable(settings.syncIpAddress, settings.syncPort) {
        mutableStateOf(if (settings.syncIpAddress.isBlank()) "http://192.168.31.14:8088" else "http://${settings.syncIpAddress}:${settings.syncPort}")
    }
    SectionLabel("开关", 12.sp)
    SettingGroup {
        SwitchRow("启用同步", "跨设备同步歌单", settings.syncEnable, GroupPosition.Single) {
            viewModel.update { copy(syncEnable = it) }
        }
    }
    SectionLabel("配置", 12.sp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val ipValid = ip.isBlank() || android.util.Patterns.IP_ADDRESS.matcher(ip).matches()
        OutlinedTextField(
            value = ip,
            onValueChange = {
                ip = it
                if (ipValid) viewModel.update { copy(syncIpAddress = it.trim()) }
            },
            label = { Text("IP 地址") },
            singleLine = true,
            isError = !ipValid,
            supportingText = { Text(if (ipValid) "同步服务所在设备的 IPv4 地址" else "请输入有效 IP 地址", style = MaterialTheme.typography.bodySmall) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        val portValid = port.toIntOrNull() in 1..65535
        OutlinedTextField(
            value = port,
            onValueChange = {
                val filtered = it.filter(Char::isDigit).take(5)
                port = filtered
                if (filtered.isEmpty() || filtered.toIntOrNull() in 1..65535) viewModel.update { copy(syncPort = filtered) }
            },
            label = { Text("端口号") },
            singleLine = true,
            isError = !portValid,
            supportingText = { Text(if (portValid) "本地同步服务端口" else "端口范围为 1–65535", style = MaterialTheme.typography.bodySmall) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        val history = remember(settings.syncHistory) {
            (settings.syncHistory.split(';').filter(String::isNotBlank) + "无标签").distinct()
        }
        ExposedDropdownSetting("历史连接", selectedHistory, history) {
            selectedHistory = it
            if (it != "无标签") {
                val uri = it.toUri()
                val newIp = uri.host ?: ""
                val newPort = uri.port.takeIf { value -> value > 0 }?.toString() ?: "8088"
                ip = newIp
                port = newPort
                val merged = (history.filter { entry -> entry != "无标签" } + it).distinct()
                viewModel.update { copy(syncIpAddress = newIp, syncPort = newPort, syncHistory = merged.joinToString(";")) }
            }
        }
        Card(
            Modifier.fillMaxWidth().height(120.dp),
            RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.padding(20.dp)) {
                    Text("信息", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("当前设备地址：192.168.31.188；状态：未连接", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("同步地址", "http://192.168.31.188:$port"))
                        Toast.makeText(context, "已复制当前设备地址", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 4.dp)
                ) { Text("复制地址") }
            }
        }
    }
}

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
            Toast.makeText(context, if (imported != null) "歌单已导入" else "导入失败：文件格式不正确", Toast.LENGTH_SHORT).show()
        }
    }
    val importAllLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val imported = viewModel.backupManager.importAll(it)
            if (imported.first != null) viewModel.applyImportedSettings(imported.first!!)
            Toast.makeText(context, if (imported.first != null || imported.second != null) "所有数据已导入" else "导入失败：文件格式不正确", Toast.LENGTH_SHORT).show()
        }
    }

    SectionLabel("备份")
    SettingGroup {
        DropdownActionRow("导出设置", "保存设置到文件", Icons.Rounded.ChevronRight, GroupPosition.First) {
            exportSettingsLauncher.launch("lx-settings-${System.currentTimeMillis()}.lxmc")
        }
        DropdownActionRow("导出歌单", "保存歌单到文件", Icons.Rounded.ChevronRight, GroupPosition.Middle) {
            exportListLauncher.launch("lx-playlists-${System.currentTimeMillis()}.lxmc")
        }
        DropdownActionRow("导出所有数据", "保存所有数据到文件", Icons.Rounded.ChevronRight, GroupPosition.Last) {
            exportAllLauncher.launch("lx-all-data-${System.currentTimeMillis()}.lxmc")
        }
    }
    SectionLabel("恢复")
    SettingGroup {
        DropdownActionRow("导入设置", "从文件读取设置", Icons.Rounded.ChevronRight, GroupPosition.First) { pendingImport = "settings"; confirmDialog = true }
        DropdownActionRow("导入歌单", "从文件读取歌单", Icons.Rounded.ChevronRight, GroupPosition.Middle) { pendingImport = "lists"; confirmDialog = true }
        DropdownActionRow("导入所有数据", "从文件读取所有数据", Icons.Rounded.ChevronRight, GroupPosition.Last) { pendingImport = "all"; confirmDialog = true }
    }
    if (confirmDialog) AlertDialog(
        onDismissRequest = { confirmDialog = false },
        shape = RoundedCornerShape(12.dp),
        title = { Text("确认导入？") },
        text = { Text("同名数据可能被备份文件中的内容覆盖。此操作无法撤销。") },
        confirmButton = {
            Button(onClick = {
                val types = arrayOf("application/octet-stream", "application/json", "*/*")
                when (pendingImport) {
                    "settings" -> importSettingsLauncher.launch(types)
                    "lists" -> importListLauncher.launch(types)
                    "all" -> importAllLauncher.launch(types)
                }
                confirmDialog = false
            }, shape = RoundedCornerShape(8.dp)) { Text("选择文件") }
        },
        dismissButton = { TextButton(onClick = { confirmDialog = false }) { Text("取消") } }
    )
}

@Composable
private fun OtherSettings(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val cacheSize by viewModel.cacheSizeStr.collectAsState()
    var clearDialog by remember { mutableStateOf(false) }
    var dislikeDialog by remember { mutableStateOf(false) }
    SectionLabel("工具")
    SettingGroup {
        DropdownActionRow("管理不喜欢列表", "查看和编辑不喜欢的歌曲", Icons.Rounded.ChevronRight, GroupPosition.First) { dislikeDialog = true }
        DropdownActionRow("清理资源缓存", "缓存大小：$cacheSize", Icons.Rounded.ChevronRight, GroupPosition.Last) { clearDialog = true }
    }
    if (dislikeDialog) AlertDialog(
        onDismissRequest = { dislikeDialog = false },
        shape = RoundedCornerShape(12.dp),
        icon = { Icon(Icons.Rounded.Favorite, null) },
        title = { Text("不喜欢列表") },
        text = { Text("暂无不喜欢的歌曲。\n在歌曲菜单中选择“不喜欢”后，歌曲会显示在这里。") },
        confirmButton = { TextButton(onClick = { dislikeDialog = false }) { Text("完成") } }
    )
    if (clearDialog) AlertDialog(
        onDismissRequest = { clearDialog = false },
        shape = RoundedCornerShape(12.dp),
        icon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("清理资源缓存") },
        text = { Text("当前缓存：$cacheSize\n缓存清理不会删除歌单和播放记录。") },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.clearCaches()
                    clearDialog = false
                    Toast.makeText(context, "资源缓存已清理", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(8.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)
            ) { Text("清理") }
        },
        dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("取消") } }
    )
}

@Composable
private fun AboutSettings(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    SectionLabel("版本信息")
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(96.dp),
        RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("LX Music Compose", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("2.0.0-alpha.1 [79]", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(8.dp))
    SettingGroup {
        DropdownActionRow("检查更新", "查看是否有新版本", Icons.Rounded.ChevronRight, GroupPosition.Single) {
            openUrl(context, "https://github.com/lyswhut/lx-music-mobile/releases")
        }
    }
    SectionLabel("贡献者")
    SettingGroup {
        DropdownActionRow("查看贡献者信息", "", Icons.Rounded.ChevronRight, GroupPosition.Single) {
            openUrl(context, "https://github.com/lyswhut/lx-music-mobile/graphs/contributors")
        }
    }
    SectionLabel("开源库")
    SettingGroup {
        DropdownActionRow("查看使用的开源库", "", Icons.Rounded.ChevronRight, GroupPosition.Single) {
            openUrl(context, "https://github.com/lyswhut/lx-music-mobile/network/dependencies")
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show() }
}

@Composable
private fun SectionLabel(text: String, size: TextUnit = 14.sp) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall.copy(fontSize = size, lineHeight = size * 1.4f, fontFamily = FontFamily.SansSerif),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp)
    )
}

private enum class GroupPosition { First, Middle, Last, Single }

private fun groupPosition(index: Int, count: Int) = when {
    count == 1 -> GroupPosition.Single
    index == 0 -> GroupPosition.First
    index == count - 1 -> GroupPosition.Last
    else -> GroupPosition.Middle
}

@Composable
private fun SettingGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = content
    )
}

private fun groupShape(position: GroupPosition) = when (position) {
    GroupPosition.Single -> RoundedCornerShape(28.dp)
    GroupPosition.First -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
    GroupPosition.Middle -> RoundedCornerShape(8.dp)
    GroupPosition.Last -> RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 28.dp, bottomEnd = 28.dp)
}

@Composable
private fun PressScaleSurface(onClick: () -> Unit, position: GroupPosition, content: @Composable () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.985f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "expressivePressScale"
    )
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = groupShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
    ) { content() }
}

@Composable
private fun SettingsNavigationRow(entry: SettingsEntry, position: GroupPosition, onClick: () -> Unit) {
    PressScaleSurface(onClick, position) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 72.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(entry.icon, entry.title, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(16.dp))
            Text(entry.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String = "", checked: Boolean, position: GroupPosition, onCheckedChange: (Boolean) -> Unit) {
    PressScaleSurface({ onCheckedChange(!checked) }, position) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 72.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked, onCheckedChange)
        }
    }
}

@Composable
private fun DropdownActionRow(title: String, description: String, icon: ImageVector, position: GroupPosition, onClick: () -> Unit) {
    PressScaleSurface(onClick, position) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 72.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
fun SettingsSwitchItem(
    title: String,
    description: String = "",
    checked: Boolean = false,
    onCheckedChange: (Boolean) -> Unit = {}
) {
    SwitchRow(title, description, checked, GroupPosition.Single, onCheckedChange)
}

@Composable
fun SettingsSliderItem(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit = {},
    isFirst: Boolean = false,
    isLast: Boolean = false
) {
    val display = when {
        title.contains("音量") || title.lowercase().contains("volume") -> "${(value * 100).toInt()}%"
        title.lowercase().contains("rate") -> "%.2fx".format(value)
        else -> value.toInt().toString()
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(display, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(value, onValueChange, valueRange = range)
        }
    }
}
