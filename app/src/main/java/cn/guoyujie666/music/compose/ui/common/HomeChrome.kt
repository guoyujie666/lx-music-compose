@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import cn.guoyujie666.music.compose.ui.theme.AppModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.t
import coil3.compose.AsyncImage

/**
 * The one top app bar used by every top-level home tab, so they share height, title style,
 * colors and scrolled-state feedback. Insets are handled by the home scaffold.
 */
@Composable
internal fun HomeTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    val scheme = MaterialTheme.colorScheme
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = scheme.surface,
            scrolledContainerColor = scheme.surfaceContainer,
        ),
        scrollBehavior = scrollBehavior,
    )
}

/** Shared music-source picker: a tonal menu button that opens a single-choice menu. */
@Composable
internal fun SourceMenuButton(
    sources: List<String>,
    selected: String,
    label: @Composable (String) -> String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val description = t("source")
    Box(modifier) {
        FilledTonalButton(
            onClick = { expanded = true },
            modifier = Modifier.widthIn(max = 176.dp).semantics { stateDescription = description },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(start = 16.dp, end = 10.dp),
        ) {
            Text(label(selected), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        ExpressiveActionMenu(expanded, { expanded = false }, contentPadding = PaddingValues(vertical = 4.dp)) {
            sources.forEach { id ->
                MenuChoice(label(id), selected = id == selected) {
                    expanded = false
                    onSelect(id)
                }
            }
        }
    }
}

/** Single-choice menu row with the M3E selected shape and a check mark. */
@Composable
internal fun MenuChoice(label: String, selected: Boolean, supporting: String? = null, onClick: () -> Unit) {
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = onClick,
        text = {
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (supporting != null) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodySmall,
                        // The selected M3E row has its own container and foreground.
                        // Inherit that foreground rather than the unselected surface color.
                        color = if (selected) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        shapes = MenuDefaults.itemShapes(selectedShape = MaterialTheme.shapes.large),
        leadingIcon = { Box(Modifier.size(MenuDefaults.LeadingIconSize)) },
        selectedLeadingIcon = { Icon(Icons.Rounded.Check, null) },
    )
}

internal data class ChoiceOption(
    val id: String,
    val label: String,
    val supporting: String? = null,
    val icon: ImageVector? = null,
)

internal data class ChoiceGroup(val title: String?, val options: List<ChoiceOption>)

/**
 * Single-choice bottom sheet for long option lists (playlists, charts, categories).
 * Menus are for a handful of actions; anything that can run to dozens of entries lives here.
 */
@Composable
internal fun ChoiceSheet(
    title: String,
    groups: List<ChoiceGroup>,
    selectedId: String?,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    // Open on the current choice: count group headers and rows before it.
    val initialIndex = remember(groups, selectedId) {
        var index = 0
        groups.forEach { group ->
            if (group.title != null) index++
            val row = group.options.indexOfFirst { it.id == selectedId }
            if (row >= 0) return@remember (index + row - 1).coerceAtLeast(0)
            index += group.options.size
        }
        0
    }
    val listState = rememberLazyListState(initialIndex)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp).semantics { heading() },
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            groups.forEachIndexed { groupIndex, group ->
                if (group.title != null) {
                    item(key = "group:$groupIndex") {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp, top = if (groupIndex == 0) 0.dp else 12.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                }
                itemsIndexed(group.options, key = { _, option -> "option:$groupIndex:${option.id}" }) { index, option ->
                    val selected = option.id == selectedId
                    SegmentedListItem(
                        selected = selected,
                        onClick = { onSelect(option.id) },
                        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
                        shapes = ListItemDefaults.segmentedShapes(index, group.options.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        leadingContent = option.icon?.let { icon -> { Icon(icon, null) } },
                        supportingContent = option.supporting?.let { text -> { Text(text) } },
                        trailingContent = if (selected) ({ Icon(Icons.Rounded.Check, null) }) else null,
                    ) { Text(option.label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/**
 * Header card naming the collection a tab is showing (a playlist, a chart) and opening its
 * [ChoiceSheet]. Tonal secondary container keeps primary free for the now-playing row; the
 * cookie-shaped artwork is the page's expressive accent.
 */
@Composable
internal fun CollectionPickerCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    overline: String? = null,
    supporting: String? = null,
    imageUrl: String? = null,
    busy: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val artShape = MaterialShapes.Cookie9Sided.toShape()
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.secondaryContainer,
        contentColor = scheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(Modifier.size(56.dp), shape = artShape, color = scheme.primary, contentColor = scheme.onPrimary) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null)
                    imageUrl?.takeIf(String::isNotBlank)?.let { url ->
                        AsyncImage(url, null, Modifier.matchParentSize().clip(artShape), contentScale = ContentScale.Crop)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                overline?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                Text(title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                supporting?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            when {
                busy -> {
                    val loading = t("loading")
                    LoadingIndicator(Modifier.size(32.dp).semantics { stateDescription = loading }, color = scheme.onSecondaryContainer)
                }
                enabled -> Icon(Icons.Rounded.UnfoldMore, null)
            }
        }
    }
}

/**
 * Entrance for content that is swapped in place (another chart, playlist or category):
 * fades and rises in with the theme's expressive motion instead of popping.
 */
@Composable
internal fun Modifier.swapEntrance(key: Any?): Modifier {
    // A back preview composes the previous page anew. Only animate an in-place change.
    var previous by remember { mutableStateOf(key) }
    val progress = remember { Animatable(1f) }
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val rise = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val offset = remember { Animatable(0f) }
    LaunchedEffect(key) {
        if (previous == key) return@LaunchedEffect
        previous = key
        offset.snapTo(1f)
        progress.snapTo(0f)
        launch { offset.animateTo(0f, rise) }
        progress.animateTo(1f, fade)
    }
    val distance = with(LocalDensity.current) { 24.dp.toPx() }
    return graphicsLayer {
        alpha = progress.value
        translationY = offset.value * distance
    }
}
