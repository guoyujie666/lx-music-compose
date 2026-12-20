@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.player.playbackQualityOptions
import cn.guoyujie666.music.compose.core.player.probePlaybackQualities
import cn.guoyujie666.music.compose.core.player.ProbedStream
import cn.guoyujie666.music.compose.ui.common.ExpressiveActionMenu
import cn.guoyujie666.music.compose.ui.common.MenuChoice
import cn.guoyujie666.music.compose.ui.i18n.t

@Composable
internal fun SongQualityMenu(
    current: Quality?,
    probe: suspend (Quality) -> ProbedStream?,
    onSelect: (Quality, String?) -> Boolean,
) {
    var expanded by remember(current) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val tiers = remember(expanded, current, retry) { mutableStateMapOf<Quality, ProbedStream>() }
    val noAlternatives = tiers.keys.none { it != current }
    var checking by remember(expanded, current, retry) { mutableStateOf(true) }
    val description = t("switch_quality")
    if (expanded) {
        LaunchedEffect(current, retry) {
            probePlaybackQualities(current, probe).collect { (quality, stream) -> tiers[quality] = stream }
            checking = false
        }
    }
    Box(Modifier.padding(end = 4.dp)) {
        FilledTonalButton(
            onClick = { expanded = true },
            enabled = current != null,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(start = 12.dp, end = 6.dp),
            modifier = Modifier.widthIn(max = 108.dp).semantics { contentDescription = description },
        ) {
            Text(
                current?.let(::qualityBadge) ?: t("quality"),
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp))
        }
        ExpressiveActionMenu(expanded, { expanded = false }, contentPadding = PaddingValues(vertical = 4.dp)) {
            playbackQualityOptions.filter { it == current || it in tiers }.forEach { quality ->
                val stream = tiers[quality]
                MenuChoice(qualityLabel(quality), selected = quality == current, supporting = stream?.info?.description()) {
                    if (onSelect(quality, stream?.url)) expanded = false else retry++
                }
            }
            Text(
                t(when {
                    checking -> "checking_quality"
                    noAlternatives -> "no_other_quality"
                    else -> "remember_quality"
                }),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (!checking && noAlternatives) {
                DropdownMenuItem(
                    text = { Text(t("retry")) },
                    leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                    onClick = { retry++ },
                )
            }
        }
    }
}

private fun qualityBadge(quality: Quality) = when (quality) {
    KnownQualities.FLAC_24BIT -> "Hi-Res"
    KnownQualities.FLAC -> "FLAC"
    else -> quality
}

@Composable
private fun qualityLabel(quality: Quality): String {
    val label = when (quality) {
        KnownQualities._128K -> t("quality_standard")
        KnownQualities._192K -> t("quality_high")
        KnownQualities._320K -> t("quality_hq")
        KnownQualities.FLAC -> t("quality_lossless")
        KnownQualities.FLAC_24BIT -> "FLAC 24-bit"
        else -> return quality
    }
    return "${qualityBadge(quality)}  ·  $label"
}
