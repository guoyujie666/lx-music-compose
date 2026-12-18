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
import cn.guoyujie666.music.compose.wear.loadWearArtworkJpeg
import cn.guoyujie666.music.compose.wear.onlineCoverUrl
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

internal data class WearDownloadPolicy(
    val quality: Quality = KnownQualities._128K,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val embedWordLyrics: Boolean = false,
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
    private val activeJobs = ConcurrentHashMap<String, Job>()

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
        embedWordLyrics = prefs.getBoolean(KEY_WORD_LYRICS, false),
        chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
    )

    fun updatePolicy(transform: (WearDownloadPolicy) -> WearDownloadPolicy) {
        val next = transform(_uiState.value.policy)
        prefs.edit()
            .putString(KEY_QUALITY, next.quality)
            .putBoolean(KEY_WIFI_ONLY, next.wifiOnly)
            .putBoolean(KEY_WORD_LYRICS, next.embedWordLyrics)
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
                    scheduleWorkManagerFallback(task, url, policy, resolved.resolvedSong)
                    val ok = streamToFile(task.id, url, File(task.filePath), resolved.resolvedSong, policy.embedWordLyrics)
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
        job.invokeOnCompletion { activeJobs.remove(task.id, job) }
    }

    private fun scheduleWorkManagerFallback(task: WearDownloadTaskItem, url: String, policy: WearDownloadPolicy, song: MusicInfo) {
        runCatching {
            val data = Data.Builder()
                .putString(WearDownloadWorker.KEY_URL, url)
                .putString(WearDownloadWorker.KEY_TASK, task.id)
                .putString(WearDownloadWorker.KEY_SONG, Json.encodeToString(MusicInfo.serializer(), song))
                .putBoolean(WearDownloadWorker.KEY_WORDS, policy.embedWordLyrics)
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

    suspend fun resumeDownload(taskId: String, url: String, file: File, song: MusicInfo?, words: Boolean): Boolean {
        // The worker must not race the foreground writer on the same .part file.
        activeJobs[taskId]?.join()
        if (file.length() > 0) return true
        if (!streamToFile(taskId, url, file, song, words)) return false
        updateTask(taskId) { it.copy(status = DownloadTaskStatuses.COMPLETED, progress = 1f, errorMessage = null) }
        refreshDownloadedFiles()
        return true
    }

    private suspend fun <T> optionalMetadata(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(15_000L) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun streamToFile(
        taskId: String,
        url: String,
        destination: File,
        song: MusicInfo?,
        words: Boolean,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val tmpFile = File(destination.parentFile, "${destination.name}.part")
            try {
                destination.parentFile?.mkdirs()
                httpClient.prepareGet(url).execute { response ->
                    check(response.status.value in 200..299) { "HTTP ${response.status.value}" }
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
                    check(total <= 0 || total == downloaded) { "Incomplete download" }
                }
                if (tmpFile.exists() && tmpFile.length() > 0L) {
                    if (song != null) {
                        val cover = optionalMetadata {
                            val url = onlineCoverUrl(song.meta.picUrl) ?: userApiController.resolveArtwork(song)
                            url?.let { loadWearArtworkJpeg(context, it, 640) }
                        }
                        val lyrics = optionalMetadata { userApiController.resolveDownloadLyrics(song, words) }
                        try {
                            embedWearTags(tmpFile, cover, lyrics)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Keeping original audio after metadata failure: ${e.javaClass.simpleName}")
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    check(tmpFile.renameTo(destination)) { "Failed to save download" }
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
        private const val KEY_WORD_LYRICS = "embed_word_lyrics"
        private const val KEY_CHARGING_ONLY = "charging_only"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface WearDownloadEntryPoint {
    fun downloads(): WearDownloadController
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
        val downloads = EntryPointAccessors.fromApplication(applicationContext, WearDownloadEntryPoint::class.java)
            .downloads()
        val song = inputData.getString(KEY_SONG)?.let { Json.decodeFromString(MusicInfo.serializer(), it) }
        val taskId = inputData.getString(KEY_TASK) ?: id.toString()
        if (downloads.resumeDownload(taskId, url, destination, song, inputData.getBoolean(KEY_WORDS, false))) {
            Result.success()
        } else Result.retry()
    }

    companion object {
        const val KEY_TASK = "task_id"
        const val KEY_SONG = "song"
        const val KEY_WORDS = "embed_words"
        const val KEY_URL = "download_url"
        const val KEY_DEST_PATH = "dest_path"
    }
}
