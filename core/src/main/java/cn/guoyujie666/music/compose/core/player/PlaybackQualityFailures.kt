package cn.guoyujie666.music.compose.core.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/** Retrying another format can fix an unavailable or unsupported stream, not a lost network. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun isPlaybackQualityFailure(error: PlaybackException): Boolean {
    val status = generateSequence<Throwable>(error) { it.cause }
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.responseCode
    return isPlaybackQualityFailure(error.errorCode, status)
}

internal fun isPlaybackQualityFailure(errorCode: Int, status: Int? = null): Boolean {
    if (errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
        return status != null && status in setOf(401, 403, 404, 410)
    }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> true
        else -> false
    }
}
