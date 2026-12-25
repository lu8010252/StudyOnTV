package com.studyontv.tv

import android.content.Context
import android.util.Base64
import com.studyontv.host.HostWebSocket
import com.studyontv.host.HostWebSocketListener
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
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 宿主代热更内核执行的受控网络、零依赖 RFC6455 WebSocket 与本机 LanServer 回环原语。
 * 所有公网访问统一经过 LocalOnlyGuard 守卫，EU 仅本地隐私版绝不外联。
 */
internal object RuntimeHostNet {
    private const val MAX_HTTP_BYTES = 4 * 1024 * 1024
    private const val MAX_WS_FRAME_BYTES = 2 * 1024 * 1024
    private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD")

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

    internal fun shouldFollowRedirects(url: String, localOnly: Boolean = LocalOnlyGuard.enabled): Boolean =
        !localOnly && !LocalOnlyGuard.isLocalUrl(url)

    fun httpRequest(reqJson: String): String {
        val req = try { JSONObject(reqJson) } catch (_: Exception) {
            return errJson(0, "invalid request json")
        }
        val url = req.optString("url").trim()
        val method = req.optString("method", "GET").trim().uppercase(Locale.US)
        if (!url.startsWith("https://") && !url.startsWith("http://")) return errJson(0, "unsupported url scheme")
        if (method !in ALLOWED_METHODS) return errJson(0, "unsupported method")
        try {
            LocalOnlyGuard.requireLocalUrl(url, "网络请求")
        } catch (e: IllegalArgumentException) {
            return errJson(403, e.message ?: "blocked by local-only guard")
        }
        val timeoutMs = req.optInt("timeoutMs", 15_000).coerceIn(1_000, 60_000)
        val binary = req.optBoolean("binaryResponse", false)
        var conn: HttpURLConnection? = null
        return try {
            val parsed = URL(url)
            val isLocal = LocalOnlyGuard.isLocalUrl(url)
            val c = ((if (isLocal) parsed.openConnection(Proxy.NO_PROXY) else parsed.openConnection()) as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = shouldFollowRedirects(url)
            }
            conn = c
            for ((k, v) in sanitizeHeaders(req.optJSONObject("headers"))) {
                c.setRequestProperty(k, v)
            }
            val bodyBytes = when {
                req.has("bodyBase64") && req.optString("bodyBase64").isNotEmpty() ->
                    Base64.decode(req.optString("bodyBase64"), Base64.DEFAULT)
                req.has("body") && req.optString("body").isNotEmpty() ->
                    req.optString("body").toByteArray(Charsets.UTF_8)
                else -> null
            }
            if (bodyBytes != null && method != "GET" && method != "HEAD") {
                c.doOutput = true
                c.outputStream.use { it.write(bodyBytes) }
            }
            val code = c.responseCode
            val stream = if (code in 200..399) c.inputStream else c.errorStream
            val bytes = stream?.use { readCapped(it, MAX_HTTP_BYTES) } ?: ByteArray(0)
            val resHeaders = JSONObject()
            c.headerFields?.forEach { (k, v) -> if (k != null && !v.isNullOrEmpty()) resHeaders.put(k.lowercase(Locale.US), v.joinToString(", ")) }
            JSONObject()
                .put("ok", code in 200..299)
                .put("status", code)
                .put("headers", resHeaders)
                .apply {
                    if (binary) put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    else put("body", String(bytes, Charsets.UTF_8))
                }
                .toString()
        } catch (e: Exception) {
            errJson(0, (e.message ?: e.javaClass.simpleName).take(200))
        } finally {
            conn?.disconnect()
        }
    }

    /** 进程内回环调用本机 LanServer 任意 /api/ 接口，复用全部已有路由、校验与截屏能力。 */
    fun localApi(
        appCtx: Context,
        method: String,
        path: String,
        bodyJson: String,
        asParent: Boolean,
        bypassIntercept: Boolean = false
    ): String = localApiToPort(Prefs.localPort(appCtx), method, path, bodyJson, asParent, bypassIntercept)

    internal fun localApiToPort(
        port: Int,
        method: String,
        path: String,
        bodyJson: String,
        asParent: Boolean,
        bypassIntercept: Boolean = false
    ): String {
        val m = method.trim().uppercase(Locale.US)
        if (m !in ALLOWED_METHODS || !path.startsWith("/api/") || path.startsWith("//") ||
            path.any { it == '\r' || it == '\n' || it == ' ' || it == '\t' } || port !in 1..65535
        ) {
            return errJson(400, "invalid local api request")
        }
        var conn: HttpURLConnection? = null
        return try {
            val parsed = URL("http://127.0.0.1:$port$path")
            if (parsed.host != "127.0.0.1" || parsed.port != port) {
                return errJson(400, "invalid local api request")
            }
            val c = (parsed.openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                requestMethod = m
                connectTimeout = 5_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                if (asParent) setRequestProperty("Authorization", "Bearer ${AdminAuth.internalParentToken}")
                else setRequestProperty("X-Device-Token", AdminAuth.deviceToken)
                if (bypassIntercept) setRequestProperty("X-Sotv-Host-Route", "1")
            }
            conn = c
            if (bodyJson.isNotEmpty() && m != "GET" && m != "HEAD") {
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.doOutput = true
                c.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val ct = c.contentType.orEmpty()
            val stream = if (code in 200..399) c.inputStream else c.errorStream
            val bytes = stream?.use { readCapped(it, MAX_HTTP_BYTES) } ?: ByteArray(0)
            val isBinary = ct.startsWith("image/") || ct.startsWith("audio/") || ct.startsWith("application/octet-stream")
            JSONObject()
                .put("status", code)
                .put("contentType", ct)
                .apply {
                    if (isBinary) put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    else put("body", String(bytes, Charsets.UTF_8))
                }
                .toString()
        } catch (e: Exception) {
            errJson(500, (e.message ?: e.javaClass.simpleName).take(200))
        } finally {
            conn?.disconnect()
        }
    }

    fun openWebSocket(url: String, headersJson: String, listener: HostWebSocketListener): HostWebSocket? {
        val clean = url.trim()
        val uri = try { URI(clean) } catch (_: Exception) {
            listener.onFailure("invalid websocket url"); return null
        }
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "ws" && scheme != "wss") {
            listener.onFailure("unsupported websocket scheme"); return null
        }
        try {
            LocalOnlyGuard.requireLocalUrl(clean, "长连接服务")
        } catch (e: IllegalArgumentException) {
            listener.onFailure(e.message ?: "blocked by local-only guard"); return null
        }
        val headers = try { JSONObject(headersJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
        val ws = SimpleWebSocket(uri, scheme == "wss", headers, listener)
        ws.connectAsync()
        return ws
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
        private val listener: HostWebSocketListener
    ) : HostWebSocket {
        private val writeLock = Any()
        private val rng = SecureRandom()
        @Volatile private var socket: Socket? = null
        @Volatile private var out: OutputStream? = null
        @Volatile private var closed = false

        fun connectAsync() {
            Thread({ runLoop() }, "sotv-rt-ws").apply { isDaemon = true }.start()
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
                        throw javax.net.ssl.SSLPeerUnverifiedException("hostname mismatch: $host")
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
                val statusLine = readHeaderLine(input) ?: throw EOFException("handshake eof")
                if (!statusLine.contains("101")) throw IllegalStateException("ws upgrade failed: $statusLine")
                while (true) {
                    val line = readHeaderLine(input) ?: throw EOFException("header eof")
                    if (line.isEmpty()) break
                }
                sock.soTimeout = 0
                listener.onOpen()
                readFrames(input)
            } catch (e: Exception) {
                if (!closed) listener.onFailure((e.message ?: e.javaClass.simpleName).take(160))
            } finally {
                closed = true
                try { sock.close() } catch (_: Exception) { }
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
                if (len == 126L) len = ((input.read() and 0xFF) shl 8 or (input.read() and 0xFF)).toLong()
                else if (len == 127L) {
                    len = 0L
                    repeat(8) { len = (len shl 8) or (input.read() and 0xFF).toLong() }
                }
                if (len < 0 || len > MAX_WS_FRAME_BYTES) throw IllegalStateException("ws frame too large")
                val mask = if (masked) readExact(input, 4) else null
                val payload = readExact(input, len.toInt())
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                when (opcode) {
                    0x1 -> listener.onText(String(payload, Charsets.UTF_8))
                    0x2 -> listener.onBinary(payload)
                    0x8 -> {
                        val code = if (payload.size >= 2) ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF) else 1000
                        val reason = if (payload.size > 2) String(payload, 2, payload.size - 2, Charsets.UTF_8) else ""
                        closed = true
                        listener.onClosed(code, reason)
                        return
                    }
                    0x9 -> sendFrame(0xA, payload)
                }
            }
            if (!closed) {
                closed = true
                listener.onClosed(1006, "eof")
            }
        }

        override fun sendText(text: String): Boolean = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
        override fun sendBinary(data: ByteArray): Boolean = sendFrame(0x2, data)
        override fun close(code: Int, reason: String) {
            if (closed) return
            val r = reason.toByteArray(Charsets.UTF_8)
            val p = ByteArray(2 + r.size)
            p[0] = ((code ushr 8) and 0xFF).toByte()
            p[1] = (code and 0xFF).toByte()
            System.arraycopy(r, 0, p, 2, r.size)
            sendFrame(0x8, p)
            closed = true
            try { socket?.close() } catch (_: Exception) { }
        }

        private fun sendFrame(opcode: Int, payload: ByteArray): Boolean {
            if (closed) return false
            val target = out ?: return false
            val mask = ByteArray(4).also { rng.nextBytes(it) }
            val buf = ByteArrayOutputStream(payload.size + 14)
            buf.write(0x80 or (opcode and 0x0F))
            when {
                payload.size <= 125 -> buf.write(0x80 or payload.size)
                payload.size <= 65535 -> {
                    buf.write(0x80 or 126)
                    buf.write((payload.size ushr 8) and 0xFF)
                    buf.write(payload.size and 0xFF)
                }
                else -> {
                    buf.write(0x80 or 127)
                    val len = payload.size.toLong()
                    for (shift in 56 downTo 0 step 8) buf.write(((len ushr shift) and 0xFF).toInt())
                }
            }
            buf.write(mask)
            for (i in payload.indices) buf.write((payload[i].toInt() xor mask[i and 3].toInt()) and 0xFF)
            return synchronized(writeLock) {
                try { target.write(buf.toByteArray()); target.flush(); true } catch (_: Exception) { false }
            }
        }

        private fun readHeaderLine(input: InputStream): String? {
            val out = ByteArrayOutputStream()
            while (true) {
                val ch = input.read()
                if (ch < 0) return if (out.size() == 0) null else out.toString("UTF-8")
                if (ch == '\n'.code) break
                if (ch != '\r'.code) out.write(ch)
            }
            return out.toString("UTF-8")
        }

        private fun readExact(input: InputStream, n: Int): ByteArray {
            val buf = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(buf, off, n - off)
                if (r < 0) throw EOFException()
                off += r
            }
            return buf
        }
    }
}
