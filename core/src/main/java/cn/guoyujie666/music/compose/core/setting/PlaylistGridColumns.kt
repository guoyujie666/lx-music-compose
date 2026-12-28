package cn.guoyujie666.music.compose.core.setting

/** Unknown values from old/new or manually edited backups use the adaptive default. */
fun normalizePlaylistGridColumns(value: Int?): Int = if (value == 2 || value == 3) value else 0
