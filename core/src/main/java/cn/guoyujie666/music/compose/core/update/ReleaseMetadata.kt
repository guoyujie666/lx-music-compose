package cn.guoyujie666.music.compose.core.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val PROJECT = "guoyujie666/lx-music-compose"
const val REPOSITORY = "https://github.com/$PROJECT"
private val versionMarker = Regex("""<!-- lx-(phone|wear) (\d+) ([a-zA-Z0-9.+_-]+) -->""")
internal const val CI_TAG = "ci-latest"
private val ciVersion = Regex("""v\d+\.\d+\.\d+-\d+-[0-9a-f]{8}""")
private val ciDigest = Regex("""sha256:[0-9a-fA-F]{64}""")
private val safeTag = Regex("""v[a-zA-Z0-9.+_-]+""")

enum class ReleaseTarget { Phone, Wear }
enum class UpdateChannel { Stable, Ci }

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
        val channel: UpdateChannel = UpdateChannel.Stable,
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

// CI metadata is read from one dedicated prerelease. Immutable, version-qualified
// asset names prevent an older check from downloading a newly replaced binary.
fun findCiReleaseUpdate(
    json: Json,
    body: String,
    installed: Long,
    abis: List<String>,
    target: ReleaseTarget,
): ReleaseUpdate {
    val release = json.decodeFromString<Release>(body)
    if (release.draft || !release.prerelease || release.tag_name != CI_TAG) return ReleaseUpdate.NoRelease
    val text = release.body.orEmpty()
    if ("<!-- lx-ci-channel -->" !in text) return ReleaseUpdate.NoRelease
    val marker = versionMarker.findAll(text).singleOrNull { it.groupValues[1] == target.name.lowercase() }
        ?: return ReleaseUpdate.NoRelease
    val code = marker.groupValues[2].toLongOrNull()?.takeIf { it in 1..2_100_000_000L }
        ?: return ReleaseUpdate.NoRelease
    val version = marker.groupValues[3]
    if (!ciVersion.matches(version)) return ReleaseUpdate.NoRelease
    val apk = (abis + "universal").distinct().firstNotNullOfOrNull { abi ->
        release.assets.singleOrNull { it.name == "LX-$target-$abi-$version.apk" &&
            it.size != null && it.size in 1..(256L * 1024 * 1024) &&
            it.digest?.let(ciDigest::matches) == true }
    } ?: return ReleaseUpdate.NoRelease
    if (code <= installed) return ReleaseUpdate.Current
    return ReleaseUpdate.Available(
        version = version,
        notes = text.replace(versionMarker, "").replace("<!-- lx-ci-channel -->", "").trim(),
        downloadUrl = "$REPOSITORY/releases/download/$CI_TAG/${apk.name}",
        versionCode = code,
        size = apk.size,
        digest = apk.digest,
        channel = UpdateChannel.Ci,
    )
}
