package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import cn.guoyujie666.music.compose.core.model.KnownSources

internal val LocalShowRealSourceNames = compositionLocalOf { false }

@Composable
internal fun wearSourceName(source: String): String {
    val real = LocalShowRealSourceNames.current
    val label = when (source.lowercase()) {
        KnownSources.ALL -> R.string.source_all
        KnownSources.LOCAL -> R.string.source_local
        KnownSources.KW -> if (real) R.string.source_real_kw else R.string.source_kw
        KnownSources.KG -> if (real) R.string.source_real_kg else R.string.source_kg
        KnownSources.TX -> if (real) R.string.source_real_tx else R.string.source_tx
        KnownSources.WY -> if (real) R.string.source_real_wy else R.string.source_wy
        KnownSources.MG -> if (real) R.string.source_real_mg else R.string.source_mg
        KnownSources.SD -> if (real) R.string.source_real_sd else R.string.source_sd
        else -> R.string.source_other
    }
    return stringResource(label)
}
