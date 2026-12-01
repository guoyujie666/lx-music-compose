@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.t

@Composable
internal fun PlaybackButtonGroup(
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onTogglePlayback: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previous = t("previous_track")
    val playPause = t(if (isPlaying) "pause" else "play")
    val next = t("next_track")
    ButtonGroup(
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        playerButton(previous, onPrevious, transport = true) {
            Icon(Icons.Rounded.SkipPrevious, previous, Modifier.size(28.dp))
        }
        playerButton(playPause, onTogglePlayback, transport = true, prominent = true) {
            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, playPause, Modifier.size(36.dp))
        }
        playerButton(next, onNext, transport = true) {
            Icon(Icons.Rounded.SkipNext, next, Modifier.size(28.dp))
        }
    }
}

@Composable
internal fun PlaybackActionGroup(content: ButtonGroupScope.() -> Unit) {
    ButtonGroup(
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

internal fun ButtonGroupScope.playerButton(
    label: String,
    onClick: () -> Unit,
    transport: Boolean = false,
    prominent: Boolean = false,
    height: Dp = if (transport) IconButtonDefaults.mediumContainerSize().height else 48.dp,
    icon: @Composable () -> Unit,
) {
    customItem(
        buttonGroupContent = {
            val interaction = remember { MutableInteractionSource() }
            val scheme = MaterialTheme.colorScheme
            FilledIconButton(
                onClick = onClick,
                modifier = Modifier.weight(1f).animateWidth(interaction)
                    .height(height),
                shapes = IconButtonDefaults.shapes(
                    shape = CircleShape,
                    pressedShape = if (transport) MaterialTheme.shapes.largeIncreased else MaterialTheme.shapes.large,
                ),
                interactionSource = interaction,
                colors = when {
                    prominent -> IconButtonDefaults.filledIconButtonColors()
                    transport -> IconButtonDefaults.filledTonalIconButtonColors()
                    else -> IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurfaceVariant,
                    )
                },
                content = icon,
            )
        },
        menuContent = { menu ->
            DropdownMenuItem(
                text = { Text(label) },
                onClick = { menu.dismiss(); onClick() },
                leadingIcon = icon,
            )
        },
    )
}
