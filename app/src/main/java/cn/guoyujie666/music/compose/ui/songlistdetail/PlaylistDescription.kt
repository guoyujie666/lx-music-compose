package cn.guoyujie666.music.compose.ui.songlistdetail

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.t

private val descriptionBreak = Regex("(?:<br\\s*/?\\s*>|&lt;br\\s*/?\\s*&gt;)", RegexOption.IGNORE_CASE)

internal fun formatPlaylistDescription(raw: String): String =
    raw.replace(descriptionBreak, "\n").replace("\r\n", "\n").replace('\r', '\n').trim()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlaylistDescription(raw: String, modifier: Modifier = Modifier) {
    val description = remember(raw) { formatPlaylistDescription(raw) }
    if (description.isEmpty()) return

    var expanded by rememberSaveable(description) { mutableStateOf(false) }
    var hasMore by remember(description) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    t("playlist_description"),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                if (expanded || hasMore) {
                    val rotation by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = motion.fastSpatialSpec(),
                        label = "Playlist description chevron",
                    )
                    FilledTonalButton(
                        onClick = { expanded = !expanded },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ),
                    ) {
                        Text(t(if (expanded) "playlist_show_less" else "playlist_show_more"))
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize).rotate(rotation),
                        )
                    }
                }
            }
            Text(
                description,
                modifier = Modifier.fillMaxWidth().animateContentSize(animationSpec = motion.fastSpatialSpec()),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) hasMore = it.hasVisualOverflow },
            )
        }
    }
}
