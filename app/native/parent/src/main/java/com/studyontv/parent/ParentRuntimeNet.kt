package com.studyontv.parent

import android.util.Base64
import com.studyontv.parent.host.ParentHostWebSocket
import com.studyontv.parent.host.ParentHostWebSocketListener
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.security.SecureRandom
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 家长端宿主受控网络、零依赖 RFC6455 WebSocket 与旧版设备静默查更原语。
 * 在 EU 仅本地版（BuildConfig.LOCAL_ONLY）下严格拒绝一切公网请求。
 */
internal object ParentRuntimeNet {
    private const val MAX_HTTP_BYTES = 4 * 1024 * 1024
    private const val MAX_WS_FRAME_BYTES = 2 * 1024 * 1024
    private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD")

    internal fun isLocalUrl(rawUrl: String): Boolean {
        val u = rawUrl.trim()
        val lower = u.lowercase(Locale.US)
        val normalized = when {
            lower.startsWith("ws://") -> "http://" + u.substring(5)
            lower.startsWith("wss://") -> "https://" + u.substring(6)
            lower.startsWith("http://") || lower.startsWith("https://") -> u
            else -> return false
        }
        val host = try {
            URL(normalized).host.trim().trimStart('[').trimEnd(']').lowercase(Locale.US)
        } catch (_: Exception) {
            return false
        }
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        return LanNet.isPrivateLanIp(host)
    }

    internal fun sanitizeHeaders(headers: JSONObject?): List<Pair<String, String>> {
        if (headers == null) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        val keys = headers.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = headers.optString(k)
            val badKey = k.isBlank() || k.any { it == '\r' || it == '\n' || it == ':' || it <= ' ' }
            val badVal = v.contains('\r') || v.contains('\n')
            if (!badKey && !badVal) out.add(k to v)
        }
        return out
    }

    internal fun shouldFollowRedirects(url: String, localOnly: Boolean = BuildConfig.LOCAL_ONLY): Boolean =
        !localOnly && !isLocalUrl(url)

    fun httpRequest(reqJson: String, localOnly: Boolean = BuildConfig.LOCAL_ONLY): String {
        val req = try { JSONObject(reqJson) } catch (_: Exception) {
            return errJson(0, "invalid request json")
        }
        val url = req.optString("url").trim()
        val method = req.optString("method", "GET").trim().uppercase(Locale.US)
        if (!url.startsWith("https://") && !url.startsWith("http://")) return errJson(0, "unsupported url scheme")
        if (method !in ALLOWED_METHODS) return errJson(0, "unsupported method")
        if (localOnly && !isLocalUrl(url)) return errJson(403, "仅本地隐私版禁止访问公网地址")
        val timeoutMs = req.optInt("timeoutMs", 12_000).coerceIn(1_000, 60_000)
        val binary = req.optBoolean("binaryResponse", false)
        var conn: HttpURLConnection? = null
        return try {
            val parsed = URL(url)
            val c = (if (isLocalUrl(url)) parsed.openConnection(Proxy.NO_PROXY) else parsed.openConnection()) as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = shouldFollowRedirects(url, localOnly)
            conn = c
            for ((k, v) in sanitizeHeaders(req.optJSONObject("headers"))) {
                c.setRequestProperty(k, v)
            }
            val bodyStr = req.optString("body", "")
            val bodyBase64 = req.optString("bodyBase64", "")
            if (method !in setOf("GET", "HEAD") && (bodyStr.isNotEmpty() || bodyBase64.isNotEmpty())) {
                c.doOutput = true
                val bytes = if (bodyBase64.isNotEmpty()) Base64.decode(bodyBase64, Base64.DEFAULT)
                else bodyStr.toByteArray(Charsets.UTF_8)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            val raw = if (stream != null) readCapped(stream, MAX_HTTP_BYTES) else ByteArray(0)
            JSONObject()
                .put("ok", status in 200..299)
                .put("status", status)
                .put("body", if (binary) "" else String(raw, Charsets.UTF_8))
                .put("bodyBase64", if (binary) Base64.encodeToString(raw, Base64.NO_WRAP) else "")
                .toString()
        } catch (e: Exception) {
            errJson(0, (e.message ?: e.javaClass.simpleName).take(160))
        } finally {
            conn?.disconnect()
        }
    }

    /** 静默替局域网旧版设备触发一次 `/api/update/check`，禁止重定向与代理泄令牌，不抛异常、不阻塞主线程。 */
    fun triggerDeviceUpdateCheck(
        baseUrl: String,
        token: String = "",
        localOnly: Boolean = BuildConfig.LOCAL_ONLY
    ): Boolean {
        if (localOnly) return false
        val clean = baseUrl.trim().trimEnd('/')
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        val cleanToken = token.trim()
        if (cleanToken.contains('\r') || cleanToken.contains('\n')) return false
        var conn: HttpURLConnection? = null
        return try {
            val target = URL("$clean/api/update/check")
            val c = (if (isLocalUrl(clean)) target.openConnection(Proxy.NO_PROXY) else target.openConnection()) as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 3_000
            c.readTimeout = 4_000
            c.instanceFollowRedirects = false
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (cleanToken.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $cleanToken")
            conn = c
            c.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            c.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    fun openWebSocket(
        url: String,
        headersJson: String,
        listener: ParentHostWebSocketListener,
        localOnly: Boolean = BuildConfig.LOCAL_ONLY
    ): ParentHostWebSocket? {
        val clean = url.trim()
        val uri = try { URI(clean) } catch (_: Exception) {
            listener.onFailure("invalid websocket url"); return null
        }
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "ws" && scheme != "wss") {
            listener.onFailure("unsupported websocket scheme"); return null
        }
        if (localOnly && !isLocalUrl(clean)) {
            listener.onFailure("仅本地隐私版禁止建立公网长连接"); return null
        }
        val headers = try { JSONObject(headersJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
        return SimpleWebSocket(uri, scheme == "wss", headers, listener).also { it.connectAsync() }
    }

    private fun readCapped(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            require(total <= maxBytes) { "response exceeds limit" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun errJson(status: Int, message: String): String =
        JSONObject().put("ok", false).put("status", status).put("error", message).toString()

    private class SimpleWebSocket(
        private val uri: URI,
        private val tls: Boolean,
        private val headers: JSONObject,
        private val listener: ParentHostWebSocketListener
    ) : ParentHostWebSocket {
        private val writeLock = Any()
        private val rng = SecureRandom()
        @Volatile private var socket: Socket? = null
        @Volatile private var out: OutputStream? = null
        @Volatile private var closed = false

        fun connectAsync() {
            Thread({ runLoop() }, "sotv-parent-ws").apply { isDaemon = true }.start()
        }

        private fun runLoop() {
            val host = uri.host ?: run { listener.onFailure("missing host"); return }
            val port = if (uri.port > 0) uri.port else if (tls) 443 else 80
            val path = (uri.rawPath.orEmpty().ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" }.orEmpty())
            if (path.contains('\r') || path.contains('\n')) {
                listener.onFailure("invalid websocket path"); return
            }
            val sock = try {
                val raw = Socket(Proxy.NO_PROXY)
                raw.connect(InetSocketAddress(host, port), 10_000)
                if (tls) {
                    val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
                    ssl.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
                        try { ssl.close() } catch (_: Exception) { }
                        throw SSLPeerUnverifiedException("hostname mismatch: $host")
                    }
                    ssl
                } else raw
            } catch (e: Exception) {
                listener.onFailure((e.message ?: e.javaClass.simpleName).take(160)); return
            }
            socket = sock
            try {
                sock.soTimeout = 60_000
                val output = sock.getOutputStream()
                out = output
                val input = BufferedInputStream(sock.getInputStream())
                val keyBytes = ByteArray(16).also { rng.nextBytes(it) }
                val wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
                val req = StringBuilder()
                    .append("GET ").append(path).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(host).append(if ((tls && port != 443) || (!tls && port != 80)) ":$port" else "").append("\r\n")
                    .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                    .append("Sec-WebSocket-Key: ").append(wsKey).append("\r\nSec-WebSocket-Version: 13\r\n")
                for ((k, v) in sanitizeHeaders(headers)) {
                    req.append(k).append(": ").append(v).append("\r\n")
                }
                req.append("\r\n")
                output.write(req.toString().toByteArray(Charsets.UTF_8))
                output.flush()
                val statusLine = readLine(input)
                if (!statusLine.contains(" 101 ")) {
                    listener.onFailure("ws handshake failed: ${statusLine.take(80)}")
                    closeQuietly(); return
                }
                while (readLine(input).isNotEmpty()) { }
                sock.soTimeout = 0
                listener.onOpen()
                readFrames(input)
            } catch (e: Exception) {
                if (!closed) listener.onFailure((e.message ?: e.javaClass.simpleName).take(160))
            } finally {
                closeQuietly()
            }
        }

        private fun readLine(input: InputStream): String {
            val outBuf = ByteArrayOutputStream()
            var prev = -1
            while (true) {
                val b = input.read()
                if (b < 0) throw EOFException("eof during handshake")
                if (b == '\n'.code && prev == '\r'.code) {
                    val arr = outBuf.toByteArray()
                    return String(arr, 0, (arr.size - 1).coerceAtLeast(0), Charsets.UTF_8)
                }
                outBuf.write(b)
                prev = b
            }
        }

        private fun readFully(input: InputStream, dst: ByteArray) {
            var off = 0
            while (off < dst.size) {
                val n = input.read(dst, off, dst.size - off)
                if (n < 0) throw EOFException("ws eof")
                off += n
            }
        }

        private fun readFrames(input: InputStream) {
            while (!closed) {
                val b0 = input.read()
                if (b0 < 0) break
                val b1 = input.read()
                if (b1 < 0) break
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) {
                    val ext = ByteArray(2).also { readFully(input, it) }
                    len = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
                } else if (len == 127L) {
                    val ext = ByteArray(8).also { readFully(input, it) }
                    len = 0L
                    for (i in 0..7) len = (len shl 8) or (ext[i].toLong() and 0xFFL)
                }
                if (len < 0L || len > MAX_WS_FRAME_BYTES) { close(1009, "frame too large"); break }
                val mask = if (masked) ByteArray(4).also { readFully(input, it) } else null
                val payload = ByteArray(len.toInt()).also { readFully(input, it) }
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                when (opcode) {
                    0x1 -> listener.onText(String(payload, Charsets.UTF_8))
                    0x2 -> listener.onBinary(payload)
                    0x8 -> {
                        val code = if (payload.size >= 2) ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF) else 1000
                        val reason = if (payload.size > 2) String(payload, 2, payload.size - 2, Charsets.UTF_8) else ""
                        closed = true
                        listener.onClosed(code, reason)
                        break
                    }
                    0x9 -> sendFrame(0xA, payload)
                }
            }
        }

        private fun sendFrame(opcode: Int, payload: ByteArray): Boolean = synchronized(writeLock) {
            val output = out ?: return false
            if (closed) return false
            try {
                val frame = ByteArrayOutputStream(payload.size + 14)
                frame.write(0x80 or (opcode and 0x0F))
                when {
                    payload.size <= 125 -> frame.write(0x80 or payload.size)
                    payload.size <= 65535 -> {
                        frame.write(0x80 or 126)
                        frame.write((payload.size shr 8) and 0xFF)
                        frame.write(payload.size and 0xFF)
                    }
                    else -> {
                        frame.write(0x80 or 127)
                        val l = payload.size.toLong()
                        for (i in 7 downTo 0) frame.write(((l shr (i * 8)) and 0xFFL).toInt())
                    }
                }
                val mask = ByteArray(4).also { rng.nextBytes(it) }
                frame.write(mask)
                val masked = ByteArray(payload.size) { i -> (payload[i].toInt() xor mask[i and 3].toInt()).toByte() }
                frame.write(masked)
                output.write(frame.toByteArray())
                output.flush()
                true
            } catch (_: Exception) {
                false
            }
        }

        override fun sendText(text: String): Boolean = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
        override fun sendBinary(data: ByteArray): Boolean = sendFrame(0x2, data)

        override fun close(code: Int, reason: String) {
            if (closed) return
            val reasonBytes = reason.toByteArray(Charsets.UTF_8)
            val body = ByteArray(2 + reasonBytes.size)
            body[0] = ((code shr 8) and 0xFF).toByte()
            body[1] = (code and 0xFF).toByte()
            System.arraycopy(reasonBytes, 0, body, 2, reasonBytes.size)
            sendFrame(0x8, body)
            closed = true
            closeQuietly()
        }

        private fun closeQuietly() {
            closed = true
            try { socket?.close() } catch (_: Exception) { }
            socket = null
            out = null
        }
    }
}
