package cn.guoyujie666.music.compose.ui.diagnostics

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.R
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashPage
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme

internal fun CrashActivity.showPhoneCrashPage() {
    enableEdgeToEdge()
    setContent {
        val state by page.collectAsState()
        LxMusicTheme(darkTheme = isSystemInDarkTheme()) {
            PhoneCrashPage(state, ::copyReport, ::selectReport, ::clearReports, ::finishAndRemoveTask)
        }
    }
}

private val pageWidth = Modifier.widthIn(max = 680.dp).fillMaxWidth()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PhoneCrashPage(
    page: CrashPage,
    copy: () -> Unit,
    select: (Int) -> Unit,
    clear: () -> Unit,
    close: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val details = page.details
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (confirm && details != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text(stringResource(R.string.crash_clear)) },
            text = { Text(stringResource(R.string.crash_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; clear() }) {
                    Text(stringResource(R.string.crash_clear), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        stringResource(if (page.justCrashed) R.string.crash_stopped else R.string.crash_title),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(onClick = close, modifier = Modifier.padding(start = 8.dp)) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.crash_close))
                    }
                },
                actions = {
                    if (details != null) {
                        IconButton(onClick = { confirm = true }, modifier = Modifier.padding(end = 8.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.crash_clear))
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            if (details != null) {
                Surface(color = colors.surfaceContainerLow) {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                        Column(pageWidth.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            Button(
                                onClick = copy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(stringResource(R.string.crash_copy), style = type.titleMedium)
                            }
                            Text(
                                stringResource(R.string.crash_privacy),
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                textAlign = TextAlign.Center,
                                style = type.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
            if (details == null) {
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(shape = MaterialShapes.Cookie9Sided.toShape(), color = colors.secondaryContainer) {
                        Icon(Icons.Rounded.Check, null, Modifier.padding(24.dp).size(40.dp))
                    }
                    Text(stringResource(R.string.crash_empty), style = type.titleLarge, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.crash_empty_hint), color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                return@Box
            }
            key(page.index) {
                LazyColumn(
                    modifier = pageWidth.fillMaxHeight(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
                ) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = lerp(colors.surfaceContainerLow, colors.errorContainer, 0.26f),
                            contentColor = colors.onSurface,
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = MaterialShapes.Cookie9Sided.toShape(), color = colors.error) {
                                        Icon(Icons.Rounded.BugReport, null, Modifier.padding(10.dp).size(24.dp))
                                    }
                                    Text(details.time, Modifier.weight(1f).padding(start = 12.dp), style = type.labelLarge)
                                    if (page.count > 1) {
                                        IconButton(onClick = { select(page.index - 1) }, enabled = page.index > 0) {
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.crash_newer))
                                        }
                                        Text(stringResource(R.string.crash_position, page.index + 1, page.count), style = type.labelLarge)
                                        IconButton(onClick = { select(page.index + 1) }, enabled = page.index < page.count - 1) {
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.crash_older))
                                        }
                                    }
                                }
                                Text(details.exception, style = type.titleLarge, fontWeight = FontWeight.SemiBold, color = colors.error)
                                if (details.message.isNotBlank()) {
                                    Text(details.message, style = type.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (details.fields.isNotEmpty()) item { SectionTitle(R.string.crash_environment) }
                    itemsIndexed(details.fields) { index, (label, value) ->
                        if (index > 0) Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
                        Surface(
                            shape = ListItemDefaults.segmentedShapes(index, details.fields.size).shape,
                            color = colors.surfaceContainer,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                val icon = when (label) {
                                    R.string.crash_app -> Icons.Rounded.MusicNote
                                    R.string.crash_device -> Icons.Rounded.Smartphone
                                    R.string.crash_system -> Icons.Rounded.Android
                                    R.string.crash_abi -> Icons.Rounded.Memory
                                    else -> Icons.Rounded.AccountTree
                                }
                                Icon(icon, null, tint = colors.primary)
                                Column {
                                    Text(stringResource(label), style = type.labelMedium, color = colors.onSurfaceVariant)
                                    SelectionContainer { Text(value, style = type.bodyMedium) }
                                }
                            }
                        }
                    }
                    item { SectionTitle(R.string.crash_trace) }
                    itemsIndexed(details.stack) { index, line ->
                        val top = if (index == 0) 22.dp else 0.dp
                        val bottom = if (index == details.stack.lastIndex) 22.dp else 0.dp
                        SelectionContainer {
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .background(colors.surfaceContainerHigh, RoundedCornerShape(top, top, bottom, bottom))
                                    .padding(
                                        start = 16.dp, end = 16.dp,
                                        top = if (index == 0) 16.dp else 6.dp,
                                        bottom = if (index == details.stack.lastIndex) 16.dp else 6.dp,
                                    ),
                            ) {
                                Text(
                                    line.text, style = type.bodySmall, fontFamily = FontFamily.Monospace,
                                    color = if (line.highlight) colors.error else colors.onSurface,
                                )
                                line.location?.let {
                                    Text(it, style = type.labelMedium, color = colors.primary, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(label: Int) {
    Text(
        stringResource(label),
        modifier = Modifier.padding(start = 12.dp, top = 24.dp, bottom = 10.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}
