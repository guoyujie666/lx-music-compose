package cn.guoyujie666.music.compose.wearsync

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class LanPairRequest(val name: String, val publicKey: String)
@Serializable
data class LanPairChallenge(val id: String, val name: String, val publicKey: String)
@Serializable
data class LanPairStatus(val state: String)
data class LanPairPrompt(val id: String, val name: String, val code: String, val confirmed: Boolean = false)

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
private fun String.unhex(): ByteArray {
    require(length in 2..512 && length % 2 == 0 && all { it in '0'..'9' || it in 'a'..'f' })
    return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
private fun randomId() = ByteArray(24).also { SecureRandom().nextBytes(it) }.hex()

/** The comparison PIN is a short authentication string, NOT the session credential. */
class LanPairKeys {
    private val key = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    val publicKey = key.public.encoded.hex()

    fun derive(peerKey: String, id: String): LanPairSecret {
        require(id.length == 48)
        val other = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerKey.unhex()))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(key.private)
        agreement.doPhase(other, true)
        val shared = agreement.generateSecret()
        fun digest(label: String): ByteArray = MessageDigest.getInstance("SHA-256").run {
            update("lx-pair-v2:$label:$id:".toByteArray(Charsets.UTF_8))
            update(shared)
            digest()
        }
        val pin = (java.nio.ByteBuffer.wrap(digest("compare")).int.toLong() and 0xffffffffL) % 1_000_000
        return LanPairSecret(pin.toString().padStart(6, '0'), digest("credential").hex(), digest("confirmation").hex())
    }
}

data class LanPairSecret(val code: String, val credential: String, val confirmation: String)

fun isLanCredential(value: String) = WearSyncCodec.isValidPairingCode(value) ||
    (value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' })

/** Only the phone's explicit local approval AND the watch's authenticated approval
 * install the new credential. A rejected or expired exchange cannot authorize data.
 */
class LanPairingHost(
    private val name: () -> String,
    private val onPaired: (String, String) -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Session(
        val challenge: LanPairChallenge,
        val remoteName: String,
        val secret: LanPairSecret,
        val expires: Long,
        var local: Boolean = false,
        var remote: Boolean = false,
        var committed: Boolean = false,
    )
    private var session: Session? = null
    private var accepting = true
    private val _prompt = MutableStateFlow<LanPairPrompt?>(null)
    val prompt = _prompt.asStateFlow()

    @Synchronized
    fun expire() {
        if (session?.let { now() >= it.expires } == true) {
            session = null
            _prompt.value = null
        }
    }

    @Synchronized
    fun begin(request: LanPairRequest): LanPairChallenge {
        expire()
        check(accepting) { "Pairing discovery is closed" }
        require(request.name.length in 1..128)
        check(session == null || session?.committed == true) { "Another pairing is pending" }
        val keys = LanPairKeys()
        val id = randomId()
        val secret = keys.derive(request.publicKey, id)
        val challenge = LanPairChallenge(id, name().take(128), keys.publicKey)
        session = Session(challenge, request.name, secret, now() + 90_000)
        _prompt.value = LanPairPrompt(id, request.name, secret.code)
        return challenge
    }

    @Synchronized
    fun decide(id: String, accept: Boolean) {
        expire()
        val s = session?.takeIf { it.challenge.id == id && !it.committed } ?: return
        if (!accept) { reset(); return }
        s.local = true
        _prompt.value = _prompt.value?.copy(confirmed = true)
        commit(s)
    }

    @Synchronized
    fun status(id: String, credential: String, decision: String): LanPairStatus {
        expire()
        val s = session?.takeIf { it.challenge.id == id } ?: return LanPairStatus("closed")
        if (!MessageDigest.isEqual(s.secret.confirmation.toByteArray(), credential.toByteArray())) {
            return LanPairStatus("closed")
        }
        if (decision == "reject" && !s.committed) { reset(); return LanPairStatus("closed") }
        if (decision == "accept") s.remote = true
        commit(s)
        return LanPairStatus(if (s.committed) "paired" else "waiting")
    }

    private fun commit(s: Session) {
        if (s.local && s.remote && !s.committed) {
            onPaired(s.secret.credential, s.remoteName)
            s.committed = true
            _prompt.value = null
        }
    }

    @Synchronized
    fun setAccepting(enabled: Boolean) {
        accepting = enabled
        if (!enabled && session?.committed != true) reset()
    }

    @Synchronized
    fun reset() { session = null; _prompt.value = null }
}
