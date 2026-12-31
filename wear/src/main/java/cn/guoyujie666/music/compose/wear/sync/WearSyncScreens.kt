package cn.guoyujie666.music.compose.wear.sync

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import cn.guoyujie666.music.compose.wearsync.needsLanDeviceNamePermission
import cn.guoyujie666.music.compose.wearsync.markFirstLanDeviceNamePermissionRequest
import cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy

@Composable
internal fun WearSyncHomeScreen(
    uiState: WearSyncUiState,
    onSelectTarget: (PlaybackTarget) -> Unit,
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
        val channelText = stringResource(R.string.sync_channel_lan)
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
                    secondaryLabel = uiState.lanHost.takeIf { it.isNotBlank() && it != "127.0.0.1" }?.let { host ->
                        { Text("$host:${uiState.lanPort}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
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
    onVerifyConnection: () -> Unit,
    onStopScan: () -> Unit = {},
    onDisconnect: () -> Unit = {},
    onConfirmPairing: (Boolean) -> Unit = {},
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showHostDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var needsNamePermission by remember { mutableStateOf(needsLanDeviceNamePermission(context)) }
    val namePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        needsNamePermission = needsLanDeviceNamePermission(context)
    }
    LifecycleResumeEffect(Unit) {
        needsNamePermission = needsLanDeviceNamePermission(context)
        onStartScan()
        onPauseOrDispose { onStopScan() }
    }
    LaunchedEffect(uiState.pairingInProgress, needsNamePermission) {
        if (!uiState.pairingInProgress && needsNamePermission &&
            markFirstLanDeviceNamePermissionRequest(context)) {
            namePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-lan-pairing"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            WearEdgeButton(
                onClick = if (uiState.isConnected) onDisconnect else onVerifyConnection,
                buttonSize = EdgeButtonSize.Small,
                enabled = uiState.lanHost.isNotBlank() && uiState.pairingCode.isNotBlank() && !uiState.isSyncing && !uiState.pairingInProgress,
            ) {
                Text(stringResource(if (uiState.isConnected) R.string.sync_lan_disconnect else R.string.sync_lan_pair_btn), maxLines = 1)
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
            if (needsNamePermission && !uiState.pairingInProgress) {
                item {
                    FilledTonalButton(
                        onClick = { namePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(R.string.sync_lan_device_name_permission)) },
                        secondaryLabel = { Text(stringResource(R.string.sync_lan_device_name_permission_hint)) },
                    )
                }
            }
            if (uiState.isConnected) {
                item {
                    Text(
                        stringResource(R.string.sync_status_connected, uiState.connectedDeviceName.orEmpty()),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    )
                }
            } else {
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
                                stringResource(when {
                                    !uiState.isScanningLan -> R.string.sync_lan_discover
                                    uiState.discoveryAddress.isBlank() -> R.string.sync_lan_wait_wifi
                                    else -> R.string.sync_lan_scanning
                                }),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = uiState.discoveryAddress.takeIf(String::isNotBlank)?.let { address ->
                            { Text(address, maxLines = 1) }
                        },
                    )
                }
                if (uiState.discoveredPeers.isNotEmpty()) {
                    items(uiState.discoveredPeers, key = { "${it.host}:${it.port}" }) { peer ->
                        FilledTonalButton(
                            onClick = { onSelectPeer(peer) },
                            enabled = !uiState.pairingInProgress,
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
                            label = { Text(peer.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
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
                        secondaryLabel = uiState.lanHost.takeIf { it.isNotBlank() && it != "127.0.0.1" }?.let { host ->
                            { Text("$host:${uiState.lanPort}", maxLines = 1) }
                        },
                    )
                }
            }
            if (!uiState.isConnected) item {
                Text(
                    uiState.statusMessage ?: stringResource(if (uiState.pairingInProgress) R.string.sync_pair_waiting else R.string.sync_pair_hint),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(6.dp),
                )
            }
        }
    }

    WearTextInputDialog(
        visible = showHostDialog && !uiState.isConnected,
        title = stringResource(R.string.sync_lan_manual),
        initialText = if (uiState.lanHost.isNotBlank() && uiState.lanHost != "127.0.0.1") "${uiState.lanHost}:${uiState.lanPort}" else "",
        placeholder = stringResource(R.string.sync_lan_host_hint),
        onDismiss = { showHostDialog = false },
        onConfirm = { raw ->
            showHostDialog = false
            parseHostPort(raw)?.let { (host, port) -> onSelectPeer(DiscoveredLanPeer(host, host, port)) }
        },
    )

    uiState.pairingPrompt?.let { prompt ->
        WearConfirmDialog(
            visible = true,
            title = prompt.name,
            body = stringResource(R.string.sync_pair_compare, prompt.code) +
                if (prompt.confirmed) "\n" + stringResource(R.string.sync_pair_waiting) else "",
            onDismiss = { onConfirmPairing(false) },
            onConfirm = { onConfirmPairing(true) },
        )
    }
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
