package cn.guoyujie666.music.compose.core.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The UI waits for URL resolution and actual decoder/network buffering, not speculative prefetch. */
internal fun observePlaybackLoading(
    scope: CoroutineScope,
    wantsPlayback: StateFlow<Boolean>,
    preparing: StateFlow<Boolean>,
    buffering: StateFlow<Boolean>,
): StateFlow<Boolean> = combine(wantsPlayback, preparing, buffering) { playing, waiting, stalled ->
    playing && (waiting || stalled)
}.stateIn(scope, SharingStarted.Eagerly, wantsPlayback.value && (preparing.value || buffering.value))
