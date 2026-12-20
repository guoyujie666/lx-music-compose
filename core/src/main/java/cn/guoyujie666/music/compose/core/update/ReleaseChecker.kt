package cn.guoyujie666.music.compose.core.update

import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val PROJECT = "guoyujie666/lx-music-compose"
const val REPOSITORY = "https://github.com/$PROJECT"
private const val RELEASES = "https://api.github.com/repos/$PROJECT/releases"
internal fun githubUrl(url: String, proxy: Boolean) = if (proxy) "https://gh-proxy.com/$url" else url
private val versionMarker = Regex("""<!-- lx-(phone|wear) (\d+) ([a-zA-Z0-9.+_-]+) -->""")
private val safeTag = Regex("""v[a-zA-Z0-9.+_-]+""")

enum class ReleaseTarget { Phone, Wear }

sealed interface ReleaseUpdate {
    data object Checking : ReleaseUpdate
    data object Failed : ReleaseUpdate
    data object NoRelease : ReleaseUpdate
    data object Current : ReleaseUpdate
    data class Available(
        val version: String,
        val notes: String,
        val downloadUrl: String,
        val versionCode: Long,
        val size: Long? = null,
        val digest: String? = null,
    ) : ReleaseUpdate
}

@Serializable
private data class Release(
    val tag_name: String,
    val body: String? = null,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<Asset>,
)

@Serializable
private data class Asset(val name: String, val size: Long? = null, val digest: String? = null)

class ReleaseChecker @Inject constructor(
    private val http: HttpClient,
    private val json: Json,
) {
    suspend fun check(target: ReleaseTarget, installed: Long, useProxy: Boolean): ReleaseUpdate =
        withContext(Dispatchers.IO) {
            try {
                withTimeoutOrNull(12_000L) {
                    val url = githubUrl(RELEASES, useProxy)
                    val response = http.get(url)
                    if (!response.status.isSuccess()) return@withTimeoutOrNull ReleaseUpdate.Failed
                    findReleaseUpdate(json, response.bodyAsText(), installed, Build.SUPPORTED_ABIS.toList(), target)
                } ?: ReleaseUpdate.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ReleaseUpdate.Failed
            }
        }
}

// Only use the repository's own APK paths, even when metadata is fetched via a proxy.
fun findReleaseUpdate(
    json: Json,
    body: String,
    installed: Long,
    abis: List<String>,
    target: ReleaseTarget,
): ReleaseUpdate {
    val packages = (abis + "universal").map { "LX-$target-$it.apk" }
    val releases = json.decodeFromString<List<Release>>(body)
    val candidates = releases.mapNotNull { release ->
        if (release.draft || release.prerelease || !safeTag.matches(release.tag_name)) return@mapNotNull null
        val apk = packages.firstNotNullOfOrNull { name -> release.assets.find { it.name == name } }
            ?: return@mapNotNull null
        val text = release.body.orEmpty()
        val marker = versionMarker.findAll(text).firstOrNull { it.groupValues[1] == target.name.lowercase() }
            ?: return@mapNotNull null
        val code = marker.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        ReleaseUpdate.Available(
            version = marker.groupValues[3],
            notes = text.replace(versionMarker, "").trim(),
            downloadUrl = "$REPOSITORY/releases/download/${release.tag_name}/${apk.name}",
            versionCode = code,
            size = apk.size,
            digest = apk.digest,
        )
    }
    val update = candidates.maxByOrNull { it.versionCode } ?: return ReleaseUpdate.NoRelease
    return if (update.versionCode > installed) update else ReleaseUpdate.Current
}
