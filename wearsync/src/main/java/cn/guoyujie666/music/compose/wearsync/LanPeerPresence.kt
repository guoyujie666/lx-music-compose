package cn.guoyujie666.music.compose.wearsync

/** The HTTP transport is stateless: saved credentials are not proof of a live peer.
 * Only authenticated activity renews this lease. Explicit disconnect clears it.
 */
internal class LanPeerPresence(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var lastSeen: Long? = null

    fun record() { lastSeen = now() }
    fun clear() { lastSeen = null }
    fun isConnected(): Boolean = lastSeen?.let { now() - it in 0..12_000L } == true
}
