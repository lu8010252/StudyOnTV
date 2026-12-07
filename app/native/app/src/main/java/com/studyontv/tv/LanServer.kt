package com.studyontv.tv

import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class LanServer(
    internal val context: Context,
    internal val store: LocalStore,
    private val assets: AssetManager,
    private val port: Int = 8099
) {
    companion object {
        private const val MAX_UNAUTH_BODY = 4_096
        private const val MAX_INTEGRATION_BODY = 65_536
        private const val MAX_DEVICE_BODY = 3_000_000
        private const val MAX_PARENT_BODY = 24_000_000

        /** 按 RFC 3986 路径段规则解码 UTF-8 百分号编码（保留字面 `+`，拒绝非法 `%` 序列）。 */
        internal fun decodePathSegment(raw: String): String {
            if ('%' !in raw) return raw
            val out = ByteArrayOutputStream(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '%') {
                    require(i + 2 < raw.length) { "路径参数编码无效" }
                    val hi = Character.digit(raw[i + 1], 16)
                    val lo = Character.digit(raw[i + 2], 16)
                    require(hi in 0..15 && lo in 0..15) { "路径参数编码无效" }
                    out.write((hi shl 4) or lo)
                    i += 3
                } else {
                    if (ch.code < 0x80) out.write(ch.code)
                    else out.write(ch.toString().toByteArray(Charsets.UTF_8))
                    i++
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        /** 严格按 Content-Length 读取完整请求体；若客户端中途断连导致 EOF 则抛 EOFException 中止请求。 */
        internal fun readExactBody(input: InputStream, length: Int): String {
            val buf = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(buf, read, length - read)
                if (n < 0) throw EOFException("请求体未接收完整（已读 $read / $length 字节）")
                read += n
            }
            return String(buf, 0, read, Charsets.UTF_8)
        }

        /**
         * 仅允许本机、沙盒页面或局域网私有地址来源的跨域请求，防止公网恶意网页利用浏览器 Private Network Access 探测电视接口。
         * 只做纯语法校验，绝不对未知域名发起 DNS 解析（防止 DNS Rebinding 与阻塞）。
         */
        internal fun allowedCorsOrigin(origin: String?): String? {
            if (origin == null || origin.isBlank()) return "*"
            val trimmed = origin.trim()
            if (trimmed.equals("null", ignoreCase = true)) return null
            val uri = try { URI(trimmed) } catch (_: Exception) { return null }
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.rawUserInfo != null || (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") || uri.rawQuery != null || uri.rawFragment != null) {
                return null
            }
            val host = uri.host?.lowercase(Locale.US)?.removeSurrounding("[", "]") ?: return null
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan")) {
                return trimmed
            }
            if (isPrivateIpv4Literal(host)) return trimmed
            return null
        }

        private fun isPrivateIpv4Literal(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = IntArray(4)
            for (i in 0..3) {
                val p = parts[i]
                if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' }) return false
                val v = p.toIntOrNull() ?: return false
                if (v !in 0..255) return false
                octets[i] = v
            }
            return octets[0] == 10 ||
                octets[0] == 127 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 169 && octets[1] == 254)
        }

        /** 设备令牌（学习页 WebView）仅允许调用学习状态、切换孩子与答题相关接口，禁止改动规则、题库或密码。 */
        internal fun isDeviceRouteAllowed(method: String, path: String): Boolean = when {
            method == "GET" && path == "/api/state" -> true
            method == "POST" && path in setOf(
                "/api/children/switch",
                "/api/quiz/start",
                "/api/quiz/answer",
                "/api/quiz/continue",
                "/api/quiz/review",
                "/api/quiz/skip",
                "/api/quiz/memorized",
                "/api/quiz/rate",
                "/api/event"
            ) -> true
            else -> false
        }

        internal data class ChildSwitchDecision(
            val allowed: Boolean,
            val errorCode: String? = null,
            val message: String? = null
        )

        /** 解析可选 pin 字段：未传或 null 返回 null（不改动）；传 "" 表示清空；非空返回字符串。 */
        internal fun extractOptionalPin(input: JSONObject): String? =
            if (input.has("pin") && !input.isNull("pin")) input.optString("pin", "") else null

        /**
         * 评估孩子切换权限（ST-610）：
         * - 家长端已鉴权会话直接放行；
         * - 切换到当前已激活孩子或未设密码的孩子直接放行；
         * - 电视/平板学习页切换到已设密码的其他孩子时，必须携带该孩子的切换密码（或家长主密码兜底）。
         */
        internal fun evaluateChildSwitch(
            targetId: String,
            activeId: String,
            isParent: Boolean,
            targetHasPin: Boolean,
            pin: String?,
            verifyChildPin: (String) -> Boolean,
            verifyParentPassword: (String) -> Boolean
        ): ChildSwitchDecision {
            if (isParent || targetId == activeId || !targetHasPin) {
                return ChildSwitchDecision(allowed = true)
            }
            val candidate = pin?.trim().orEmpty()
            if (candidate.isEmpty()) {
                return ChildSwitchDecision(
                    allowed = false,
                    errorCode = "child_pin_required",
                    message = "请输入该孩子的切换密码"
                )
            }
            if (verifyChildPin(candidate) || verifyParentPassword(candidate)) {
                return ChildSwitchDecision(allowed = true)
            }
            return ChildSwitchDecision(
                allowed = false,
                errorCode = "child_pin_invalid",
                message = "切换密码错误，请重试"
            )
        }

        /**
         * 统一 `/api/` 接口鉴权裁决（纯函数，便于单测直接验证家长/设备/集成令牌隔离）。
         * 返回 `null` 表示放行；否则返回 `(httpStatus, message)`。
         */
        internal fun checkApiAccess(
            method: String,
            path: String,
            deviceAccess: Boolean,
            parent: Boolean,
            integration: IntegrationAuth.Scope?
        ): Pair<Int, String>? {
            val isPublicApi = path == "/api/hello" || (method == "GET" && path.startsWith(MediaStore.PREFIX))
            if (!path.startsWith("/api/") || isPublicApi) return null
            if (!deviceAccess && !parent && integration == null) return 401 to "unauthorized"
            if (integration != null && !deviceAccess && !parent) {
                val scope = when {
                    path == "/api/state" && method == "GET" -> "read"
                    path == "/api/device" && method == "GET" -> "read"
                    path == "/api/coverage" && method == "GET" -> "read"
                    path == "/api/analytics" && method == "GET" -> "read"
                    path == "/api/remote" && method == "POST" -> "control"
                    else -> null
                } ?: return 403 to "这个接口需要家长登录"
                if ((scope == "read" && !integration.read) || (scope == "control" && !integration.control)) {
                    return 403 to "集成令牌没有这个权限"
                }
            }
            if (deviceAccess && !parent && integration == null && !isDeviceRouteAllowed(method, path)) {
                return 403 to "forbidden"
            }
            return null
        }

        internal fun formatSyncSuccessMessage(
            scopes: Set<String>,
            mode: String,
            syncedQuestions: Int,
            totalQuestions: Int
        ): String {
            val parts = mutableListOf<String>()
            if ("config" in scopes) parts.add("学习计划")
            if ("questions" in scopes) {
                val modeLabel = if (mode == "replace") "覆盖" else "合并"
                val count = if (mode == "replace") totalQuestions else syncedQuestions
                parts.add("题库（$modeLabel ${count} 题）")
            }
            if ("speech" in scopes) parts.add("朗读设置")
            if ("grading" in scopes) parts.add("AI 模型配置")
            return if (parts.isEmpty()) "同步完成" else "已同步" + parts.joinToString("、")
        }
    }

    private var socket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(if (BuildConfig.FLAVOR == "tv") 4 else 6)
    internal val router = Router()
    @Volatile private var running = false
    var boundPort: Int = port
        private set

    init { registerRoutes() }

    fun start() {
        if (running) return
        running = true
        if (!open()) Diag.error("Server", "无法监听 $port / 8090，稍后自动重试")
        PeerDiscovery.start(context, store, portProvider = { boundPort }, ipProvider = { localIp() })
        MdnsDiscovery.start(context, store, portProvider = { boundPort }, ipProvider = { localIp() })
        // 守护线程：端口被旧进程占着时抢回默认端口；监听挂死（进程被冻结、网络切换后）时重新监听
        Thread {
            var bad = 0
            while (running) {
                try { Thread.sleep(5000) } catch (e: InterruptedException) { break }
                try {
                    val s = socket
                    var needOpen = s == null || s.isClosed
                    if (!needOpen && boundPort != port) {
                        // 现在在备用端口上：默认端口能绑了就换回去（家长收藏的地址是默认端口）
                        val tmp = try { ServerSocket(port) } catch (e: Exception) { null }
                        if (tmp != null) { tmp.close(); needOpen = true }
                    }
                    if (!needOpen) {
                        bad = if (probe(boundPort)) 0 else bad + 1
                        if (bad >= 2) needOpen = true
                    }
                    if (needOpen) { bad = 0; if (open()) Diag.info("Server", "重新监听 端口=$boundPort") }
                } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; name = "lan-watch" }.start()
    }

    /** 关掉旧的、重新绑端口并起接收线程。 */
    @Synchronized
    private fun open(): Boolean {
        try { socket?.close() } catch (e: Exception) { }
        socket = null
        val p = tryBind(port) ?: tryBind(8090) ?: return false
        boundPort = p
        try {
            Prefs.setLocalPort(context, p)
            WebShell.PrefsHolder.baseUrl = Prefs.localBase(context)
        } catch (e: Exception) { }
        val s = socket!!
        Thread {
            while (running && s === socket && !s.isClosed) {
                try {
                    val client = s.accept()
                    pool.execute { handle(client) }
                } catch (e: Exception) {
                    if (s.isClosed || s !== socket) break
                    try { Thread.sleep(50) } catch (_: InterruptedException) { break }
                }
            }
        }.apply { isDaemon = true; name = "lan-accept" }.start()
        return true
    }

    private fun probe(p: Int): Boolean = try {
        Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", p), 1500) }
        true
    } catch (e: Exception) { false }

    fun stop() {
        running = false
        PeerDiscovery.stop()
        MdnsDiscovery.stop()
        try { socket?.close() } catch (_: Exception) { }
        pool.shutdownNow()
    }

    private fun tryBind(p: Int): Int? = try {
        socket = ServerSocket(p)
        p
    } catch (e: Exception) {
        null
    }

    private fun handle(client: Socket) {
        client.use { c ->
            c.tcpNoDelay = true
            c.soTimeout = 8000
            try {
                val input = BufferedInputStream(c.getInputStream())
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.US)
                val path = parts[1].substringBefore('?')
                val query = parts[1].substringAfter('?', "")

                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    if (headers.size >= 100) return reply(c.getOutputStream(), 400, "text/plain", "Too many headers".toByteArray())
                    val idx = line.indexOf(':')
                    if (idx > 0) headers[line.substring(0, idx).trim().lowercase(Locale.US)] = line.substring(idx + 1).trim()
                }

                val out = c.getOutputStream()
                val origin = headers["origin"]
                if (method == "OPTIONS") return reply(out, 204, null, null, origin = origin)

                val contentLengthRaw = headers["content-length"]
                val contentLength = if (contentLengthRaw == null) 0L else contentLengthRaw.toLongOrNull() ?: -1L
                if (contentLength < 0L) return json(out, 400, err("bad_request").put("message", "Content-Length 格式错误"), origin)
                if (contentLength > MAX_PARENT_BODY) return json(out, 413, err("payload_too_large").put("message", "请求内容过大"), origin)

                val local = c.inetAddress?.isLoopbackAddress ?: false
                val deviceAccess = local && headers["x-device-token"] == AdminAuth.deviceToken
                val token = headers["authorization"]?.removePrefix("Bearer ") ?: headers["x-admin-token"]

                val isPublicApi = path == "/api/hello" ||
                    (path == "/api/auth" && method == "POST") ||
                    (method == "GET" && path.startsWith(MediaStore.PREFIX))

                var parent = false
                var integration: IntegrationAuth.Scope? = null
                if (path.startsWith("/api/") && !isPublicApi) {
                    val adminKey = headers["x-admin-key"]
                    parent = AdminAuth.valid(token) || (adminKey != null && AdminAuth.verify(context, adminKey))
                    val integrationToken = token?.takeIf { it.startsWith("sotv_") }
                    integration = IntegrationAuth.verify(context, integrationToken)
                    if (integration != null && !deviceAccess && !parent && !IntegrationAuth.takeBudget()) {
                        return json(out, 429, err("too_many_requests").put("message", "请求太频繁，请稍后再试"), origin)
                    }
                    if (!deviceAccess && !parent && integration == null) {
                        return json(out, 401, err("unauthorized"), origin)
                    }
                }

                // 在真正分配缓冲区读请求体之前先按身份卡死体积上限，防止未登录连接用 24MB 请求打爆内存
                val maxBody = when {
                    !path.startsWith("/api/") || isPublicApi -> MAX_UNAUTH_BODY
                    parent -> MAX_PARENT_BODY
                    deviceAccess -> MAX_DEVICE_BODY
                    else -> MAX_INTEGRATION_BODY
                }
                if (contentLength > maxBody) {
                    return json(out, 413, err("payload_too_large").put("message", "请求内容过大"), origin)
                }

                val body = if (contentLength > 0L) readBody(input, contentLength.toInt()) else ""
                route(method, path, query, headers, body, out, local, deviceAccess, parent, token, integration)
            } catch (_: Exception) {
            }
        }
    }

    private fun route(
        method: String,
        path: String,
        query: String,
        headers: Map<String, String>,
        body: String,
        out: OutputStream,
        local: Boolean,
        deviceAccess: Boolean,
        parent: Boolean,
        token: String?,
        integration: IntegrationAuth.Scope?
    ) {
        val origin = headers["origin"]
        val q = try {
            if (query.isEmpty()) emptyMap() else query.split("&").associate {
                val kv = it.split("=", limit = 2)
                java.net.URLDecoder.decode(kv[0], "UTF-8") to java.net.URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
            }
        } catch (_: IllegalArgumentException) {
            return json(out, 400, err("bad_request").put("message", "请求参数格式错误"), origin)
        }

        if (path == "/api/auth" && method == "POST") {
            val input = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
            val remember = input.optBoolean("remember")
            val session = AdminAuth.login(context, input.optString("passphrase"), remember)
            return if (session == null) json(out, 401, err("管理密码错误，连续错误 5 次后需等待一分钟"), origin)
            else json(out, 200, JSONObject().put("token", session).put("expiresIn", if (remember) 30 * 86400 else 43200), origin)
        }

        checkApiAccess(method, path, deviceAccess, parent, integration)?.let { (code, message) ->
            val payload = if (code == 401) err("unauthorized")
            else if (message == "forbidden") err("forbidden")
            else err("forbidden").put("message", message)
            return json(out, code, payload, origin)
        }

        if (method != "GET") Diag.info("HTTP", "$method $path")
        val ctx = RouteContext(method, path, q, headers, body, out, local, deviceAccess, parent, token, integration)
        try {
            if (router.dispatch(ctx)) return
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (e is java.net.SocketException &&
                (msg.contains("Broken pipe", ignoreCase = true) || msg.contains("Connection reset", ignoreCase = true))
            ) {
                return
            }
            Diag.error("HTTP", "$method $path failed", e)
            return json(out, 400, JSONObject().put("error", "bad_request").put("message", e.message ?: "请求格式错误"), origin)
        }

        if (method != "GET") return json(out, 405, err("method_not_allowed"), origin)
        serveStatic(path, out, headers["accept-encoding"]?.contains("gzip") == true, headers["if-none-match"], local, origin)
    }

    /** 所有 /api 路由集中在这里登记；路径匹配顺序由 Router 保证（精确路径优先） */
    private fun registerRoutes() {
        registerDeviceRoutes()
        registerQuizRoutes()
        registerQuestionRoutes()
        registerSettingsRoutes()
        registerBackupRoutes()
        registerCustomRoutes()
        registerTvRemoteRoutes()
    }

    private val gzipCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val etag = "\"" + BuildConfig.VERSION_CODE + "-" + (try { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime } catch (_: Exception) { 0L }) + "\""

    private fun serveStatic(path: String, out: OutputStream, gzip: Boolean, ifNoneMatch: String?, local: Boolean, origin: String?) {
        val (assetPath, contentType) = when {
            path == "/practice" || path == "/practice.html" -> "web/practice.html" to "text/html; charset=utf-8"
            path == "/practice-sw.js" -> "web/practice-sw.js" to "application/javascript; charset=utf-8"
            path == "/practice.appcache" -> "web/practice.appcache" to "text/cache-manifest; charset=utf-8"
            path == "/" || path == "/index.html" -> if (local) "web/index.html" to "text/html; charset=utf-8"
            else "admin/index.html" to "text/html; charset=utf-8"
            path.startsWith("/admin/assets/") || path.startsWith("/admin/icons/") ||
                path == "/admin/manifest.webmanifest" || path == "/admin/sw.js" -> "admin" + path.removePrefix("/admin") to mime(path)
            path == "/admin" -> return reply(out, 301, null, null, mapOf("Location" to "/admin/"), origin)
            path.startsWith("/admin") -> "admin/index.html" to "text/html; charset=utf-8"
            path.startsWith("/assets/") -> "web" + path to mime(path)
            else -> if (local) "web/index.html" to "text/html; charset=utf-8" else "admin/index.html" to "text/html; charset=utf-8"
        }
        if (assetPath.contains("..")) return reply(out, 404, "text/plain; charset=utf-8", "404".toByteArray(), origin = origin)
        val hashed = Regex("-[A-Za-z0-9_-]{8}\\.(js|css)$").containsMatchIn(assetPath) || assetPath.contains("/vendor/")
        val cache = if (hashed) "public, max-age=31536000, immutable" else "no-cache"
        if (ifNoneMatch == etag) return reply(out, 304, null, null, mapOf("ETag" to etag, "Cache-Control" to cache), origin)
        try {
            val compressible = contentType.startsWith("text/") || contentType.contains("javascript") || contentType.contains("json") || contentType.contains("svg")
            val extra = mutableMapOf("ETag" to etag, "Cache-Control" to cache)
            val bytes = if (gzip && compressible) {
                extra["Content-Encoding"] = "gzip"; extra["Vary"] = "Accept-Encoding"
                gzipCache.getOrPut(assetPath) {
                    val raw = assetBytes(assetPath)
                    ByteArrayOutputStream().also { buf -> java.util.zip.GZIPOutputStream(buf).use { it.write(raw) } }.toByteArray()
                }
            } else assetBytes(assetPath)
            reply(out, 200, contentType, bytes, extra, origin)
        } catch (_: Exception) {
            reply(out, 404, "text/plain; charset=utf-8", "404".toByteArray(), origin = origin)
        }
    }

    private fun assetBytes(assetPath: String): ByteArray {
        val raw = assets.open(assetPath).use { it.readBytes() }
        if (assetPath != "admin/index.html") return raw
        val text = String(raw, Charsets.UTF_8)
        if (text.contains("<base ")) return raw
        return text.replaceFirst("<head>", "<head><base href=\"/admin/\">").toByteArray(Charsets.UTF_8)
    }

    private fun mime(path: String): String = when {
        path.endsWith(".css") -> "text/css; charset=utf-8"
        path.endsWith(".js") || path.endsWith(".mjs") -> "application/javascript; charset=utf-8"
        path.endsWith(".webmanifest") -> "application/manifest+json; charset=utf-8"
        path.endsWith(".json") -> "application/json; charset=utf-8"
        path.endsWith(".png") -> "image/png"
        path.endsWith(".jpg") -> "image/jpeg"
        path.endsWith(".webp") -> "image/webp"
        path.endsWith(".gif") -> "image/gif"
        path.endsWith(".svg") -> "image/svg+xml"
        path.endsWith(".woff2") -> "font/woff2"
        path.endsWith(".woff") -> "font/woff"
        path.endsWith(".ttf") -> "font/ttf"
        path.endsWith(".txt") -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }

    private fun crashUploadState(context: Context) = JSONObject()
        .put("consent", Prefs.crashUploadConsent(context))
        .put("endpoint", Prefs.crashEndpointStored(context))
        .put("builtInEndpoint", BuildConfig.CRASH_ENDPOINT)
        .put("hasToken", Prefs.crashToken(context).isNotBlank())
        .put("builtInToken", BuildConfig.CRASH_TOKEN.isNotBlank())
        .put("pending", CrashDetector.hasPending(context))

    internal fun json(ctx: RouteContext, code: Int, obj: JSONObject) =
        json(ctx.out, code, obj, ctx.headers["origin"])

    private fun json(out: OutputStream, code: Int, obj: JSONObject, origin: String? = null) =
        reply(out, code, "application/json; charset=utf-8", obj.toString().toByteArray(Charsets.UTF_8), origin = origin)

    internal fun err(code: String) = JSONObject().put("error", code)

    internal fun reply(
        out: OutputStream,
        code: Int,
        contentType: String?,
        bytes: ByteArray?,
        extra: Map<String, String> = emptyMap(),
        origin: String? = null
    ) {
        val body = bytes ?: ByteArray(0)
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(code).append(" ").append(reason(code)).append("\r\n")
        if (contentType != null) head.append("Content-Type: ").append(contentType).append("\r\n")
        head.append("Content-Length: ").append(body.size).append("\r\n")
        head.append("Connection: close\r\n")
        if (!extra.containsKey("Cache-Control")) head.append("Cache-Control: no-store\r\n")
        val corsOrigin = allowedCorsOrigin(origin)
        extra.forEach { (k, v) ->
            if (k.equals("Vary", ignoreCase = true) && corsOrigin != null && corsOrigin != "*") {
                head.append("Vary: ").append(v).append(", Origin\r\n")
            } else {
                head.append(k).append(": ").append(v).append("\r\n")
            }
        }
        if (corsOrigin != null) {
            head.append("Access-Control-Allow-Origin: ").append(corsOrigin).append("\r\n")
            if (corsOrigin != "*" && extra.keys.none { it.equals("Vary", ignoreCase = true) }) {
                head.append("Vary: Origin\r\n")
            }
            head.append("Access-Control-Allow-Methods: GET,POST,PUT,DELETE,OPTIONS\r\n")
            head.append("Access-Control-Allow-Headers: Content-Type,X-Admin-Token,Authorization,X-Admin-Key,X-Device-Token\r\n")
            head.append("Access-Control-Allow-Private-Network: true\r\n")
        }
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun reason(code: Int) = when (code) {
        200 -> "OK"
        204 -> "No Content"
        301 -> "Moved Permanently"
        304 -> "Not Modified"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        else -> "OK"
    }

    private fun readLine(input: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) {
                val bytes = buf.toByteArray()
                return String(bytes, 0, if (bytes.isNotEmpty() && bytes[bytes.size - 1] == '\r'.code.toByte()) bytes.size - 1 else bytes.size, Charsets.UTF_8)
            }
            if (buf.size() >= 8192) throw IllegalArgumentException("Header line too long")
            buf.write(b)
        }
    }

    private fun readBody(input: BufferedInputStream, length: Int): String = readExactBody(input, length)

    private fun probePeerHello(target: PeerDiscovery.ParsedLanHost): PeerDiscovery.PeerInfo? {
        val (code, body) = lanHttpRequest(
            target = target,
            method = "GET",
            path = "/api/hello",
            connectTimeoutMs = 2500,
            readTimeoutMs = 3000
        ) ?: return null
        if (code != 200) return null
        val obj = try { JSONObject(body) } catch (_: Exception) { return null }
        if (obj.optString("app") != "StudyOnTV") return null
        val id = obj.optString("id").trim().take(32).ifEmpty { target.host }
        val name = obj.optString("name").trim().take(32).ifEmpty { target.host }
        val version = obj.optString("version").trim().take(24)
        val isTv = obj.optBoolean("isTv", true)
        val questions = obj.optInt("questions", 0).coerceAtLeast(0)
        return PeerDiscovery.PeerInfo(
            id = id,
            name = name,
            ip = target.ip,
            port = target.port,
            version = version,
            isTv = isTv,
            questions = questions,
            lastSeenAt = System.currentTimeMillis()
        )
    }

    private fun syncToPeer(
        target: PeerDiscovery.ParsedLanHost,
        initialName: String,
        password: String,
        scopedPayload: JSONObject,
        scopes: Set<String>,
        mode: String
    ): JSONObject {
        val resolvedName = try {
            probePeerHello(target)?.name?.takeIf { it.isNotBlank() } ?: initialName
        } catch (_: Exception) {
            initialName
        }

        val authBody = JSONObject()
            .put("passphrase", password)
            .put("remember", false)
            .toString()
        val authResp = lanHttpRequest(
            target = target,
            method = "POST",
            path = "/api/auth",
            body = authBody,
            connectTimeoutMs = 3000,
            readTimeoutMs = 5000
        ) ?: return JSONObject()
            .put("host", target.host)
            .put("name", resolvedName)
            .put("ok", false)
            .put("message", "无法连接目标设备，请确认设备已开机且在同一局域网")

        if (authResp.first == 401) {
            return JSONObject()
                .put("host", target.host)
                .put("name", resolvedName)
                .put("ok", false)
                .put("message", "管理密码错误，需要输入该台设备的管理密码")
        }
        if (authResp.first !in 200..299) {
            val remoteMsg = try { JSONObject(authResp.second).optString("message") } catch (_: Exception) { "" }
            return JSONObject()
                .put("host", target.host)
                .put("name", resolvedName)
                .put("ok", false)
                .put("message", remoteMsg.ifBlank { "目标设备鉴权失败（HTTP ${authResp.first}）" })
        }
        val remoteToken = try { JSONObject(authResp.second).optString("token") } catch (_: Exception) { "" }
        if (remoteToken.isBlank()) {
            return JSONObject()
                .put("host", target.host)
                .put("name", resolvedName)
                .put("ok", false)
                .put("message", "目标设备未返回有效会话令牌")
        }

        val restoreBody = JSONObject()
            .put("backup", scopedPayload)
            .put("mode", mode)
            .put("scopes", JSONArray(scopes.sorted()))
            .toString()
        val restoreResp = lanHttpRequest(
            target = target,
            method = "POST",
            path = "/api/backup/restore",
            body = restoreBody,
            bearerToken = remoteToken,
            connectTimeoutMs = 4000,
            readTimeoutMs = 20000
        ) ?: return JSONObject()
            .put("host", target.host)
            .put("name", resolvedName)
            .put("ok", false)
            .put("message", "同步传输中断，请稍后重试")

        if (restoreResp.first !in 200..299) {
            val remoteMsg = try { JSONObject(restoreResp.second).optString("message") } catch (_: Exception) { "" }
            return JSONObject()
                .put("host", target.host)
                .put("name", resolvedName)
                .put("ok", false)
                .put("message", remoteMsg.ifBlank { "目标设备同步失败（HTTP ${restoreResp.first}）" })
        }
        val restoredJson = try { JSONObject(restoreResp.second) } catch (_: Exception) { JSONObject() }
        val syncedQ = restoredJson.optInt("syncedQuestions", restoredJson.optInt("questions", 0))
        val totalQ = restoredJson.optInt("questions", syncedQ)
        val summary = formatSyncSuccessMessage(scopes, mode, syncedQ, totalQ)
        return JSONObject()
            .put("host", target.host)
            .put("name", resolvedName)
            .put("ok", true)
            .put("message", summary)
    }

    private fun lanHttpRequest(
        target: PeerDiscovery.ParsedLanHost,
        method: String,
        path: String,
        body: String? = null,
        bearerToken: String? = null,
        connectTimeoutMs: Int = 3000,
        readTimeoutMs: Int = 5000
    ): Pair<Int, String>? {
        if (!PeerDiscovery.isPrivateLanIp(target.ip) || target.port !in 1024..65535) return null
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http", target.ip, target.port, path)
            conn = (url.openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", "application/json")
                if (!bearerToken.isNullOrEmpty()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    setFixedLengthStreamingMode(bytes.size)
                    outputStream.use { it.write(bytes) }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                stream.use { ins ->
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(4096)
                    var total = 0
                    while (total < 65_536) {
                        val n = ins.read(chunk)
                        if (n <= 0) break
                        val take = minOf(n, 65_536 - total)
                        buf.write(chunk, 0, take)
                        total += take
                    }
                    buf.toString("UTF-8")
                }
            } else ""
            code to text
        } catch (_: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) { }
        }
    }

    fun localIp(): String? = try {
        val lanIp = try {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            connectivity.allNetworks.asSequence().mapNotNull { network ->
                val caps = connectivity.getNetworkCapabilities(network)
                if (caps == null || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ||
                    !(caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))) null
                else connectivity.getLinkProperties(network)?.linkAddresses?.asSequence()
                    ?.map { it.address }?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { it.isSiteLocalAddress }?.hostAddress
            }.firstOrNull()
        } catch (_: Exception) { null }
        lanIp ?: NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint &&
                !it.name.startsWith("tun") && !it.name.startsWith("tap") && !it.name.startsWith("wg") }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    } catch (_: Exception) {
        null
    }
}
