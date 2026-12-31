package cn.guoyujie666.music.compose.core.setting

import cn.guoyujie666.music.compose.core.model.AppSetting

/** Older versions exposed a third list position and appended a UI placeholder to sync history. */
internal fun storedListPosition(value: String?): String = if (value == "top") "top" else "bottom"

fun syncHistoryEntries(stored: String): List<String> = stored.splitToSequence(';')
    .map(String::trim)
    .filter { it.isNotEmpty() && it != "无标签" }
    .distinct()
    .toList()

/** Server Sync currently stores an IPv4 address and a port, not a verified connection. */
data class ServerSyncAddress(val host: String, val port: String) {
    val url: String get() = "http://$host:$port"
}

fun serverSyncAddress(host: String, port: String): ServerSyncAddress? {
    val parts = host.trim().split('.')
    if (parts.size != 4 || parts.any { part ->
            part.length !in 1..3 || part.any { it !in '0'..'9' } ||
                (part.toIntOrNull() ?: -1) !in 0..255
        }) return null
    val portNumber = port.trim().takeIf { it.all { char -> char in '0'..'9' } }?.toIntOrNull()
        ?: return null
    if (portNumber !in 1..65535) return null
    return ServerSyncAddress(parts.joinToString(".") { it.toInt().toString() }, portNumber.toString())
}

/** Record a deliberately saved/reselected address once, most recently used first. */
fun rememberSyncAddress(stored: String, address: String): String =
    syncHistoryEntries("$address;$stored").joinToString(";")

fun removeSyncAddress(stored: String, address: String): String =
    syncHistoryEntries(stored).filterNot { it == address }.joinToString(";")

fun AppSetting.saveServerSyncAddress(host: String, port: String): AppSetting {
    val endpoint = serverSyncAddress(host, port) ?: return this
    return copy(syncIpAddress = endpoint.host, syncPort = endpoint.port,
        syncHistory = rememberSyncAddress(syncHistory, endpoint.url))
}

/** Old builds seeded this exact pair and never wrote real connection history. */
private val legacySampleHistory = listOf("http://192.168.31.12:8088", "http://192.168.31.14:8088")

internal fun migrateLegacySyncHistory(stored: String, currentHost: String, currentPort: String): String {
    val entries = syncHistoryEntries(stored)
    // Only the untouched legacy pair is identifiable as sample data. Preserve any
    // other histories (including ones which happen to contain either sample IP).
    if (entries != legacySampleHistory) return entries.joinToString(";")
    // A currently configured address is intentional, including either original IP.
    return serverSyncAddress(currentHost, currentPort)?.url.orEmpty()
}
