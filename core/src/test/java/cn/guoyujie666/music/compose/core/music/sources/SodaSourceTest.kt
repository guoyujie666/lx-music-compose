package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SodaSourceTest {
    private fun bridge(
        actions: List<String>,
        pending: MutableList<JsonObject>,
        qualities: List<String> = listOf("320k"),
    ): UserApiSourceBridge {
        // First platform intentionally differs: SD must use its own declaration.
        val legacy = UserApiSourceInfo("Synthetic", actions = listOf("musicUrl"), qualitys = listOf("flac24bit"))
        val sd = UserApiSourceInfo("Synthetic", actions = actions, qualitys = qualities)
        return UserApiSourceBridge("user_api_test", "Synthetic", legacy,
            UserApiInfo("test", "Synthetic", sources = mapOf("kw" to legacy, "sd" to sd)),
            "test",
        ) { action, data ->
            assertEquals("request", action)
            pending += Json.parseToJsonElement(data).jsonObject
            true
        }
    }

    private fun deliver(bridge: UserApiSourceBridge, pending: JsonObject, id: String) {
        val key = pending.getValue("requestKey").jsonPrimitive.content
        bridge.onScriptResponse(key, """{"requestKey":"$key","status":true,"result":{"source":"sd","action":"searchMusic","data":{"list":[{"songId":"$id","name":"Synthetic track"}],"total":1}}}""")
    }

    @Test fun noProviderOrUrlOnlyScriptUsesBuiltInDiscoveryWithoutSendingMetadata() = runTest {
        val pending = mutableListOf<JsonObject>()
        val bridge = bridge(listOf("musicUrl"), pending)
        val official = SodaOfficialSource(SodaOfficialApi({ _, _, _ ->
            """{"result_groups":[{"id":"tracks","data":[{"entity":{"track":{"id":"9223372036854775801","name":"Synthetic track"}}}],"has_more":false}]}"""
        }))
        val noSource = SodaSource({ false }, { null }, official = official)
        assertTrue(noSource.isEnabled)
        assertEquals("sd_9223372036854775801", noSource.searchMusic("example", 1, 30).getOrThrow().list.single().id)
        val urlOnly = SodaSource({ it == "musicUrl" }, { bridge }, official = official)
        assertTrue(urlOnly.isEnabled)
        assertEquals(1, urlOnly.searchMusic("example", 1, 30).getOrThrow().list.size)
        assertEquals(0, pending.size)
        val song = MusicInfo("sd_123", "Synthetic", "", "sd", meta = MusicInfoMetaOnline("123",""))
        assertTrue(bridge.getMusicUrl(song, "flac24bit").isFailure)
        assertEquals(0, pending.size)
    }

    @Test fun metadataDispatchPreservesTypedKeywordPageAndStringIdWithCancellation() = runTest {
        val pending = mutableListOf<JsonObject>()
        val bridge = bridge(listOf("searchMusic"), pending)
        val source = SodaSource({ it == "searchMusic" }, { bridge })
        assertTrue(source.isEnabled)
        val first = async { source.searchMusic("{literal query", 1, 30) }
        val second = async { source.searchMusic("other", 2, 20) }
        runCurrent()
        assertEquals(2, pending.size)
        val info = pending.first()["data"]!!.jsonObject["info"]!!.jsonObject
        assertEquals("{literal query", info["keyword"]!!.jsonPrimitive.content)
        assertTrue(info["keyword"]!!.jsonPrimitive.isString)
        assertFalse(info["page"]!!.jsonPrimitive.isString)
        assertEquals(1, info["page"]!!.jsonPrimitive.int)
        assertEquals(30, info["limit"]!!.jsonPrimitive.int)
        first.cancelAndJoin()
        deliver(bridge, pending[0], "9223372036854775801")
        runCurrent()
        assertFalse(second.isCompleted)
        deliver(bridge, pending[1], "9223372036854775802")
        runCurrent()
        assertEquals("sd_9223372036854775802", second.await().getOrThrow().list.single().id)
        bridge.destroy()
    }

    @Test fun optionalTagsHandleAbsentScriptAndInitializationFailureWithoutSwallowingCancellation() = runTest {
        val pending = mutableListOf<JsonObject>()
        val urlOnly = bridge(listOf("musicUrl"), pending)
        assertTrue(SodaSource({ false }, { null }).getSongListTags().getOrThrow().isEmpty())
        assertTrue(SodaSource({ false }, { urlOnly }).getSongListTags().getOrThrow().isEmpty())
        assertEquals(0, pending.size)
        val failure = IllegalStateException("Synthetic initialization failure")
        val failed = SodaSource({ true }, { throw failure }).getSongListTags()
        assertSame(failure, failed.exceptionOrNull())
        try {
            SodaSource({ true }, { throw CancellationException("Synthetic cancellation") }).getSongListTags()
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            // Expected; the Wear/phone caller must not publish a stale page.
        }
    }

    @Test fun responseOfPreviouslySelectedScriptIsDiscarded() = runTest {
        val pending = mutableListOf<JsonObject>()
        val bridge = bridge(listOf("searchMusic"), pending)
        var current = true
        val source = SodaSource({ true }, { bridge }, { current })
        val result = async { source.searchMusic("example", 1, 30) }
        runCurrent()
        current = false
        deliver(bridge, pending.single(), "123")
        runCurrent()
        assertTrue(result.await().isFailure)
    }
}
