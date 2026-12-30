@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.common.appBarSurfaceColors
import cn.guoyujie666.music.compose.ui.common.withoutBottom
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.playdetail.components.pageSurfaceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun superLyricLibraryNotice(resources: android.content.res.Resources): LibraryNotice {
    fun text(id: Int) = resources.openRawResource(id).bufferedReader().use { it.readText() }
    return LibraryNotice(
        id = "com.github.HChenX:SuperLyricApi",
        name = "SuperLyricApi",
        version = "4.0",
        description = "Copyright (C) 2025–2026 HChenX. Unmodified API library. " +
            "The upstream LICENSE file specifies LGPL-2.1; source headers specify LGPL-3.0-or-later. " +
            "Both notices are preserved here; see upstream source. You may rebuild LX Music Compose using a replaced library.",
        url = "https://github.com/HChenX/SuperLyricApi/tree/eb8d91dbf7dcda6225338dbe9064149315e32e6a",
        licenses = listOf(
            LicenseNotice("LGPL 2.1 (upstream LICENSE)", text(R.raw.superlyric_lgpl_2_1),
                "https://github.com/HChenX/SuperLyricApi/blob/eb8d91dbf7dcda6225338dbe9064149315e32e6a/LICENSE"),
            LicenseNotice("LGPL 3.0 (source headers)", text(R.raw.superlyric_lgpl_3), "https://www.gnu.org/licenses/lgpl-3.0.html"),
            LicenseNotice("GPL 3.0 (referenced by LGPL 3.0)", text(R.raw.superlyric_gpl_3), "https://www.gnu.org/licenses/gpl-3.0.html"),
        ),
    )
}

@Composable
internal fun OpenSourceLibrariesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<LibraryNotice>>?>(null, resources, retry) {
        value = null
        value = try {
            Result.success(withContext(Dispatchers.IO) {
                val generated = resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { parseLibraryNotices(it.readText()) }
                // The published SuperLyricApi POM has no license metadata. Add
                // the upstream source/license notice explicitly, even if a
                // generated entry exists but has no notice.
                val superLyric = superLyricLibraryNotice(resources)
                (generated.filterNot { it.id.equals(superLyric.id, ignoreCase = true) } + superLyric)
                    .sortedBy { it.name.lowercase() }
            })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("Unable to read library notices"))
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val libraries = result?.getOrNull().orEmpty()
    val filtered = remember(libraries, query) { libraries.filter { it.matches(query.trim()) } }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        containerColor = pageSurfaceColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("开源库") },
                subtitle = if (libraries.isEmpty()) null else ({
                    Text(if (query.isBlank()) "共 ${libraries.size} 个依赖" else "${filtered.size} / ${libraries.size} 个依赖")
                }),
                navigationIcon = { AppBarBackButton(onBack) },
                colors = appBarSurfaceColors(),
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding.withoutBottom()).consumeWindowInsets(padding), contentAlignment = Alignment.Center) {
            when {
                result == null -> CircularProgressIndicator(Modifier.offset(y = -padding.calculateBottomPadding() / 2))
                libraries.isEmpty() -> Column(Modifier.offset(y = -padding.calculateBottomPadding() / 2), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("未能加载开源库清单")
                    FilledTonalButton(onClick = { retry++ }) { Text("重试") }
                }
                else -> Column(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        singleLine = true,
                        shape = MaterialTheme.shapes.extraLarge,
                        placeholder = { Text("搜索库名、包名或许可证") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = if (query.isEmpty()) null else ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") }
                        }),
                    )
                    val state = key(query) { rememberLazyListState() }
                    LazyColumn(state = state, contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp + LocalMiniPlayerBottomPadding.current),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (filtered.isEmpty()) item {
                            Text("没有匹配的开源库", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(filtered, key = { it.id }) { library ->
                            Surface(onClick = { selectedId = library.id }, shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Box(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Column(Modifier.padding(end = 32.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(library.name, style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(library.coordinates, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(library.licenseLabel, style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.align(Alignment.CenterEnd))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    selectedId?.let { id -> libraries.firstOrNull { it.id == id } }?.let { library ->
        key(library.id) { LibraryNoticeDialog(library) { selectedId = null } }
    }
}

@Composable
private fun LibraryNoticeDialog(library: LibraryNotice, dismiss: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show()
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(library.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SelectionContainer { Text(library.coordinates, style = MaterialTheme.typography.labelMedium) }
                library.description?.let { Text(it) }
                if (library.licenses.isEmpty()) Text(library.licenseLabel)
                library.licenses.forEach { license ->
                    HorizontalDivider()
                    Text(license.name, style = MaterialTheme.typography.titleSmall)
                    SelectionContainer { Text(license.content ?: "此依赖未附许可证正文", style = MaterialTheme.typography.bodySmall) }
                    license.url?.let { url -> TextButton(onClick = { open(url) }) { Text("查看许可原文") } }
                }
            }
        },
        dismissButton = { library.url?.let { url -> TextButton(onClick = { open(url) }) { Text("项目主页") } } },
        confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } },
    )
}
