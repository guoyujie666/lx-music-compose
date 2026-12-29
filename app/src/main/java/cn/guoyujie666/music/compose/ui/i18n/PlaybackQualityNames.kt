package cn.guoyujie666.music.compose.ui.i18n

import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality

/** Full names match the Wear quality settings/menu; the stored IDs remain unchanged. */
internal fun playbackQualityDisplayName(quality: Quality): String = when (quality) {
    KnownQualities._128K -> "128k ${Strings.get("quality_standard")}"
    KnownQualities._192K -> "192k ${Strings.get("quality_high")}"
    KnownQualities._320K -> "320k ${Strings.get("quality_hq")}"
    KnownQualities.FLAC -> "FLAC ${Strings.get("quality_lossless")}"
    KnownQualities.FLAC_24BIT -> "FLAC Hi-Res"
    else -> Strings.get("quality")
}
