package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.theme.ExpressiveBottomShape
import cn.guoyujie666.music.compose.ui.theme.ExpressiveMiddleShape
import cn.guoyujie666.music.compose.ui.theme.ExpressiveSingleShape
import cn.guoyujie666.music.compose.ui.theme.ExpressiveTopShape

/** Material 3 Expressive grouped section with connected item corners. */
@Composable
fun ExpressiveSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
    }
}

enum class ExpressiveItemPosition { Single, First, Middle, Last }

@Composable
fun ExpressiveSurface(
    position: ExpressiveItemPosition = ExpressiveItemPosition.Single,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val shape = when (position) {
        ExpressiveItemPosition.Single -> ExpressiveSingleShape
        ExpressiveItemPosition.First -> ExpressiveTopShape
        ExpressiveItemPosition.Middle -> ExpressiveMiddleShape
        ExpressiveItemPosition.Last -> ExpressiveBottomShape
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            content = content
        )
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            content = content
        )
    }
}

@Composable
fun ExpressiveSwitchRow(
    title: String,
    description: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: ExpressiveItemPosition = ExpressiveItemPosition.Single
) {
    ExpressiveSurface(position, onClick = { onCheckedChange(!checked) }) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (description.isNotEmpty()) Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = settingsSwitchColors(),
                thumbContent = {
                    Icon(if (checked) Icons.Filled.Check else Icons.Filled.Close, null, Modifier.size(14.dp))
                },
            )
        }
    }
}

@Composable
fun ExpressiveActionRow(
    title: String,
    description: String = "",
    position: ExpressiveItemPosition = ExpressiveItemPosition.Single,
    onClick: () -> Unit
) {
    ExpressiveSurface(position, onClick = onClick) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (description.isNotEmpty()) Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ExpressiveDropdownRow(
    title: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    position: ExpressiveItemPosition = ExpressiveItemPosition.Single
) {
    var expanded by remember { mutableStateOf(false) }
    ExpressiveSurface(position, onClick = { expanded = true }) {
        androidx.compose.foundation.layout.Box {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(selected.ifEmpty { "Auto" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option -> DropdownMenuItem(text = { Text(option) }, onClick = { onSelect(option); expanded = false }) }
            }
        }
    }
}

@Composable
fun ExpressiveSliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    position: ExpressiveItemPosition = ExpressiveItemPosition.Single,
    valueLabel: String = value.toString()
) {
    ExpressiveSurface(position) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(valueLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(value = value, onValueChange = onValueChange, valueRange = range)
        }
    }
}

@Composable
fun expressiveIconTint(selected: Boolean) = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
