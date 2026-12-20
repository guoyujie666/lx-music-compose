package cn.guoyujie666.music.compose.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.EOFException

@OptIn(UnstableApi::class)
class PlaybackCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = "https://audio.test/track"

    @Test
    fun qualityProbeLeavesIncompleteAudioAndMetadataIntact() {
        val cache = cache(8L, span(0, 3))
        assertFalse(validatePlaybackCache(cache, key, clearIncomplete = false))
        verify(exactly = 0) { cache.removeResource(key) }
        verify(exactly = 0) { cache.applyContentMetadataMutations(key, any()) }
    }

    @Test
    fun acceptsOnlyExactCoverageOfTheResource() {
        val cache = cache(8L, span(0, 3), span(3, 5))
        assertTrue(validatePlaybackCache(cache, key))
        verify(exactly = 0) { cache.removeResource(key) }
        verify(exactly = 0) { cache.applyContentMetadataMutations(key, any()) }
    }

    @Test
    fun rejectsTruncationAndHolesEvenWhenTheSummedLengthsMatch() {
        listOf(
            cache(8L, span(0, 3)),
            cache(8L, span(0, 3), span(4, 5)),
            cache(8L, span(0, 8, fileLength = 4)),
            cache(8L, span(0, 8).also { it.file!!.delete() }),
            cache(-1L, span(0, 8)),
        ).forEach { cache ->
            assertFalse(validatePlaybackCache(cache, key))
            verify(exactly = 1) { cache.removeResource(key) }
        }
    }

    @Test
    fun clearsLengthAndRedirectEvenWhenNoSpanWasCommitted() {
        val cache = cache(8L, hasRedirect = true)
        assertFalse(validatePlaybackCache(cache, key))
        verify(exactly = 1) {
            cache.applyContentMetadataMutations(key, match {
                it.removedValues.toSet() == setOf(ContentMetadata.KEY_CONTENT_LENGTH, ContentMetadata.KEY_REDIRECTED_URI)
            })
        }
    }

    @Test
    fun earlyEofIsAnErrorOnlyWhenUpstreamPromisedMoreBytes() {
        val spec = mockk<DataSpec>()
        val upstream = mockk<DataSource>()
        val source = LengthCheckedAudioDataSource(upstream)
        val buffer = ByteArray(8)
        every { upstream.open(spec) } returnsMany listOf(8L, 3L, C.LENGTH_UNSET.toLong())
        every { upstream.read(buffer, 0, 8) } returnsMany listOf(3, C.RESULT_END_OF_INPUT, 3, C.RESULT_END_OF_INPUT, C.RESULT_END_OF_INPUT)

        source.open(spec)
        assertEquals(3, source.read(buffer, 0, 8))
        assertThrows(EOFException::class.java) { source.read(buffer, 0, 8) }

        source.open(spec)
        assertEquals(3, source.read(buffer, 0, 8))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, 8))

        source.open(spec)
        assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, 8))
    }

    private fun span(start: Long, length: Int, fileLength: Int = length): CacheSpan =
        CacheSpan(key, start, length.toLong(), 0L, folder.newFile().apply { writeBytes(ByteArray(fileLength)) })

    private fun cache(length: Long, vararg spans: CacheSpan, hasRedirect: Boolean = false): Cache = mockk<Cache>(relaxed = true).also { cache ->
        val metadata = mockk<ContentMetadata>()
        every { metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, any<Long>()) } returns length
        every { metadata.contains(ContentMetadata.KEY_CONTENT_LENGTH) } returns (length >= 0L)
        every { metadata.contains(ContentMetadata.KEY_REDIRECTED_URI) } returns hasRedirect
        every { cache.getContentMetadata(key) } returns metadata
        every { cache.getCachedSpans(key) } returns sortedSetOf(*spans)
    }
}
