@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import android.content.ClipData
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sync
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.ChoiceGroup
import cn.guoyujie666.music.compose.ui.common.ChoiceOption
import cn.guoyujie666.music.compose.ui.common.ChoiceSheet
import cn.guoyujie666.music.compose.ui.common.CollectionPickerCard
import cn.guoyujie666.music.compose.ui.common.ExpressiveActionMenu
import cn.guoyujie666.music.compose.ui.common.MusicActionMenu
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.launch

internal data class ListTabData(val id: String, val name: String)

private fun playlistIcon(id: String): ImageVector = when (id) {
    "love" -> Icons.Rounded.Favorite
    else -> Icons.AutoMirrored.Rounded.QueueMusic
}

@Composable
internal fun LibraryPlaylistCard(list: ListTabData, count: Int, syncing: Boolean, onClick: () -> Unit) {
    CollectionPickerCard(
        title = list.name,
        icon = playlistIcon(list.id),
        supporting = t("songs_count", "n" to "$count"),
        busy = syncing,
        onClick = onClick,
    )
}

@Composable
internal fun LibraryPlaylistSheet(
    lists: List<ListTabData>,
    activeId: String,
    count: (String) -> Int,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val options = lists.map { list ->
        ChoiceOption(list.id, list.name, t("songs_count", "n" to "${count(list.id)}"), playlistIcon(list.id))
    }
    ChoiceSheet(t("library_choose_playlist"), listOf(ChoiceGroup(null, options)), activeId, onDismiss, onSelect)
}

@Composable
internal fun LibraryDestinationDialog(
    moving: Boolean,
    destinations: List<ListTabData>,
    count: (String) -> Int,
    enabled: (String) -> Boolean,
    onDismiss: () -> Unit,
    onCreate: (() -> Unit)?,
    onSelect: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(if (moving) "move_to_playlist" else "add_to_playlist")) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                val rowCount = destinations.size + if (onCreate != null) 1 else 0
                itemsIndexed(destinations, key = { _, list -> list.id }) { index, list ->
                    SegmentedListItem(
                        onClick = { onSelect(list.id) },
                        enabled = enabled(list.id),
                        shapes = ListItemDefaults.segmentedShapes(index, rowCount),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        leadingContent = { Icon(playlistIcon(list.id), null) },
                        supportingContent = { Text(t("songs_count", "n" to "${count(list.id)}")) },
                    ) { Text(list.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                if (onCreate != null) {
                    item(key = "create-playlist") {
                        SegmentedListItem(
                            onClick = onCreate,
                            shapes = ListItemDefaults.segmentedShapes(destinations.size, rowCount),
                            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            leadingContent = { Icon(Icons.Rounded.Add, null) },
                        ) { Text(t("new_playlist")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
    )
}

private data class LibraryAction(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

@Composable
internal fun LibraryActions(hasSongs: Boolean, canReorder: Boolean, onSearch: () -> Unit, onSelect: () -> Unit, onReorder: () -> Unit) {
    val actions = listOf(
        LibraryAction(t("library_search"), Icons.Rounded.Search, hasSongs, onSearch),
        LibraryAction(t("select"), Icons.Rounded.SelectAll, hasSongs, onSelect),
        LibraryAction(t("change_position"), Icons.Rounded.DragHandle, canReorder, onReorder),
    )
    val measurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val gap = 8.dp
    val iconSize = 24.dp
    val iconGap = 6.dp
    // Equal weights clip the longer, localized reorder label at narrow widths.
    // Measure actual text in the active font/density, including app UI scaling.
    val textWidths = actions.map { action ->
        with(density) { measurer.measure(action.label, style = textStyle, maxLines = 1).size.width.toDp() }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val rowWidth = maxWidth
        val available = rowWidth - gap * 2
        fun required(padding: Dp) =
            textWidths.map { (it + iconSize + iconGap + padding * 2 + 2.dp).coerceAtLeast(48.dp) }
        val normal = required(12.dp)
        val compact = required(8.dp)
        val sameWidth = normal.max() * 3 <= available
        val useNormal = normal.fold(0.dp) { sum, width -> sum + width } <= available
        val widths = if (useNormal) normal else compact
        val singleRow = widths.fold(0.dp) { sum, width -> sum + width } <= available
        val padding = if (useNormal) 12.dp else 8.dp

        if (singleRow) {
            val spare = (available - widths.fold(0.dp) { sum, width -> sum + width }) / 3
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                actions.forEachIndexed { index, action ->
                    LibraryActionButton(
                        action, Modifier.weight(if (sameWidth) 1f else (widths[index] + spare).value),
                        padding, iconSize, iconGap,
                    )
                }
            }
        } else {
            // Keep every operation visible without reducing the chosen font size.
            // Prefer two buttons followed by a full-width reorder button.
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
                if (compact[0] + compact[1] + gap <= rowWidth) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        val leftover = (rowWidth - gap - compact[0] - compact[1]) / 2
                        actions.take(2).forEachIndexed { index, action ->
                            LibraryActionButton(action, Modifier.weight((compact[index] + leftover).value), 8.dp, iconSize, iconGap)
                        }
                    }
                    LibraryActionButton(actions[2], Modifier.fillMaxWidth(), 8.dp, iconSize, iconGap)
                } else {
                    actions.forEach { action ->
                        LibraryActionButton(action, Modifier.fillMaxWidth(), 8.dp, iconSize, iconGap)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryActionButton(
    action: LibraryAction,
    modifier: Modifier,
    padding: Dp,
    iconSize: Dp,
    iconGap: Dp,
) {
    Button(
        onClick = action.onClick,
        enabled = action.enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
    ) {
        Icon(action.icon, null, Modifier.size(iconSize))
        Spacer(Modifier.width(iconGap))
        Text(action.label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun LibrarySearchBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focusRequester.requestFocus(); keyboard?.show() }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focusRequester),
        placeholder = { Text(t("search_in_list"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        leadingIcon = {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("back")) }
        },
        trailingIcon = if (query.isNotEmpty()) ({
            IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, t("library_clear_search")) }
        }) else null,
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
}

@Composable
internal fun LibrarySelectionModes(range: Boolean, onModeChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        FilledTonalToggleButton(
            checked = !range, onCheckedChange = { if (it) onModeChange(false) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
        ) { Text(t("single")) }
        FilledTonalToggleButton(
            checked = range, onCheckedChange = { if (it) onModeChange(true) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
        ) { Text(t("range")) }
    }
}

@Composable
internal fun LibrarySelectionToolbar(
    count: Int,
    onInvert: () -> Unit,
    onAdd: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    HorizontalFloatingToolbar(
        expanded = true,
        // The toolbar's internal layout can consume all available height without a bound.
        modifier = modifier.height(FloatingToolbarDefaults.ContainerSize),
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            toolbarContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        expandedShadowElevation = 0.dp,
        collapsedShadowElevation = 0.dp,
    ) {
        Text(
            text = t("selected_count", "n" to "$count"),
            modifier = Modifier.align(Alignment.CenterVertically).padding(start = 12.dp).weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onInvert) { Icon(Icons.Rounded.SelectAll, t("invert")) }
        Box {
            IconButton(onClick = { expanded = true }, enabled = count > 0) {
                Icon(Icons.Rounded.MoreVert, t("library_selected_actions"))
            }
            ExpressiveActionMenu(
                expanded && count > 0,
                onDismiss = { expanded = false },
                secondary = { LibraryMenuItem("delete", Icons.Rounded.DeleteOutline, destructive = true) { expanded = false; onDelete() } },
            ) {
                LibraryMenuItem("add_to_playlist", Icons.AutoMirrored.Rounded.PlaylistAdd) { expanded = false; onAdd() }
                LibraryMenuItem("move_to_playlist", Icons.AutoMirrored.Rounded.DriveFileMove) { expanded = false; onMove() }
            }
        }
    }
}

@Composable
internal fun LibrarySortDialog(onDismiss: () -> Unit, onApply: (field: String, order: String) -> Unit) {
    val fields = listOf("name", "singer", "album", "time", "source").map { it to t("list_sort_by_$it") }
    val orders = listOf("up", "down", "random").map { it to t("list_sort_$it") }
    var field by rememberSaveable { mutableStateOf("name") }
    var order by rememberSaveable { mutableStateOf("up") }
    val sortByField = t("list_sort_by_field")
    val sortOrder = t("list_sort_by_type")
    val fieldLabel = if (order == "random") "—" else fields.first { it.first == field }.second

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("list_sort")) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        text = {
            SettingsGroup {
                choice(sortByField, fields, field, valueLabel = fieldLabel, enabled = order != "random") { field = it }
                choice(sortOrder, orders, order) { order = it }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(field, order) }, shapes = ButtonDefaults.shapes()) { Text(t("confirm")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
    )
}

@Composable
internal fun LibraryEmptyState(query: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Icon(if (query.isBlank()) Icons.Rounded.MusicNote else Icons.Rounded.Search, null)
            }
        }
        Text(if (query.isBlank()) t("no_songs") else t("no_results", "q" to query),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun LibrarySongRow(
    song: MusicInfo,
    index: Int,
    segmentIndex: Int,
    segmentCount: Int,
    showAlbum: Boolean,
    showSource: Boolean,
    showDuration: Boolean,
    current: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    checked: Boolean? = null,
    rangeStart: Boolean = false,
    dragHandle: (@Composable () -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val shapes = ListItemDefaults.segmentedShapes(segmentIndex, segmentCount)
    val activeFill = when {
        checked == true -> scheme.secondaryContainer
        current -> scheme.primaryContainer
        else -> scheme.surfaceContainer
    }
    val activeContent = when {
        checked == true -> scheme.onSecondaryContainer
        current -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }
    val detailColor = if (checked == true || current) activeContent else scheme.onSurfaceVariant
    val colors = ListItemDefaults.segmentedColors(containerColor = activeFill, selectedContainerColor = activeFill)
    val currentLabel = t("library_current_song")
    val rangeLabel = t("library_range_start")
    val state = listOfNotNull(currentLabel.takeIf { current }, rangeLabel.takeIf { rangeStart }).joinToString(" · ")
    val row = modifier.fillMaxWidth().semantics { if (state.isNotEmpty()) stateDescription = state }
    val title: @Composable () -> Unit = {
        Text(song.name, color = activeContent, fontWeight = if (current) FontWeight.SemiBold else null,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val leading: @Composable () -> Unit = {
        Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
            when {
                checked != null -> Checkbox(checked = checked, onCheckedChange = null)
                current -> Icon(Icons.Rounded.PlayArrow, null, tint = activeContent)
                else -> Text("${index + 1}", style = MaterialTheme.typography.labelMedium,
                    color = detailColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val metadata = listOfNotNull(
        song.source.takeIf { showSource && it != "local" }?.let { if (it == "tx") "QQ" else it.uppercase() },
        song.singer.takeIf { it.isNotBlank() },
        song.meta.albumName.takeIf { showAlbum && it.isNotBlank() },
    ).joinToString(" · ")
    val supporting: (@Composable () -> Unit)? = metadata.takeIf { it.isNotEmpty() }?.let {
        { Text(it, color = detailColor, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    val trailing: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rangeStart) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = detailColor)
            if (showDuration && song.interval != null) {
                Text(song.interval.orEmpty(), style = MaterialTheme.typography.labelSmall, color = detailColor, maxLines = 1)
            }
            dragHandle?.invoke()
            actions?.invoke()
        }
    }
    when {
        onClick == null -> SegmentedListItem(shapes = shapes, modifier = row, colors = colors,
            leadingContent = leading, supportingContent = supporting, trailingContent = trailing, content = title)
        checked != null -> SegmentedListItem(checked = checked, onCheckedChange = { onClick() }, shapes = shapes,
            modifier = row, colors = colors, leadingContent = leading, supportingContent = supporting,
            trailingContent = trailing, content = title)
        else -> SegmentedListItem(onClick = onClick, shapes = shapes, modifier = row, colors = colors,
            leadingContent = leading, supportingContent = supporting, trailingContent = trailing, content = title)
    }
}

@Composable
internal fun LibraryPlaylistMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    canRenameOrRemove: Boolean,
    syncing: Boolean,
    onRename: () -> Unit,
    onSort: () -> Unit,
    onDuplicates: () -> Unit,
    onSync: (() -> Unit)?,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onRemove: () -> Unit,
) {
    ExpressiveActionMenu(
        expanded,
        onDismiss,
        secondary = if (canRenameOrRemove) ({
            LibraryMenuItem("list_remove", Icons.Rounded.DeleteOutline, destructive = true) { onDismiss(); onRemove() }
        }) else null,
    ) {
        if (canRenameOrRemove) {
            LibraryMenuItem("list_rename", Icons.Filled.Edit) { onDismiss(); onRename() }
        }
        LibraryMenuItem("list_sort", Icons.AutoMirrored.Rounded.Sort) { onDismiss(); onSort() }
        LibraryMenuItem("list_duplicate", Icons.Rounded.ContentCopy) { onDismiss(); onDuplicates() }
        if (onSync != null) {
            LibraryMenuItem("list_sync", Icons.Rounded.Sync, enabled = !syncing) { onDismiss(); onSync() }
        }
        LibraryMenuItem("list_import", Icons.Rounded.FileDownload) { onDismiss(); onImport() }
        LibraryMenuItem("list_export", Icons.Rounded.FileUpload) { onDismiss(); onExport() }
    }
}

@Composable
private fun LibraryMenuItem(
    labelKey: String,
    icon: ImageVector,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val errorColor = MaterialTheme.colorScheme.error
    DropdownMenuItem(
        text = { Text(t(labelKey), color = if (destructive) errorColor else Color.Unspecified) },
        leadingIcon = {
            if (destructive) Icon(icon, null, tint = errorColor) else Icon(icon, null)
        },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun LibrarySongActions(
    song: MusicInfo,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
    onMove: () -> Unit,
    onToggleSource: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Rounded.MoreVert, t("library_song_actions", "name" to song.name)) }
        MusicActionMenu(
            expanded = expanded, onDismiss = { expanded = false },
            onPlay = { expanded = false; onPlay() },
            onAddTo = { expanded = false; onAdd() },
            onMoveTo = { expanded = false; onMove() },
            onToggleSource = { expanded = false; onToggleSource() },
            onCopyName = {
                expanded = false
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(song.name, "${song.name} - ${song.singer}")))
                }
            },
            onSourceDetail = { expanded = false; onDetails() },
            onDelete = { expanded = false; onDelete() },
            showPlayLater = false, showMyListActions = true,
        )
    }
}

@Composable
internal fun LibraryDragHandle(
    songId: String,
    onStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    val description = t("change_position")
    val up = t("library_move_up")
    val down = t("library_move_down")
    Box(
        Modifier.size(48.dp).semantics {
            contentDescription = description
            customActions = listOfNotNull(
                onMoveUp?.let { CustomAccessibilityAction(up) { it(); true } },
                onMoveDown?.let { CustomAccessibilityAction(down) { it(); true } },
            )
        }.pointerInput(songId) {
            detectDragGesturesAfterLongPress(
                onDragStart = { start() }, onDragEnd = { end() }, onDragCancel = { cancel() },
                onDrag = { change, amount -> change.consume(); drag(amount.y) },
            )
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}
