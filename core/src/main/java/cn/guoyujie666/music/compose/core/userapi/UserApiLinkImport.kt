package cn.guoyujie666.music.compose.core.userapi

import cn.guoyujie666.music.compose.core.model.UserApiInfo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

const val MAX_USER_API_SCRIPT_BYTES = 9 * 1024 * 1024

sealed interface UserApiUrlImportState {
    data object Idle : UserApiUrlImportState
    data object Loading : UserApiUrlImportState
    data object Success : UserApiUrlImportState
    data class Failed(val message: String) : UserApiUrlImportState
}

data class DownloadedUserApiScript(val originalUrl: String, val script: String)

private class ScriptDownloadFailure(message: String) : IllegalArgumentException(message)

internal fun validatedUserApiImportUrl(rawUrl: String): String? {
    val value = rawUrl.trim()
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    return value
}

fun isValidUserApiImportUrl(url: String): Boolean = validatedUserApiImportUrl(url) != null

/** Only downloads the user-selected script file; no media requests or script evaluation here. */
suspend fun downloadUserApiScript(rawUrl: String): DownloadedUserApiScript = withContext(Dispatchers.IO) {
    val originalUrl = validatedUserApiImportUrl(rawUrl) ?: throw ScriptDownloadFailure("请输入有效的 HTTP(S) 音源链接")
    var url = URI(originalUrl)
    try {
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val connection = url.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                connection.setRequestProperty("Accept", "application/javascript, text/javascript, text/plain, */*")
                val status = connection.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val target = connection.getHeaderField("Location") ?: throw ScriptDownloadFailure("链接重定向无效")
                    val next = url.resolve(target).toString()
                    if (validatedUserApiImportUrl(next) == null) throw ScriptDownloadFailure("链接重定向无效")
                    url = URI(next)
                    return@repeat
                }
                if (status !in 200..299) throw ScriptDownloadFailure("下载失败 (HTTP $status)")
                if (connection.contentLengthLong > MAX_USER_API_SCRIPT_BYTES) throw ScriptDownloadFailure("音源文件过大")
                val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
                if (type in setOf("text/html", "application/xhtml+xml")) throw ScriptDownloadFailure("链接返回了网页，不是音源脚本")
                val script = connection.inputStream.use { readUserApiScript(it) }
                return@withContext DownloadedUserApiScript(originalUrl, script)
            } finally {
                connection.disconnect()
            }
        }
        throw ScriptDownloadFailure("链接重定向次数过多")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: ScriptDownloadFailure) {
        throw failure
    } catch (_: Exception) {
        // Do not echo the original URL: it may include a private token.
        throw ScriptDownloadFailure("下载音源失败，请检查链接或网络")
    }
}

internal suspend fun readUserApiScript(input: InputStream): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        if (bytes.size() + read > MAX_USER_API_SCRIPT_BYTES) throw ScriptDownloadFailure("音源文件过大")
        bytes.write(buffer, 0, read)
    }
    val script = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes.toByteArray())).toString().removePrefix("\uFEFF")
    } catch (_: Exception) {
        throw ScriptDownloadFailure("音源文件不是有效的 UTF-8 文本")
    }
    if (script.isBlank()) throw ScriptDownloadFailure("音源文件为空")
    if (script.trimStart().startsWith("<")) throw ScriptDownloadFailure("链接返回了网页，不是音源脚本")
    return script
}

/** Preserve local identity/preferences. Script headers may legitimately change on update. */
internal fun updatedUserApiMetadata(previous: UserApiInfo, script: String): UserApiInfo {
    val header = Regex("""/\*[\s\S]*?\*/""").find(script.trimStart())?.value.orEmpty()
    val fields = Regex("""\*\s*@(\w+)\s+([^\r\n]+)""").findAll(header)
        .associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
    fun field(key: String, fallback: String, limit: Int = Int.MAX_VALUE) =
        fields[key]?.takeIf(String::isNotBlank)?.take(limit) ?: fallback
    return previous.copy(
        name = field("name", previous.name, 28),
        description = field("description", previous.description, 48),
        author = field("author", previous.author, 24),
        homepage = field("homepage", previous.homepage),
        version = field("version", previous.version, 32),
        sources = null,
    )
}
