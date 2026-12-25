package com.studyontv.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.URI
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 端到端加密远程中继协议（sotv-relay-v1）密码学与编码原语。
 * 全链路使用 256 位随机配对密钥派生房间号、双向鉴权凭据与 AES-256-GCM 会话密钥，
 * 中继服务器仅转发不透明密文，绝不接触明文或原始密钥。
 */
object RemoteRelayCrypto {
    const val PAIR_PREFIX = "sotv1:"
    const val MAX_PAYLOAD_BYTES = 16 * 1024 * 1024
    const val CHUNK_RAW_BYTES = 262_144

    /** 默认中继地址由构建期 local.properties / RELAY_URL 注入；未配置或 EU 本地版时为空串。 */
    val DEFAULT_RELAY_URL: String = normalizeExplicitRelayUrl(BuildConfig.DEFAULT_RELAY_URL).orEmpty()

    private val rng = SecureRandom()
    private const val B64_STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val B64_URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    data class DerivedKeys(
        val rawKey: ByteArray,
        val roomId: String,
        val devAuth: String,
        val parAuth: String,
        val parAuthHash: String,
        val aesKey: ByteArray
    )

    data class ParsedPairCode(
        val rawKey: ByteArray,
        val relayUrl: String
    )

    class EphemeralEcdh {
        private val keyPair: KeyPair
        val publicKeyBytes: ByteArray
        val publicKeyBase64: String

        init {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), rng)
            keyPair = kpg.generateKeyPair()
            val pub = keyPair.public as ECPublicKey
            publicKeyBytes = encodeUncompressedP256(pub.w)
            publicKeyBase64 = encodeBase64(publicKeyBytes)
        }

        fun deriveLinkKey(roomId: String, serverPubBase64: String): ByteArray? {
            val serverPubBytes = decodeBase64(serverPubBase64) ?: return null
            if (serverPubBytes.size != 65 || serverPubBytes[0] != 0x04.toByte()) return null
            return try {
                val ownPub = keyPair.public as ECPublicKey
                val x = BigInteger(1, serverPubBytes.copyOfRange(1, 33))
                val y = BigInteger(1, serverPubBytes.copyOfRange(33, 65))
                val peerPub = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), ownPub.params))
                val ka = KeyAgreement.getInstance("ECDH")
                ka.init(keyPair.private)
                ka.doPhase(peerPub, true)
                val shared = normalize32(ka.generateSecret())
                val md = MessageDigest.getInstance("SHA-256")
                md.update("sotv-link-v2:".toByteArray(Charsets.UTF_8))
                md.update(roomId.toByteArray(Charsets.UTF_8))
                md.update(":".toByteArray(Charsets.UTF_8))
                md.update(publicKeyBytes)
                md.update(serverPubBytes)
                md.update(shared)
                md.digest()
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun encodeUncompressedP256(point: ECPoint): ByteArray {
        val out = ByteArray(65)
        out[0] = 0x04
        val x = normalize32(point.affineX.toByteArray())
        val y = normalize32(point.affineY.toByteArray())
        System.arraycopy(x, 0, out, 1, 32)
        System.arraycopy(y, 0, out, 33, 32)
        return out
    }

    private fun normalize32(src: ByteArray): ByteArray {
        if (src.size == 32) return src
        val out = ByteArray(32)
        if (src.size > 32) System.arraycopy(src, src.size - 32, out, 0, 32)
        else System.arraycopy(src, 0, out, 32 - src.size, src.size)
        return out
    }

    fun generateKeyBase64Url(): String {
        val raw = ByteArray(32)
        rng.nextBytes(raw)
        return encodeBase64Url(raw)
    }

    fun formatPairCode(
        keyBase64Url: String,
        relayUrl: String,
        defaultRelayUrl: String = DEFAULT_RELAY_URL
    ): String {
        val cleanKey = keyBase64Url.trim()
        val cleanDefault = normalizeExplicitRelayUrl(defaultRelayUrl).orEmpty()
        val cleanUrl = normalizeRelayUrl(relayUrl, cleanDefault) ?: return ""
        return if (cleanDefault.isNotEmpty() && cleanUrl == cleanDefault) {
            "$PAIR_PREFIX$cleanKey"
        } else {
            "$PAIR_PREFIX$cleanKey@$cleanUrl"
        }
    }

    fun parsePairCode(
        input: String,
        defaultRelayUrl: String = DEFAULT_RELAY_URL
    ): ParsedPairCode? {
        val trimmed = input.trim()
        if (!trimmed.startsWith(PAIR_PREFIX)) return null
        val rest = trimmed.substring(PAIR_PREFIX.length)
        val atIdx = rest.indexOf('@')
        val keyPart: String
        val urlPart: String
        if (atIdx < 0) {
            keyPart = rest.trim()
            urlPart = normalizeExplicitRelayUrl(defaultRelayUrl) ?: return null
        } else {
            keyPart = rest.substring(0, atIdx).trim()
            urlPart = normalizeRelayUrl(rest.substring(atIdx + 1), defaultRelayUrl) ?: return null
        }
        val rawKey = decodeBase64Url(keyPart) ?: return null
        if (rawKey.size != 32) return null
        return ParsedPairCode(rawKey, urlPart)
    }

    fun normalizeRelayUrl(
        raw: String?,
        defaultRelayUrl: String = DEFAULT_RELAY_URL
    ): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return normalizeExplicitRelayUrl(defaultRelayUrl)
        return normalizeExplicitRelayUrl(trimmed)
    }

    private fun normalizeExplicitRelayUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.length > 256 || trimmed.any { it.isWhitespace() || it.code < 0x20 }) return null
        val uri = try { URI(trimmed) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "ws" && scheme != "wss") return null
        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        val path = uri.rawPath.orEmpty().ifEmpty { "/ws" }
        val hostPort = if (port > 0) "$host:$port" else host
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "$scheme://$hostPort$path$query"
    }

    fun deriveKeys(rawKey: ByteArray): DerivedKeys {
        require(rawKey.size == 32) { "pair key must be 32 bytes" }
        val roomHash = sha256Tagged("sotv-relay-room-v1:", rawKey)
        val devHash = sha256Tagged("sotv-relay-dev-auth-v1:", rawKey)
        val parHash = sha256Tagged("sotv-relay-par-auth-v1:", rawKey)
        val aesKey = sha256Tagged("sotv-relay-aes256-v1:", rawKey)
        val parAuth = toLowerHex(parHash)
        val parAuthHash = toLowerHex(sha256(parAuth.toByteArray(Charsets.UTF_8)))
        return DerivedKeys(
            rawKey = rawKey,
            roomId = toLowerHex(roomHash).substring(0, 32),
            devAuth = toLowerHex(devHash),
            parAuth = parAuth,
            parAuthHash = parAuthHash,
            aesKey = aesKey
        )
    }

    fun encrypt(aesKey: ByteArray, roomId: String, direction: String, plaintext: ByteArray): String {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("$roomId:$direction".toByteArray(Charsets.UTF_8))
        val sealed = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + sealed.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(sealed, 0, combined, iv.size, sealed.size)
        return encodeBase64(combined)
    }

    fun decrypt(aesKey: ByteArray, roomId: String, direction: String, encoded: String): ByteArray? {
        val combined = decodeBase64(encoded) ?: return null
        if (combined.size < 12 + 16) return null
        return try {
            val iv = combined.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("$roomId:$direction".toByteArray(Charsets.UTF_8))
            cipher.doFinal(combined, 12, combined.size - 12)
        } catch (_: Exception) {
            null
        }
    }

    fun gzipIfSmaller(data: ByteArray, contentType: String): Pair<ByteArray, Boolean> {
        if (data.size < 1024) return data to false
        val lower = contentType.lowercase(Locale.US)
        val compressible = lower.startsWith("text/") ||
            lower.contains("json") ||
            lower.contains("javascript") ||
            lower.contains("xml") ||
            lower.contains("svg")
        if (!compressible) return data to false
        val out = ByteArrayOutputStream(data.size / 2)
        GZIPOutputStream(out).use { it.write(data) }
        val compressed = out.toByteArray()
        return if (compressed.size < data.size - 64) compressed to true else data to false
    }

    fun gunzip(data: ByteArray, maxBytes: Int = MAX_PAYLOAD_BYTES): ByteArray? = try {
        GZIPInputStream(ByteArrayInputStream(data)).use { gz ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = gz.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    } catch (_: Exception) {
        null
    }

    fun encodeBase64(data: ByteArray): String = encodeB64Internal(data, B64_STD, pad = true)
    fun encodeBase64Url(data: ByteArray): String = encodeB64Internal(data, B64_URL, pad = false)

    fun decodeBase64(input: String): ByteArray? = decodeB64Internal(input, urlSafe = false)
    fun decodeBase64Url(input: String): ByteArray? = decodeB64Internal(input, urlSafe = true)

    private fun encodeB64Internal(data: ByteArray, alphabet: String, pad: Boolean): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val has1 = i + 1 < data.size
            val has2 = i + 2 < data.size
            val b1 = if (has1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) data[i + 2].toInt() and 0xFF else 0
            sb.append(alphabet[(b0 ushr 2) and 0x3F])
            sb.append(alphabet[((b0 and 0x03) shl 4) or ((b1 ushr 4) and 0x0F)])
            if (has1) sb.append(alphabet[((b1 and 0x0F) shl 2) or ((b2 ushr 6) and 0x03)])
            else if (pad) sb.append('=')
            if (has2) sb.append(alphabet[b2 and 0x3F])
            else if (pad) sb.append('=')
            i += 3
        }
        return sb.toString()
    }

    private fun decodeB64Internal(input: String, urlSafe: Boolean): ByteArray? {
        val clean = input.trim().filter { !it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var buf = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val v = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '+' -> if (urlSafe) return null else 62
                '/' -> if (urlSafe) return null else 63
                '-' -> if (urlSafe) 62 else return null
                '_' -> if (urlSafe) 63 else return null
                else -> return null
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buf ushr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun sha256Tagged(prefix: String, data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(prefix.toByteArray(Charsets.UTF_8))
        md.update(data)
        return md.digest()
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun toLowerHex(bytes: ByteArray): String {
        val hex = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }
}
