package com.studyontv.runtime

import com.studyontv.host.HostBridge
import com.studyontv.host.HostWebSocket
import com.studyontv.host.HostWebSocketListener
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 电视/平板端反向加密中继客户端（运行在 `:runtime` 内，支持原地热更新）。
 * 密钥保存在 `rt_secret_remote_relay`（自动被备份导出与多设备同步脱敏过滤），
 * EU 仅本地隐私版（localOnly = true）严格禁用且绝不外联。
 */
object RuntimeRemoteRelay {
    /**
     * (二改) 远程控制关闭：不连接任何中继服务器、不生成配对码。
     * 重新开启需自建中继并打包注入 RELAY_URL，见 docs/sync-v0.7.7.md。
     */
    const val FORK_REMOTE_ENABLED = false
    const val MAINTENANCE_MESSAGE = "正在维护中，请稍后再试。"
    private const val KV_KEY = "rt_secret_remote_relay"
    private const val HEARTBEAT_SEC = 30L
    private const val STALE_MS = 95_000L
    private const val PENDING_REQ_TTL_MS = 45_000L
    private const val INTERNET_CHECK_TTL_MS = 20_000L
    private val INTERNET_PROBE_URLS = listOf(
        "https://connect.rom.miui.com/generate_204",
        "https://www.baidu.com"
    )

    private enum class RelayFailureKind {
        DEFINITE_SERVER,
        POSSIBLE_UNREACHABLE,
        OTHER
    }

    private data class RelayConfig(
        val enabled: Boolean,
        val relayUrl: String,
        val keyBase64Url: String,
        val everConnected: Boolean = false
    )

    private class PendingUpload(
        val method: String,
        val path: String,
        val contentType: String,
        val gzipped: Boolean,
        val totalChunks: Int,
        val createdAt: Long = System.currentTimeMillis()
    ) {
        val chunks = arrayOfNulls<ByteArray>(totalChunks)
        var received = 0
    }

    private val lock = Any()
    private val internetCheckLock = Any()
    @Volatile private var lastInternetCheckAt: Long = 0L
    @Volatile private var lastInternetCheckOk: Boolean = false
    @Volatile private var bridge: HostBridge? = null
    @Volatile private var config: RelayConfig = RelayConfig(false, RemoteRelayCrypto.DEFAULT_RELAY_URL, "")
    @Volatile private var derived: RemoteRelayCrypto.DerivedKeys? = null
    @Volatile private var activeLinkKey: ByteArray? = null
    @Volatile private var activeWs: HostWebSocket? = null
    @Volatile private var state: String = "disabled"
    @Volatile private var lastError: String = ""
    @Volatile private var connectedAt: Long = 0L
    @Volatile private var lastActivityAt: Long = 0L
    @Volatile private var onlineParents: Int = 0

    private val generation = AtomicLong(0L)
    private val backoffSec = AtomicInteger(2)
    private val pendingUploads = ConcurrentHashMap<String, PendingUpload>()

    private var scheduler: ScheduledExecutorService? = null
    private var workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "sotv-relay-dispatch").apply { isDaemon = true }
    }
    private var reconnectTask: ScheduledFuture<*>? = null
    private var heartbeatTask: ScheduledFuture<*>? = null

    fun start(hostBridge: HostBridge) {
        if (!FORK_REMOTE_ENABLED) return // (二改) 远程关闭，不建连
        synchronized(lock) {
            bridge = hostBridge
            if (scheduler == null || scheduler?.isShutdown == true) {
                scheduler = Executors.newSingleThreadScheduledExecutor { r ->
                    Thread(r, "sotv-relay-sched").apply { isDaemon = true }
                }
            }
            if (workerPool.isShutdown) {
                workerPool = Executors.newCachedThreadPool { r ->
                    Thread(r, "sotv-relay-dispatch").apply { isDaemon = true }
                }
            }
            config = loadConfig(hostBridge)
            if (hostBridge.env.localOnly || !config.enabled || config.keyBase64Url.isEmpty() || config.relayUrl.isEmpty()) {
                disconnectLocked("disabled", "")
                return
            }
            connectLocked(resetBackoff = true)
        }
    }

    fun stop() {
        synchronized(lock) {
            disconnectLocked("disabled", "")
            bridge = null
            pendingUploads.clear()
            try { scheduler?.shutdownNow() } catch (_: Exception) { }
            scheduler = null
            try { workerPool.shutdownNow() } catch (_: Exception) { }
        }
    }

    fun handleApi(request: RuntimeApiRequest, hostBridge: HostBridge?): RuntimeApiResponse? {
        if (request.path != "/api/remote-relay") return null
        if (!FORK_REMOTE_ENABLED) {
            // (二改) 远程关闭：GET 返回禁用状态（面板据此隐藏入口），PUT 拒绝开启/配对
            return if (request.method == "GET") RuntimeApiResponse(200,
                """{"localOnly":false,"enabled":false,"relayUrl":"","defaultRelayUrl":"","pairCode":"","status":"disabled","connectedAt":0,"lastError":"","onlineParents":0,"forkDisabled":true}""")
            else RuntimeApiResponse(403, """{"error":"fork_disabled","message":"二改版已关闭远程控制"}""")
        }
        if (hostBridge == null) return RuntimeApiResponse(503, """{"error":"runtime_not_ready"}""")
        if (!request.isParent) return RuntimeApiResponse(403, """{"error":"forbidden"}""")

        if (request.method == "GET") {
            synchronized(lock) {
                if (bridge == null) start(hostBridge)
                return RuntimeApiResponse(200, statusJson(hostBridge).toString())
            }
        }
        if (request.method == "PUT") {
            if (hostBridge.env.localOnly) {
                return RuntimeApiResponse(403, """{"error":"local_only","message":"仅本地隐私版不支持远程中继"}""")
            }
            val body = try { JSONObject(request.body.ifBlank { "{}" }) } catch (_: Exception) {
                return RuntimeApiResponse(400, """{"error":"invalid_json"}""")
            }
            synchronized(lock) {
                if (bridge == null) start(hostBridge)
                val current = loadConfig(hostBridge)
                val nextEnabled = if (body.has("enabled")) body.optBoolean("enabled", current.enabled) else current.enabled
                val nextUrl = if (body.has("relayUrl")) {
                    val rawUrl = body.optString("relayUrl").trim()
                    if (rawUrl.isEmpty()) {
                        RemoteRelayCrypto.DEFAULT_RELAY_URL
                    } else {
                        RemoteRelayCrypto.normalizeRelayUrl(rawUrl)
                            ?: return RuntimeApiResponse(400, """{"error":"invalid_relay_url","message":"中继地址需以 ws:// 或 wss:// 开头"}""")
                    }
                } else {
                    current.relayUrl.ifEmpty { RemoteRelayCrypto.DEFAULT_RELAY_URL }
                }
                if (nextEnabled && nextUrl.isEmpty()) {
                    return RuntimeApiResponse(400, """{"error":"relay_url_required","message":"未配置中继服务器地址"}""")
                }
                val resetKey = body.optBoolean("resetKey", false)
                val nextKey = when {
                    resetKey -> RemoteRelayCrypto.generateKeyBase64Url()
                    current.keyBase64Url.isNotEmpty() -> current.keyBase64Url
                    nextEnabled -> RemoteRelayCrypto.generateKeyBase64Url()
                    else -> ""
                }
                val keepEverConnected = current.everConnected && !resetKey && nextUrl == current.relayUrl
                val updated = RelayConfig(nextEnabled, nextUrl, nextKey, keepEverConnected)
                saveConfig(hostBridge, updated)
                config = updated
                val respBody = statusJson(hostBridge).toString()
                if (updated.enabled && updated.keyBase64Url.isNotEmpty()) {
                    // 先立刻置为连接中并返回 200，建连放到后台线程，避免开关点击后等待握手卡顿
                    state = "connecting"
                    lastError = ""
                    val okBody = statusJson(hostBridge).toString()
                    val expectedKey = updated.keyBase64Url
                    val expectedUrl = updated.relayUrl
                    workerPool.execute {
                        synchronized(lock) {
                            if (config.enabled && config.keyBase64Url == expectedKey && config.relayUrl == expectedUrl) {
                                connectLocked(resetBackoff = true)
                            }
                        }
                    }
                    return RuntimeApiResponse(200, okBody)
                } else {
                    // 若家长正经远程隧道关闭开关，留 300ms 让 200 响应先发回再断线
                    val hadWs = activeWs != null
                    state = "disabled"
                    lastError = ""
                    val offBody = statusJson(hostBridge).toString()
                    if (hadWs && scheduler != null && scheduler?.isShutdown == false) {
                        val expectedGen = generation.get()
                        scheduler?.schedule({
                            synchronized(lock) {
                                if (generation.get() == expectedGen && !config.enabled) {
                                    disconnectLocked("disabled", "")
                                }
                            }
                        }, 300, TimeUnit.MILLISECONDS)
                    } else {
                        disconnectLocked("disabled", "")
                    }
                    return RuntimeApiResponse(200, if (offBody.isNotEmpty()) offBody else respBody)
                }
            }
        }
        return RuntimeApiResponse(405, """{"error":"method_not_allowed"}""")
    }

    private fun statusJson(hostBridge: HostBridge): JSONObject {
        val localOnly = hostBridge.env.localOnly
        val cfg = config
        val pairCode = if (!localOnly && cfg.enabled && cfg.keyBase64Url.isNotEmpty() && cfg.relayUrl.isNotEmpty()) {
            RemoteRelayCrypto.formatPairCode(cfg.keyBase64Url, cfg.relayUrl)
        } else ""
        return JSONObject()
            .put("localOnly", localOnly)
            .put("enabled", !localOnly && cfg.enabled)
            .put("relayUrl", cfg.relayUrl)
            .put("defaultRelayUrl", RemoteRelayCrypto.DEFAULT_RELAY_URL)
            .put("pairCode", pairCode)
            .put("status", if (localOnly) "disabled" else state)
            .put("connectedAt", connectedAt)
            .put("lastError", lastError)
            .put("onlineParents", onlineParents)
    }

    private fun loadConfig(hostBridge: HostBridge): RelayConfig {
        val raw = hostBridge.kvGet(KV_KEY, childScoped = false)
        if (raw.isBlank()) return RelayConfig(false, RemoteRelayCrypto.DEFAULT_RELAY_URL, "")
        return try {
            val obj = JSONObject(raw)
            val enabled = obj.optBoolean("enabled", false)
            val url = RemoteRelayCrypto.normalizeRelayUrl(obj.optString("relayUrl")) ?: RemoteRelayCrypto.DEFAULT_RELAY_URL
            val key = obj.optString("key").trim()
            val validKey = if (RemoteRelayCrypto.decodeBase64Url(key)?.size == 32) key else ""
            val everConnected = obj.optBoolean("everConnected", false)
            RelayConfig(enabled && validKey.isNotEmpty() && url.isNotEmpty(), url, validKey, everConnected && validKey.isNotEmpty())
        } catch (_: Exception) {
            RelayConfig(false, RemoteRelayCrypto.DEFAULT_RELAY_URL, "")
        }
    }

    private fun saveConfig(hostBridge: HostBridge, cfg: RelayConfig) {
        val json = JSONObject()
            .put("enabled", cfg.enabled)
            .put("relayUrl", cfg.relayUrl)
            .put("key", cfg.keyBase64Url)
            .put("everConnected", cfg.everConnected)
            .toString()
        hostBridge.kvSet(KV_KEY, json, childScoped = false)
    }

    private fun disconnectLocked(newState: String, errorMsg: String) {
        generation.incrementAndGet()
        reconnectTask?.cancel(false)
        reconnectTask = null
        heartbeatTask?.cancel(false)
        heartbeatTask = null
        val old = activeWs
        activeWs = null
        derived = null
        activeLinkKey = null
        state = newState
        lastError = errorMsg
        connectedAt = 0L
        onlineParents = 0
        pendingUploads.clear()
        try { old?.close(1000, "stop") } catch (_: Exception) { }
    }

    private fun connectLocked(resetBackoff: Boolean) {
        val hostBridge = bridge ?: return
        if (hostBridge.env.localOnly || !config.enabled || config.relayUrl.isEmpty()) return
        val rawKey = RemoteRelayCrypto.decodeBase64Url(config.keyBase64Url) ?: return
        if (rawKey.size != 32) return
        val keys = RemoteRelayCrypto.deriveKeys(rawKey)
        val gen = generation.incrementAndGet()
        reconnectTask?.cancel(false)
        reconnectTask = null
        heartbeatTask?.cancel(false)
        heartbeatTask = null
        try { activeWs?.close(1000, "reconnect") } catch (_: Exception) { }
        activeWs = null
        activeLinkKey = null
        val preserveMaintenance = !resetBackoff && state == "error" && lastError == MAINTENANCE_MESSAGE
        derived = keys
        if (!preserveMaintenance) {
            state = "connecting"
            lastError = ""
        }
        connectedAt = 0L
        onlineParents = 0
        if (resetBackoff) backoffSec.set(2)

        val relayUrl = config.relayUrl
        val ecdh = RemoteRelayCrypto.EphemeralEcdh()
        val wsReady = java.util.concurrent.CountDownLatch(1)
        val listener = object : HostWebSocketListener {
            override fun onOpen() {
                try { wsReady.await(3, TimeUnit.SECONDS) } catch (_: InterruptedException) { return }
                if (generation.get() != gen) return
                lastActivityAt = System.currentTimeMillis()
                val reg = JSONObject()
                    .put("t", "reg")
                    .put("role", "device")
                    .put("room", keys.roomId)
                    .put("devAuth", keys.devAuth)
                    .put("parAuthHash", keys.parAuthHash)
                    .put("pub", ecdh.publicKeyBase64)
                    .toString()
                activeWs?.sendText(reg)
            }

            override fun onText(text: String) {
                if (generation.get() != gen) return
                lastActivityAt = System.currentTimeMillis()
                handleWireText(gen, keys, ecdh, text)
            }

            override fun onClosed(code: Int, reason: String) {
                if (generation.get() != gen) return
                onSocketLost(gen, if (code == 4001) "连接已被新会话接管" else reason.ifBlank { "连接已断开" })
            }

            override fun onFailure(message: String) {
                if (generation.get() != gen) return
                onSocketLost(gen, message.take(120))
            }
        }
        val ws = hostBridge.openWebSocket(relayUrl, "{}", listener)
        if (ws == null) {
            wsReady.countDown()
            onSocketLost(gen, "无法连接中继服务器")
            return
        }
        activeWs = ws
        wsReady.countDown()
        heartbeatTask = scheduler?.scheduleAtFixedRate(
            { sendHeartbeat(gen) },
            HEARTBEAT_SEC,
            HEARTBEAT_SEC,
            TimeUnit.SECONDS
        )
    }

    private fun sendHeartbeat(gen: Long) {
        if (generation.get() != gen) return
        val ws = activeWs ?: return
        val now = System.currentTimeMillis()
        if (connectedAt > 0L && now - connectedAt > 15_000L) {
            backoffSec.set(2)
        }
        if (lastActivityAt > 0L && now - lastActivityAt > STALE_MS) {
            onSocketLost(gen, "心跳超时")
            return
        }
        cleanupExpiredUploads(now)
        if (!ws.sendText("""{"t":"ping"}""")) {
            onSocketLost(gen, "心跳发送失败")
        }
    }

    private fun classifyRelayFailure(errorMsg: String): RelayFailureKind {
        val m = errorMsg.trim().lowercase(Locale.US)
        if (m.isEmpty()) return RelayFailureKind.OTHER
        if (m.contains("local_only") || m.contains("仅本地隐私版") || m.contains("新会话接管")) {
            return RelayFailureKind.OTHER
        }
        if (m.contains("econnrefused") ||
            m.contains("connection refused") ||
            m.contains("ws handshake failed") ||
            m.contains("ws upgrade failed") ||
            m.contains("handshake eof") ||
            m.contains("header eof") ||
            m.contains(" 502") ||
            m.contains(" 503") ||
            m.contains(" 504")
        ) {
            return RelayFailureKind.DEFINITE_SERVER
        }
        if (m.contains("timed out") ||
            m.contains("timeout") ||
            m.contains("连接超时") ||
            m.contains("failed to connect") ||
            m.contains("unable to connect") ||
            m.contains("无法连接中继服务器") ||
            m.contains("ehostunreach") ||
            m.contains("enetunreach") ||
            m.contains("no route to host") ||
            m.contains("econnreset") ||
            m.contains("connection reset") ||
            m.contains("broken pipe") ||
            m.contains("connectexception") ||
            m.contains("sockettimeoutexception")
        ) {
            return RelayFailureKind.POSSIBLE_UNREACHABLE
        }
        return RelayFailureKind.OTHER
    }

    private fun checkGeneralInternet(hostBridge: HostBridge): Boolean {
        if (hostBridge.env.localOnly) return false
        val now = System.currentTimeMillis()
        if (now - lastInternetCheckAt < INTERNET_CHECK_TTL_MS) return lastInternetCheckOk
        synchronized(internetCheckLock) {
            val freshNow = System.currentTimeMillis()
            if (freshNow - lastInternetCheckAt < INTERNET_CHECK_TTL_MS) return lastInternetCheckOk
            var reachable = false
            for (url in INTERNET_PROBE_URLS) {
                val raw = try {
                    val req = JSONObject()
                        .put("method", "HEAD")
                        .put("url", url)
                        .put("timeoutMs", 1_800)
                        .toString()
                    hostBridge.httpRequest(req)
                } catch (_: Exception) { "" }
                val status = try { JSONObject(raw).optInt("status", 0) } catch (_: Exception) { 0 }
                if (status in 200..499) {
                    reachable = true
                    break
                }
            }
            lastInternetCheckAt = System.currentTimeMillis()
            lastInternetCheckOk = reachable
            return reachable
        }
    }

    private fun onSocketLost(gen: Long, reason: String) {
        var needInternetCheck: HostBridge? = null
        synchronized(lock) {
            if (generation.get() != gen) return
            heartbeatTask?.cancel(false)
            heartbeatTask = null
            try { activeWs?.close(1000, "lost") } catch (_: Exception) { }
            activeWs = null
            connectedAt = 0L
            onlineParents = 0
            val hostBridge = bridge
            if (!config.enabled || hostBridge == null || hostBridge.env.localOnly) {
                state = "disabled"
                lastError = ""
                return
            }
            val kind = if (config.everConnected) classifyRelayFailure(reason) else RelayFailureKind.OTHER
            when (kind) {
                RelayFailureKind.DEFINITE_SERVER -> {
                    state = "error"
                    lastError = MAINTENANCE_MESSAGE
                }
                RelayFailureKind.POSSIBLE_UNREACHABLE -> {
                    if (state != "error" || lastError != MAINTENANCE_MESSAGE) {
                        state = "reconnecting"
                        lastError = reason
                    }
                    needInternetCheck = hostBridge
                }
                RelayFailureKind.OTHER -> {
                    if (state != "error" || lastError != MAINTENANCE_MESSAGE) {
                        state = "reconnecting"
                        lastError = reason
                    }
                }
            }
            scheduleReconnectLocked(gen)
        }
        val checkBridge = needInternetCheck
        if (checkBridge != null && !workerPool.isShutdown) {
            workerPool.execute {
                if (checkGeneralInternet(checkBridge)) {
                    synchronized(lock) {
                        if (generation.get() == gen && config.enabled && config.everConnected && connectedAt == 0L) {
                            state = "error"
                            lastError = MAINTENANCE_MESSAGE
                        }
                    }
                }
            }
        }
    }

    private fun scheduleReconnectLocked(expectedGen: Long) {
        reconnectTask?.cancel(false)
        val delay = backoffSec.getAndUpdate { cur -> (cur * 2).coerceAtMost(30) }.toLong()
        reconnectTask = scheduler?.schedule({
            synchronized(lock) {
                if (generation.get() == expectedGen && config.enabled && bridge?.env?.localOnly == false) {
                    connectLocked(resetBackoff = false)
                }
            }
        }, delay, TimeUnit.SECONDS)
    }

    private fun handleWireText(
        gen: Long,
        keys: RemoteRelayCrypto.DerivedKeys,
        ecdh: RemoteRelayCrypto.EphemeralEcdh,
        text: String
    ) {
        val env = try { JSONObject(text) } catch (_: Exception) { return }
        when (env.optString("t")) {
            "ready" -> {
                val linkKey = ecdh.deriveLinkKey(keys.roomId, env.optString("pub"))
                if (linkKey == null) {
                    onSocketLost(gen, "密钥协商失败")
                    return
                }
                activeLinkKey = linkKey
                state = "connected"
                lastError = ""
                connectedAt = System.currentTimeMillis()
                onlineParents = env.optInt("parents", 0).coerceAtLeast(0)
                synchronized(lock) {
                    if (!config.everConnected) {
                        config = config.copy(everConnected = true)
                        bridge?.let { saveConfig(it, config) }
                    }
                }
                bridge?.log("info", "RemoteRelay", "connected to ${config.relayUrl}")
            }
            "peer" -> {
                val online = env.optBoolean("online", false)
                onlineParents = (onlineParents + if (online) 1 else -1).coerceAtLeast(0)
            }
            "err" -> {
                val code = env.optString("code", "relay_error")
                onSocketLost(gen, code)
            }
            "msg" -> {
                val linkKey = activeLinkKey ?: return
                val sid = env.optString("sid").trim()
                val cipher = env.optString("d")
                if (sid.isEmpty() || cipher.isEmpty()) return
                val plain = RemoteRelayCrypto.decrypt(linkKey, keys.roomId, "s2c", cipher) ?: return
                val inner = try { JSONObject(String(plain, Charsets.UTF_8)) } catch (_: Exception) { return }
                workerPool.execute { dispatchInnerMessage(gen, keys, sid, inner) }
            }
        }
    }

    private fun dispatchInnerMessage(
        gen: Long,
        keys: RemoteRelayCrypto.DerivedKeys,
        sid: String,
        inner: JSONObject
    ) {
        val hostBridge = bridge ?: return
        val reqId = inner.optString("id").trim()
        if (reqId.isEmpty() || reqId.length > 64) return
        when (inner.optString("k")) {
            "ping" -> {
                val hello = try {
                    val raw = hostBridge.localApi("GET", "/api/hello", "", asParent = false)
                    JSONObject(JSONObject(raw).optString("body", "{}"))
                } catch (_: Exception) { JSONObject() }
                val pong = JSONObject()
                    .put("k", "pong")
                    .put("id", reqId)
                    .put("deviceId", hello.optString("id").ifBlank { hello.optString("deviceId") })
                    .put("name", hello.optString("name").ifBlank { hello.optString("deviceName") })
                    .put("version", hello.optString("version").ifBlank { hostBridge.env.versionName })
                    .put("isTv", hello.optBoolean("isTv", hostBridge.isTv()))
                    .put("questions", hello.optInt("questions", 0))
                    .toString()
                sendEncrypted(gen, keys, sid, pong.toByteArray(Charsets.UTF_8))
            }
            "req" -> handleHttpTunnelRequest(gen, keys, sid, reqId, inner, hostBridge)
        }
    }

    private fun handleHttpTunnelRequest(
        gen: Long,
        keys: RemoteRelayCrypto.DerivedKeys,
        sid: String,
        reqId: String,
        inner: JSONObject,
        hostBridge: HostBridge
    ) {
        val idx = inner.optInt("i", 0)
        val total = inner.optInt("n", 1).coerceIn(1, 128)
        val chunkBytes = RemoteRelayCrypto.decodeBase64(inner.optString("b")) ?: ByteArray(0)
        val method: String
        val path: String
        val contentType: String
        val rawBody: ByteArray

        if (total == 1) {
            method = inner.optString("m", "GET").uppercase(Locale.US)
            path = inner.optString("p", "/admin/")
            contentType = inner.optString("ct", "")
            val gz = inner.optBoolean("gz", false)
            rawBody = if (gz) RemoteRelayCrypto.gunzip(chunkBytes) ?: return else chunkBytes
        } else {
            val key = "$sid:$reqId"
            val upload = pendingUploads.computeIfAbsent(key) {
                PendingUpload(
                    method = inner.optString("m", "POST").uppercase(Locale.US),
                    path = inner.optString("p", ""),
                    contentType = inner.optString("ct", ""),
                    gzipped = inner.optBoolean("gz", false),
                    totalChunks = total
                )
            }
            if (idx !in 0 until upload.totalChunks) return
            val completeBytes: ByteArray? = synchronized(upload) {
                if (upload.chunks[idx] == null) {
                    upload.chunks[idx] = chunkBytes
                    upload.received++
                }
                if (upload.received < upload.totalChunks) null
                else {
                    val merged = ByteArrayOutputStream()
                    for (part in upload.chunks) {
                        if (part != null) merged.write(part)
                        if (merged.size() > RemoteRelayCrypto.MAX_PAYLOAD_BYTES) return
                    }
                    merged.toByteArray()
                }
            }
            if (completeBytes == null) return
            pendingUploads.remove(key)
            method = upload.method
            path = upload.path
            contentType = upload.contentType
            rawBody = if (upload.gzipped) RemoteRelayCrypto.gunzip(completeBytes) ?: return else completeBytes
        }

        val (status, respCt, respBytes) = executeLocalHttp(hostBridge, method, path, contentType, rawBody)
        sendChunkedResponse(gen, keys, sid, reqId, status, respCt, respBytes)
    }

    fun sanitizeTunnelPath(rawPath: String): String? {
        val trimmed = rawPath.trim()
        val mapped = if (trimmed.isEmpty() || trimmed == "/") "/admin/" else trimmed
        if (!mapped.startsWith("/") || mapped.startsWith("//") ||
            mapped.contains("..") || mapped.any { it == '\r' || it == '\n' || it == '\u0000' || it == ' ' || it == '\t' }
        ) return null
        val pathOnly = mapped.substringBefore('?')
        val allowed = pathOnly.startsWith("/api/") ||
            pathOnly == "/admin" ||
            pathOnly.startsWith("/admin/") ||
            pathOnly == "/favicon.ico"
        if (!allowed) return null
        return if (pathOnly == "/admin") "/admin/" + mapped.substring(6) else mapped
    }

    private fun executeLocalHttp(
        hostBridge: HostBridge,
        method: String,
        rawPath: String,
        contentType: String,
        bodyBytes: ByteArray
    ): Triple<Int, String, ByteArray> {
        val cleanPath = sanitizeTunnelPath(rawPath)
            ?: return Triple(400, "application/json; charset=utf-8", """{"error":"invalid_path"}""".toByteArray())
        val pathOnly = cleanPath.substringBefore('?')
        if (pathOnly.startsWith("/api/")) {
            val bodyStr = if (bodyBytes.isNotEmpty()) String(bodyBytes, Charsets.UTF_8) else ""
            val raw = hostBridge.localApi(method, cleanPath, bodyStr, asParent = true)
            val res = try { JSONObject(raw) } catch (_: Exception) {
                return Triple(502, "application/json; charset=utf-8", """{"error":"local_api_failed"}""".toByteArray())
            }
            val status = res.optInt("status", 500)
            val ct = res.optString("contentType", "application/json; charset=utf-8").ifBlank { "application/json; charset=utf-8" }
            val bytes = if (res.has("bodyBase64") && res.optString("bodyBase64").isNotEmpty()) {
                RemoteRelayCrypto.decodeBase64(res.optString("bodyBase64")) ?: ByteArray(0)
            } else {
                res.optString("body", "").toByteArray(Charsets.UTF_8)
            }
            return Triple(status, ct, bytes)
        }
        val port = try { JSONObject(hostBridge.deviceSnapshotJson()).optInt("localPort", 8099) } catch (_: Exception) { 8099 }
        val reqObj = JSONObject()
            .put("method", if (method == "HEAD") "HEAD" else "GET")
            .put("url", "http://127.0.0.1:$port$cleanPath")
            .put("binaryResponse", true)
            .put("timeoutMs", 15_000)
        if (contentType.isNotBlank()) reqObj.put("headers", JSONObject().put("Accept", "*/*"))
        val raw = hostBridge.httpRequest(reqObj.toString())
        val res = try { JSONObject(raw) } catch (_: Exception) {
            return Triple(502, "text/plain; charset=utf-8", "bad gateway".toByteArray())
        }
        val status = res.optInt("status", 502)
        val ct = res.optJSONObject("headers")?.optString("content-type").orEmpty().ifBlank { guessMime(pathOnly) }
        val bytes = RemoteRelayCrypto.decodeBase64(res.optString("bodyBase64")) ?: ByteArray(0)
        return Triple(status, ct, bytes)
    }

    private fun sendChunkedResponse(
        gen: Long,
        keys: RemoteRelayCrypto.DerivedKeys,
        sid: String,
        reqId: String,
        status: Int,
        contentType: String,
        bodyBytes: ByteArray
    ) {
        val (wireBytes, gz) = RemoteRelayCrypto.gzipIfSmaller(bodyBytes, contentType)
        val chunkSize = RemoteRelayCrypto.CHUNK_RAW_BYTES
        val total = ((wireBytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
        for (i in 0 until total) {
            val start = i * chunkSize
            val end = minOf(wireBytes.size, start + chunkSize)
            val slice = if (start < end) wireBytes.copyOfRange(start, end) else ByteArray(0)
            val payload = JSONObject()
                .put("k", "res")
                .put("id", reqId)
                .put("i", i)
                .put("n", total)
                .put("b", RemoteRelayCrypto.encodeBase64(slice))
            if (i == 0) {
                payload.put("s", status).put("ct", contentType).put("gz", gz)
            }
            if (!sendEncrypted(gen, keys, sid, payload.toString().toByteArray(Charsets.UTF_8))) return
        }
    }

    private fun sendEncrypted(
        gen: Long,
        keys: RemoteRelayCrypto.DerivedKeys,
        sid: String,
        plaintext: ByteArray
    ): Boolean {
        if (generation.get() != gen) return false
        val ws = activeWs ?: return false
        val linkKey = activeLinkKey ?: return false
        val cipher = RemoteRelayCrypto.encrypt(linkKey, keys.roomId, "c2s", plaintext)
        val envelope = JSONObject()
            .put("t", "msg")
            .put("sid", sid)
            .put("d", cipher)
            .toString()
        return ws.sendText(envelope)
    }

    private fun cleanupExpiredUploads(now: Long) {
        val it = pendingUploads.entries.iterator()
        while (it.hasNext()) {
            if (now - it.next().value.createdAt > PENDING_REQ_TTL_MS) it.remove()
        }
    }

    private fun guessMime(path: String): String = when {
        path.endsWith(".html") || path.endsWith("/") -> "text/html; charset=utf-8"
        path.endsWith(".js") || path.endsWith(".mjs") -> "application/javascript; charset=utf-8"
        path.endsWith(".css") -> "text/css; charset=utf-8"
        path.endsWith(".svg") -> "image/svg+xml"
        path.endsWith(".png") -> "image/png"
        path.endsWith(".ico") -> "image/x-icon"
        path.endsWith(".json") -> "application/json; charset=utf-8"
        else -> "application/octet-stream"
    }
}
