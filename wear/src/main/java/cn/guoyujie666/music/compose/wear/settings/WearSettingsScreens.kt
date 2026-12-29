package cn.guoyujie666.music.compose.wear.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.audio.SoundEffectPreset
import cn.guoyujie666.music.compose.core.audio.SoundEffectSettings
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.PlayerBackgroundMode
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.LocalShowRealSourceNames
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.audio.soundEffectPresetLabelRes
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.download.formatStorageBytes
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import cn.guoyujie666.music.compose.wear.download.wearDownloadQualityOptions
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialog
import kotlin.math.roundToInt

@Composable
internal fun WearSettingsHomeScreen(
    uiState: WearSettingsUiState,
    activeUserApiName: String?,
    onOpenPlaybackSettings: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
    onOpenSourceSettings: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenSync: () -> Unit = {},
    connectedPhoneName: String? = null,
    soundEffect: SoundEffectSettings = SoundEffectSettings(),
    onOpenSoundEffect: (() -> Unit)? = null,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-settings-home"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.settings_title)) }
            }
            item {
                FilledTonalButton(
                    onClick = onOpenPlaybackSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.PlayCircle, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_playback), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(qualityLabelRes(uiState.playQuality)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (onOpenSoundEffect != null) {
                item {
                    FilledTonalButton(
                        onClick = onOpenSoundEffect,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                        label = { Text(stringResource(R.string.sfx_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                stringResource(soundEffectPresetLabelRes(if (soundEffect.isActive) soundEffect.preset else SoundEffectPreset.Off)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = onOpenLyricsSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Lyrics, contentDescription = null) },
                    label = { Text(stringResource(R.string.lyrics_settings_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSourceSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_sources), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            activeUserApiName ?: stringResource(R.string.user_api_empty),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSync,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            connectedPhoneName ?: stringResource(R.string.sync_status_disconnected),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenAppearanceSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_appearance), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenStorageSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_storage), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(formatStorageBytes(uiState.cacheUsageBytes), maxLines = 1) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_about), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text("v${uiState.versionName}", maxLines = 1) },
                )
            }
        }
    }
}

@Composable
internal fun WearPlaybackSettingsScreen(
    uiState: WearSettingsUiState,
    audioOffloadEnabled: Boolean,
    onSelectQuality: (Quality) -> Unit,
    onToggleAudioOffload: (Boolean) -> Unit,
    onToggleStartupAutoPlay: (Boolean) -> Unit,
    onToggleSavePlayTime: (Boolean) -> Unit,
    onToggleAutoSkipFailed: (Boolean) -> Unit,
    onSelectTrialPosition: (Boolean) -> Unit,
    onAppVolumeChange: (Float) -> Unit = {},
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-settings-playback"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.settings_playback)) }
            }
            item {
                val volumePct = (uiState.appVolume * 100f).roundToInt()
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.setting_app_volume, volumePct)) }
            }
            item {
                Slider(
                    value = uiState.appVolume,
                    onValueChange = onAppVolumeChange,
                    valueRange = WearSettingsController.MIN_APP_VOLUME..1.0f,
                    steps = 17,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                )
            }
            item {
                Text(
                    text = stringResource(R.string.setting_app_volume_sub),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
                )
            }
            item {
                SwitchButton(
                    checked = audioOffloadEnabled,
                    onCheckedChange = onToggleAudioOffload,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.setting_audio_offload), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(R.string.setting_audio_offload_sub), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = uiState.savePlayTime,
                    onCheckedChange = onToggleSavePlayTime,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.setting_save_play_time), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = uiState.startupAutoPlay,
                    onCheckedChange = onToggleStartupAutoPlay,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.setting_startup_autoplay), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = uiState.autoSkipFailedTrack,
                    onCheckedChange = onToggleAutoSkipFailed,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.setting_auto_skip_failed), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.setting_trial_position)) }
            }
            items(listOf(true, false), key = { "trial_top_$it" }) { top ->
                RadioButton(
                    selected = uiState.trialSongsAtTop == top,
                    onSelect = { onSelectTrialPosition(top) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(if (top) R.string.setting_trial_top else R.string.setting_trial_bottom)) },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.setting_play_quality)) }
            }
            items(wearDownloadQualityOptions, key = { it }) { quality ->
                RadioButton(
                    selected = uiState.playQuality == quality,
                    onSelect = { onSelectQuality(quality) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(qualityLabelRes(quality)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
internal fun WearSourceSettingsScreen(
    activeUserApiName: String?,
    onOpenUserApi: () -> Unit,
    onSelectSourceNameType: (String) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-settings-sources"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.settings_sources)) }
            }
            item {
                SwitchButton(
                    checked = LocalShowRealSourceNames.current,
                    onCheckedChange = { onSelectSourceNameType(if (it) "real" else "alias") },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = {
                        Text(stringResource(R.string.setting_show_real_source_names), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = {
                        Text(stringResource(R.string.setting_show_real_source_names_desc), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenUserApi,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    label = { Text(stringResource(R.string.user_api_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            activeUserApiName ?: stringResource(R.string.user_api_empty),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun WearAppearanceSettingsScreen(
    uiState: WearSettingsUiState,
    onToggleCoverColors: (Boolean) -> Unit,
    onSelectScreenType: (WearScreenType) -> Unit,
    onSelectAppearanceMode: (AppearanceMode) -> Unit,
    onSelectLanguage: (String?) -> Unit,
    onToggleShareBackground: (Boolean) -> Unit = {},
    onSelectBackgroundMode: (PlayerBackgroundMode) -> Unit = {},
    onStaticBlurChange: (Float) -> Unit = {},
) {
    val state = rememberTransformingLazyColumnState()
    // Recreate transformed surfaces when motion changes, retaining the scroll anchor.
    key(LocalConfiguration.current.isScreenRound) {
        val spec = rememberTransformationSpec()

        ScreenScaffold(
            modifier = Modifier.testTag("wear-settings-appearance"),
            scrollState = state,
            scrollIndicator = { CaptureAwareScrollIndicator(state) },
        ) { padding ->
            TransformingLazyColumn(
                state = state,
                contentPadding = padding,
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.settings_appearance)) }
                }
                item {
                    SwitchButton(
                        checked = uiState.coverColorsEnabled,
                        onCheckedChange = onToggleCoverColors,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(R.string.setting_cover_colors), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    SwitchButton(
                        checked = uiState.shareBackground,
                        onCheckedChange = onToggleShareBackground,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(R.string.setting_share_background), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.setting_bg_mode)) }
                }
                val bgModes = listOf(
                    Triple(PlayerBackgroundMode.FluidAgsl, R.string.bg_mode_fluid, R.string.bg_mode_fluid_desc),
                    Triple(PlayerBackgroundMode.StaticBlur, R.string.bg_mode_static, R.string.bg_mode_static_desc),
                )
                items(bgModes, key = { it.first.name }) { (mode, labelRes, descRes) ->
                    RadioButton(
                        selected = uiState.backgroundMode == mode,
                        onSelect = { onSelectBackgroundMode(mode) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = { Text(stringResource(descRes), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
                if (uiState.backgroundMode == PlayerBackgroundMode.StaticBlur) {
                    item {
                        ListSubHeader(
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                        ) {
                            Text(stringResource(R.string.setting_static_blur, (uiState.staticBlurStrength * 100).roundToInt()))
                        }
                    }
                    item {
                        Slider(
                            value = (uiState.staticBlurStrength * 10f).roundToInt().coerceIn(0, 10),
                            onValueChange = { onStaticBlurChange(it / 10f) },
                            valueProgression = 0..10,
                            segmented = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        )
                    }
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.setting_screen_type)) }
                }
                val screenTypes = listOf(
                    WearScreenType.Auto to R.string.screen_type_auto,
                    WearScreenType.Round to R.string.screen_type_round,
                    WearScreenType.Square to R.string.screen_type_square,
                )
                items(screenTypes, key = { it.first.key }) { (type, labelRes) ->
                    RadioButton(
                        selected = uiState.screenType == type,
                        onSelect = { onSelectScreenType(type) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(labelRes), maxLines = 1) },
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.setting_theme_mode)) }
                }
                val modes = listOf(
                    AppearanceMode.Dark to R.string.theme_mode_dark,
                    AppearanceMode.System to R.string.theme_mode_system,
                    AppearanceMode.Light to R.string.theme_mode_light,
                )
                items(modes, key = { it.first.name }) { (mode, labelRes) ->
                    RadioButton(
                        selected = uiState.appearanceMode == mode,
                        onSelect = { onSelectAppearanceMode(mode) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(labelRes), maxLines = 1) },
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.setting_language)) }
                }
                val languages = listOf(
                    null to R.string.lang_system,
                    "zh_cn" to R.string.lang_zh_cn,
                    "en_us" to R.string.lang_en,
                )
                items(languages, key = { it.first ?: "system" }) { (langId, labelRes) ->
                    RadioButton(
                        selected = uiState.langId == langId,
                        onSelect = { onSelectLanguage(langId) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(labelRes), maxLines = 1) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun WearStorageSettingsScreen(
    uiState: WearSettingsUiState,
    downloadedBytes: Long,
    hasAllFilesAccess: Boolean,
    onSelectCacheLimitMb: (Int) -> Unit,
    onClearCache: () -> Unit,
    onOpenDownloadPolicy: () -> Unit,
    onOpenBackup: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showClearConfirm by remember { mutableStateOf(false) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-settings-storage"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.settings_storage)) }
            }
            item {
                FilledTonalButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null) },
                    label = { Text(stringResource(R.string.setting_cache_clear), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            "${stringResource(R.string.setting_cache_usage)} · ${formatStorageBytes(uiState.cacheUsageBytes)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenDownloadPolicy,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    label = { Text(stringResource(R.string.download_policy_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            "${stringResource(R.string.setting_downloads_usage)} · ${formatStorageBytes(downloadedBytes)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenBackup,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                    label = { Text(stringResource(R.string.backup_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onRequestAllFilesAccess,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                    label = { Text(stringResource(R.string.setting_storage_permission), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            stringResource(
                                if (hasAllFilesAccess) R.string.setting_permission_granted else R.string.setting_permission_limited,
                            ),
                            maxLines = 1,
                        )
                    },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.setting_cache_limit)) }
            }
            items(WearPlaybackCacheManager.LIMIT_PRESETS_MB, key = { it }) { mb ->
                val label = when {
                    mb <= 0 -> stringResource(R.string.setting_cache_off)
                    mb >= 1024 -> "${mb / 1024} GB"
                    else -> "$mb MB"
                }
                RadioButton(
                    selected = uiState.cacheLimitMb == mb,
                    onSelect = { onSelectCacheLimitMb(mb) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(label, maxLines = 1) },
                )
            }
        }
    }

    WearConfirmDialog(
        visible = showClearConfirm,
        title = stringResource(R.string.setting_cache_clear),
        body = stringResource(R.string.setting_cache_clear_confirm, formatStorageBytes(uiState.cacheUsageBytes)),
        onDismiss = { showClearConfirm = false },
        onConfirm = {
            showClearConfirm = false
            onClearCache()
        },
    )
}
