package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** UI-only projection of an explicitly selected track, never forged into the service state. */
internal data class WearCoverFlowPending(val track: WearTrack, val loading: Boolean, val error: String? = null, val song: MusicInfo? = null)

internal data class WearCoverFlowSelection(
    val songs: List<MusicInfo>,
    val index: Int,
    val track: WearTrack,
    val recordTrial: Boolean,
    val useTrialQueue: Boolean = false,
) {
    val song: MusicInfo get() = songs[index]

    /** Searches point-play into the trial playlist, not into the entire results list. */
    fun queueSelection(atTop: Boolean, trialQueue: (MusicInfo, Boolean) -> List<MusicInfo>): Pair<List<MusicInfo>, Int> {
        if (!useTrialQueue) return songs to index
        val source = trialQueue(song, atTop)
        return source to if (atTop) 0 else source.lastIndex
    }
}

/** Latest-request-wins coordination; confined to the activity's main scope. */
internal class WearCoverFlowPlayback(
    private val scope: CoroutineScope,
    private val failureText: () -> String,
    private val execute: suspend (WearCoverFlowSelection) -> Boolean,
) {
    private val _pending = MutableStateFlow<WearCoverFlowPending?>(null)
    val pending = _pending.asStateFlow()
    private var selection: WearCoverFlowSelection? = null
    private var worker: Job? = null
    private var generation = 0L

    fun start(songs: List<MusicInfo>, index: Int, track: WearTrack, recordTrial: Boolean) {
        if (index !in songs.indices) return
        val next = WearCoverFlowSelection(songs.toList(), index, track, recordTrial)
        launch(next)
    }

    fun startSearch(songs: List<MusicInfo>, index: Int) {
        val song = songs.getOrNull(index) ?: return
        launch(WearCoverFlowSelection(songs.toList(), index, song.toWearTrack(), recordTrial = true, useTrialQueue = true))
    }

    fun retry() {
        if (_pending.value?.loading != false) return
        selection?.let(::launch)
    }

    fun cancel() {
        generation++
        worker?.cancel()
        worker = null
        selection = null
        _pending.value = null
    }

    private fun launch(request: WearCoverFlowSelection) {
        val token = ++generation
        worker?.cancel()
        selection = request
        _pending.value = WearCoverFlowPending(request.track, loading = true, song = request.song)
        worker = scope.launch {
            val ready = try {
                execute(request)
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                false
            }
            ensureActive()
            if (token != generation) return@launch
            if (ready) {
                _pending.value = null
                selection = null
            } else {
                _pending.value = WearCoverFlowPending(request.track, loading = false, error = failureText(), song = request.song)
            }
        }
    }
}
