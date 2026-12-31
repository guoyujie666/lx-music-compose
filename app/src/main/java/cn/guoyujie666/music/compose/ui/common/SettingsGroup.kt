@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuGroup
import cn.guoyujie666.music.compose.ui.theme.AppDropdownMenuPopup as DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round

// SegmentedListItem defaults to the page's surface; give every row in a group the same fill.
private val settingsRowContainer: Color
    @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh

@Composable
private fun settingsRowColors() = ListItemDefaults.segmentedColors(containerColor = settingsRowContainer)

@Composable
internal fun SettingsHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** Collect the rows first so segment shapes always follow the actual group order. */
internal class SettingsGroupScope {
    private val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()

    fun action(
        title: String,
        description: String? = null,
        leadingIcon: ImageVector? = null,
        onClick: () -> Unit,
    ) {
        rows += { shapes ->
            SegmentedListItem(
                onClick = onClick,
                shapes = shapes,
                colors = settingsRowColors(),
                leadingContent = leadingIcon?.let { icon -> { Icon(icon, contentDescription = null) } },
                supportingContent = supportingText(description),
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
            ) { Text(title) }
        }
    }

    fun info(title: String, description: String) {
        rows += { shapes ->
            SegmentedListItem(
                shapes = shapes,
                colors = settingsRowColors(),
                supportingContent = { Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            ) { Text(title, color = MaterialTheme.colorScheme.onSurface) }
        }
    }

    fun removable(title: String, description: String?, deleteDescription: String, onDelete: () -> Unit, onClick: () -> Unit) {
        rows += { shapes ->
            SegmentedListItem(
                onClick = onClick,
                shapes = shapes,
                colors = settingsRowColors(),
                supportingContent = supportingText(description),
                trailingContent = {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = deleteDescription)
                    }
                },
            ) { Text(title) }
        }
    }

    fun <T> choice(
        title: String,
        options: List<Pair<T, String>>,
        selected: T,
        valueLabel: String = options.first { it.first == selected }.second,
        enabled: Boolean = true,
        leadingIcon: ImageVector? = null,
        onSelect: (T) -> Unit,
    ) {
        rows += { shapes -> SettingsChoiceRow(title, options, selected, valueLabel, shapes, enabled, leadingIcon, onSelect) }
    }

    fun toggle(title: String, description: String? = null, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
        rows += { shapes -> SettingsToggleRow(title, description, checked, shapes, onCheckedChange) }
    }

    fun slider(
        title: String,
        value: Float,
        display: String,
        range: ClosedFloatingPointRange<Float>,
        steps: Int = 0,
        onValueChangeFinished: (() -> Unit)? = null,
        onValueChange: (Float) -> Unit,
    ) {
        rows += { shapes -> SettingsSliderRow(title, value, display, range, steps, shapes, onValueChangeFinished, onValueChange) }
    }

    @Composable
    internal fun Content() {
        rows.forEachIndexed { index, row ->
            row(ListItemDefaults.segmentedShapes(index = index, count = rows.size))
        }
    }
}

@Composable
internal fun SettingsGroup(title: String? = null, content: SettingsGroupScope.() -> Unit) {
    if (title != null) SettingsHeading(title)
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsGroupScope().apply(content).Content()
    }
}

private fun supportingText(description: String?): (@Composable () -> Unit)? {
    if (description.isNullOrBlank()) return null
    return { Text(description) }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    shapes: ListItemShapes,
    onCheckedChange: (Boolean) -> Unit,
) {
    // The checked list-item overload declares a checkbox role. Expose the actual switch instead,
    // and let the row own the only action (including taps on the visual switch).
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        shapes = shapes,
        colors = settingsRowColors(),
        supportingContent = supportingText(description),
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = settingsSwitchColors(),
                thumbContent = {
                    Icon(
                        if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
    ) { Text(title) }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    value: Float,
    display: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    shapes: ListItemShapes,
    onValueChangeFinished: (() -> Unit)?,
    onValueChange: (Float) -> Unit,
) {
    // Use the grouped item as a visual container, not as another accessibility target.
    Card(
        shape = shapes.shape,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = settingsRowContainer, contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(title, Modifier.weight(2f), style = MaterialTheme.typography.bodyLarge)
                Text(
                    display,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            }
            val sliderModifier = Modifier.fillMaxWidth().semantics {
                contentDescription = title
                stateDescription = display
            }
            if (onValueChangeFinished != null) {
                // The interface slider shows draft values while deferring the
                // global relayout until drag release (including accessibility setProgress).
                Slider(
                    value = value.coerceIn(range.start, range.endInclusive),
                    onValueChange = onValueChange,
                    onValueChangeFinished = onValueChangeFinished,
                    steps = steps,
                    valueRange = range,
                    modifier = sliderModifier,
                )
            } else {
                val sliderState = remember(range, steps) { SliderState(value, steps, range) }
                sliderState.value = value.coerceIn(range.start, range.endInclusive)
                Slider(state = sliderState, onValueChange = onValueChange, modifier = sliderModifier)
            }
        }
    }
}

@Composable
private fun <T> SettingsChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    valueLabel: String,
    shapes: ListItemShapes,
    enabled: Boolean,
    leadingIcon: ImageVector?,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf<IntOffset?>(null) }
    val touch = remember { MenuTouch() }
    val canOpen = enabled && options.isNotEmpty()
    val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(origin, margin) { TouchMenuPositionProvider(origin, margin) }
    Box(
        Modifier.fillMaxWidth().pointerInput(canOpen) {
            if (!canOpen) return@pointerInput
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val up = waitForUpOrCancellation(pass = PointerEventPass.Initial) ?: return@awaitEachGesture
                // The list item runs its click in the main pass. Supply the pointer only for
                // that dispatch so accessibility and keyboard activation use the row anchor.
                touch.position = up.position.round()
                try {
                    awaitPointerEvent(PointerEventPass.Final)
                } finally {
                    touch.position = null
                }
            }
        },
    ) {
        SegmentedListItem(
            onClick = {
                origin = touch.position
                expanded = true
            },
            enabled = canOpen,
            shapes = shapes,
            colors = settingsRowColors(),
            modifier = Modifier.semantics { role = Role.DropdownList },
            leadingContent = leadingIcon?.let { icon -> { Icon(icon, contentDescription = null) } },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        valueLabel,
                        modifier = Modifier.widthIn(max = 144.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canOpen) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            },
        ) { Text(title) }

        DropdownMenuPopup(
            expanded = expanded && canOpen,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 120.dp, max = 280.dp),
            popupPositionProvider = position,
        ) {
            val scheme = MaterialTheme.colorScheme
            val selectedShape = MaterialTheme.shapes.large
            val menuShape = MaterialTheme.shapes.largeIncreased
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShapes(shape = menuShape, inactiveShape = menuShape),
                containerColor = scheme.surfaceContainerLow,
                // SelectableDropdownMenuItem adds 4 dp on each side in Material3 1.5.
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                Column(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                ) {
                    val colors = MenuDefaults.selectableItemColors(
                        containerColor = Color.Transparent,
                        textColor = scheme.onSurface,
                        selectedContainerColor = scheme.secondaryContainer,
                        selectedTextColor = scheme.onSecondaryContainer,
                        selectedLeadingIconColor = scheme.onSecondaryContainer,
                    )
                    val shapes = MenuDefaults.itemShapes(selectedShape = selectedShape)
                    options.forEach { (value, label) ->
                        SelectableDropdownMenuItem(
                            selected = value == selected,
                            onClick = { expanded = false; onSelect(value) },
                            text = { Text(label) },
                            shapes = shapes,
                            leadingIcon = { Box(Modifier.size(MenuDefaults.LeadingIconSize)) },
                            selectedLeadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null) },
                            colors = colors,
                        )
                    }
                }
            }
        }
    }
}

private class MenuTouch(var position: IntOffset? = null)
