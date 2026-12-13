package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.playdetail.components.pageSurfaceColor

@Composable
internal fun AppBarBackButton(onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.padding(start = 12.dp, end = 8.dp),
        shape = CircleShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colors.surfaceContainer,
            contentColor = colors.onSurfaceVariant,
        ),
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = t("back"))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun appBarSurfaceColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = pageSurfaceColor(),
    scrolledContainerColor = MaterialTheme.colorScheme.surface,
)
