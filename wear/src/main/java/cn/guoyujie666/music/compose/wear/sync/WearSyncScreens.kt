package cn.guoyujie666.music.compose.wear.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Wifi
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
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearEdgeButton
import cn.guoyujie666.music.compose.wear.download.formatStorageBytes
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.library.WearTextInputDialog
import cn.guoyujie666.music.compose.wearsync.DiscoveredLanPeer
import cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy
import cn.guoyujie666.music.compose.wearsync.WearTransportKind

private fun channelLabelRes(kind: WearTransportKind): Int = when (kind) {
    WearTransportKind.Auto -> R.string.sync_channel_auto
    WearTransportKind.DataLayer -> R.string.sync_channel_datalayer
    WearTransportKind.Lan -> R.string.sync_channel_lan
    WearTransportKind.BluetoothRfcomm -> R.string.sync_channel_auto
}

@Composable
internal fun WearSyncHomeScreen(
    uiState: WearSyncUiState,
    onSelectTarget: (PlaybackTarget) -> Unit,
    onCycleChannel: () -> Unit,
    onToggleStrategy: () -> Unit,
    onOpenLanPairing: () -> Unit,
    onPullSync: () -> Unit,
    onPushSync: () -> Unit,
    onOpenOfflinePull: () -> Unit,
    onConnectNow: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    val statusText = if (uiState.isConnected) {
        val channelText = uiState.activeChannel?.let { stringResource(channelLabelRes(it)) }.orEmpty()
        stringResource(R.string.sync_status_connected, listOfNotNull(uiState.connectedDeviceName, channelText.takeIf(String::isNotBlank)).joinToString(" · "))
    } else {
        stringResource(R.string.sync_status_disconnected)
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-sync-home"),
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
                ) { Text(stringResource(R.string.sync_title)) }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    uiState.statusMessage?.takeIf(String::isNotBlank)?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (uiState.isSyncing || uiState.transferProgress != null) {
                        val p = uiState.transferProgress
                        if (p != null) {
                            LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.mode_switch_title)) }
            }
            item {
                RadioButton(
                    selected = uiState.target == PlaybackTarget.Watch,
                    onSelect = { onSelectTarget(PlaybackTarget.Watch) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Watch, contentDescription = null) },
                    label = { Text(stringResource(R.string.mode_watch_local), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                RadioButton(
                    selected = uiState.target == PlaybackTarget.Phone,
                    onSelect = { onSelectTarget(PlaybackTarget.Phone) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                    label = { Text(stringResource(R.string.mode_phone_remote), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenLanPairing,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_channel_lan), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = uiState.lanHost.takeIf(String::isNotBlank)?.let { host ->
                        { Text("$host:${uiState.lanPort}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onCycleChannel,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_channel_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(channelLabelRes(uiState.preferredChannel)), maxLines = 1) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onConnectNow,
                    enabled = !uiState.isSyncing,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_lan_pair_btn), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onPullSync,
                    enabled = !uiState.isSyncing,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_pull_data), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onPushSync,
                    enabled = !uiState.isSyncing,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_push_data), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenOfflinePull,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_pull_offline), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onToggleStrategy,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.sync_strategy_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            stringResource(
                                if (uiState.syncStrategy == SyncMergeStrategy.Overwrite) {
                                    R.string.sync_strategy_overwrite
                                } else {
                                    R.string.sync_strategy_merge
                                },
                            ),
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun WearLanPairingScreen(
    uiState: WearSyncUiState,
    onStartScan: () -> Unit,
    onSelectPeer: (DiscoveredLanPeer) -> Unit,
    onUpdateHostPort: (String, Int) -> Unit,
    onUpdatePairingCode: (String) -> Unit,
    onVerifyConnection: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showHostDialog by remember { mutableStateOf(false) }
    var showCodeDialog by remember { mutableStateOf(false) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-lan-pairing"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            WearEdgeButton(
                onClick = onVerifyConnection,
                buttonSize = EdgeButtonSize.Small,
                enabled = uiState.lanHost.isNotBlank() && uiState.pairingCode.length == 6 && !uiState.isSyncing,
            ) {
                Text(stringResource(R.string.sync_lan_pair_btn), maxLines = 1)
            }
        },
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
                ) { Text(stringResource(R.string.sync_channel_lan)) }
            }
            item {
                FilledTonalButton(
                    onClick = onStartScan,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Radar, contentDescription = null) },
                    label = {
                        Text(
                            stringResource(if (uiState.isScanningLan) R.string.sync_lan_scanning else R.string.sync_lan_discover),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            if (uiState.discoveredPeers.isNotEmpty()) {
                items(uiState.discoveredPeers, key = { "${it.host}:${it.port}" }) { peer ->
                    FilledTonalButton(
                        onClick = { onSelectPeer(peer) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = if (uiState.lanHost == peer.host && uiState.lanPort == peer.port) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary,
                                iconColor = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        icon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                        label = { Text(peer.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = { Text("${peer.host}:${peer.port}", maxLines = 1) },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = { showHostDialog = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_lan_manual), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = uiState.lanHost.takeIf(String::isNotBlank)?.let { host ->
                        { Text("$host:${uiState.lanPort}", maxLines = 1) }
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = { showCodeDialog = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    label = { Text(stringResource(R.string.sync_lan_code), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = uiState.pairingCode.takeIf(String::isNotBlank)?.let { code ->
                        { Text(code, maxLines = 1) }
                    },
                )
            }
        }
    }

    WearTextInputDialog(
        visible = showHostDialog,
        title = stringResource(R.string.sync_lan_manual),
        initialText = if (uiState.lanHost.isNotBlank()) "${uiState.lanHost}:${uiState.lanPort}" else "",
        placeholder = stringResource(R.string.sync_lan_host_hint),
        onDismiss = { showHostDialog = false },
        onConfirm = { raw ->
            showHostDialog = false
            parseHostPort(raw)?.let { (host, port) -> onUpdateHostPort(host, port) }
        },
    )

    WearTextInputDialog(
        visible = showCodeDialog,
        title = stringResource(R.string.sync_lan_code),
        initialText = uiState.pairingCode,
        placeholder = stringResource(R.string.sync_lan_code_hint),
        onDismiss = { showCodeDialog = false },
        onConfirm = { raw ->
            showCodeDialog = false
            onUpdatePairingCode(raw)
        },
    )
}

@Composable
internal fun WearOfflinePullScreen(
    uiState: WearSyncUiState,
    onRefresh: () -> Unit,
    onPullTrack: (OfflineTrackDescriptor) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-offline-pull"),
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
                ) { Text(stringResource(R.string.sync_pull_offline)) }
            }
            if (uiState.transferProgress != null) {
                item {
                    LinearProgressIndicator(
                        progress = { uiState.transferProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
            }
            when {
                uiState.isLoadingOfflineCatalog -> {
                    item { CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp)) }
                }
                uiState.phoneOfflineCatalog.isEmpty() -> {
                    item {
                        Text(
                            text = stringResource(R.string.sync_offline_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                        )
                    }
                    item {
                        FilledTonalButton(
                            onClick = onRefresh,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                            label = { Text(stringResource(R.string.retry), maxLines = 1) },
                        )
                    }
                }
                else -> {
                    items(uiState.phoneOfflineCatalog, key = { it.id }) { item ->
                        FilledTonalButton(
                            onClick = { onPullTrack(item) },
                            enabled = !uiState.isSyncing,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            label = { Text(item.title, modifier = Modifier.scrollLongTitle(), maxLines = 1) },
                            secondaryLabel = {
                                Text(
                                    listOf(item.artist, formatStorageBytes(item.sizeBytes))
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
