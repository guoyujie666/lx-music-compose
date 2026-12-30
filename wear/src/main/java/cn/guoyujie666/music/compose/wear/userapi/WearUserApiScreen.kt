package cn.guoyujie666.music.compose.wear.userapi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.core.userapi.isValidUserApiImportUrl
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearSwipeToReveal
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearEdgeButton
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.WearTrackRow
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialogContent
import cn.guoyujie666.music.compose.wear.library.WearTextInputDialog
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import cn.guoyujie666.music.compose.wear.wearSourceName
import kotlinx.coroutines.launch

@Composable
internal fun WearUserApiScreen(
    uiState: WearUserApiUiState,
    onImportFromFile: () -> Unit,
    onImportFromUrl: (String) -> Unit,
    onSelectSource: (String) -> Unit,
    onDeleteSource: (String) -> Unit,
    onReleaseEngine: () -> Unit,
    onDismissUpdateAlert: () -> Unit,
    onTryOriginalLinkUpdate: (UserApiUpdateAlert) -> Unit = {},
    onClearUrlImportState: () -> Unit = {},
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    var showUrlDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<UserApiInfo?>(null) }
    LaunchedEffect(uiState.urlImportState) {
        if (uiState.urlImportState == UserApiUrlImportState.Success) {
            showUrlDialog = false
            onClearUrlImportState()
        }
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-user-api"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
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
                ) { Text(stringResource(R.string.user_api_title)) }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledTonalButton(
                        onClick = onImportFromFile,
                        enabled = !uiState.isImporting,
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                        label = { Text(stringResource(R.string.user_api_import_file), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                    FilledTonalIconButton(
                        onClick = { onClearUrlImportState(); showUrlDialog = true },
                        enabled = !uiState.isImporting,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = stringResource(R.string.user_api_import_url))
                    }
                }
            }
            if (uiState.isImporting && !showUrlDialog) {
                item {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 6.dp).size(24.dp))
                }
            }
            if (uiState.apis.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Extension,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                            tint = MaterialTheme.colorScheme.primaryDim,
                        )
                        Text(
                            text = stringResource(R.string.user_api_empty),
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.user_api_no_builtin_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                item {
                    val activeApi = uiState.apis.firstOrNull { it.id == uiState.activeId }
                    val statusLine = when {
                        uiState.status.status && activeApi != null ->
                            stringResource(R.string.user_api_status_ready, activeApi.version.ifBlank { "v1" })
                        !uiState.status.message.isNullOrBlank() ->
                            stringResource(R.string.user_api_status_failed, uiState.status.message!!.take(30))
                        uiState.isEngineLoaded ->
                            stringResource(R.string.user_api_status_loading)
                        else ->
                            stringResource(R.string.user_api_status_idle)
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.status.status) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                items(uiState.apis, key = { it.id }) { api ->
                    val selected = api.id == uiState.activeId
                    val revealState = rememberRevealState()
                    val requestDelete: () -> Unit = {
                        pendingDelete = api
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    val metaSub = buildList {
                        if (api.version.isNotBlank()) add("v${api.version.removePrefix("v")}")
                        if (api.author.isNotBlank()) add(api.author)
                        val platformCount = api.sources?.size ?: 0
                        if (platformCount > 0) add("${platformCount} 平台")
                    }.joinToString(" · ")

                    WearSwipeToReveal(
                        primaryAction = {
                            PrimaryActionButton(
                                onClick = requestDelete,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.playlist_delete),
                                    )
                                },
                                text = { Text(stringResource(R.string.playlist_delete), maxLines = 1) },
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        onSwipePrimaryAction = requestDelete,
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    ) {
                        RadioButton(
                            selected = selected,
                            onSelect = { onSelectSource(api.id) },
                            modifier = Modifier.fillMaxWidth(),
                            transformation = SurfaceTransformation(spec),
                            label = { Text(api.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = metaSub.takeIf(String::isNotBlank)?.let { sub ->
                                { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            },
                        )
                    }
                }
                if (uiState.isEngineLoaded) {
                    item {
                        FilledTonalButton(
                            onClick = onReleaseEngine,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                            label = { Text(stringResource(R.string.user_api_release_memory), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
    }

    WearTextInputDialog(
        visible = showUrlDialog,
        title = stringResource(R.string.user_api_import_url),
        placeholder = stringResource(R.string.user_api_url_hint),
        onDismiss = { showUrlDialog = false; onClearUrlImportState() },
        onConfirm = onImportFromUrl,
        busy = uiState.urlImportState == UserApiUrlImportState.Loading,
        feedback = (uiState.urlImportState as? UserApiUrlImportState.Failed)?.message,
        validInput = ::isValidUserApiImportUrl,
    )

    WearDialog(target = pendingDelete, onDismissRequest = { pendingDelete = null }) { target ->
        WearConfirmDialogContent(
            title = stringResource(R.string.user_api_title),
            body = stringResource(R.string.user_api_delete_confirm, target.name),
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                onDeleteSource(target.id)
            },
        )
    }

    WearDialog(target = uiState.updateAlert, onDismissRequest = {
        if (uiState.updateAlert?.isUpdating != true) onDismissUpdateAlert()
    }) { alert ->
        AlertDialogContent(
            title = {
                Text(
                    stringResource(R.string.user_api_update_title, alert.name),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(alert.log, textAlign = TextAlign.Center)
                    if (alert.isUpdating) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(stringResource(R.string.user_api_updating_original), textAlign = TextAlign.Center)
                    }
                    alert.updateAttemptMessage?.let { Text(it, textAlign = TextAlign.Center) }
                    if (!alert.isError && alert.canUpdateFromOriginalUrl) {
                        FilledTonalButton(
                            onClick = { onTryOriginalLinkUpdate(alert) },
                            enabled = !alert.isUpdating,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.user_api_update_original)) },
                        )
                    }
                }
            },
            edgeButton = {
                WearEdgeButton(onClick = onDismissUpdateAlert, enabled = !alert.isUpdating) {
                    Text(stringResource(R.string.action_done), maxLines = 1)
                }
            },
        )
    }
}

@Composable
internal fun SourceSwitchScreen(
    originSong: MusicInfo,
    alternatives: List<MusicInfo>,
    isLoading: Boolean,
    onSelectAlternative: (MusicInfo) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-source-switch"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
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
                ) { Text(stringResource(R.string.source_switch_title)) }
            }
            item {
                Text(
                    text = "${originSong.name} · ${wearSourceName(originSong.source)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).scrollLongTitle(),
                )
            }
            when {
                isLoading -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Text(
                                stringResource(R.string.source_switch_searching),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                alternatives.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryDim,
                            )
                            Text(
                                stringResource(R.string.source_switch_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                else -> {
                    items(alternatives, key = { "${it.source}_${it.id}" }) { alt ->
                        val sourceTag = wearSourceName(alt.source)
                        val trackWithSource = alt.toWearTrack().copy(
                            artist = listOf(sourceTag, alt.singer).filter { it.isNotBlank() }.joinToString(" · "),
                        )
                        WearTrackRow(
                            track = trackWithSource,
                            onClick = { onSelectAlternative(alt) },
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                        )
                    }
                }
            }
        }
    }
}
