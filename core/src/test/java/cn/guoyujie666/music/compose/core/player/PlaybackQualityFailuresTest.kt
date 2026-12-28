package cn.guoyujie666.music.compose.core.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQualityFailuresTest {
    @Test fun retryUnavailableOrUnusableStreamOnly() {
        for (status in listOf(401, 403, 404, 410)) {
            assertTrue(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
        assertTrue(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertTrue(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertTrue(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_DECODING_FAILED))
    }

    @Test fun networkAndResourceFailuresDoNotCauseRepeatedQualityAttempts() {
        for (status in listOf(429, 500, 503)) {
            assertFalse(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
        assertFalse(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertFalse(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(isPlaybackQualityFailure(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
    }
}
