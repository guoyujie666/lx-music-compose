package cn.guoyujie666.music.compose.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.ui.i18n.t


private val qualityOrder = mapOf("flac24bit" to 4, "flac" to 3, "ape" to 3, "wav" to 3, "320k" to 2)

internal fun MusicInfo.highestQualityType(): String = (meta as? MusicInfoMetaOnline)?.qualitys
    ?.filter { it.type in qualityOrder }
    ?.maxByOrNull { qualityOrder.getValue(it.type) }
    ?.type.orEmpty()

// ── Quality badge (SQ / HQ / Hi-Res) ──────────────────────────
// Labels ported from RN i18n: quality_lossless_24bit / quality_lossless / quality_high_quality

@Composable
fun QualityBadge(quality: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val label = when (quality) {
        "flac24bit" -> "24bit"
        "flac", "ape", "wav" -> "SQ"
        "320k" -> "HQ"
        else -> ""
    }
    if (label.isNotEmpty()) {
        // Lossless tiers take the tertiary accent; HQ stays secondary. Both follow dynamic color.
        val roleColor = if (label == "HQ") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
        Text(
            text = label,
            modifier = modifier,
            style = MaterialTheme.typography.labelSmallEmphasized,
            color = if (color == Color.Unspecified) roleColor else color,
        )
    }
}

// ── Source badge ─────────────────────────────────────────────

private val sourceLabels = mapOf("kw" to "KW", "kg" to "KG", "tx" to "QQ", "wy" to "WY", "mg" to "MG", "sd" to "SD")

var globalSourceNameType: String = "real"

@Composable
fun SourceBadge(source: String) {
    // Music list items always show abbreviations (KW/KG/QQ/WY/MG);
    // other places use globalSourceNameType + i18n for full names.
    Text(
        text = sourceLabels[source] ?: source.uppercase(),
        style = MaterialTheme.typography.labelSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
}

// ── Music action menu (ported from OnlineList/ListMenu.tsx) ─────

@Composable
fun MusicActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit = {},
    onPlayLater: () -> Unit = {},
    onAddTo: () -> Unit = {},
    onCopyName: () -> Unit = {},
    onSourceDetail: (() -> Unit)? = {},
    onDislike: (() -> Unit)? = {},
    onDelete: () -> Unit = {},
    onMoveTo: () -> Unit = {},
    onToggleSource: () -> Unit = {},
    showPlayLater: Boolean = true,
    showMyListActions: Boolean = false,
) {
    val hasSecondary = showMyListActions || onDislike != null
    ExpressiveActionMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        secondary = if (hasSecondary) ({
            if (showMyListActions) {
                val error = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(t("delete"), color = error) },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = error) },
                    onClick = onDelete,
                )
            } else if (onDislike != null) {
                DropdownMenuItem(
                    text = { Text(t("dislike")) },
                    leadingIcon = { Icon(Icons.Rounded.Block, null) },
                    onClick = onDislike,
                )
            }
        }) else null,
    ) {
        DropdownMenuItem(
            text = { Text(t("play")) },
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
            onClick = onPlay,
        )
        if (showPlayLater) {
            DropdownMenuItem(
                text = { Text(t("play_later")) },
                leadingIcon = { Icon(Icons.Rounded.WatchLater, null) },
                onClick = onPlayLater,
            )
        }
        DropdownMenuItem(
            text = { Text(t("add_to")) },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
            onClick = onAddTo,
        )
        if (showMyListActions) {
            DropdownMenuItem(
                text = { Text(t("move_to")) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                onClick = onMoveTo,
            )
            DropdownMenuItem(
                text = { Text(t("toggle_source")) },
                leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                onClick = onToggleSource,
            )
        }
        DropdownMenuItem(
            text = { Text(t("copy_name")) },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
            onClick = onCopyName,
        )
        if (onSourceDetail != null) {
            DropdownMenuItem(
                text = { Text(t("source_detail")) },
                leadingIcon = { Icon(Icons.Rounded.Info, null) },
                onClick = onSourceDetail,
            )
        }
    }
}
