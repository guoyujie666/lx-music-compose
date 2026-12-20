package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.player.probePlaybackQualities
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import cn.guoyujie666.music.compose.wear.download.wearDownloadQualityOptions

@Composable
internal fun SongQualityScreen(
    song: MusicInfo,
    current: Quality?,
    probe: suspend (MusicInfo, Quality) -> String?,
    onSelect: (Quality, String?) -> Boolean,
) = key(song.id) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var attempt by remember { mutableIntStateOf(0) }
    val streams = remember(attempt, current) { mutableStateMapOf<Quality, String>() }
    var checking by remember(attempt, current) { mutableStateOf(true) }
    var failed by remember(attempt) { mutableStateOf(false) }

    // The current stream is already known. Probe other tiers serially and discard URLs on exit.
    LaunchedEffect(attempt, current) {
        probePlaybackQualities(current) { probe(song, it) }.collect { (quality, url) ->
            streams[quality] = url
        }
        checking = false
    }

    ScreenScaffold(scrollState = state, scrollIndicator = { CaptureAwareScrollIndicator(state) }) { padding ->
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
                ) { Text(stringResource(R.string.switch_quality)) }
            }
            items(wearDownloadQualityOptions.filter { it == current || it in streams }, key = { it }) { quality ->
                RadioButton(
                    selected = quality == current,
                    onSelect = { failed = !onSelect(quality, streams[quality]) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(qualityLabelRes(quality))) },
                )
            }
            item {
                val message = when {
                    failed -> R.string.quality_switch_failed
                    checking -> R.string.quality_probing
                    streams.isEmpty() -> R.string.quality_no_others
                    else -> R.string.quality_remember
                }
                Text(
                    stringResource(message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                )
            }
            if (!checking && (failed || streams.isEmpty())) {
                item {
                    FilledTonalButton(
                        onClick = { attempt++ },
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = { Text(stringResource(R.string.retry)) },
                    )
                }
            }
        }
    }
}
