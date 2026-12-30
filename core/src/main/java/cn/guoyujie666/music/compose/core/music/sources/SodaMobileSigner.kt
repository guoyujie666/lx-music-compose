package cn.guoyujie666.music.compose.core.music.sources

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Request profile observed in a Luna 11.1.0 search. This signs metadata requests only. */
internal object SodaMobileSigner {
    private val signKey = hex("ac1adaae95a7af94a5114ab3b3a97dd80050aa0a39314c40528caec95256c28c")
    private val argusLow = hex("f281")
    private val argusHigh = hex("616f")
    private val xorPrefix = hex("f2f7fcfff2f7fcff")
    private val argusPrefix = hex("a66ead9f7701d00c18")
    private val random = SecureRandom()

    fun query(ticket: Long): String =
        "device_platform=android&os=android&ssmix=a&cdid=5d00171e-6745-4c9b-8dfc-a8fdce3ae65a" +
            "&channel=vivo_8478_64&aid=8478&app_name=luna&version_code=100111050&version_name=11.1.0" +
            "&manifest_version_code=100111050&update_version_code=100111050&resolution=1080*2250&dpi=432" +
            "&device_type=PJF110&device_brand=OnePlus&language=zh&os_api=34&os_version=14&ac=wifi" +
            "&package=com.luna.music&hybrid_version_code=100111050&device_model=PJF110" +
            "&tz_name=Asia%2FShanghai&tz_offset=28800&output_device_type=Phone" +
            "&iid=1202197119145354&device_id=467720581219066&_rticket=$ticket&charge=1&save_power=0" +
            "&font_size=1.00&luna_apk_type=normal_apk&diversion_channel_name=vivo_8478_64" +
            "&battery=1.00&network_speed=3101&volume=0.06&brightness=0.20" +
            "&diversion_category_level_two=vivo%25E5%2595%2586%25E5%25BA%2597-%25E8%2587%25AA%25E7%2584%25B6" +
            "&is_teen_mode=0&sim_region=cn" +
            "&diversion_category_level_one=%25E5%258E%2582%25E5%2595%2586%25E5%25BA%2597-%25E8%2587%25AA%25E7%2584%25B6"

    fun extraHeaders(query: String, stub: String, seconds: Long): Map<String, String> {
        val nonce = random.nextInt(Int.MAX_VALUE)
        val ladonNonce = ByteArray(4).also(random::nextBytes)
        return mapOf("x-argus" to argus(query, stub, seconds, nonce), "x-ladon" to ladon(seconds, ladonNonce))
    }

    internal fun argus(query: String, stub: String, seconds: Long, nonce: Int): String {
        val bodyHash = sm3(if (stub.isEmpty()) ByteArray(16) else hex(stub)).copyOf(6)
        val queryHash = sm3(query.toByteArray(Charsets.UTF_8)).copyOf(6)
        val nested = Proto().apply {
            string(1, "PJF110"); string(2, "14"); string(3, "googleplay"); number(4, 1342177280)
        }.bytes()
        val payload = Proto().apply {
            number(1, 0x20200929L * 2); number(2, 2); number(3, nonce.toLong())
            string(4, "8478"); string(5, "467720581219066"); string(6, "1611921764")
            string(7, "11.1.0"); string(8, "v04.04.05-ov-android")
            number(9, 134744640); binary(10, ByteArray(8)); number(11, 0)
            number(12, (seconds * 2) and 0xffffffffL)
            binary(13, bodyHash); binary(14, queryHash); number(20, 738); binary(23, nested)
        }.bytes()
        val simonKey = sm3(signKey + argusLow + argusHigh + signKey)
        val encrypted = pkcs7(payload).copyOf().also { data ->
            for (offset in data.indices step 16) {
                val (low, high) = simon(read64(data, offset), read64(data, offset + 8), simonKey)
                write64(data, offset, low); write64(data, offset + 8, high)
            }
        }
        val mixed = xorPrefix + encrypted
        for (i in 8 until mixed.size) mixed[i] = (mixed[i].toInt() xor mixed[i % 8].toInt()).toByte()
        mixed.reverse()
        val plain = argusPrefix + mixed + argusHigh
        val aesKey = md5(signKey.copyOfRange(0, 16))
        val iv = md5(signKey.copyOfRange(16, 32))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        return base64(argusLow + cipher.doFinal(plain))
    }

    internal fun ladon(seconds: Long, nonce: ByteArray): String {
        require(nonce.size == 4)
        val keyBytes = md5(nonce + "8478".toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }.toByteArray()
        val keys = LongArray(34)
        val words = ArrayList<Long>(36)
        for (i in 0..3) words += read64(keyBytes, i * 8)
        keys[0] = words[0]
        for (i in 0 until 33) {
            val next = (java.lang.Long.rotateRight(words[i + 1], 8) + keys[i]) xor i.toLong()
            words += next
            keys[i + 1] = java.lang.Long.rotateLeft(keys[i], 3) xor next
        }
        val source = pkcs7("$seconds-1611921764-8478".toByteArray())
        for (offset in source.indices step 16) {
            var y = read64(source, offset)
            var x = read64(source, offset + 8)
            for (key in keys) {
                x = (java.lang.Long.rotateRight(x, 8) + y) xor key
                y = java.lang.Long.rotateLeft(y, 3) xor x
            }
            write64(source, offset, y); write64(source, offset + 8, x)
        }
        return base64(nonce + source)
    }

    internal fun sm3(input: ByteArray): ByteArray {
        val size = ((input.size + 9 + 63) / 64) * 64
        val padded = input.copyOf(size)
        padded[input.size] = 0x80.toByte()
        val bits = input.size.toLong() * 8
        for (i in 0..7) padded[size - 8 + i] = (bits ushr (56 - i * 8)).toByte()
        val state = intArrayOf(0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600.toInt(),
            0xa96f30bc.toInt(), 0x163138aa, 0xe38dee4d.toInt(), 0xb0fb0e4e.toInt())
        for (block in padded.indices step 64) {
            val w = IntArray(68)
            for (i in 0..15) {
                val p = block + i * 4
                w[i] = ((padded[p].toInt() and 255) shl 24) or ((padded[p + 1].toInt() and 255) shl 16) or
                    ((padded[p + 2].toInt() and 255) shl 8) or (padded[p + 3].toInt() and 255)
            }
            fun rol(value: Int, amount: Int) = Integer.rotateLeft(value, amount)
            fun p0(value: Int) = value xor rol(value, 9) xor rol(value, 17)
            fun p1(value: Int) = value xor rol(value, 15) xor rol(value, 23)
            for (i in 16..67) w[i] = p1(w[i - 16] xor w[i - 9] xor rol(w[i - 3], 15)) xor rol(w[i - 13], 7) xor w[i - 6]
            var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
            var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
            for (i in 0..63) {
                val t = if (i < 16) 0x79cc4519 else 0x7a879d8a
                val ss1 = rol(rol(a, 12) + e + rol(t, i % 32), 7)
                val ss2 = ss1 xor rol(a, 12)
                val ff = if (i < 16) a xor b xor c else (a and b) or (a and c) or (b and c)
                val gg = if (i < 16) e xor f xor g else (e and f) or (e.inv() and g)
                val tt1 = ff + d + ss2 + (w[i] xor w[i + 4])
                val tt2 = gg + h + ss1 + w[i]
                d = c; c = rol(b, 9); b = a; a = tt1
                h = g; g = rol(f, 19); f = e; e = p0(tt2)
            }
            state[0] = state[0] xor a; state[1] = state[1] xor b
            state[2] = state[2] xor c; state[3] = state[3] xor d
            state[4] = state[4] xor e; state[5] = state[5] xor f
            state[6] = state[6] xor g; state[7] = state[7] xor h
        }
        return ByteArray(32).also { out ->
            for (i in state.indices) for (j in 0..3) out[i * 4 + j] = (state[i] ushr (24 - j * 8)).toByte()
        }
    }

    private fun simon(left: Long, right: Long, keyBytes: ByteArray): Pair<Long, Long> {
        val keys = LongArray(72)
        for (i in 0..3) keys[i] = read64(keyBytes, i * 8)
        val z = 0x3dc94c3a046d678bL
        for (i in 4..71) {
            var tmp = java.lang.Long.rotateRight(keys[i - 1], 3) xor keys[i - 3]
            tmp = tmp xor java.lang.Long.rotateRight(tmp, 1)
            keys[i] = keys[i - 4].inv() xor tmp xor ((z ushr ((i - 4) % 62)) and 1L) xor 3L
        }
        var x = left; var y = right
        for (key in keys) {
            val next = x xor (java.lang.Long.rotateLeft(y, 1) and java.lang.Long.rotateLeft(y, 8)) xor
                java.lang.Long.rotateLeft(y, 2) xor key
            x = y; y = next
        }
        return x to y
    }

    private class Proto {
        private val out = ByteArrayOutputStream()
        fun number(field: Int, value: Long) { varint((field * 8).toLong()); varint(value) }
        fun string(field: Int, value: String) = binary(field, value.toByteArray(Charsets.UTF_8))
        fun binary(field: Int, data: ByteArray) { varint((field * 8 + 2).toLong()); varint(data.size.toLong()); out.write(data) }
        private fun varint(value: Long) {
            var v = value
            while (v and -128L != 0L) { out.write((v.toInt() and 127) or 128); v = v ushr 7 }
            out.write(v.toInt())
        }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun md5(data: ByteArray) = MessageDigest.getInstance("MD5").digest(data)
    private fun hex(value: String) = ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun pkcs7(data: ByteArray): ByteArray {
        val padding = 16 - data.size % 16
        return data.copyOf(data.size + padding).also { it.fill(padding.toByte(), data.size) }
    }
    private fun read64(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0..7) value = value or ((data[offset + i].toLong() and 255L) shl (i * 8))
        return value
    }
    private fun write64(data: ByteArray, offset: Int, value: Long) {
        for (i in 0..7) data[offset + i] = (value ushr (i * 8)).toByte()
    }
    private fun base64(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder((data.size + 2) / 3 * 4)
        for (i in data.indices step 3) {
            val a = data[i].toInt() and 255
            val b = if (i + 1 < data.size) data[i + 1].toInt() and 255 else 0
            val c = if (i + 2 < data.size) data[i + 2].toInt() and 255 else 0
            out.append(alphabet[a ushr 2]).append(alphabet[((a and 3) shl 4) or (b ushr 4)])
            out.append(if (i + 1 < data.size) alphabet[((b and 15) shl 2) or (c ushr 6)] else '=')
            out.append(if (i + 2 < data.size) alphabet[c and 63] else '=')
        }
        return out.toString()
    }
}
