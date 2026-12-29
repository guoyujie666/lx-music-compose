package cn.guoyujie666.music.compose.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.R
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val proxy: Boolean, val bytes: Long, val total: Long?) : UpdateState {
        val fraction get() = total?.takeIf { it > 0 }?.let {
            val maximum = if (bytes < it) Math.nextDown(1f) else 1f
            (bytes.toDouble() / it).toFloat().coerceIn(0f, maximum)
        }
    }
    data object Failed : UpdateState
    data object Invalid : UpdateState
    data object Ready : UpdateState
    data object PermissionRequired : UpdateState
    data object InstallerUnavailable : UpdateState

    fun message(context: Context): String = when (this) {
        Idle -> ""
        is Downloading -> {
            val source = if (proxy) "GH-Proxy" else "GitHub"
            val size = Formatter.formatShortFileSize(context, bytes)
            val transfer = total?.takeIf { it > 0 }?.let {
                "$size / ${Formatter.formatShortFileSize(context, it)}"
            } ?: size
            val percent = fraction?.let { " · ${(it * 100).toInt()}%" }.orEmpty()
            "$source · $transfer$percent"
        }
        Failed -> context.getString(R.string.update_download_failed)
        Invalid -> context.getString(R.string.update_invalid)
        Ready -> context.getString(R.string.update_ready)
        PermissionRequired -> context.getString(R.string.update_permission)
        InstallerUnavailable -> context.getString(R.string.update_no_installer)
    }
}

/** Scoped to one release. Only explicit user actions start a transfer or open system UI. */
class UpdateInstaller(context: Context, private val release: ReleaseUpdate.Available) : ViewModel() {
    private val app = context.applicationContext
    private val directory = File(app.cacheDir, "updates")
    private val apk = File(directory, "${release.versionCode}.apk")
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    fun download(proxy: Boolean) {
        if (job?.isActive == true) return
        mutableState.value = UpdateState.Downloading(proxy, 0, release.size)
        job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    directory.mkdirs()
                    directory.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
                        ?.forEach { it.delete() }
                    val part = File.createTempFile("download-", ".apk", directory)
                    try {
                        downloadApk(release, proxy, part) { progress ->
                            // Do not display 100% until the APK's identity and signature
                            // are also verified. Ready is the authoritative completion.
                            if (progress.total == null || progress.bytes < progress.total) {
                                withContext(Dispatchers.Main.immediate) {
                                    mutableState.value = progress
                                }
                            }
                        }
                        require(isCompatibleUpdate(app, part, release.versionCode))
                        ensureActive()
                        check(part.renameTo(apk))
                    } finally {
                        part.delete()
                    }
                }
                mutableState.value = UpdateState.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                ensureActive()
                mutableState.value = UpdateState.Invalid
            } catch (_: Exception) {
                ensureActive()
                mutableState.value = UpdateState.Failed
            }
        }
    }

    fun cancel() {
        job?.cancel()
        mutableState.value = UpdateState.Idle
    }

    fun install(context: Context) {
        if (!apk.isFile) {
            mutableState.value = UpdateState.Failed
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
                mutableState.value = UpdateState.PermissionRequired
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
                return
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apk)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            mutableState.value = UpdateState.Ready
        } catch (_: RuntimeException) {
            mutableState.value = UpdateState.InstallerUnavailable
        }
    }
}

private const val MAX_APK_SIZE = 256L * 1024 * 1024

// Four independent ranges cost only one 64 KiB buffer per worker. Smaller
// downloads avoid the probe/connection overhead (including on Wear OS).
private const val PARALLEL_MIN_APK_SIZE = 4L * 1024 * 1024
private const val APK_DOWNLOAD_WORKERS = 4
private const val APK_PROGRESS_BYTES = 256L * 1024
private const val APK_PROGRESS_INTERVAL_NS = 100_000_000L
private val SHA256_DIGEST = Regex("sha256:[0-9a-f]{64}", RegexOption.IGNORE_CASE)
private val CONTENT_RANGE = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)

internal suspend fun downloadApk(
    release: ReleaseUpdate.Available,
    proxy: Boolean,
    file: File,
    progress: suspend (UpdateState.Downloading) -> Unit,
) {
    HttpClient(OkHttp).use { http ->
        downloadApk(http, release, proxy, file, progress)
    }
}

/** The client is injectable for HTTP contract tests; callers still own its lifecycle. */
internal suspend fun downloadApk(
    http: HttpClient,
    release: ReleaseUpdate.Available,
    proxy: Boolean,
    file: File,
    progress: suspend (UpdateState.Downloading) -> Unit,
) {
    require(release.size == null || release.size in 1..MAX_APK_SIZE)
    val url = githubUrl(release.downloadUrl, proxy)
    val asset = if (release.size == null || release.size >= PARALLEL_MIN_APK_SIZE) {
        probeRangeAsset(http, url, release.size, release.digest)
    } else null
    if (asset != null) {
        try {
            downloadRanges(http, asset, release.digest, file) { bytes ->
                progress(UpdateState.Downloading(proxy, bytes, asset.total))
            }
            return
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            // coroutineScope has already joined/cancelled every worker, so none
            // can still write when the single-stream attempt truncates the file.
            currentCoroutineContext().ensureActive()
            file.outputStream().use { } // truncate; never append a failed range attempt
            progress(UpdateState.Downloading(proxy, 0, release.size))
        }
    }

    http.prepareGet(url) {
        header(HttpHeaders.AcceptEncoding, "identity")
    }.execute { response ->
        check(response.status == HttpStatusCode.OK)
        require(response.hasIdentityEncoding())
        val length = response.checkedContentLength()
        require(release.size == null || length == null || length == release.size)
        val total = release.size ?: length
        file.outputStream().use { output ->
            streamApk(response.bodyAsChannel(), output, total, release.digest) { bytes ->
                progress(UpdateState.Downloading(proxy, bytes, total))
            }
        }
    }
}

private data class RangeAsset(val url: String, val total: Long, val etag: String?)
private data class ContentRange(val first: Long, val last: Long, val total: Long) {
    val length get() = last - first + 1
}

private fun HttpResponse.checkedContentRange(): ContentRange {
    val raw = headers.getAll(HttpHeaders.ContentRange)?.singleOrNull()
    val match = raw?.let(CONTENT_RANGE::matchEntire)
    require(match != null)
    val first = match.groupValues[1].toLongOrNull()
    val last = match.groupValues[2].toLongOrNull()
    val total = match.groupValues[3].toLongOrNull()
    require(first != null && last != null && total != null && total in 1..MAX_APK_SIZE &&
        first >= 0 && last >= first && last < total)
    return ContentRange(first, last, total)
}

private fun HttpResponse.checkedContentLength(): Long? {
    val values = headers.getAll(HttpHeaders.ContentLength) ?: return null
    val raw = values.singleOrNull()
    val length = raw?.takeIf { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } }?.toLongOrNull()
    require(length != null && length >= 0)
    return length
}

private fun HttpResponse.hasIdentityEncoding(): Boolean {
    val values = headers.getAll(HttpHeaders.ContentEncoding) ?: return true
    return values.singleOrNull()?.equals("identity", ignoreCase = true) == true
}

private fun HttpResponse.strongEtag(): String? {
    val tag = headers.getAll(HttpHeaders.ETag)?.singleOrNull() ?: return null
    // RFC 9110 strong entity-tag: weak W/ tags are not valid for If-Range.
    return tag.takeIf {
        it.length >= 2 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.length - 1).all { ch -> ch == '!' || ch in '#'..'~' || ch.code in 0x80..0xff }
    }
}

/** Do not trust Accept-Ranges/HEAD. A one-byte actual 206 proves support. */
private suspend fun probeRangeAsset(
    http: HttpClient, url: String, expectedSize: Long?, digest: String?,
): RangeAsset? = try {
    http.prepareGet(url) {
        header(HttpHeaders.Range, "bytes=0-0")
        header(HttpHeaders.AcceptEncoding, "identity")
    }.execute { response ->
        if (response.status != HttpStatusCode.PartialContent || !response.hasIdentityEncoding()) return@execute null
        val range = response.checkedContentRange()
        if (range.first != 0L || range.last != 0L || range.total < PARALLEL_MIN_APK_SIZE ||
            (expectedSize != null && expectedSize != range.total)) return@execute null
        val length = response.checkedContentLength()
        if (length != null && length != 1L) return@execute null
        val etag = response.strongEtag()
        if (etag == null && (digest == null || !SHA256_DIGEST.matches(digest))) return@execute null
        // Verify the response body really contains exactly the requested byte.
        val input = response.bodyAsChannel()
        val buffer = ByteArray(2)
        var bytes = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.readAvailable(buffer)
            if (count < 0) break
            bytes += count
            if (bytes > 1) return@execute null
        }
        if (bytes != 1) return@execute null
        // Pin the final CDN URL from the probe; do not resolve four independent
        // release redirects that might point at different asset revisions.
        RangeAsset(response.call.request.url.toString(), range.total, etag)
    }
} catch (canceled: CancellationException) {
    throw canceled
} catch (_: Exception) {
    currentCoroutineContext().ensureActive()
    null
}

private suspend fun downloadRanges(
    http: HttpClient, asset: RangeAsset, digest: String?, file: File,
    progress: suspend (Long) -> Unit,
) {
    require(asset.total in PARALLEL_MIN_APK_SIZE..MAX_APK_SIZE)
    RandomAccessFile(file, "rw").use { it.setLength(asset.total) }
    val aggregate = RangeProgress(asset.total, progress)
    coroutineScope {
        (0 until APK_DOWNLOAD_WORKERS).map { index ->
            val first = asset.total * index / APK_DOWNLOAD_WORKERS
            val last = asset.total * (index + 1) / APK_DOWNLOAD_WORKERS - 1
            async(Dispatchers.IO) {
                downloadRange(http, asset, ContentRange(first, last, asset.total), file, aggregate)
            }
        }.awaitAll()
    }
    check(aggregate.bytes == asset.total && file.length() == asset.total)
    // The final digest is calculated in file order, not arrival order.
    verifyFileDigest(file, digest)
    currentCoroutineContext().ensureActive()
    progress(asset.total)
}

/** All updates follow completed writes and are serialized across the workers. */
private class RangeProgress(private val total: Long, private val report: suspend (Long) -> Unit) {
    private val mutex = Mutex()
    var bytes = 0L
        private set
    private var published = 0L
    private var publishedAt: Long? = null

    suspend fun written(count: Int) = mutex.withLock {
        bytes += count
        check(bytes <= total)
        val now = System.nanoTime()
        if (bytes < total && bytes - published >= APK_PROGRESS_BYTES &&
            (publishedAt == null || now - publishedAt!! >= APK_PROGRESS_INTERVAL_NS)) {
            report(bytes)
            published = bytes
            publishedAt = now
        }
    }
}

private suspend fun downloadRange(
    http: HttpClient, asset: RangeAsset, expected: ContentRange, file: File, aggregate: RangeProgress,
) {
    http.prepareGet(asset.url) {
        header(HttpHeaders.Range, "bytes=${expected.first}-${expected.last}")
        header(HttpHeaders.AcceptEncoding, "identity")
        asset.etag?.let { header(HttpHeaders.IfRange, it) }
    }.execute { response ->
        check(response.status == HttpStatusCode.PartialContent)
        require(response.hasIdentityEncoding())
        require(response.call.request.url.toString() == asset.url)
        require(response.checkedContentRange() == expected)
        require(asset.etag == null || response.strongEtag() == asset.etag)
        val length = response.checkedContentLength()
        require(length == null || length == expected.length)
        val input = response.bodyAsChannel()
        RandomAccessFile(file, "rw").use { output ->
            output.seek(expected.first)
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.readAvailable(buffer)
                if (count < 0) break
                require(bytes + count <= expected.length)
                output.write(buffer, 0, count)
                bytes += count
                aggregate.written(count)
            }
            require(bytes == expected.length)
        }
    }
}

private suspend fun verifyFileDigest(file: File, digest: String?) {
    if (digest == null) return
    val hash = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            hash.update(buffer, 0, count)
        }
    }
    requireDigest(hash, digest)
}

private fun requireDigest(hash: MessageDigest, digest: String) {
    val actual = hash.digest().joinToString("") { "%02x".format(it) }
    require("sha256:$actual".equals(digest, ignoreCase = true))
}

internal suspend fun streamApk(
    input: ByteReadChannel,
    output: OutputStream,
    total: Long?,
    digest: String?,
    progress: suspend (Long) -> Unit,
) {
    require(total == null || total in 1..MAX_APK_SIZE)
    val hash = digest?.let { MessageDigest.getInstance("SHA-256") }
    val buffer = ByteArray(64 * 1024)
    var bytes = 0L
    var lastProgress = 0L
    var lastProgressAt: Long? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.readAvailable(buffer)
        if (count < 0) break
        bytes += count
        require(bytes <= (total ?: MAX_APK_SIZE))
        output.write(buffer, 0, count)
        hash?.update(buffer, 0, count)
        val now = System.nanoTime()
        if (bytes - lastProgress >= APK_PROGRESS_BYTES && (total == null || bytes < total) &&
            (lastProgressAt == null || now - lastProgressAt!! >= APK_PROGRESS_INTERVAL_NS)) {
            progress(bytes)
            lastProgress = bytes
            lastProgressAt = now
        }
    }
    require(bytes > 0 && (total == null || bytes == total))
    if (hash != null && digest != null) requireDigest(hash, digest)
    progress(bytes)
}

@Suppress("DEPRECATION")
private fun isCompatibleUpdate(context: Context, file: File, expectedCode: Long): Boolean {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val current = pm.getPackageInfo(context.packageName, flags)
    val update = pm.getPackageArchiveInfo(file.path, flags) ?: return false
    fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28) {
        signingInfo?.apkContentsSigners?.toSet()
    } else {
        signatures?.toSet()
    }
    val trusted = current.signers()
    return update.packageName == context.packageName &&
        PackageInfoCompat.getLongVersionCode(update) == expectedCode &&
        expectedCode > PackageInfoCompat.getLongVersionCode(current) &&
        !trusted.isNullOrEmpty() && update.signers() == trusted
}
