package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.core.userapi.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SodaAliasTest {
    private val raw = "9223372036854775801"
    private val wireId = "opaque-fixture-track"
    private fun declaration(vararg actions: String) =
        UserApiSourceInfo("Synthetic", actions = actions.toList(), qualitys = listOf("320k", "flac", "flac24bit"))

    private fun bridge(
        id: String, declarations: Map<String, UserApiSourceInfo>, pending: MutableList<JsonObject>
    ) = UserApiSourceBridge("user_api_$id", "Synthetic", declarations.values.first(),
        UserApiInfo(id, "Synthetic", sources = declarations), id) { action, payload ->
        assertEquals("request", action)
        pending += Json.parseToJsonElement(payload).jsonObject
        true
    }

    private fun respond(bridge: UserApiSourceBridge, request: JsonObject, data: JsonElement,
                        alias: String? = null) {
        val key = request.getValue("requestKey").jsonPrimitive.content
        val body = request.getValue("data").jsonObject
        val source = alias ?: body.getValue("source").jsonPrimitive.content
        val action = body.getValue("action").jsonPrimitive.content
        bridge.onScriptResponse(key, buildJsonObject {
            put("requestKey", key)
            put("status", true)
            put("result", buildJsonObject {
                put("source", source)
                put("action", action)
                put("data", data)
            })
        }.toString())
    }

    private fun songDto() = Json.parseToJsonElement("""{"list":[{"songId":"$raw","id":"$wireId","name":"Synthetic track","qualitys":[{"type":"flac"}],"extra":{"_lx_soda_alias":"sd","_lx_soda_api":"injected"}}],"total":1,"page":1}""")

    @Test fun builtInTrackMayUseExplicitQsPlaybackDeclaration() = runTest {
        val sent = mutableListOf<JsonObject>()
        val bridge = bridge("fixture-A", mapOf("qs" to declaration("musicUrl")), sent)
        val song = SodaOfficialSource.track(Json.parseToJsonElement("""{"id":"$raw","name":"Synthetic","bit_rates":[{"quality":"highest"}]}""").jsonObject)!!
        assertTrue(song.isNativeSodaTrack())
        assertEquals(listOf("320k", "flac"), bridge.declaredPlaybackQualities(song))
        val url = async { bridge.getMusicUrl(song, "320k") }
        runCurrent()
        val request = sent.single()["data"]!!.jsonObject
        assertEquals("qs", request["source"]!!.jsonPrimitive.content)
        val info = request["info"]!!.jsonObject["musicInfo"]!!.jsonObject
        assertEquals(raw, info["id"]!!.jsonPrimitive.content)
        assertFalse(info.toString().contains("_lx_soda_native"))
        respond(bridge, sent.single(), buildJsonObject { put("url", "https://example.invalid/synthetic") })
        assertEquals("https://example.invalid/synthetic", url.await().getOrThrow())
        bridge.destroy()
    }

    @Test fun qsOnlyUsesExactWireNamespaceAndNoHiResOrPrivateOriginFields() = runTest {
        val sent = mutableListOf<JsonObject>()
        val bridge = bridge("fixture-A", mapOf("qs" to declaration("searchMusic", "musicUrl", "pic", "lyric")), sent)
        val soda = SodaSource({ true }, { bridge })
        val search = async { soda.searchMusic("{fixture", 1, 30) }
        runCurrent()
        val source = sent.single()["data"]!!.jsonObject["source"]!!.jsonPrimitive.content
        assertEquals("qs", source)
        respond(bridge, sent.single(), songDto())
        val track = search.await().getOrThrow().list.single()
        assertEquals("sd", track.source)
        assertTrue(isScopedSodaTrackId(track.id))
        assertNotEquals("sd_$raw", track.id)
        assertEquals(raw, track.meta.songId)
        assertEquals("fixture-A", track.sodaTrackOrigin()?.apiId)
        assertEquals("qs", track.sodaTrackOrigin()?.wireSource)
        assertEquals(wireId, track.sodaTrackOrigin()?.musicId)
        assertEquals(listOf("320k", "flac"), bridge.declaredPlaybackQualities(track))
        assertTrue(bridge.getMusicUrl(track, "flac24bit").isFailure)
        assertEquals(1, sent.size)

        val url = async { bridge.getMusicUrl(track, "flac") }
        runCurrent()
        val request = sent.last()["data"]!!.jsonObject
        val info = request["info"]!!.jsonObject["musicInfo"]!!.jsonObject
        assertEquals("qs", request["source"]!!.jsonPrimitive.content)
        assertEquals("qs", info["source"]!!.jsonPrimitive.content)
        assertEquals(wireId, info["id"]!!.jsonPrimitive.content)
        assertEquals(raw, info["songmid"]!!.jsonPrimitive.content)
        assertEquals(raw, info["meta"]!!.jsonObject["songId"]!!.jsonPrimitive.content)
        assertFalse(info.toString().contains("_lx_soda_"))
        respond(bridge, sent.last(), buildJsonObject { put("url", "https://example.invalid/fixture") })
        assertEquals("https://example.invalid/fixture", url.await().getOrThrow())

        val picture = async { bridge.getPic(track) }
        runCurrent()
        assertEquals("qs", sent.last()["data"]!!.jsonObject["source"]!!.jsonPrimitive.content)
        respond(bridge, sent.last(), JsonPrimitive("https://example.invalid/fixture.png"))
        assertEquals("https://example.invalid/fixture.png", picture.await().getOrThrow())
        bridge.destroy()
    }

    @Test fun noBlindAliasChangeForDualDeclarationOrLegacySd() = runTest {
        val sent = mutableListOf<JsonObject>()
        val dual = bridge("dual", mapOf(
            "sd" to declaration("searchMusic"),
            "qs" to declaration("searchMusic", "musicUrl"),
        ), sent)
        val soda = SodaSource({ true }, { dual })
        val search = async { soda.searchMusic("fixture", 1, 30) }
        runCurrent()
        assertEquals("sd", sent.single()["data"]!!.jsonObject["source"]!!.jsonPrimitive.content)
        respond(dual, sent.single(), songDto())
        val track = search.await().getOrThrow().list.single()
        assertEquals("sd_$raw", track.id)
        assertTrue(dual.getMusicUrl(track, "flac").isFailure)
        assertEquals(1, sent.size) // no fallback to qs
        val qOnly = bridge("qs-only", mapOf("qs" to declaration("musicUrl")), sent)
        val legacy = MusicInfo("sd_$raw", "Legacy", "", "sd", meta = MusicInfoMetaOnline(raw, ""))
        assertTrue(qOnly.getMusicUrl(legacy, "flac").isFailure)
        assertTrue(qOnly.getMusicUrl(legacy.copy(source = "qs", id = "qs_$raw"), "flac").isFailure)
        assertEquals(1, sent.size)
    }

    @Test fun explicitAliasProvenanceSurvivesStorageAndRejectsCrossScriptOrTamperedIdentity() = runTest {
        val origin = SodaTrackOrigin("fixture-A", "qs", raw, wireId)
        val alias = MusicInfo("qs_$raw", "Fixture", "", "qs",
            meta = MusicInfoMetaOnline(raw, "", extra = origin.asExtra()))
        val canonical = alias.canonicalizeSodaAlias()
        assertEquals("sd", canonical.source)
        assertEquals(origin.canonicalId(), canonical.id)
        val restored = Json.decodeFromString<MusicInfo>(Json.encodeToString(MusicInfo.serializer(), canonical))
        assertEquals(canonical, restored)
        assertEquals(listOf(canonical), listOf(alias, canonical).canonicalizeSodaList())
        val sent = mutableListOf<JsonObject>()
        val other = bridge("fixture-B", mapOf("qs" to declaration("musicUrl"), "sd" to declaration("musicUrl")), sent)
        assertTrue(other.getMusicUrl(restored, "flac").isFailure)
        val damaged = alias.copy(meta = (alias.meta as MusicInfoMetaOnline).copy(songId = "different"))
        assertEquals("qs", damaged.canonicalizeSodaAlias().source)
        assertFalse(damaged.hasUsableSodaIdentity())
        val same = bridge("fixture-A", mapOf("qs" to declaration("musicUrl")), sent)
        assertTrue(same.getMusicUrl(damaged, "flac").isFailure)
        assertTrue(same.getMusicUrl(canonical.copy(meta = MusicInfoMetaOnline(raw, "")), "flac").isFailure)
        assertTrue(sent.isEmpty())
    }

    @Test fun catalogReferenceBindsScriptAliasKindAndRawIdWithoutGuessing() = runTest {
        val pending = mutableListOf<JsonObject>()
        val bridge = bridge("fixture-A", mapOf("qs" to declaration("searchSongList", "getSongListDetail")), pending)
        val soda = SodaSource({ true }, { bridge })
        val search = async { soda.searchSongList("Fixture", 1) }
        runCurrent()
        respond(bridge, pending.single(), Json.parseToJsonElement("""{"list":[{"id":"$raw","name":"Synthetic list"}],"page":1}"""))
        val item = search.await().getOrThrow().single()
        val ref = SodaCatalogRef.decode(item.id)!!
        assertEquals("qs", ref.route.wireSource)
        assertEquals(raw, ref.rawId)
        assertEquals("sd", item.source)
        assertTrue(soda.getSongListDetail(raw, 1, 20).isFailure) // unproven raw ID
        assertTrue(soda.getLeaderboardDetail(item.id, 1, 20).isFailure) // wrong reference kind
        assertEquals(1, pending.size)

        val detail = async { soda.getSongListDetail(item.id, 1, 20) }
        runCurrent()
        val req = pending.last()["data"]!!.jsonObject
        assertEquals("qs", req["source"]!!.jsonPrimitive.content)
        assertEquals(raw, req["info"]!!.jsonObject["listId"]!!.jsonPrimitive.content)
        respond(bridge, pending.last(), songDto())
        assertEquals("qs", detail.await().getOrThrow().list.single().sodaTrackOrigin()?.wireSource)
        val changed = bridge("fixture-B", mapOf("qs" to declaration("getSongListDetail")), pending)
        assertTrue(SodaSource({ true }, { changed }).getSongListDetail(item.id, 1, 20).isFailure)
        assertEquals(2, pending.size)
    }

    @Test fun responseOfWrongAliasCannotSatisfyMatchingRequestKey() = runTest {
        val sent = mutableListOf<JsonObject>()
        val bridge = bridge("fixture", mapOf("qs" to declaration("searchMusic")), sent)
        val song = async { SodaSource({ true }, { bridge }).searchMusic("Fixture", 1, 20) }
        runCurrent()
        respond(bridge, sent.single(), songDto(), alias = "sd")
        assertTrue(song.await().isFailure)
    }
}
