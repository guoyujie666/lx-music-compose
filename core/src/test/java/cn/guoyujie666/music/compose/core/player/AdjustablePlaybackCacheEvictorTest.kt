package cn.guoyujie666.music.compose.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

@OptIn(UnstableApi::class)
class AdjustablePlaybackCacheEvictorTest {
    @Test
    fun convertsPersistedMbSafelyAndConsistently() {
        assertEquals(100L * 1024 * 1024, playbackCacheLimitBytes("100"))
        assertEquals(250L * 1024 * 1024, playbackCacheLimitBytes("invalid", 250))
        assertEquals(0L, playbackCacheLimitBytes("0"))
        assertEquals(0L, playbackCacheLimitBytes("-10"))
        assertEquals(2048L * 1024 * 1024, playbackCacheLimitBytes("9223372036854775807"))
    }

    @Test
    fun loweredCapacityEvictsOldestWithoutReplacingCacheAndRaisingPreservesEntries() {
        val fixture = Fixture(12)
        val first = fixture.add("a", 4, 1)
        val second = fixture.add("b", 4, 2)
        val third = fixture.add("c", 4, 3)
        fixture.touch(first, 4)
        fixture.evictor.resize(fixture.cache, 8)
        assertEquals(listOf(second), fixture.removed)
        assertEquals(setOf("a", "c"), fixture.live.map { it.key }.toSet())
        fixture.evictor.resize(fixture.cache, 20)
        fixture.add("d", 4, 5)
        assertEquals(3, fixture.live.size)
        assertTrue(fixture.live.contains(third))
    }

    @Test
    fun reservesKnownLengthAndEvictsUnknownLengthOnCommit() {
        val fixture = Fixture(10)
        val first = fixture.add("a", 4, 1)
        fixture.add("b", 4, 2)
        fixture.evictor.onStartFile(fixture.cache, "c", 0, 6)
        assertEquals(listOf(first), fixture.removed)
        fixture.add("c", 6, 3)
        fixture.evictor.onStartFile(fixture.cache, "d", 0, C.LENGTH_UNSET.toLong())
        fixture.add("d", 4, 4)
        assertEquals(setOf("c", "d"), fixture.live.map { it.key }.toSet())
        assertEquals(10L, fixture.usage)
    }

    @Test
    fun disablingClearsExistingSpansAndInFlightCommitsThenCanEnableAgain() {
        val fixture = Fixture(12)
        fixture.add("a", 4, 1)
        fixture.evictor.onStartFile(fixture.cache, "b", 0, 4)
        fixture.evictor.resize(fixture.cache, 0)
        assertEquals(0L, fixture.usage)
        fixture.add("b", 4, 2) // write started before setting was disabled
        assertEquals(0L, fixture.usage)
        fixture.evictor.resize(fixture.cache, 8)
        fixture.add("c", 4, 3)
        assertEquals(4L, fixture.usage)
    }

    @Test
    fun equalTimestampAndDifferentKeysRemainSeparate() {
        val fixture = Fixture(10)
        val first = fixture.add("a", 5, 1)
        fixture.add("b", 5, 1)
        fixture.evictor.resize(fixture.cache, 5)
        assertEquals(listOf(first), fixture.removed)
        assertEquals(5L, fixture.usage)
    }

    private class Fixture(capacity: Long) {
        val evictor = AdjustablePlaybackCacheEvictor(capacity)
        val live = mutableListOf<CacheSpan>()
        val removed = mutableListOf<CacheSpan>()
        val usage: Long get() = live.sumOf { it.length }
        // Match SimpleCache's synchronous removal callback. The span and cache
        // interfaces are real Media3 classes; no Android runtime is needed.
        val cache: Cache = Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java),
        ) { proxy, method, args ->
            check(method.name == "removeSpan") { "Unexpected Cache call: ${method.name}" }
            val span = args[0] as CacheSpan
            removed += span
            live.remove(span)
            evictor.onSpanRemoved(proxy as Cache, span)
            null
        } as Cache

        fun add(key: String, bytes: Long, time: Long): CacheSpan =
            CacheSpan(key, 0L, bytes, time, File(key)).also {
                live += it
                evictor.onSpanAdded(cache, it)
            }

        fun touch(old: CacheSpan, time: Long) {
            val new = CacheSpan(old.key, old.position, old.length, time, old.file)
            live.remove(old)
            live += new
            evictor.onSpanTouched(cache, old, new)
        }
    }
}
