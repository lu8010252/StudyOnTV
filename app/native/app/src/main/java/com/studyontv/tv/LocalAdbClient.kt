package com.studyontv.tv

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * 设备本机回环（127.0.0.1）纯 Kotlin 零依赖 ADB 客户端：
 * - 仅允许连接本机 127.0.0.1，绝不对外发起任何公网或跨机连接（EU Local-Only 安全）；
 * - 内置 AOSP 格式 RSA-2048 密钥对生成与持久化，首次连接由本机 adbd 弹授权框点一次「一律允许」后长期生效；
 * - 复用持久 TCP 会话，确保遥控器按键响应在毫秒级。
 */
internal class LocalAdbClient private constructor(
    private val socket: Socket,
    private val input: InputStream,
    private val output: OutputStream,
    private val peerVersion: Int
) : Closeable {

    private data class Packet(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    private var nextLocalId = 1

    @Synchronized
    fun shell(command: String, timeoutMs: Int = 10_000, maxBytes: Int = DEFAULT_MAX_BYTES): String {
        socket.soTimeout = timeoutMs
        val localId = nextLocalId++
        writePacket(output, Packet(A_OPEN, localId, 0, "shell:$command\u0000".toByteArray(Charsets.UTF_8)))
        val remoteId = awaitStreamOpen(localId)
        val out = ByteArrayOutputStream()
        while (true) {
            val pkt = readPacket(input, peerVersion)
            when (pkt.command) {
                A_WRTE -> {
                    if (pkt.arg1 == localId) {
                        if (out.size() < maxBytes) {
                            val remain = maxBytes - out.size()
                            out.write(pkt.payload, 0, minOf(pkt.payload.size, remain))
                        }
                        writePacket(output, Packet(A_OKAY, localId, pkt.arg0, EMPTY))
                    } else {
                        writePacket(output, Packet(A_CLSE, pkt.arg1, pkt.arg0, EMPTY))
                    }
                }
                A_CLSE -> {
                    if (pkt.arg1 == localId) {
                        writePacket(output, Packet(A_CLSE, localId, remoteId, EMPTY))
                        break
                    }
                }
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * 打开一条持久交互式 ADB Shell 通道，供常驻 [AdbInputDaemon] 复用同一进程毫秒级收发指令。
     * 注意：调用方应为交互通道建立独立的 [LocalAdbClient] 连接，避免与截屏 / dumpsys 争抢同一 socket。
     */
    inner class InteractiveShell internal constructor(
        private val localId: Int,
        private val remoteId: Int
    ) : Closeable {
        private val lineBuf = StringBuilder()
        private var closed = false

        @Synchronized
        fun awaitReady(timeoutMs: Int = 4_000) {
            val line = readUntilLine(timeoutMs) { it.startsWith("@READY") || it.startsWith("@FAIL") }
            if (!line.startsWith("@READY")) {
                throw IOException("输入守护启动失败：$line")
            }
        }

        @Synchronized
        fun exchange(commandLine: String, seq: Long, timeoutMs: Int = 3_000): String {
            if (closed) throw IOException("交互通道已关闭")
            socket.soTimeout = timeoutMs
            writePacket(output, Packet(A_WRTE, localId, remoteId, "$commandLine\n".toByteArray(Charsets.UTF_8)))
            val prefix = "@$seq "
            val line = readUntilLine(timeoutMs) { it.startsWith(prefix) }
            val body = line.substring(prefix.length)
            if (body.startsWith("ERR")) throw IOException(body)
            return body
        }

        private fun readUntilLine(timeoutMs: Int, match: (String) -> Boolean): String {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                extractMatchedLine(match)?.let { return it }
                val remain = (deadline - System.currentTimeMillis()).toInt()
                if (remain <= 0) throw SocketTimeoutException("等待输入守护响应超时")
                socket.soTimeout = remain
                val pkt = readPacket(input, peerVersion)
                when (pkt.command) {
                    A_OKAY -> Unit // 客户端写包的流控确认，继续等待守护进程回包
                    A_WRTE -> {
                        if (pkt.arg1 == localId) {
                            writePacket(output, Packet(A_OKAY, localId, pkt.arg0, EMPTY))
                            if (pkt.payload.isNotEmpty()) {
                                lineBuf.append(String(pkt.payload, Charsets.UTF_8))
                                if (lineBuf.length > 65536) lineBuf.delete(0, lineBuf.length - 8192)
                            }
                        } else {
                            writePacket(output, Packet(A_CLSE, pkt.arg1, pkt.arg0, EMPTY))
                        }
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId) {
                            closed = true
                            try { writePacket(output, Packet(A_CLSE, localId, remoteId, EMPTY)) } catch (_: Exception) { }
                            throw EOFException("输入守护已退出")
                        }
                    }
                }
            }
        }

        private fun extractMatchedLine(match: (String) -> Boolean): String? {
            while (true) {
                val nl = lineBuf.indexOf("\n")
                if (nl < 0) return null
                val line = lineBuf.substring(0, nl).trim()
                lineBuf.delete(0, nl + 1)
                if (match(line)) return line
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            try { writePacket(output, Packet(A_CLSE, localId, remoteId, EMPTY)) } catch (_: Exception) { }
            this@LocalAdbClient.close()
        }
    }

    @Synchronized
    fun openInteractiveShell(command: String, timeoutMs: Int = 4_000): InteractiveShell {
        socket.soTimeout = timeoutMs
        val localId = nextLocalId++
        writePacket(output, Packet(A_OPEN, localId, 0, "shell:$command\u0000".toByteArray(Charsets.UTF_8)))
        val remoteId = awaitStreamOpen(localId)
        return InteractiveShell(localId, remoteId)
    }

    private fun awaitStreamOpen(localId: Int): Int {
        while (true) {
            val pkt = readPacket(input, peerVersion)
            when (pkt.command) {
                A_OKAY -> if (pkt.arg1 == localId) return pkt.arg0
                A_CLSE -> if (pkt.arg1 == localId) throw IOException("本机 ADB 拒绝打开通道，请确认已允许调试")
                A_WRTE -> writePacket(output, Packet(A_CLSE, pkt.arg1, pkt.arg0, EMPTY))
            }
        }
    }

    override fun close() {
        try { socket.close() } catch (_: Exception) { }
    }

    companion object {
        private const val LOOPBACK = "127.0.0.1"
        private const val USER_HOST = "remote@studyontv"
        private const val A_CNXN = 0x4e584e43
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_AUTH = 0x48545541
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3
        private const val ADB_VERSION = 0x01000000
        private const val ADB_VERSION_SKIP_CHECKSUM = 0x01000001
        private const val CLIENT_MAX_PAYLOAD = 256 * 1024
        private const val MAX_FRAME_PAYLOAD = 1024 * 1024
        const val DEFAULT_MAX_BYTES = 1024 * 1024
        private const val MODULUS_SIZE = 256
        private const val MODULUS_WORDS = 64
        private const val PUBKEY_STRUCT_BYTES = 4 + 4 + MODULUS_SIZE * 2 + 4
        private val EMPTY = ByteArray(0)
        private val SHA1_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )
        private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        fun connectLoopback(
            context: Context,
            port: Int,
            connectTimeoutMs: Int = 2_500,
            authWaitMs: Int = 4_500,
            onWaitingApproval: () -> Unit = {}
        ): LocalAdbClient {
            require(port in 1024..65535) { "ADB 端口需在 1024–65535 之间" }
            val keyPair = loadOrCreateKeyPair(context)
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(LOOPBACK, port), connectTimeoutMs)
                socket.soTimeout = 3_500
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                writePacket(output, Packet(A_CNXN, ADB_VERSION, CLIENT_MAX_PAYLOAD, "host::\u0000".toByteArray(Charsets.UTF_8)))
                var triedSig = false
                var sentPub = false
                while (true) {
                    val pkt = try {
                        readPacket(input, ADB_VERSION_SKIP_CHECKSUM)
                    } catch (e: SocketTimeoutException) {
                        if (sentPub) throw WaitingApprovalException("请在电视屏幕上点「一律允许」后重试")
                        throw IOException("连接本机 ADB 超时，请确认已开启网络调试", e)
                    } catch (e: EOFException) {
                        throw IOException("本机 ADB 断开了连接", e)
                    }
                    when (pkt.command) {
                        A_CNXN -> return LocalAdbClient(socket, input, output, pkt.arg0)
                        A_AUTH -> {
                            if (pkt.arg0 != AUTH_TOKEN) throw IOException("ADB 认证协议异常")
                            if (!triedSig) {
                                triedSig = true
                                val sig = signToken(keyPair.private as RSAPrivateKey, pkt.payload)
                                writePacket(output, Packet(A_AUTH, AUTH_SIGNATURE, 0, sig))
                            } else if (!sentPub) {
                                sentPub = true
                                onWaitingApproval()
                                socket.soTimeout = authWaitMs
                                val pub = formatAndroidPublicKey(keyPair.public as RSAPublicKey, USER_HOST)
                                writePacket(output, Packet(A_AUTH, AUTH_RSAPUBLICKEY, 0, pub))
                            } else {
                                throw IOException("设备拒绝了 ADB 授权")
                            }
                        }
                        else -> throw IOException("ADB 握手收到非预期指令")
                    }
                }
            } catch (e: Exception) {
                try { socket.close() } catch (_: Exception) { }
                throw e
            }
        }

        class WaitingApprovalException(message: String) : IOException(message)

        @Synchronized
        private fun loadOrCreateKeyPair(context: Context): KeyPair {
            val dir = File(context.filesDir, "local_adb_key").apply { mkdirs() }
            val privFile = File(dir, "adb_rsa.pkcs8")
            val pubFile = File(dir, "adb_rsa.x509")
            if (privFile.isFile && pubFile.isFile) {
                try {
                    val kf = KeyFactory.getInstance("RSA")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes())) as RSAPrivateKey
                    val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes())) as RSAPublicKey
                    if (pub.modulus.bitLength() == 2048) return KeyPair(pub, priv)
                } catch (_: Exception) { }
            }
            val gen = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            val kp = gen.generateKeyPair()
            try {
                privFile.writeBytes(kp.private.encoded)
                privFile.setReadable(false, false); privFile.setReadable(true, true)
                privFile.setWritable(false, false); privFile.setWritable(true, true)
                pubFile.writeBytes(kp.public.encoded)
                pubFile.setReadable(false, false); pubFile.setReadable(true, true)
            } catch (_: Exception) { }
            return kp
        }

        internal fun formatAndroidPublicKey(pub: RSAPublicKey, userHost: String): ByteArray {
            val mod = pub.modulus
            val exp = pub.publicExponent.toInt()
            val r32 = BigInteger.ONE.shiftLeft(32)
            val n0inv = r32.subtract(mod.mod(r32).modInverse(r32))
            val rr = BigInteger.ONE.shiftLeft(MODULUS_SIZE * 8).let { it.multiply(it).mod(mod) }
            val buf = ByteBuffer.allocate(PUBKEY_STRUCT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(MODULUS_WORDS)
            buf.putInt(n0inv.toInt())
            buf.put(toLeBytes(mod, MODULUS_SIZE))
            buf.put(toLeBytes(rr, MODULUS_SIZE))
            buf.putInt(exp)
            val b64 = encodeB64(buf.array())
            return "$b64 $userHost\u0000".toByteArray(Charsets.UTF_8)
        }

        internal fun signToken(priv: RSAPrivateKey, token: ByteArray): ByteArray {
            require(token.size == 20) { "ADB token 长度应为 20" }
            val sig = Signature.getInstance("NONEwithRSA")
            sig.initSign(priv)
            sig.update(SHA1_PREFIX)
            sig.update(token)
            return sig.sign()
        }

        private fun toLeBytes(value: BigInteger, len: Int): ByteArray {
            val out = ByteArray(len)
            val be = value.toByteArray()
            var s = be.size - 1; var d = 0
            while (s >= 0 && d < len) out[d++] = be[s--]
            return out
        }

        private fun encodeB64(input: ByteArray): String {
            val sb = StringBuilder(((input.size + 2) / 3) * 4)
            var i = 0
            while (i < input.size) {
                val b0 = input[i].toInt() and 0xFF
                val has1 = i + 1 < input.size; val has2 = i + 2 < input.size
                val b1 = if (has1) input[i + 1].toInt() and 0xFF else 0
                val b2 = if (has2) input[i + 2].toInt() and 0xFF else 0
                sb.append(B64[b0 ushr 2])
                sb.append(B64[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                sb.append(if (has1) B64[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                sb.append(if (has2) B64[b2 and 0x3F] else '=')
                i += 3
            }
            return sb.toString()
        }

        private fun checksum(data: ByteArray): Int {
            var sum = 0; for (b in data) sum += (b.toInt() and 0xFF); return sum
        }

        private fun writePacket(out: OutputStream, pkt: Packet) {
            val hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(pkt.command).putInt(pkt.arg0).putInt(pkt.arg1)
                .putInt(pkt.payload.size).putInt(checksum(pkt.payload)).putInt(pkt.command xor -1).array()
            out.write(hdr)
            if (pkt.payload.isNotEmpty()) out.write(pkt.payload)
            out.flush()
        }

        private fun readPacket(input: InputStream, negotiatedVersion: Int): Packet {
            val hdr = readFully(input, 24)
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = bb.int; val a0 = bb.int; val a1 = bb.int
            val len = bb.int; val chk = bb.int; val magic = bb.int
            if (magic != (cmd xor -1)) throw IOException("非 ADB 服务响应")
            if (len !in 0..MAX_FRAME_PAYLOAD) throw IOException("ADB 包长度异常：$len")
            val payload = if (len == 0) EMPTY else readFully(input, len)
            val skip = chk == 0 && negotiatedVersion >= ADB_VERSION_SKIP_CHECKSUM
            if (!skip && checksum(payload) != chk) throw IOException("ADB 包校验失败")
            return Packet(cmd, a0, a1, payload)
        }

        private fun readFully(input: InputStream, len: Int): ByteArray {
            val out = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(out, off, len - off)
                if (n < 0) throw EOFException("ADB 连接已关闭")
                off += n
            }
            return out
        }
    }
}
