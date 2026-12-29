package cn.guoyujie666.music.compose.core.music

import cn.guoyujie666.music.compose.core.model.DownloadListItem
import cn.guoyujie666.music.compose.core.model.DownloadProgressInfo
import cn.guoyujie666.music.compose.core.model.DownloadTaskStatuses
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Download manager for offline music playback.
 *
 * Ported from src/core/music/download/.
 * Manages a queue of download tasks with progress tracking.
 */
data class DownloadTask(
    val id: String,
    val musicInfo: MusicInfo,
    val quality: Quality,
    val fileName: String,
    val filePath: String
)

@Singleton
class DownloadManager @Inject constructor() {

    private val _downloads = MutableStateFlow<List<DownloadListItem>>(emptyList())
    val downloads: StateFlow<List<DownloadListItem>> = _downloads.asStateFlow()

    private val activeTasks = ConcurrentHashMap<String, DownloadTask>()
    private val progressMap = ConcurrentHashMap<String, DownloadProgressInfo>()
    private val idSeq = AtomicLong(0L)

    fun addToQueue(musicInfo: MusicInfo, quality: Quality, fileName: String, filePath: String): String {
        val id = "dl_${System.currentTimeMillis()}_${idSeq.incrementAndGet()}_${musicInfo.id}"
        val task = DownloadTask(id, musicInfo, quality, fileName, filePath)
        activeTasks[id] = task

        val item = DownloadListItem(
            id = id,
            status = DownloadTaskStatuses.WAITING,
            metadata = cn.guoyujie666.music.compose.core.model.DownloadMetadata(
                musicInfo = musicInfo,
                quality = quality,
                fileName = fileName,
                filePath = filePath
            )
        )
        _downloads.update { it + item }
        return id
    }

    fun startDownload(id: String) {
        updateStatus(id, DownloadTaskStatuses.RUN)
    }

    fun pauseDownload(id: String) {
        updateStatus(id, DownloadTaskStatuses.PAUSE)
    }

    fun resumeDownload(id: String) {
        startDownload(id)
    }

    fun cancelDownload(id: String) {
        activeTasks.remove(id)
        progressMap.remove(id)
        _downloads.update { list -> list.filterNot { it.id == id } }
    }

    fun clearCompleted() {
        val removedIds = mutableListOf<String>()
        _downloads.update { list ->
            list.filter { item ->
                val done = item.status == DownloadTaskStatuses.COMPLETED
                if (done) removedIds.add(item.id)
                !done
            }
        }
        removedIds.forEach { id ->
            activeTasks.remove(id)
            progressMap.remove(id)
        }
    }

    private fun updateStatus(id: String, status: String) {
        _downloads.update { list ->
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@update list
            val updated = list.toMutableList()
            updated[idx] = updated[idx].copy(status = status)
            updated
        }
    }

    fun updateProgress(id: String, progress: DownloadProgressInfo) {
        progressMap[id] = progress
        _downloads.update { list ->
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@update list
            val updated = list.toMutableList()
            updated[idx] = updated[idx].copy(
                progress = progress.progress,
                downloaded = progress.downloaded,
                total = progress.total,
                speed = progress.speed
            )
            updated
        }
    }
}
