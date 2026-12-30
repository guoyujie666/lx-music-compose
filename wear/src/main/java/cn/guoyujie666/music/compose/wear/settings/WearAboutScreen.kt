package cn.guoyujie666.music.compose.wear.settings

import android.text.format.Formatter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.update.REPOSITORY
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import cn.guoyujie666.music.compose.core.R as CoreR
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialog
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.UpdateChannel
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ListSubHeader
import cn.guoyujie666.music.compose.core.update.UpdateInstaller
import cn.guoyujie666.music.compose.core.update.UpdateState
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.download.WearDownloadProgressIndicator
import cn.guoyujie666.music.compose.wear.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException

@Composable
internal fun WearAboutScreen(
    versionName: String,
    onCheckUpdates: () -> Unit,
    autoCheck: Boolean = true,
    onAutoCheckChange: (Boolean) -> Unit = {},
    channel: UpdateChannel = UpdateChannel.Stable,
    onChannelChange: (UpdateChannel) -> Unit = {},
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var confirmCrash by remember { mutableStateOf(false) }
    WearConfirmDialog(
        visible = confirmCrash,
        title = stringResource(R.string.crash_test),
        body = stringResource(R.string.crash_test_confirm),
        onDismiss = { confirmCrash = false },
        onConfirm = {
            confirmCrash = false
            CrashReports.triggerTestCrash()
        },
    )

    val openLink = rememberLinkOpener()
    ScreenScaffold(
        modifier = Modifier.testTag("wear-settings-about"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.settings_about)) }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val context = LocalContext.current
                    val iconSize = with(LocalDensity.current) { 40.dp.roundToPx() }
                    val icon = remember(context, iconSize) {
                        context.applicationInfo.loadIcon(context.packageManager)
                            .toBitmap(iconSize, iconSize).asImageBitmap()
                    }
                    Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.about_version, versionName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = { openLink(REPOSITORY) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    label = { Text(stringResource(R.string.about_repository)) },
                    secondaryLabel = { Text("GitHub") },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.update_channel)) }
            }
            items(UpdateChannel.entries, key = { "update_channel_$it" }) { option ->
                RadioButton(
                    selected = channel == option,
                    onSelect = { onChannelChange(option) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(if (option == UpdateChannel.Ci) R.string.update_channel_ci else R.string.update_channel_stable)) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onCheckUpdates,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                    label = { Text(stringResource(R.string.about_check_updates)) },
                )
            }
            item {
                SwitchButton(
                    checked = autoCheck,
                    onCheckedChange = onAutoCheckChange,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.about_auto_check)) },
                    secondaryLabel = { Text(stringResource(R.string.about_auto_check_hint)) },
                )
            }
            item {
                val context = LocalContext.current
                FilledTonalButton(
                    onClick = { CrashActivity.open(context) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
                    label = { Text(stringResource(CoreR.string.crash_title)) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = { confirmCrash = true },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.crash_test), color = MaterialTheme.colorScheme.error) },
                )
            }
        }
    }
}

/** The updater owns transfer state; expose just the actions and render state to this screen. */
internal data class WearUpdateDownloadControls(
    val state: UpdateState,
    val download: (Boolean) -> Unit,
    val cancel: () -> Unit,
    val install: () -> Unit,
)

@Composable
private fun updateDownloadControls(release: ReleaseUpdate.Available): WearUpdateDownloadControls {
    val context = LocalContext.current
    val controller = viewModel(key = release.downloadUrl) { UpdateInstaller(context, release) }
    return WearUpdateDownloadControls(
        state = controller.state.collectAsStateWithLifecycle().value,
        download = controller::download,
        cancel = controller::cancel,
        install = { controller.install(context) },
    )
}

@Composable
internal fun WearUpdateScreen(
    initial: ReleaseUpdate.Available? = null,
    onDismiss: (() -> Unit)? = null,
    downloadControls: @Composable (ReleaseUpdate.Available) -> WearUpdateDownloadControls = { updateDownloadControls(it) },
    channel: UpdateChannel = initial?.channel ?: UpdateChannel.Stable,
    checkUpdates: suspend (Boolean) -> ReleaseUpdate,
) {
    var result by remember(initial) { mutableStateOf<ReleaseUpdate>(initial ?: ReleaseUpdate.Checking) }
    var useProxy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val update = result
    val installer = (update as? ReleaseUpdate.Available)?.let { downloadControls(it) }
    val download = installer?.state ?: UpdateState.Idle
    var qrLink by remember { mutableStateOf<String?>(null) }
    WearDialog(target = qrLink, onDismissRequest = { qrLink = null }) { url ->
        LinkQrCode(url)
    }
    val round = LocalConfiguration.current.isScreenRound
    val state = rememberTransformingLazyColumnState()
    LaunchedEffect(result, useProxy) {
        if (result == ReleaseUpdate.Checking) {
            result = try {
                checkUpdates(useProxy)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ReleaseUpdate.Failed
            }
        }
    }
    ScreenScaffold(
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(Modifier.minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)) {
                    Text(stringResource(R.string.about_check_updates), textAlign = TextAlign.Center)
                }
            }
            when (update) {
                ReleaseUpdate.Checking -> item {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(28.dp))
                }
                is ReleaseUpdate.Available -> {
                    val controller = checkNotNull(installer)
                    item {
                        Text(
                            stringResource(if (update.channel == UpdateChannel.Ci) R.string.update_ci_available else R.string.update_available, update.version),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (download is UpdateState.Downloading) item {
                        val fraction = download.fraction?.coerceIn(0f, 1f)
                        val total = download.total?.takeIf { it > 0L }
                        val message = if (total != null && fraction != null) {
                            stringResource(
                                R.string.update_download_progress_known,
                                if (download.proxy) "GH-Proxy" else "GitHub",
                                Formatter.formatShortFileSize(context, download.bytes.coerceAtLeast(0L)),
                                Formatter.formatShortFileSize(context, total),
                                (fraction * 100f).toInt(),
                            )
                        } else download.message(context)
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = if (round) 16.dp else 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = message,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("wear-update-download-status"),
                            )
                            WearDownloadProgressIndicator(
                                progress = fraction,
                                modifier = Modifier.fillMaxWidth().testTag("wear-update-download-progress"),
                            )
                        }
                    } else if (download != UpdateState.Idle) item {
                        Text(
                            download.message(context),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp),
                        )
                    }
                    when (download) {
                        UpdateState.Idle, UpdateState.Failed, UpdateState.Invalid -> {
                            items(listOf(false, true)) { proxy ->
                                FilledTonalButton(
                                    onClick = { controller.download(proxy) },
                                    modifier = Modifier.fillMaxWidth(),
                                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                    label = { Text(stringResource(if (proxy) CoreR.string.update_via_proxy else CoreR.string.update_direct)) },
                                )
                            }
                        }
                        is UpdateState.Downloading -> item {
                            FilledTonalButton(
                                onClick = controller.cancel,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(CoreR.string.update_cancel_download)) },
                            )
                        }
                        else -> item {
                            FilledTonalButton(
                                onClick = controller.install,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(CoreR.string.update_install)) },
                            )
                        }
                    }
                    if (download == UpdateState.InstallerUnavailable) item {
                        FilledTonalButton(
                            onClick = { qrLink = update.downloadUrl },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(CoreR.string.update_scan_apk)) },
                        )
                    }
                    if (onDismiss != null) item {
                        FilledTonalButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.update_later)) },
                        )
                    }
                    val lines = update.notes.lineSequence().map { it.trim().trimStart('#').trim() }
                        .filter { it.isNotBlank() }.toList()
                    if (lines.isNotEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.update_notes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        items(lines) { line ->
                            Text(
                                line,
                                modifier = Modifier.fillMaxWidth()
                                    .padding(horizontal = if (round) 16.dp else 4.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                else -> {
                    item {
                        val message = when (update) {
                            ReleaseUpdate.Current -> R.string.update_current
                            ReleaseUpdate.NoRelease -> if (channel == UpdateChannel.Ci) R.string.update_no_ci else R.string.update_no_release
                            else -> R.string.update_failed
                        }
                        Text(
                            text = stringResource(message),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 10.dp),
                        )
                    }
                    if (update == ReleaseUpdate.Failed) {
                        items(listOf(false, true)) { proxy ->
                            FilledTonalButton(
                                onClick = {
                                    useProxy = proxy
                                    result = ReleaseUpdate.Checking
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(if (proxy) R.string.update_proxy else R.string.retry)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberLinkOpener(): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    var qrLink by remember { mutableStateOf<String?>(null) }
    fun openLink(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (_: IllegalArgumentException) {
            qrLink = url // Many standalone watches have no browser.
        } catch (_: SecurityException) {
            qrLink = url
        }
    }

    WearDialog(target = qrLink, onDismissRequest = { qrLink = null }) { url ->
        LinkQrCode(url)
    }
    return ::openLink
}

@Composable
private fun LinkQrCode(url: String) {
    val matrix = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight) * 0.60f
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.about_scan_link), style = MaterialTheme.typography.labelSmall)
            // Keep the quiet zone and all four corners inside a round display.
            Canvas(Modifier.size(side)) {
                drawRect(Color.White)
                val cell = (size.minDimension / matrix.width).toInt().toFloat()
                val margin = (size.minDimension - cell * matrix.width) / 2f
                for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                    if (matrix[x, y]) {
                        drawRect(Color.Black, Offset(margin + x * cell, margin + y * cell), Size(cell, cell))
                    }
                }
            }
        }
    }
}
