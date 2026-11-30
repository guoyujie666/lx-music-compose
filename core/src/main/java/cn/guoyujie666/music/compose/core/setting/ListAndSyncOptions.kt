package cn.guoyujie666.music.compose.core.setting

/** Older versions exposed a third list position and appended a UI placeholder to sync history. */
internal fun storedListPosition(value: String?): String = if (value == "top") "top" else "bottom"

fun syncHistoryEntries(stored: String): List<String> = stored.splitToSequence(';')
    .map(String::trim)
    .filter { it.isNotEmpty() && it != "无标签" }
    .distinct()
    .toList()
