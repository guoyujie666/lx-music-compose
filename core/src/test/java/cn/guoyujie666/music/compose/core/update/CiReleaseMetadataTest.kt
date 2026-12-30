package cn.guoyujie666.music.compose.core.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class CiReleaseMetadataTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val version = "v2.1.0-19-01234567"
    private val digest = "sha256:" + "a".repeat(64)
    private fun asset(target: String, abi: String, v: String = version, hash: String = digest) =
        """{"name":"LX-$target-$abi-$v.apk","size":12345,"digest":"$hash","browser_download_url":"https://bad.invalid/file"}"""
    private fun release(assets: String = listOf(asset("Phone","arm64-v8a"), asset("Phone","universal"),
        asset("Wear","armeabi-v7a"), asset("Wear","universal")).joinToString(",")) =
        """{"tag_name":"ci-latest","prerelease":true,"draft":false,"body":"<!-- lx-ci-channel -->\n<!-- lx-phone 100117 $version -->\n<!-- lx-wear 100117 $version -->\nCI notes","assets":[$assets]}"""
    private fun check(body: String = release(), installed: Long = 100115, target: ReleaseTarget = ReleaseTarget.Phone,
                      abi: String = "arm64-v8a") = findCiReleaseUpdate(json, body, installed, listOf(abi), target)

    @Test fun phoneAndWearPickOwnAbiAndVersionedPath() {
        val phone = check() as ReleaseUpdate.Available
        assertEquals("$REPOSITORY/releases/download/ci-latest/LX-Phone-arm64-v8a-$version.apk", phone.downloadUrl)
        assertEquals(UpdateChannel.Ci, phone.channel)
        assertEquals(digest, phone.digest)
        assertEquals(100117L, phone.versionCode)
        val wear = check(target = ReleaseTarget.Wear, abi = "armeabi-v7a") as ReleaseUpdate.Available
        assertEquals("$REPOSITORY/releases/download/ci-latest/LX-Wear-armeabi-v7a-$version.apk", wear.downloadUrl)
        val fallback = check(target = ReleaseTarget.Wear) as ReleaseUpdate.Available
        assertEquals("$REPOSITORY/releases/download/ci-latest/LX-Wear-universal-$version.apk", fallback.downloadUrl)
    }

    @Test fun neverCrossesChannelsOrDowngrades() {
        assertEquals(ReleaseUpdate.Current, check(installed = 100117))
        assertEquals(ReleaseUpdate.Current, check(installed = 100120))
        assertEquals(ReleaseUpdate.NoRelease, findReleaseUpdate(json, "[${release()}]", 1, listOf("arm64-v8a"), ReleaseTarget.Phone))
        assertEquals(ReleaseUpdate.NoRelease, check(release().replace("ci-latest", "v2.1.0")))
        assertEquals(ReleaseUpdate.NoRelease, check(release().replace("prerelease\":true", "prerelease\":false")))
        assertEquals(ReleaseUpdate.NoRelease, check(release().replace("draft\":false", "draft\":true")))
    }

    @Test fun rejectsStagedWrongVersionMissingDigestsAndPartialOtherTarget() {
        assertEquals(ReleaseUpdate.NoRelease, check(release(asset("Phone", "arm64-v8a", "v2.1.0-18-12345678"))))
        assertEquals(ReleaseUpdate.NoRelease, check(release(asset("Phone", "arm64-v8a", hash = "sha256:bad"))))
        assertEquals(ReleaseUpdate.NoRelease, check(release(asset("Wear", "universal"))))
        val oldAndNew = listOf(asset("Phone", "arm64-v8a", "v2.1.0-18-12345678"), asset("Phone", "arm64-v8a")).joinToString(",")
        assertEquals(version, (check(release(oldAndNew)) as ReleaseUpdate.Available).version)
    }
}
