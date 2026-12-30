package cn.guoyujie666.music.compose.core.update

import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

private const val RELEASES = "https://api.github.com/repos/$PROJECT/releases"
internal fun githubUrl(url: String, proxy: Boolean) = if (proxy) "https://gh-proxy.com/$url" else url

class ReleaseChecker @Inject constructor(
    private val http: HttpClient,
    private val json: Json,
) {
    suspend fun check(target: ReleaseTarget, installed: Long, useProxy: Boolean, channel: UpdateChannel = UpdateChannel.Stable): ReleaseUpdate =
        withContext(Dispatchers.IO) {
            try {
                withTimeoutOrNull(12_000L) {
                    val endpoint = if (channel == UpdateChannel.Ci) "$RELEASES/tags/$CI_TAG" else RELEASES
                    val response = http.get(githubUrl(endpoint, useProxy))
                    if (channel == UpdateChannel.Ci && response.status == HttpStatusCode.NotFound) {
                        return@withTimeoutOrNull ReleaseUpdate.NoRelease
                    }
                    if (!response.status.isSuccess()) return@withTimeoutOrNull ReleaseUpdate.Failed
                    val body = response.bodyAsText()
                    if (channel == UpdateChannel.Ci) {
                        findCiReleaseUpdate(json, body, installed, Build.SUPPORTED_ABIS.toList(), target)
                    } else {
                        findReleaseUpdate(json, body, installed, Build.SUPPORTED_ABIS.toList(), target)
                    }
                } ?: ReleaseUpdate.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ReleaseUpdate.Failed
            }
        }
}
