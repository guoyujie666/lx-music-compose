@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.common.appBarSurfaceColors
import cn.guoyujie666.music.compose.ui.common.withoutBottom
import cn.guoyujie666.music.compose.ui.playdetail.components.pageSurfaceColor
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding

private val SettingsMaxWidth = 720.dp

@Composable
internal fun SettingsPage(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val gutters = when {
            maxWidth >= 840.dp -> 32.dp
            maxWidth >= 600.dp -> 24.dp
            else -> 16.dp
        }
        val sideInset = (maxWidth - SettingsMaxWidth).coerceAtLeast(0.dp) / 2
        val barInsets = TopAppBarDefaults.windowInsets
        val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = pageSurfaceColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            contentWindowInsets = contentWindowInsets,
            topBar = {
                val insets = barInsets.add(WindowInsets(left = sideInset, right = sideInset))
                val heading: @Composable () -> Unit = { Text(title, modifier = Modifier.semantics { heading() }) }
                val navigation: @Composable () -> Unit = { if (onBack != null) AppBarBackButton(onBack) }
                MediumFlexibleTopAppBar(
                    title = heading,
                    navigationIcon = navigation,
                    windowInsets = insets,
                    colors = appBarSurfaceColors(),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            Box(
                Modifier.fillMaxSize()
                    .padding(padding.withoutBottom())
                    .consumeWindowInsets(padding)
                    .then(if (onBack == null) Modifier else Modifier.imePadding())
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier.align(Alignment.TopCenter)
                        .widthIn(max = SettingsMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = gutters)
                        .padding(bottom = padding.calculateBottomPadding() + 32.dp + LocalMiniPlayerBottomPadding.current),
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun SettingsMessageDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        icon = icon,
    )
}
