@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.PlayerCoverAnimation
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.AppUiScale
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.model.ThemeColorSource
import cn.guoyujie666.music.compose.core.model.ThemeColorSpec
import cn.guoyujie666.music.compose.core.model.ThemeColorStyle
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.navigation.LocalBackGestures
import cn.guoyujie666.music.compose.ui.theme.LocalSystemThemeSeed
import cn.guoyujie666.music.compose.ui.theme.LocalThemeColors
import cn.guoyujie666.music.compose.ui.theme.LocalThemeIsDark
import cn.guoyujie666.music.compose.ui.theme.materialColorScheme

import kotlin.math.roundToInt

private val appearanceChoices = listOf(
    Triple(AppearanceMode.System, "跟随系统", Icons.Rounded.BrightnessAuto),
    Triple(AppearanceMode.Light, "浅色", Icons.Rounded.LightMode),
    Triple(AppearanceMode.Dark, "深色", Icons.Rounded.DarkMode),
)

@Composable
internal fun ThemeSettings(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val backGestures = LocalBackGestures.current
    val themeColors = LocalThemeColors.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        ThemePreview()
        ThemeColorSwatches(themeColors) { source -> viewModel.updateThemeColors { copy(source = source) } }
        Row(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            appearanceChoices.forEachIndexed { index, (mode, title, icon) ->
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    appearanceChoices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = settings.appearanceMode == mode,
                    onCheckedChange = { if (it) viewModel.updateAppearanceMode(mode) },
                    modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    shapes = shapes,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                        Text(title, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    val styleLabel = t("theme_color_style")
    val specLabel = t("theme_color_spec")
    val transitionLabel = t("theme_cover_transition")
    val transitionOptions = listOf(
        PlayerCoverAnimation.Zoom to t("theme_cover_zoom"),
        PlayerCoverAnimation.Flip to t("theme_cover_flip"),
        PlayerCoverAnimation.Random to t("theme_cover_random"),
    )
    val coverLabel = t("theme_cover_colors")
    val coverDescription = t("theme_cover_colors_desc")
    val meshLabel = t("theme_player_mesh_gradient")
    val meshDescription = t("theme_player_mesh_gradient_desc")
    val backgroundLabel = t("theme_dynamic_background")
    val backgroundDescription = t("theme_dynamic_background_desc")
    val dynamicColorsLabel = t("theme_dynamic_cover_colors")
    val dynamicColorsDescription = t("theme_dynamic_cover_colors_desc")
    val sharedLabel = t("theme_share_background")
    val sharedDescription = t("theme_share_background_desc")
    AppAppearanceSizeSettings(settings.appFontSize, settings.appUiScalePercent,
        viewModel::updateAppFontSize, viewModel::updateAppUiScale)
    Column(Modifier.padding(top = 12.dp)) {
        SettingsGroup {
            choice(styleLabel, ThemeColorStyle.entries.map { it to Strings.get("theme_style_${it.name}") }, themeColors.style,
                leadingIcon = Icons.Rounded.Palette,
            ) { style -> viewModel.updateThemeColors { copy(style = style) } }
            choice(specLabel, ThemeColorSpec.entries.map { it to Strings.get("theme_spec_${it.name}") }, themeColors.effectiveSpec,
                enabled = themeColors.style.supportsSpec2025,
                leadingIcon = Icons.Rounded.Tune,
            ) { spec -> viewModel.updateThemeColors { copy(spec = spec) } }
        }
    }
    Column(Modifier.padding(top = 12.dp)) {
        SettingsGroup {
            choice(transitionLabel, transitionOptions, settings.playerCoverAnimation,
                onSelect = viewModel::updatePlayerCoverAnimation)
            toggle(coverLabel, coverDescription, themeColors.coverColorsEnabled) { enabled ->
                viewModel.updateThemeColors { copy(coverColorsEnabled = enabled) }
            }
            toggle(meshLabel, meshDescription, themeColors.playerMeshGradientEnabled) { enabled ->
                viewModel.updateThemeColors { copy(playerMeshGradientEnabled = enabled) }
            }
            toggle(backgroundLabel, backgroundDescription, themeColors.dynamicBackground) { enabled ->
                viewModel.updateThemeColors { copy(dynamicBackground = enabled) }
            }
            if (themeColors.dynamicBackground) {
                toggle(dynamicColorsLabel, dynamicColorsDescription, themeColors.dynamicCoverColors) { enabled ->
                    viewModel.updateThemeColors { copy(dynamicCoverColors = enabled) }
                }
                toggle(sharedLabel, sharedDescription, themeColors.shareBackground) { enabled ->
                    viewModel.updateThemeColors { copy(shareBackground = enabled) }
                }
            }
        }
    }
    SettingsGroup("返回手势") {
        toggle("预测性返回手势", "滑动返回时预览上一页", backGestures.predictiveBackEnabled) { enabled ->
            viewModel.updateBackGestures { copy(predictiveBackEnabled = enabled) }
        }
        toggle("横移返回手势", "在页面上从左向右拖动，松手返回", backGestures.horizontalBackEnabled) { enabled ->
            viewModel.updateBackGestures { copy(horizontalBackEnabled = enabled) }
        }
    }
}

@Composable
private fun ThemeColorSwatches(settings: ThemeColorSettings, onSelect: (ThemeColorSource) -> Unit) {
    val systemSeed = LocalSystemThemeSeed.current
    val darkTheme = LocalThemeIsDark.current
    val ringColor = MaterialTheme.colorScheme.primary
    val enabled = !settings.usesDynamicCoverColors
    LazyRow(
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().selectableGroup().alpha(if (enabled) 1f else 0.38f),
        userScrollEnabled = enabled,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(ThemeColorSource.entries, key = { it.name }) { source ->
            val seed = source.seedArgb ?: systemSeed
            val colors = remember(seed, darkTheme, settings.style, settings.effectiveSpec) {
                materialColorScheme(seed, darkTheme, settings.style, settings.effectiveSpec)
            }
            val selected = enabled && settings.source == source
            val label = t("theme_seed_${source.name.lowercase()}")
            Box(
                modifier = Modifier.size(68.dp)
                    .clip(MaterialTheme.shapes.largeIncreased)
                    .background(colors.surfaceContainer)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(source) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(58.dp).border(2.dp, if (selected) ringColor else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(Modifier.size(48.dp).clip(CircleShape)) {
                        Box(Modifier.fillMaxWidth().weight(1f).background(colors.secondaryContainer))
                        Box(Modifier.fillMaxWidth().weight(1f).background(colors.tertiaryContainer))
                    }
                    Box(Modifier.size(26.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Rounded.Check, null, tint = colors.onPrimary, modifier = Modifier.size(17.dp))
                        else if (source == ThemeColorSource.System) {
                            Icon(Icons.Rounded.BrightnessAuto, null, tint = colors.onPrimary, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreview() {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    Surface(
        modifier = Modifier.widthIn(max = 168.dp).fillMaxWidth().aspectRatio(0.55f).clearAndSetSemantics {},
        shape = shapes.extraLarge,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("LX Music", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp))
            Box(
                Modifier.fillMaxWidth().weight(1f).background(colors.secondaryContainer, shapes.medium),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = colors.onSecondaryContainer, modifier = Modifier.size(40.dp))
            }
            repeat(2) {
                Row(
                    Modifier.fillMaxWidth().height(24.dp).background(colors.surfaceContainerHigh, shapes.small)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).background(colors.tertiaryContainer, shapes.extraSmall))
                    Box(Modifier.padding(start = 7.dp).size(width = 56.dp, height = 4.dp).background(colors.outlineVariant, CircleShape))
                }
            }
            Row(
                Modifier.fillMaxWidth().background(colors.primaryContainer, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.size(width = 56.dp, height = 4.dp).background(colors.primary, CircleShape))
                Icon(Icons.Rounded.PlayArrow, null, tint = colors.onPrimaryContainer, modifier = Modifier.size(20.dp))
            }
        }
    }
}


/** Preview the integer percentage during drag, but commit density at release.
 * Applying dp changes on every pointer event would move the slider under the
 * finger and unnecessarily remeasure the full navigation tree. */
@Composable
internal fun AppAppearanceSizeSettings(
    appFont: AppFontSize, uiScale: Int, onFontChange: (AppFontSize) -> Unit, onUiScaleChange: (Int) -> Unit,
) {
    val saved = AppUiScale.normalize(uiScale)
    var draft by remember(saved) { mutableStateOf(saved) }
    val fontSizeLabel = t("app_font_size")
    val fontSizes = AppFontSize.entries.map { it to t("app_font_size_${it.storageValue}") }
    val uiScaleLabel = t("app_ui_scale")
    SettingsGroup {
        choice(fontSizeLabel, fontSizes, appFont, onSelect = onFontChange)
        slider(
            title = uiScaleLabel,
            value = draft.toFloat(),
            display = "$draft%",
            range = AppUiScale.MIN.toFloat()..AppUiScale.MAX.toFloat(),
            steps = AppUiScale.MAX - AppUiScale.MIN - 1,
            onValueChangeFinished = { if (draft != saved) onUiScaleChange(draft) },
        ) { draft = AppUiScale.normalize(it.roundToInt()) }
    }
}
