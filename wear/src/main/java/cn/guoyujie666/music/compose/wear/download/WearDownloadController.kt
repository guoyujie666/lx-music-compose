package cn.guoyujie666.music.compose.wear.download

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cn.guoyujie666.music.compose.core.model.DownloadProgressInfo
import cn.guoyujie666.music.compose.core.model.DownloadTaskStatuses
import cn.guoyujie666.music.compose.core.model.FileExtensions
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.music.DownloadManager
import cn.guoyujie666.music.compose.wear.WearTrack
import cn.guoyujie666.music.compose.wear.filepicker.WearFileRepository
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class WearDownloadPolicy(
    val quality: Quality = KnownQualities._128K,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
)

internal data class WearDownloadTaskItem(
    val id: String,
    val song: MusicInfo,
    val quality: Quality,
    val fileName: String,
    val filePath: String,
    val status: String = DownloadTaskStatuses.WAITING,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
)

internal data class WearDownloadedFile(
    val name: String,
    val title: String,
    val artist: String,
    val filePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
) {
    fun toWearTrack(): WearTrack = WearTrack(
        title = title,
        artist = artist,
        artworkUri = null,
        mediaId = filePath,
    )

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(filePath)
        .setUri(Uri.fromFile(File(filePath)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .build(),
        )
        .build()
}

internal data class WearDownloadUiState(
    val tasks: List<WearDownloadTaskItem> = emptyList(),
    val downloadedFiles: List<WearDownloadedFile> = emptyList(),
    val policy: WearDownloadPolicy = WearDownloadPolicy(),
    val totalDownloadedBytes: Long = 0L,
)

internal fun sanitizeDownloadFileName(title: String, artist: String, ext: String): String {
    val cleanTitle = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Track" }
    val cleanArtist = artist.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    val base = if (cleanArtist.isNotEmpty()) "$cleanTitle - $cleanArtist" else cleanTitle
    val safeExt = ext.trimStart('.').ifBlank { FileExtensions.MP3 }
    return "${base.take(72)}.$safeExt"
}

internal fun qualityExtension(quality: Quality): String = when (quality) {
    KnownQualities.FLAC, KnownQualities.FLAC_24BIT -> FileExtensions.FLAC
    else -> FileExtensions.MP3
}

internal fun parseDownloadedFileName(fileName: String): Pair<String, String> {
    val base = fileName.substringBeforeLast('.')
    val sep = base.indexOf(" - ")
    return if (sep > 0) {
        base.substring(0, sep).trim() to base.substring(sep + 3).trim()
    } else {
        base.trim() to ""
    }
}

internal fun buildDownloadConstraints(policy: WearDownloadPolicy): Constraints =
    Constraints.Builder()
        .setRequiredNetworkType(if (policy.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(policy.chargingOnly)
        .build()

internal enum class WearEnqueueDownloadResult {
    Queued,
    AlreadyDownloaded,
    LocalTrackSkipped,
    NoCustomSource,
}

/**
 * Coordinates offline audio downloads on Wear OS.
 *
 * Strictly adheres to the no-built-in-playable-source rule: online URLs are resolved exclusively
 * via [WearUserApiController] (user-imported custom JS source) and then downloaded to the app's
 * offline Music/Downloads directory with WorkManager constraint support (Wi-Fi / Charging).
 */
@Singleton
internal class WearDownloadController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val coreDownloadManager: DownloadManager,
    private val userApiController: WearUserApiController,
    private val httpClient: HttpClient,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<String, Job>()

    private val downloadsDir: File by lazy {
        File(WearFileRepository(context).ensureAppSubdir("Music"), "Downloads").apply { mkdirs() }
    }

    private val _uiState = MutableStateFlow(
        WearDownloadUiState(
            policy = loadPolicy(),
            downloadedFiles = emptyList(),
        ),
    )
    val uiState: StateFlow<WearDownloadUiState> = _uiState.asStateFlow()

    init {
        refreshDownloadedFiles()
    }

    private fun loadPolicy(): WearDownloadPolicy = WearDownloadPolicy(
        quality = prefs.getString(KEY_QUALITY, KnownQualities._128K) ?: KnownQualities._128K,
        wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
        chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
    )

    fun updatePolicy(transform: (WearDownloadPolicy) -> WearDownloadPolicy) {
        val next = transform(_uiState.value.policy)
        prefs.edit()
            .putString(KEY_QUALITY, next.quality)
            .putBoolean(KEY_WIFI_ONLY, next.wifiOnly)
            .putBoolean(KEY_CHARGING_ONLY, next.chargingOnly)
            .apply()
        _uiState.update { it.copy(policy = next) }
    }

    fun refreshDownloadedFiles() {
        scope.launch {
            val files = scanDownloadedFiles()
            val totalBytes = files.sumOf { it.sizeBytes }
            _uiState.update { it.copy(downloadedFiles = files, totalDownloadedBytes = totalBytes) }
        }
    }

    suspend fun enqueueSong(song: MusicInfo): WearEnqueueDownloadResult {
        if (song.isLocal) return WearEnqueueDownloadResult.LocalTrackSkipped
        if (userApiController.uiState.value.apis.isEmpty()) {
            return WearEnqueueDownloadResult.NoCustomSource
        }

        val policy = _uiState.value.policy
        val ext = qualityExtension(policy.quality)
        val fileName = sanitizeDownloadFileName(song.name, song.singer, ext)
        val targetFile = File(downloadsDir, fileName)
        if (targetFile.exists() && targetFile.length() > 0L) {
            return WearEnqueueDownloadResult.AlreadyDownloaded
        }
        if (_uiState.value.tasks.any { it.filePath == targetFile.absolutePath && it.status != DownloadTaskStatuses.ERROR }) {
            return WearEnqueueDownloadResult.Queued
        }

        val taskId = coreDownloadManager.addToQueue(song, policy.quality, fileName, targetFile.absolutePath)
        val task = WearDownloadTaskItem(
            id = taskId,
            song = song,
            quality = policy.quality,
            fileName = fileName,
            filePath = targetFile.absolutePath,
            status = DownloadTaskStatuses.WAITING,
        )
        _uiState.update { it.copy(tasks = listOf(task) + it.tasks) }

        startTaskExecution(task, policy)
        return WearEnqueueDownloadResult.Queued
    }

    fun enqueuePlaylist(songs: List<MusicInfo>, onNeedCustomSource: () -> Unit = {}) {
        scope.launch {
            for (song in songs) {
                val res = enqueueSong(song)
                if (res == WearEnqueueDownloadResult.NoCustomSource) {
                    onNeedCustomSource()
                    break
                }
            }
        }
    }

    fun cancelTask(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(taskId)) }
        coreDownloadManager.cancelDownload(taskId)
        _uiState.update { it.copy(tasks = it.tasks.filterNot { item -> item.id == taskId }) }
    }

    fun clearCompleted() {
        coreDownloadManager.clearCompleted()
        _uiState.update { state ->
            state.copy(
                tasks = state.tasks.filterNot {
                    it.status == DownloadTaskStatuses.COMPLETED || it.status == DownloadTaskStatuses.ERROR
                },
            )
        }
    }

    fun deleteDownloadedFile(filePath: String) {
        scope.launch {
            runCatching { File(filePath).delete() }
            refreshDownloadedFiles()
        }
    }

    private fun startTaskExecution(task: WearDownloadTaskItem, policy: WearDownloadPolicy) {
        val job = scope.launch {
            updateTask(task.id) { it.copy(status = DownloadTaskStatuses.RUN, errorMessage = null) }
            coreDownloadManager.startDownload(task.id)

            when (val resolved = userApiController.resolvePlayableItem(task.song, policy.quality)) {
                WearResolveUrlResult.NoCustomSource -> {
                    updateTask(task.id) {
                        it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = "Custom source required")
                    }
                }
                is WearResolveUrlResult.Failed -> {
                    updateTask(task.id) {
                        it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = resolved.reason)
                    }
                }
                is WearResolveUrlResult.Resolved -> {
                    val url = resolved.mediaItem.localConfiguration?.uri?.toString().orEmpty()
                    if (url.isBlank()) {
                        updateTask(task.id) {
                            it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = "Empty download URL")
                        }
                        return@launch
                    }
                    // Register background WorkManager request with Wi-Fi / Charging constraints
                    // so Wear OS can reschedule if the process is backgrounded.
                    scheduleWorkManagerFallback(task, url, policy)
                    val ok = streamToFile(task.id, url, File(task.filePath))
                    if (ok) {
                        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(task.id)) }
                        updateTask(task.id) {
                            it.copy(status = DownloadTaskStatuses.COMPLETED, progress = 1f)
                        }
                        refreshDownloadedFiles()
                    }
                }
            }
        }
        activeJobs[task.id] = job
    }

    private fun scheduleWorkManagerFallback(task: WearDownloadTaskItem, url: String, policy: WearDownloadPolicy) {
        runCatching {
            val data = Data.Builder()
                .putString(WearDownloadWorker.KEY_URL, url)
                .putString(WearDownloadWorker.KEY_DEST_PATH, task.filePath)
                .build()
            val request = OneTimeWorkRequestBuilder<WearDownloadWorker>()
                .setConstraints(buildDownloadConstraints(policy))
                .setInputData(data)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName(task.id), ExistingWorkPolicy.KEEP, request)
        }.onFailure {
            // Robolectric / test environments without WorkManager initialized can safely continue in-process.
            Log.d(TAG, "WorkManager schedule skipped: ${it.message}")
        }
    }

    private suspend fun streamToFile(taskId: String, url: String, destination: File): Boolean =
        withContext(Dispatchers.IO) {
            val tmpFile = File(destination.parentFile, "${destination.name}.part")
            try {
                destination.parentFile?.mkdirs()
                httpClient.prepareGet(url).execute { response ->
                    val total = response.contentLength() ?: -1L
                    val channel = response.bodyAsChannel()
                    var downloaded = 0L
                    var lastEmit = 0L
                    val buffer = ByteArray(16 * 1024)
                    FileOutputStream(tmpFile).use { out ->
                        while (!channel.isClosedForRead) {
                            val read = channel.readAvailable(buffer, 0, buffer.size)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 200L) {
                                lastEmit = now
                                val progress = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                                coreDownloadManager.updateProgress(
                                    taskId,
                                    DownloadProgressInfo(progress = progress, downloaded = downloaded, total = total.coerceAtLeast(0L)),
                                )
                                updateTask(taskId) {
                                    it.copy(progress = progress, downloadedBytes = downloaded, totalBytes = total.coerceAtLeast(0L))
                                }
                            }
                        }
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 0L) {
                    if (destination.exists()) destination.delete()
                    tmpFile.renameTo(destination)
                    true
                } else {
                    tmpFile.delete()
                    updateTask(taskId) { it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = "Empty file") }
                    false
                }
            } catch (ce: CancellationException) {
                tmpFile.delete()
                throw ce
            } catch (e: Exception) {
                tmpFile.delete()
                Log.w(TAG, "Download failed for $taskId", e)
                updateTask(taskId) { it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = e.message?.take(60)) }
                false
            }
        }

    private fun scanDownloadedFiles(): List<WearDownloadedFile> {
        if (!downloadsDir.exists()) return emptyList()
        return downloadsDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && !it.name.endsWith(".part") && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val (title, artist) = parseDownloadedFileName(file.name)
                WearDownloadedFile(
                    name = file.name,
                    title = title,
                    artist = artist,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                )
            }
            ?.toList()
            ?: emptyList()
    }

    private fun updateTask(id: String, transform: (WearDownloadTaskItem) -> WearDownloadTaskItem) {
        _uiState.update { state ->
            state.copy(tasks = state.tasks.map { if (it.id == id) transform(it) else it })
        }
    }

    private fun workName(taskId: String): String = "wear_dl_$taskId"

    companion object {
        private const val TAG = "WearDownload"
        private const val PREFS_NAME = "wear_download_policy"
        private const val KEY_QUALITY = "quality"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHARGING_ONLY = "charging_only"
    }
}

/**
 * WorkManager worker for constrained background audio downloads (Wi-Fi / Charging).
 */
class WearDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL)?.takeIf(String::isNotBlank) ?: return@withContext Result.failure()
        val destPath = inputData.getString(KEY_DEST_PATH)?.takeIf(String::isNotBlank) ?: return@withContext Result.failure()
        val destination = File(destPath)
        if (destination.exists() && destination.length() > 0L) {
            return@withContext Result.success()
        }
        val tmpFile = File(destination.parentFile, "${destination.name}.part")
        try {
            destination.parentFile?.mkdirs()
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }
            if (tmpFile.exists() && tmpFile.length() > 0L) {
                if (destination.exists()) destination.delete()
                tmpFile.renameTo(destination)
                Result.success()
            } else {
                tmpFile.delete()
                Result.retry()
            }
        } catch (_: Exception) {
            tmpFile.delete()
            Result.retry()
        }
    }

    companion object {
        const val KEY_URL = "download_url"
        const val KEY_DEST_PATH = "dest_path"
    }
}
