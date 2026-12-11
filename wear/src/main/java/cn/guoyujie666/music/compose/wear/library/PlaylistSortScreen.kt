package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R

@Composable
internal fun PlaylistSortScreen(
    initialField: WearSortField = WearSortField.Title,
    initialOrder: WearSortOrder = WearSortOrder.Ascending,
    onApplySort: (WearSortField, WearSortOrder) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var selectedField by remember(initialField) { mutableStateOf(initialField) }
    var selectedOrder by remember(initialOrder) { mutableStateOf(initialOrder) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-playlist-sort"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            EdgeButton(
                onClick = { onApplySort(selectedField, selectedOrder) },
                buttonSize = EdgeButtonSize.Medium,
            ) {
                Text(stringResource(R.string.sort_apply), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                ) { Text(stringResource(R.string.playlist_sort_title)) }
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.sort_order_section)) }
            }
            items(WearSortOrder.entries, key = { "order_${it.name}" }) { order ->
                RadioButton(
                    selected = selectedOrder == order,
                    onSelect = { selectedOrder = order },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = {
                        Text(
                            stringResource(sortOrderLabelRes(order)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            if (selectedOrder != WearSortOrder.Shuffle) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.sort_field_section)) }
                }
                items(WearSortField.entries, key = { "field_${it.name}" }) { field ->
                    RadioButton(
                        selected = selectedField == field,
                        onSelect = { selectedField = field },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        label = {
                            Text(
                                stringResource(sortFieldLabelRes(field)),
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

private fun sortFieldLabelRes(field: WearSortField): Int = when (field) {
    WearSortField.Title -> R.string.sort_by_title
    WearSortField.Artist -> R.string.sort_by_artist
    WearSortField.Album -> R.string.sort_by_album
    WearSortField.Duration -> R.string.sort_by_duration
    WearSortField.Source -> R.string.sort_by_source
}

private fun sortOrderLabelRes(order: WearSortOrder): Int = when (order) {
    WearSortOrder.Ascending -> R.string.sort_ascending
    WearSortOrder.Descending -> R.string.sort_descending
    WearSortOrder.Shuffle -> R.string.sort_shuffle
}
