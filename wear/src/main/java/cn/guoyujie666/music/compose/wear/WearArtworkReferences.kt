package cn.guoyujie666.music.compose.wear

private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "ape", "mp4", "m3u8")

internal fun isLocalAudioReference(value: String): Boolean = when {
    value.startsWith("content://") -> true
    value.startsWith("file://") || (value.startsWith('/') && !value.startsWith("//")) ->
        value.substringBefore('?').substringAfterLast('.').lowercase() !in setOf("jpg", "jpeg", "webp", "png", "gif", "avif")
    else -> false
}

internal fun onlineCoverUrl(value: String?): String? {
    val raw = value?.trim()?.replace("{size}", "400") ?: return null
    val url = when {
        raw.startsWith("https://") -> raw
        raw.startsWith("http://") -> "https:" + raw.removePrefix("http:")
        raw.startsWith("//") -> "https:$raw"
        else -> return null
    }
    // An older session can expose the playback URI as artwork. Never fetch a song as an image.
    val path = url.substringBefore('?').substringBefore('#')
    return url.takeUnless { path.substringAfterLast('.').lowercase() in audioExtensions || path.removePrefix("https://").isBlank() }
}
