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
import cn.guoyujie666.music.compose.core.storage.StandardMusicStorage
import cn.guoyujie666.music.compose.core.storage.StoredAudioEntry
import cn.guoyujie666.music.compose.wear.WearTrack
import cn.guoyujie666.music.compose.wear.loadWearArtworkJpeg
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsController
import cn.guoyujie666.music.compose.wear.onlineCoverUrl
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    /** Canonical media locator: MediaStore `content://` URI on API 29+ or filesystem path. */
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

    fun toMediaItem(): MediaItem {
        val uri = if (filePath.startsWith("content://") || filePath.startsWith("file://")) {
            Uri.parse(filePath)
        } else {
            Uri.fromFile(File(filePath))
        }
        return MediaItem.Builder()
            .setMediaId(filePath)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(uri)
                    .build(),
            )
            .build()
    }
}

internal data class WearDownloadUiState(
    val tasks: List<WearDownloadTaskItem> = emptyList(),
    val downloadedFiles: List<WearDownloadedFile> = emptyList(),
    val policy: WearDownloadPolicy = WearDownloadPolicy(),
    val totalDownloadedBytes: Long = 0L,
)

internal enum class WearStreamOutcome {
    Success,
    RetryableFailure,
    PermanentFailure,
}

private const val MAX_FILE_BASE_LENGTH = 72
private val ILLEGAL_FILE_CHARS = Regex("[\\\\/:*?\"<>|]")

internal fun sanitizeDownloadFileName(title: String, artist: String, ext: String): String {
    val cleanTitle = title.replace(ILLEGAL_FILE_CHARS, "_").trim().ifBlank { "Track" }
    val cleanArtist = artist.replace(ILLEGAL_FILE_CHARS, "_").trim()
    val base = if (cleanArtist.isNotEmpty()) "$cleanTitle - $cleanArtist" else cleanTitle
    val safeExt = ext.trimStart('.').ifBlank { FileExtensions.MP3 }
    val safeBase = if (base.length <= MAX_FILE_BASE_LENGTH) {
        base
    } else {
        // Append deterministic hash when truncating long names to avoid silent filename collisions.
        val hash = Integer.toHexString(base.hashCode()).padStart(8, '0').takeLast(6)
        "${base.take(MAX_FILE_BASE_LENGTH - 7)}_$hash"
    }
    return "$safeBase.$safeExt"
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
 * via [WearUserApiController] (user-imported custom JS source), staged in app cache for tag
 * embedding, and published atomically to the standard public `Music/LX Music/` directory via
 * [StandardMusicStorage] with WorkManager constraint support (Wi-Fi / Charging).
 */
@Singleton
internal class WearDownloadController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val coreDownloadManager: DownloadManager,
    private val userApiController: WearUserApiController,
    private val lyricsController: WearLyricsController,
    private val httpClient: HttpClient,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val downloadSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val musicStorage = StandardMusicStorage(context)

    /** Read-only fallback locations for tracks downloaded by older app versions. */
    private fun legacyDownloadDirs(): List<File> = listOfNotNull(
        context.getExternalFilesDir(null)?.let { File(File(it, "Music"), "Downloads") },
        File(File(context.filesDir, "Music"), "Downloads"),
    ).distinctBy { it.absolutePath }.filter { it.exists() && it.isDirectory }

    private val _uiState = MutableStateFlow(
        WearDownloadUiState(
            policy = loadPolicy(),
            downloadedFiles = emptyList(),
        ),
    )
    val uiState: StateFlow<WearDownloadUiState> = _uiState.asStateFlow()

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

    fun isAlreadyDownloaded(fileName: String): Boolean =
        musicStorage.exists(fileName, legacyDownloadDirs())

    suspend fun publishSyncedTrack(
        stagedFile: File,
        displayName: String,
        title: String,
        artist: String,
    ): StoredAudioEntry = withContext(Dispatchers.IO) {
        musicStorage.publishAudioFile(
            stagedFile = stagedFile,
            displayName = displayName,
            title = title,
            artist = artist,
        ).also {
            refreshDownloadedFiles()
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
        val logicalPath = "${StandardMusicStorage.PUBLIC_RELATIVE_PATH}$fileName"

        val alreadyExists = withContext(Dispatchers.IO) { isAlreadyDownloaded(fileName) }
        if (alreadyExists) {
            return WearEnqueueDownloadResult.AlreadyDownloaded
        }
        if (_uiState.value.tasks.any { it.fileName == fileName && it.status != DownloadTaskStatuses.ERROR }) {
            return WearEnqueueDownloadResult.Queued
        }

        val taskId = coreDownloadManager.addToQueue(song, policy.quality, fileName, logicalPath)
        val task = WearDownloadTaskItem(
            id = taskId,
            song = song,
            quality = policy.quality,
            fileName = fileName,
            filePath = logicalPath,
            status = DownloadTaskStatuses.WAITING,
        )
        _uiState.update { state ->
            val cleaned = state.tasks.filterNot {
                it.fileName == fileName && it.status == DownloadTaskStatuses.ERROR
            }
            state.copy(tasks = listOf(task) + cleaned)
        }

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
        val existing = _uiState.value.tasks.firstOrNull { it.id == taskId }
        activeJobs.remove(taskId)?.cancel()
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(taskId)) }
        coreDownloadManager.cancelDownload(taskId)
        if (existing != null) {
            scope.launch(Dispatchers.IO) {
                deleteStagingArtifacts(existing.fileName)
            }
        }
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
            musicStorage.delete(filePath)
            refreshDownloadedFiles()
        }
    }

    private fun startTaskExecution(task: WearDownloadTaskItem, policy: WearDownloadPolicy) {
        val job = scope.launch {
            downloadSemaphore.withPermit {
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
                            return@withPermit
                        }
                        // Register background WorkManager request with Wi-Fi / Charging constraints
                        // so Wear OS can reschedule if the process is backgrounded.
                        scheduleWorkManagerFallback(task, url, policy, resolved.resolvedSong)
                        val outcome = streamAndPublish(
                            taskId = task.id,
                            url = url,
                            fileName = task.fileName,
                            song = resolved.resolvedSong,
                            words = policy.embedWordLyrics,
                        )
                        if (outcome == WearStreamOutcome.Success) {
                            runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(task.id)) }
                            updateTask(task.id) {
                                it.copy(status = DownloadTaskStatuses.COMPLETED, progress = 1f)
                            }
                            refreshDownloadedFiles()
                        }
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
                .putString(WearDownloadWorker.KEY_FILE_NAME, task.fileName)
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

    suspend fun resumeDownload(
        taskId: String,
        url: String,
        fileName: String,
        song: MusicInfo?,
        words: Boolean,
    ): WearStreamOutcome {
        // The worker must not race the foreground writer on the same staged file.
        activeJobs[taskId]?.join()
        if (withContext(Dispatchers.IO) { isAlreadyDownloaded(fileName) }) return WearStreamOutcome.Success
        val outcome = downloadSemaphore.withPermit {
            streamAndPublish(taskId, url, fileName, song, words)
        }
        if (outcome == WearStreamOutcome.Success) {
            updateTask(taskId) { it.copy(status = DownloadTaskStatuses.COMPLETED, progress = 1f, errorMessage = null) }
            refreshDownloadedFiles()
        }
        return outcome
    }

    private suspend fun <T> optionalMetadata(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(15_000L) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun streamAndPublish(
        taskId: String,
        url: String,
        fileName: String,
        song: MusicInfo?,
        words: Boolean,
    ): WearStreamOutcome = withContext(Dispatchers.IO) {
        val (tmpFile, metaFile) = stagingFilesFor(fileName)
        var cleanupStaging = false
        try {
            val probe = probeRangeSupport(url)
            val usedMultiThread = if (probe.supportsRange && probe.totalBytes >= MULTITHREAD_MIN_BYTES) {
                downloadChunkedWithResume(
                    taskId = taskId,
                    url = url,
                    tmpFile = tmpFile,
                    metaFile = metaFile,
                    totalBytes = probe.totalBytes,
                )
            } else {
                false
            }
            if (!usedMultiThread) {
                metaFile.delete()
                downloadSingleWithResume(
                    taskId = taskId,
                    url = url,
                    tmpFile = tmpFile,
                    supportsRange = probe.supportsRange,
                )
            }
            if (tmpFile.exists() && tmpFile.length() > 0L) {
                if (song != null) {
                    val (cover, lyrics) = coroutineScope {
                        val coverDeferred = async {
                            optionalMetadata {
                                val artUrl = onlineCoverUrl(song.meta.picUrl) ?: userApiController.resolveArtwork(song)
                                artUrl?.let { loadWearArtworkJpeg(context, it, 640) }
                            }
                        }
                        val lyricsDeferred = async {
                            optionalMetadata { lyricsController.resolveDownloadLyrics(song, words) }
                        }
                        coverDeferred.await() to lyricsDeferred.await()
                    }
                    try {
                        embedWearTags(tmpFile, cover, lyrics)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Keeping original audio after metadata failure: ${e.javaClass.simpleName}")
                    }
                }
                currentCoroutineContext().ensureActive()
                val (parsedTitle, parsedArtist) = parseDownloadedFileName(fileName)
                val published = musicStorage.publishAudioFile(
                    stagedFile = tmpFile,
                    displayName = fileName,
                    title = song?.name?.takeIf(String::isNotBlank) ?: parsedTitle,
                    artist = song?.singer?.takeIf(String::isNotBlank) ?: parsedArtist,
                )
                updateTask(taskId) { it.copy(filePath = published.locator) }
                cleanupStaging = true
                WearStreamOutcome.Success
            } else {
                updateTask(taskId) { it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = "Empty file") }
                cleanupStaging = true
                WearStreamOutcome.PermanentFailure
            }
        } catch (ce: CancellationException) {
            // Keep .part & .meta so pausing/cancelling by system lets future retries resume.
            throw ce
        } catch (he: HttpStatusException) {
            Log.w(TAG, "Download HTTP error for $taskId: ${he.statusCode}")
            updateTask(taskId) { it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = "HTTP ${he.statusCode}") }
            if (he.statusCode in 400..499 && he.statusCode != 408 && he.statusCode != 429) {
                cleanupStaging = true
                WearStreamOutcome.PermanentFailure
            } else {
                WearStreamOutcome.RetryableFailure
            }
        } catch (e: Exception) {
            Log.w(TAG, "Download failed for $taskId", e)
            updateTask(taskId) { it.copy(status = DownloadTaskStatuses.ERROR, errorMessage = e.message?.take(60)) }
            WearStreamOutcome.RetryableFailure
        } finally {
            if (cleanupStaging) {
                tmpFile.delete()
                metaFile.delete()
            }
        }
    }

    private data class RangeProbe(val totalBytes: Long, val supportsRange: Boolean)

    private fun stagingFilesFor(fileName: String): Pair<File, File> {
        val stagingDir = musicStorage.stagingDir("download_tmp")
        val hash = fileName.hashCode().toUInt().toString(16)
        val safeName = fileName.replace(ILLEGAL_FILE_CHARS, "_").take(48)
        val part = File(stagingDir, "${hash}_$safeName.part")
        val meta = File(stagingDir, "${hash}_$safeName.part.meta")
        return part to meta
    }

    private fun deleteStagingArtifacts(fileName: String) {
        val (part, meta) = stagingFilesFor(fileName)
        runCatching { part.delete() }
        runCatching { meta.delete() }
    }

    private suspend fun probeRangeSupport(url: String): RangeProbe {
        // Try lightweight HEAD first.
        val headResult = withTimeoutOrNull(8_000L) {
            runCatching {
                val response = httpClient.head(url)
                if (response.status.value in 200..299) {
                    val len = response.contentLength() ?: -1L
                    val acceptRanges = response.headers[HttpHeaders.AcceptRanges]?.lowercase().orEmpty()
                    if (len > 0L && acceptRanges.contains("bytes")) {
                        return@runCatching RangeProbe(len, supportsRange = true)
                    }
                    if (len > 0L) return@runCatching RangeProbe(len, supportsRange = false)
                }
                null
            }.getOrNull()
        }
        if (headResult != null && headResult.supportsRange) return headResult

        // Fallback: 1-byte Range probe for CDNs that omit Accept-Ranges on HEAD.
        val rangeResult = withTimeoutOrNull(8_000L) {
            runCatching {
                var probed: RangeProbe? = null
                httpClient.prepareGet(url) {
                    header(HttpHeaders.Range, "bytes=0-0")
                }.execute { resp ->
                    if (resp.status.value == 206) {
                        val total = parseContentRangeTotal(resp.headers[HttpHeaders.ContentRange])
                        if (total > 0L) {
                            probed = RangeProbe(total, supportsRange = true)
                        }
                    }
                }
                probed
            }.getOrNull()
        }
        return rangeResult ?: headResult ?: RangeProbe(-1L, supportsRange = false)
    }

    private suspend fun downloadChunkedWithResume(
        taskId: String,
        url: String,
        tmpFile: File,
        metaFile: File,
        totalBytes: Long,
    ): Boolean {
        val ranges = computeDownloadChunkRanges(totalBytes, CHUNK_THREADS)
        val savedProgress = readChunkProgressMeta(metaFile, totalBytes, ranges.size)
        val chunkDone = if (savedProgress != null && tmpFile.exists() && tmpFile.length() == totalBytes) {
            savedProgress.copyOf()
        } else {
            RandomAccessFile(tmpFile, "rw").use { it.setLength(totalBytes) }
            LongArray(ranges.size)
        }
        val metaLock = Any()
        val totalDownloaded = AtomicLong(chunkDone.sum())
        val lastEmitMs = AtomicLong(0L)
        emitProgress(taskId, totalDownloaded.get(), totalBytes)

        var fallbackToSingle = false
        try {
            coroutineScope {
                ranges.mapIndexed { chunkIdx, range ->
                    val start = range.first
                    val end = range.last
                    async(Dispatchers.IO) {
                        val chunkSize = end - start + 1L
                        var done = chunkDone[chunkIdx].coerceIn(0L, chunkSize)
                        if (done >= chunkSize) return@async

                        val reqStart = start + done
                        httpClient.prepareGet(url) {
                            header(HttpHeaders.Range, "bytes=$reqStart-$end")
                        }.execute { response ->
                            val code = response.status.value
                            if (code == 200) {
                                fallbackToSingle = true
                                return@execute
                            }
                            if (code != 206) {
                                throw HttpStatusException(code)
                            }
                            val channel = response.bodyAsChannel()
                            val buffer = ByteArray(CHUNK_BUFFER_BYTES)
                            var bytesSincePersist = 0L
                            RandomAccessFile(tmpFile, "rw").use { raf ->
                                raf.seek(reqStart)
                                while (!channel.isClosedForRead) {
                                    currentCoroutineContext().ensureActive()
                                    val read = channel.readAvailable(buffer, 0, buffer.size)
                                    if (read <= 0) break
                                    val remaining = chunkSize - done
                                    val toWrite = minOf(read.toLong(), remaining).toInt()
                                    if (toWrite <= 0) break
                                    raf.write(buffer, 0, toWrite)
                                    done += toWrite
                                    bytesSincePersist += toWrite
                                    val currentTotal = totalDownloaded.addAndGet(toWrite.toLong())
                                    if (bytesSincePersist >= META_PERSIST_INTERVAL_BYTES) {
                                        bytesSincePersist = 0L
                                        synchronized(metaLock) {
                                            chunkDone[chunkIdx] = done
                                            writeChunkProgressMeta(metaFile, totalBytes, chunkDone)
                                        }
                                    }
                                    val now = System.currentTimeMillis()
                                    val prev = lastEmitMs.get()
                                    if (now - prev >= PROGRESS_THROTTLE_MS && lastEmitMs.compareAndSet(prev, now)) {
                                        emitProgress(taskId, currentTotal, totalBytes)
                                    }
                                }
                            }
                            synchronized(metaLock) {
                                chunkDone[chunkIdx] = done
                                writeChunkProgressMeta(metaFile, totalBytes, chunkDone)
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            synchronized(metaLock) {
                writeChunkProgressMeta(metaFile, totalBytes, chunkDone)
            }
        }
        if (fallbackToSingle) return false
        val finalBytes = chunkDone.sum()
        check(finalBytes == totalBytes) { "Incomplete chunked download ($finalBytes/$totalBytes)" }
        emitProgress(taskId, finalBytes, totalBytes)
        metaFile.delete()
        return true
    }

    private suspend fun downloadSingleWithResume(
        taskId: String,
        url: String,
        tmpFile: File,
        supportsRange: Boolean,
    ) {
        val existing = if (supportsRange && tmpFile.exists()) tmpFile.length().coerceAtLeast(0L) else 0L
        var retryFromZero = false
        httpClient.prepareGet(url) {
            if (existing > 0L) {
                header(HttpHeaders.Range, "bytes=$existing-")
            }
        }.execute { response ->
            val httpStatus = response.status.value
            if (httpStatus == 416 && existing > 0L) {
                retryFromZero = true
                return@execute
            }
            if (httpStatus !in 200..299) {
                throw HttpStatusException(httpStatus)
            }
            val isResumed = httpStatus == 206 && existing > 0L
            val contentLen = response.contentLength() ?: -1L
            val total = when {
                isResumed -> parseContentRangeTotal(response.headers[HttpHeaders.ContentRange])
                    .takeIf { it > 0L }
                    ?: if (contentLen > 0L) existing + contentLen else -1L
                else -> contentLen
            }
            val channel = response.bodyAsChannel()
            var downloaded = if (isResumed) existing else 0L
            var lastEmit = 0L
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            BufferedOutputStream(FileOutputStream(tmpFile, isResumed), STREAM_BUFFER_BYTES).use { out ->
                while (!channel.isClosedForRead) {
                    currentCoroutineContext().ensureActive()
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= PROGRESS_THROTTLE_MS) {
                        lastEmit = now
                        emitProgress(taskId, downloaded, total)
                    }
                }
                out.flush()
            }
            check(total <= 0L || total == downloaded) { "Incomplete download" }
            emitProgress(taskId, downloaded, total.coerceAtLeast(downloaded))
        }
        if (retryFromZero) {
            tmpFile.delete()
            downloadSingleWithResume(taskId, url, tmpFile, supportsRange = false)
        }
    }

    private fun emitProgress(taskId: String, downloaded: Long, total: Long) {
        val progress = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
        coreDownloadManager.updateProgress(
            taskId,
            DownloadProgressInfo(
                progress = progress,
                downloaded = downloaded,
                total = total.coerceAtLeast(0L),
            ),
        )
        updateTask(taskId) {
            it.copy(
                progress = progress,
                downloadedBytes = downloaded,
                totalBytes = total.coerceAtLeast(0L),
            )
        }
    }

    private fun scanDownloadedFiles(): List<WearDownloadedFile> {
        return musicStorage.listStoredAudio(legacyDownloadDirs()).map { entry ->
            val (title, artist) = parseDownloadedFileName(entry.displayName)
            WearDownloadedFile(
                name = entry.displayName,
                title = title,
                artist = artist,
                filePath = entry.locator,
                sizeBytes = entry.sizeBytes,
                lastModifiedMs = entry.lastModifiedMs,
            )
        }
    }

    private fun updateTask(id: String, transform: (WearDownloadTaskItem) -> WearDownloadTaskItem) {
        _uiState.update { state ->
            val idx = state.tasks.indexOfFirst { it.id == id }
            if (idx < 0) return@update state
            val current = state.tasks[idx]
            val next = transform(current)
            if (next == current) return@update state
            val updated = state.tasks.toMutableList()
            updated[idx] = next
            state.copy(tasks = updated)
        }
    }

    private fun workName(taskId: String): String = "wear_dl_$taskId"

    private class HttpStatusException(val statusCode: Int) : Exception("HTTP $statusCode")

    companion object {
        private const val TAG = "WearDownload"
        private const val PREFS_NAME = "wear_download_policy"
        private const val KEY_QUALITY = "quality"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_WORD_LYRICS = "embed_word_lyrics"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        private const val CHUNK_THREADS = 3
        private const val MULTITHREAD_MIN_BYTES = 1_048_576L // 1 MB
        private const val CHUNK_BUFFER_BYTES = 32 * 1024
        private const val META_PERSIST_INTERVAL_BYTES = 256 * 1024L
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_THROTTLE_MS = 250L
    }
}

internal fun parseContentRangeTotal(headerValue: String?): Long {
    if (headerValue.isNullOrBlank()) return -1L
    val slashIdx = headerValue.lastIndexOf('/')
    if (slashIdx < 0 || slashIdx == headerValue.lastIndex) return -1L
    return headerValue.substring(slashIdx + 1).trim().toLongOrNull() ?: -1L
}

internal fun computeDownloadChunkRanges(totalBytes: Long, threadCount: Int): List<LongRange> {
    if (totalBytes <= 0L) return emptyList()
    val count = threadCount.coerceIn(1, 4).toLong().coerceAtMost(totalBytes).toInt()
    val chunkSize = totalBytes / count
    val ranges = ArrayList<LongRange>(count)
    var start = 0L
    for (i in 0 until count) {
        val end = if (i == count - 1) totalBytes - 1L else (start + chunkSize - 1L)
        ranges.add(start..end)
        start = end + 1L
    }
    return ranges
}

internal fun readChunkProgressMeta(metaFile: File, expectedTotal: Long, expectedChunks: Int): LongArray? {
    if (!metaFile.exists()) return null
    return runCatching {
        val lines = metaFile.readLines()
        if (lines.size < 2) return null
        val total = lines[0].trim().toLongOrNull() ?: return null
        if (total != expectedTotal) return null
        val parts = lines[1].split(',').mapNotNull { it.trim().toLongOrNull() }
        if (parts.size != expectedChunks) return null
        parts.toLongArray()
    }.getOrNull()
}

internal fun writeChunkProgressMeta(metaFile: File, totalBytes: Long, chunkDone: LongArray) {
    runCatching {
        metaFile.writeText("$totalBytes\n${chunkDone.joinToString(",")}")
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
        val fileName = inputData.getString(KEY_FILE_NAME)?.takeIf(String::isNotBlank)
            ?: inputData.getString(KEY_DEST_PATH)?.takeIf(String::isNotBlank)?.let { File(it).name }
            ?: return@withContext Result.failure()

        val downloads = EntryPointAccessors.fromApplication(applicationContext, WearDownloadEntryPoint::class.java)
            .downloads()
        if (downloads.isAlreadyDownloaded(fileName)) {
            return@withContext Result.success()
        }
        val song = inputData.getString(KEY_SONG)?.let {
            runCatching { Json.decodeFromString(MusicInfo.serializer(), it) }.getOrNull()
        }
        val taskId = inputData.getString(KEY_TASK) ?: id.toString()
        when (downloads.resumeDownload(taskId, url, fileName, song, inputData.getBoolean(KEY_WORDS, false))) {
            WearStreamOutcome.Success -> Result.success()
            WearStreamOutcome.PermanentFailure -> Result.failure()
            WearStreamOutcome.RetryableFailure -> {
                if (runAttemptCount >= MAX_WORK_ATTEMPTS) Result.failure() else Result.retry()
            }
        }
    }

    companion object {
        const val KEY_TASK = "task_id"
        const val KEY_SONG = "song"
        const val KEY_WORDS = "embed_words"
        const val KEY_URL = "download_url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_DEST_PATH = "dest_path"
        internal const val MAX_WORK_ATTEMPTS = 3
    }
}
