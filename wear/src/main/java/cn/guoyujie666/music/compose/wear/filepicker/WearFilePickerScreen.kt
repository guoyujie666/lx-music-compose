package cn.guoyujie666.music.compose.wear.filepicker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import java.io.File

@Composable
internal fun WearFilePickerScreen(
    roots: List<WearStorageRoot>,
    hasAllFilesAccess: Boolean,
    filter: WearFileFilter = WearFileFilter.All,
    mode: WearFilePickerMode = WearFilePickerMode.SelectFile,
    initialDirectory: File? = null,
    listEntries: (File, WearFileFilter, WearFilePickerMode) -> List<WearFileEntry> = ::listFilesInDirectory,
    onRequestAllFilesAccess: () -> Unit = {},
    onFileSelected: (WearFileEntry) -> Unit = {},
    onDirectorySelected: (File) -> Unit = {},
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var activeRoot by remember(initialDirectory) {
        mutableStateOf(
            initialDirectory?.let { dir ->
                roots.firstOrNull { dir.absolutePath.startsWith(it.directory.absolutePath) }
                    ?: WearStorageRoot("custom", dir.name.ifBlank { "/" }, dir)
            },
        )
    }
    var currentDir by remember(initialDirectory) { mutableStateOf(initialDirectory) }
    var lastSelectedName by remember { mutableStateOf<String?>(null) }

    val entries = remember(currentDir, filter, mode, hasAllFilesAccess) {
        currentDir?.let { listEntries(it, filter, mode) }.orEmpty()
    }

    val showingRoots = currentDir == null
    val needsAccessOnCurrent = activeRoot?.requiresAllFilesAccess == true && !hasAllFilesAccess

    val showSelectDirEdge = !showingRoots && mode == WearFilePickerMode.SelectDirectory && !needsAccessOnCurrent
    val showGrantEdge = showingRoots && !hasAllFilesAccess && roots.any { it.requiresAllFilesAccess }

    val listContent: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit = { padding ->
        TransformingLazyColumn(
            state = listState,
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
                ) {
                    Text(
                        text = if (showingRoots) {
                            stringResource(R.string.file_picker_roots)
                        } else {
                            currentDir?.name?.ifBlank { activeRoot?.label } ?: stringResource(R.string.file_picker_title)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (lastSelectedName != null) {
                item {
                    Text(
                        text = stringResource(R.string.file_picker_selected, lastSelectedName!!),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                }
            }

            if (showingRoots) {
                items(roots, key = { it.id }) { root ->
                    val locked = root.requiresAllFilesAccess && !hasAllFilesAccess
                    val displayLabel = localizedRootLabel(root)
                    FilledTonalButton(
                        onClick = {
                            if (locked) {
                                onRequestAllFilesAccess()
                            } else {
                                activeRoot = root
                                currentDir = root.directory
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = {
                            Icon(
                                imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.Storage,
                                contentDescription = null,
                            )
                        },
                        label = { Text(displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = if (locked) {
                            { Text(stringResource(R.string.file_picker_all_files_needed), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        } else null,
                    )
                }
            } else {
                item {
                    FilledTonalButton(
                        onClick = {
                            val dir = currentDir
                            val rootDir = activeRoot?.directory
                            if (dir == null || rootDir == null || dir.absolutePath == rootDir.absolutePath) {
                                currentDir = null
                                activeRoot = null
                            } else {
                                currentDir = dir.parentFile ?: run { activeRoot = null; null }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null) },
                        label = { Text(stringResource(R.string.file_picker_up), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }

                if (entries.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.file_picker_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    items(entries, key = { it.path }) { entry ->
                        FilledTonalButton(
                            onClick = {
                                if (entry.isDirectory) {
                                    currentDir = File(entry.path)
                                } else {
                                    lastSelectedName = entry.name
                                    onFileSelected(entry)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = if (!entry.isDirectory) {
                                { Text(formatFileSize(entry.sizeBytes), maxLines = 1) }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    if (showSelectDirEdge || showGrantEdge) {
        ScreenScaffold(
            modifier = Modifier.testTag("wear-file-picker"),
            scrollState = listState,
            scrollIndicator = { CaptureAwareScrollIndicator(listState) },
            edgeButton = {
                EdgeButton(
                    onClick = {
                        if (showSelectDirEdge) currentDir?.let(onDirectorySelected)
                        else onRequestAllFilesAccess()
                    },
                    buttonSize = EdgeButtonSize.Medium,
                ) {
                    Text(
                        stringResource(
                            if (showSelectDirEdge) R.string.file_picker_select_dir
                            else R.string.file_picker_grant_access,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        ) { padding -> listContent(padding) }
    } else {
        ScreenScaffold(
            modifier = Modifier.testTag("wear-file-picker"),
            scrollState = listState,
            scrollIndicator = { CaptureAwareScrollIndicator(listState) },
        ) { padding -> listContent(padding) }
    }
}

@Composable
private fun localizedRootLabel(root: WearStorageRoot): String = when (root.id) {
    "app_music" -> stringResource(R.string.file_root_app_music)
    "app_scripts" -> stringResource(R.string.file_root_app_scripts)
    "app_backups" -> stringResource(R.string.file_root_app_backups)
    "shared_download" -> stringResource(R.string.file_root_shared_download)
    "shared_music" -> stringResource(R.string.file_root_shared_music)
    "shared_root" -> stringResource(R.string.file_root_shared_storage)
    else -> root.label
}
