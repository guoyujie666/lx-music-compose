package cn.guoyujie666.music.compose.ui.comment

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.CoroutineContext

private const val ALBUM = "LX Music"
private const val MAX_IMAGE_BYTES = 32L * 1024 * 1024

/** Save the downloaded image bytes, not the preview's sampled bitmap or current zoom crop. */
internal suspend fun saveCommentImage(context: Context, url: String) = withContext(Dispatchers.IO) {
    val source = URL(url)
    require(source.protocol == "https" || source.protocol == "http") { "Invalid image URL" }
    val image = File.createTempFile("comment-image-", ".tmp", context.cacheDir)
    try {
        val connection = source.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "image/*")
            if (connection.responseCode !in 200..299) throw IOException("Image download failed")
            if ((connection.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L) > MAX_IMAGE_BYTES) {
                throw IOException("Image exceeds size limit")
            }
            connection.inputStream.use { input ->
                image.outputStream().buffered().use { output ->
                    copyImage(input, output, coroutineContext, MAX_IMAGE_BYTES)
                }
            }
        } finally {
            connection.disconnect()
        }
        val header = image.inputStream().use { input ->
            val buffer = ByteArray(16)
            var length = 0
            while (length < buffer.size) {
                val count = input.read(buffer, length, buffer.size - length)
                if (count < 0) break
                length += count
            }
            buffer.copyOf(length)
        }
        val type = commentImageFileType(header) ?: throw IOException("Unrecognized image format")
        val name = "LX-comment-${UUID.randomUUID()}.${type.extension}"
        coroutineContext.ensureActive()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writePendingImage(context, image, name, type.mime, coroutineContext)
        } else {
            writeLegacyImage(context, image, name, type.mime, coroutineContext)
        }
    } finally {
        image.delete()
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun writePendingImage(context: Context, source: File, name: String, mime: String, job: CoroutineContext) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val entry: Uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: throw IOException("Could not create gallery entry")
    var published = false
    try {
        resolver.openOutputStream(entry)?.use { output ->
            source.inputStream().use { copyImage(it, output, job) }
        } ?: throw IOException("Could not open gallery entry")
        job.ensureActive()
        val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        if (resolver.update(entry, ready, null, null) != 1) throw IOException("Could not publish gallery entry")
        published = true
    } finally {
        if (!published) runCatching { resolver.delete(entry, null, null) }
    }
}

@Suppress("DEPRECATION")
private fun writeLegacyImage(context: Context, source: File, name: String, mime: String, job: CoroutineContext) {
    val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
    if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Could not create album")
    val pending = File.createTempFile(".lx-", ".tmp", folder)
    try {
        pending.outputStream().use { output -> source.inputStream().use { copyImage(it, output, job) } }
        job.ensureActive()
        val target = File(folder, name)
        if (!pending.renameTo(target)) throw IOException("Could not publish image")
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
    } finally {
        pending.delete()
    }
}

private fun copyImage(input: InputStream, output: OutputStream, job: CoroutineContext, max: Long = MAX_IMAGE_BYTES) {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        job.ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > max) throw IOException("Image exceeds size limit")
        output.write(buffer, 0, count)
    }
}

internal enum class CommentImageFileType(val extension: String, val mime: String) {
    JPEG("jpg", "image/jpeg"), PNG("png", "image/png"), GIF("gif", "image/gif"), WEBP("webp", "image/webp"),
    AVIF("avif", "image/avif"), HEIC("heic", "image/heic"), HEIF("heif", "image/heif"), BMP("bmp", "image/bmp")
}

internal fun commentImageFileType(header: ByteArray): CommentImageFileType? {
    fun matches(offset: Int, vararg values: Int) = header.size >= offset + values.size &&
        values.indices.all { i -> (header[offset + i].toInt() and 0xff) == values[i] }
    fun text(offset: Int, value: String) = header.size >= offset + value.length &&
        value.indices.all { i -> header[offset + i].toInt() == value[i].code }
    return when {
        matches(0, 0xff, 0xd8, 0xff) -> CommentImageFileType.JPEG
        matches(0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> CommentImageFileType.PNG
        text(0, "GIF87a") || text(0, "GIF89a") -> CommentImageFileType.GIF
        text(0, "RIFF") && text(8, "WEBP") -> CommentImageFileType.WEBP
        text(4, "ftyp") && (text(8, "avif") || text(8, "avis")) -> CommentImageFileType.AVIF
        text(4, "ftyp") && listOf("heic", "heix", "hevc", "hevx").any { text(8, it) } -> CommentImageFileType.HEIC
        text(4, "ftyp") && (text(8, "mif1") || text(8, "msf1")) -> CommentImageFileType.HEIF
        text(0, "BM") && header.size >= 14 -> CommentImageFileType.BMP
        else -> null
    }
}
