package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight

@Composable
internal fun LocalLibraryScreen(
    library: WearLocalLibraryState,
    canPlay: Boolean,
    onRequestAccess: () -> Unit,
    onRefresh: () -> Unit,
    onPlayTrack: (Int) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    ScreenScaffold(
        modifier = Modifier.testTag("wear-local-library"),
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
                ) { Text(stringResource(R.string.local_music)) }
            }
            val tracks = (library as? WearLocalLibraryState.Loaded)?.tracks.orEmpty()
            if (tracks.isNotEmpty()) {
                if (!canPlay) item { LibraryMessage(R.string.player_not_ready) }
                itemsIndexed(tracks, key = { _, entry -> entry.uri.toString() }) { index, entry ->
                    FilledTonalButton(
                        onClick = { onPlayTrack(index) },
                        enabled = canPlay,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(painterResource(R.drawable.ic_play), contentDescription = null) },
                        label = { Text(entry.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = entry.track.artist.takeIf(String::isNotBlank)?.let { artist ->
                            { Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        },
                    )
                }
            } else {
                val message = when (library) {
                    WearLocalLibraryState.PermissionRequired -> R.string.local_music_permission
                    WearLocalLibraryState.Loading -> R.string.local_music_loading
                    WearLocalLibraryState.ReadFailed -> R.string.local_music_unavailable
                    is WearLocalLibraryState.Loaded -> R.string.local_music_empty
                }
                item { LibraryMessage(message) }
                if (library != WearLocalLibraryState.Loading) {
                    val needsPermission = library == WearLocalLibraryState.PermissionRequired
                    item {
                        Button(
                            onClick = if (needsPermission) onRequestAccess else onRefresh,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                        ) { Text(stringResource(if (needsPermission) R.string.allow_audio_access else R.string.refresh_library)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryMessage(text: Int) {
    Text(
        stringResource(text),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
