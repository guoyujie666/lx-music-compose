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
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val proxy: Boolean, val bytes: Long, val total: Long?) : UpdateState {
        val fraction get() = total?.takeIf { it > 0 }?.let { bytes.toFloat() / it }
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
            val percent = fraction?.let { " · ${(it * 100).toInt()}%" }.orEmpty()
            "$source · $size$percent"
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
                            withContext(Dispatchers.Main.immediate) {
                                mutableState.value = progress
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

internal suspend fun downloadApk(
    release: ReleaseUpdate.Available,
    proxy: Boolean,
    file: File,
    progress: suspend (UpdateState.Downloading) -> Unit,
) {
    HttpClient(OkHttp).use { http ->
        http.prepareGet(githubUrl(release.downloadUrl, proxy)).execute { response ->
            check(response.status == HttpStatusCode.OK)
            val total = release.size ?: response.contentLength()
            file.outputStream().use { output ->
                streamApk(response.bodyAsChannel(), output, total, release.digest) { bytes ->
                    progress(UpdateState.Downloading(proxy, bytes, total))
                }
            }
        }
    }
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
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.readAvailable(buffer)
        if (count < 0) break
        bytes += count
        require(bytes <= (total ?: MAX_APK_SIZE))
        output.write(buffer, 0, count)
        hash?.update(buffer, 0, count)
        if (bytes - lastProgress >= 256 * 1024) {
            progress(bytes)
            lastProgress = bytes
        }
    }
    require(bytes > 0 && (total == null || bytes == total))
    if (hash != null) {
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        require("sha256:$actual".equals(digest, ignoreCase = true))
    }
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
