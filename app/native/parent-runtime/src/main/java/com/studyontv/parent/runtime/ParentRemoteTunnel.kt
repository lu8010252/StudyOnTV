package com.studyontv.parent.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.studyontv.parent.host.ParentHostBridge
import com.studyontv.parent.host.ParentHostWebSocket
import com.studyontv.parent.host.ParentHostWebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 家长端远程设备配对存储、在线探测与本机 127.0.0.1 加密代理服务。
 * 通过 HttpOnly 随机 Cookie 隔离本机其他 App 探测，并对 Vite 内容哈希静态资源做本地磁盘缓存，
 * 让 3 Mbps 中继下远程打开后台也接近局域网体验。
 */
object ParentRemoteTunnel {
    // (二改) 远程控制关闭：不探测、不建隧道。见 docs/sync-v0.7.7.md。
    const val FORK_REMOTE_ENABLED = false
    private const val KV_REMOTE_DEVICES = "rt_remote_devices_v1"

    data class RemoteDevice(
        val id: String,
        val name: String,
        val pairCode: String,
        val relayUrl: String,
        val roomId: String,
        val version: String,
        val isTv: Boolean,
        val questions: Int,
        val lastSeenAt: Long
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("pairCode", pairCode)
            .put("relayUrl", relayUrl)
            .put("roomId", roomId)
            .put("version", version)
            .put("isTv", isTv)
            .put("questions", questions)
            .put("lastSeenAt", lastSeenAt)
    }

    const val MAINTENANCE_MESSAGE = "正在维护中，请稍后再试。"
    private const val INTERNET_CHECK_TTL_MS = 20_000L
    private val INTERNET_PROBE_URLS = listOf(
        "https://connect.rom.miui.com/generate_204",
        "https://www.baidu.com"
    )
    private val internetCheckLock = Any()
    @Volatile private var lastInternetCheckAt = 0L
    @Volatile private var lastInternetCheckOk = false

    internal enum class RelayFailureKind {
        DEFINITE_SERVER,
        POSSIBLE_UNREACHABLE,
        OTHER
    }

    internal fun classifyRelayFailure(errorMsg: String): RelayFailureKind {
        val m = errorMsg.trim().lowercase(Locale.US)
        if (m.isEmpty()) return RelayFailureKind.OTHER
        if (m.contains("local_only") || m.contains("仅本地隐私版") || m.contains("invalid_pair_code") || m.contains("配对码")) {
            return RelayFailureKind.OTHER
        }
        if (m.contains("econnrefused") ||
            m.contains("connection refused") ||
            m.contains("ws handshake failed") ||
            m.contains("ws upgrade failed") ||
            m.contains("eof during handshake") ||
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

    @Suppress("DEPRECATION")
    private fun networkState(context: Context?): Pair<Boolean, Boolean> {
        if (context == null) return true to false
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true to false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false to false
                val caps = cm.getNetworkCapabilities(net) ?: return false to false
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                hasInternet to validated
            } else {
                val info = cm.activeNetworkInfo
                val connected = info != null && info.isConnected
                connected to false
            }
        } catch (_: Throwable) {
            true to false
        }
    }

    private fun checkGeneralInternet(bridge: ParentHostBridge): Boolean {
        if (bridge.env.localOnly) return false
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
                    bridge.httpRequest(req)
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

    /** 确认本次失败是因为远程中继服务器连不上，而不是手机自身断网或配对鉴权失败。 */
    internal fun isRelayServerUnreachable(
        context: Context?,
        bridge: ParentHostBridge,
        errorMsg: String,
        internetProbe: (() -> Boolean)? = null
    ): Boolean {
        if (bridge.env.localOnly) return false
        return when (classifyRelayFailure(errorMsg)) {
            RelayFailureKind.DEFINITE_SERVER -> true
            RelayFailureKind.POSSIBLE_UNREACHABLE -> {
                val (hasNet, validated) = networkState(context)
                if (!hasNet) return false
                if (validated && internetProbe == null) return true
                internetProbe?.invoke() ?: checkGeneralInternet(bridge)
            }
            RelayFailureKind.OTHER -> false
        }
    }

    data class ProbeResult(
        val ok: Boolean,
        val online: Boolean,
        val device: RemoteDevice? = null,
        val error: String = "",
        val relayUnreachable: Boolean = false
    )

    fun loadSaved(bridge: ParentHostBridge): List<RemoteDevice> {
        if (bridge.env.localOnly) return emptyList()
        val raw = bridge.kvGet(KV_REMOTE_DEVICES)
        val arr = try { JSONArray(raw.ifBlank { "[]" }) } catch (_: Exception) { return emptyList() }
        val out = ArrayList<RemoteDevice>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pairCode = o.optString("pairCode").trim()
            val parsed = ParentRemoteCrypto.parsePairCode(pairCode) ?: continue
            val keys = ParentRemoteCrypto.deriveKeys(parsed.rawKey)
            val id = o.optString("id").trim().ifEmpty { "remote:${keys.roomId.take(12)}" }
            out.add(
                RemoteDevice(
                    id = id,
                    name = o.optString("name").trim().ifEmpty { "远程设备" },
                    pairCode = parsed.normalizedCode,
                    relayUrl = parsed.relayUrl,
                    roomId = keys.roomId,
                    version = LanDeviceUpgrader.cleanVersion(o.optString("version")),
                    isTv = o.optBoolean("isTv", true),
                    questions = o.optInt("questions", 0).coerceAtLeast(0),
                    lastSeenAt = o.optLong("lastSeenAt", 0L)
                )
            )
        }
        return out
    }

    private val remoteStoreLock = Any()

    fun saveOrUpdate(bridge: ParentHostBridge, dev: RemoteDevice): List<RemoteDevice> = synchronized(remoteStoreLock) {
        val current = loadSaved(bridge)
        val idx = current.indexOfFirst { it.roomId == dev.roomId || it.id == dev.id }
        val next = if (idx >= 0) {
            val out = ArrayList<RemoteDevice>(current.size)
            for (i in current.indices) {
                val item = current[i]
                if (i == idx) out.add(dev)
                else if (item.roomId != dev.roomId && item.id != dev.id) out.add(item)
            }
            out
        } else {
            (current + dev).takeLast(16)
        }
        persistList(bridge, next)
        next
    }

    fun removeByRoomOrId(bridge: ParentHostBridge, idOrRoom: String): List<RemoteDevice> = synchronized(remoteStoreLock) {
        val next = loadSaved(bridge).filter { it.id != idOrRoom && it.roomId != idOrRoom }
        persistList(bridge, next)
        next
    }

    private fun persistList(bridge: ParentHostBridge, list: List<RemoteDevice>) {
        val arr = JSONArray()
        for (item in list) arr.put(item.toJson())
        bridge.kvSet(KV_REMOTE_DEVICES, arr.toString())
    }

    /** 探测远程配对码对应设备是否在线，并拉取加密设备信息。 */
    fun probeRemote(
        bridge: ParentHostBridge,
        rawPairCode: String,
        timeoutMs: Long = 5_000L,
        existing: RemoteDevice? = null,
        context: Context? = null,
        internetProbe: (() -> Boolean)? = null
    ): ProbeResult {
        if (!FORK_REMOTE_ENABLED) return ProbeResult(ok = false, online = false, error = "二改版已关闭远程控制")
        if (bridge.env.localOnly) return ProbeResult(ok = false, online = false, error = "仅本地隐私版不支持远程连接")
        val parsed = ParentRemoteCrypto.parsePairCode(rawPairCode)
            ?: return ProbeResult(ok = false, online = false, error = "配对码格式无效")
        val keys = ParentRemoteCrypto.deriveKeys(parsed.rawKey)
        val ecdh = ParentRemoteCrypto.EphemeralEcdh()
        val linkKeyRef = AtomicReference<ByteArray?>(null)
        val relayReached = AtomicBoolean(false)
        val relayConfirmedOnline = AtomicBoolean(false)
        val reqId = ParentRemoteCrypto.randomHex(8)
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<ProbeResult?>(null)
        val wsRef = AtomicReference<ParentHostWebSocket?>(null)
        val wsReady = CountDownLatch(1)

        fun fallbackId(): String =
            existing?.id?.takeIf { it.isNotBlank() } ?: "remote:${keys.roomId.take(12)}"

        fun finish(res: ProbeResult) {
            if (resultRef.compareAndSet(null, res)) latch.countDown()
        }

        fun decorateFailure(res: ProbeResult): ProbeResult {
            if (res.ok || relayReached.get()) return res
            val previouslyConnected = existing != null && existing.lastSeenAt > 0L
            if (previouslyConnected && isRelayServerUnreachable(context, bridge, res.error, internetProbe)) {
                return res.copy(error = MAINTENANCE_MESSAGE, relayUnreachable = true)
            }
            return res
        }

        val ws = bridge.openWebSocket(parsed.relayUrl, "{}", object : ParentHostWebSocketListener {
            override fun onOpen() {
                try { wsReady.await(2, TimeUnit.SECONDS) } catch (_: InterruptedException) { return }
                val reg = JSONObject()
                    .put("t", "reg")
                    .put("role", "parent")
                    .put("room", keys.roomId)
                    .put("parAuth", keys.parAuth)
                    .put("pub", ecdh.publicKeyBase64)
                    .toString()
                wsRef.get()?.sendText(reg)
            }

            override fun onText(text: String) {
                val env = try { JSONObject(text) } catch (_: Exception) { return }
                when (env.optString("t")) {
                    "err" -> {
                        relayReached.set(true)
                        finish(ProbeResult(ok = false, online = false, error = env.optString("code", "auth_failed")))
                    }
                    "ready" -> {
                        relayReached.set(true)
                        val linkKey = ecdh.deriveLinkKey(keys.roomId, env.optString("pub"))
                        if (linkKey == null) {
                            finish(ProbeResult(ok = false, online = false, error = "密钥协商失败"))
                            return
                        }
                        linkKeyRef.set(linkKey)
                        if (!env.optBoolean("online", false)) {
                            finish(
                                ProbeResult(
                                    ok = true,
                                    online = false,
                                    device = existing ?: RemoteDevice(
                                        id = fallbackId(),
                                        name = "远程设备",
                                        pairCode = parsed.normalizedCode,
                                        relayUrl = parsed.relayUrl,
                                        roomId = keys.roomId,
                                        version = "",
                                        isTv = true,
                                        questions = 0,
                                        lastSeenAt = 0L
                                    )
                                )
                            )
                            return
                        }
                        relayConfirmedOnline.set(true)
                        val ping = JSONObject().put("k", "ping").put("id", reqId).toString()
                        val cipher = ParentRemoteCrypto.encrypt(linkKey, keys.roomId, "c2s", ping.toByteArray(Charsets.UTF_8))
                        wsRef.get()?.sendText(JSONObject().put("t", "msg").put("d", cipher).toString())
                    }
                    "msg" -> {
                        val linkKey = linkKeyRef.get() ?: return
                        val plain = ParentRemoteCrypto.decrypt(linkKey, keys.roomId, "s2c", env.optString("d")) ?: return
                        val obj = try { JSONObject(String(plain, Charsets.UTF_8)) } catch (_: Exception) { return }
                        if (obj.optString("k") == "pong" && obj.optString("id") == reqId) {
                            val devId = obj.optString("deviceId").trim().ifEmpty { fallbackId() }
                            val devName = obj.optString("name").trim().ifEmpty { existing?.name?.takeIf { it.isNotBlank() } ?: "远程设备" }
                            val devVer = LanDeviceUpgrader.cleanVersion(obj.optString("version")).ifBlank { existing?.version.orEmpty() }
                            val devQ = obj.optInt("questions", existing?.questions ?: 0).coerceAtLeast(0)
                            val devIsTv = if (obj.has("isTv")) obj.optBoolean("isTv", existing?.isTv ?: true) else (existing?.isTv ?: true)
                            finish(
                                ProbeResult(
                                    ok = true,
                                    online = true,
                                    device = RemoteDevice(
                                        id = devId,
                                        name = devName,
                                        pairCode = parsed.normalizedCode,
                                        relayUrl = parsed.relayUrl,
                                        roomId = keys.roomId,
                                        version = devVer,
                                        isTv = devIsTv,
                                        questions = devQ,
                                        lastSeenAt = System.currentTimeMillis()
                                    )
                                )
                            )
                        }
                    }
                }
            }

            override fun onFailure(message: String) = finish(ProbeResult(ok = false, online = false, error = message.take(120)))
            override fun onClosed(code: Int, reason: String) = finish(ProbeResult(ok = false, online = false, error = reason.ifBlank { "连接已断开" }))
        })
        wsRef.set(ws)
        wsReady.countDown()
        if (ws == null) return decorateFailure(ProbeResult(ok = false, online = false, error = "无法连接中继服务器"))
        try {
            latch.await(timeoutMs.coerceIn(1_500L, 12_000L), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        } finally {
            try { ws.close(1000, "probe_done") } catch (_: Exception) { }
        }
        resultRef.get()?.let { return decorateFailure(it) }
        // 若中继已明确回告设备在线，但设备休眠唤醒较慢未能及时回 pong，仍保留在线状态
        if (relayConfirmedOnline.get()) {
            val merged = (existing ?: RemoteDevice(
                id = fallbackId(),
                name = "远程设备",
                pairCode = parsed.normalizedCode,
                relayUrl = parsed.relayUrl,
                roomId = keys.roomId,
                version = "",
                isTv = true,
                questions = 0,
                lastSeenAt = System.currentTimeMillis()
            )).copy(lastSeenAt = System.currentTimeMillis())
            return ProbeResult(ok = true, online = true, device = merged)
        }
        return decorateFailure(ProbeResult(ok = false, online = false, error = "连接超时"))
    }

    /** 本机 127.0.0.1 反向 HTTP 代理，把 WebView 请求端到端加密后经中继转发至目标电视/平板。 */
    class RemoteLoopbackProxy(
        private val context: Context,
        private val bridge: ParentHostBridge,
        pairCode: String,
        previouslyConnected: Boolean = true,
        private val onStatusChange: (String) -> Unit
    ) {
        private class TunnelResponse(val status: Int, val contentType: String, val body: ByteArray)

        private class PendingCall {
            val latch = CountDownLatch(1)
            var status = 502
            var contentType = "text/plain; charset=utf-8"
            var gzipped = false
            var totalChunks = 1
            var chunks: Array<ByteArray?>? = null
            var received = 0
            @Volatile var result: TunnelResponse? = null
        }

        private val parsed = requireNotNull(ParentRemoteCrypto.parsePairCode(pairCode)) { "invalid pair code" }
        private val keys = ParentRemoteCrypto.deriveKeys(parsed.rawKey)
        private val authSecret = ParentRemoteCrypto.randomHex(16)
        private val cacheDir = File(context.cacheDir, "sotv-remote-assets").apply { mkdirs() }
        private val closed = AtomicBoolean(false)
        private val everConnected = AtomicBoolean(previouslyConnected)
        private val relayReached = AtomicBoolean(false)
        private val maintenanceMode = AtomicBoolean(false)
        private val peerOnline = AtomicBoolean(false)
        private val onlineLatchRef = AtomicReference(CountDownLatch(1))
        private val pending = ConcurrentHashMap<String, PendingCall>()
        private val wsLock = Any()
        @Volatile private var ws: ParentHostWebSocket? = null
        @Volatile private var activeLinkKey: ByteArray? = null
        @Volatile private var serverSocket: ServerSocket? = null
        private val acceptPool = Executors.newCachedThreadPool { r -> Thread(r, "sotv-par-proxy").apply { isDaemon = true } }
        private val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sotv-par-ws").apply { isDaemon = true } }
        private var pingTask: ScheduledFuture<*>? = null

        var port: Int = 0
            private set

        val entryUrl: String get() = "http://127.0.0.1:$port/__sotv_auth?k=$authSecret"

        fun start(): Int {
            if (!FORK_REMOTE_ENABLED) throw IllegalStateException("二改版已关闭远程控制")
            val srv = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            serverSocket = srv
            port = srv.localPort
            connectWs()
            acceptPool.execute {
                while (!closed.get()) {
                    val client = try { srv.accept() } catch (_: Exception) { break }
                    acceptPool.execute { handleHttpClient(client) }
                }
            }
            return port
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            pingTask?.cancel(false)
            try { serverSocket?.close() } catch (_: Exception) { }
            synchronized(wsLock) {
                try { ws?.close(1000, "dialog_closed") } catch (_: Exception) { }
                ws = null
            }
            for (call in pending.values) call.latch.countDown()
            pending.clear()
            try { scheduler.shutdownNow() } catch (_: Exception) { }
            try { acceptPool.shutdownNow() } catch (_: Exception) { }
        }

        private fun connectWs() {
            if (closed.get()) return
            if (!maintenanceMode.get()) onStatusChange("connecting")
            relayReached.set(false)
            peerOnline.set(false)
            activeLinkKey = null
            onlineLatchRef.set(CountDownLatch(1))
            val ecdh = ParentRemoteCrypto.EphemeralEcdh()
            val wsReady = CountDownLatch(1)
            val created = bridge.openWebSocket(parsed.relayUrl, "{}", object : ParentHostWebSocketListener {
                override fun onOpen() {
                    try { wsReady.await(2, TimeUnit.SECONDS) } catch (_: InterruptedException) { return }
                    if (closed.get()) return
                    val reg = JSONObject()
                        .put("t", "reg")
                        .put("role", "parent")
                        .put("room", keys.roomId)
                        .put("parAuth", keys.parAuth)
                        .put("pub", ecdh.publicKeyBase64)
                        .toString()
                    synchronized(wsLock) { ws?.sendText(reg) }
                }

                override fun onText(text: String) {
                    if (closed.get()) return
                    handleRelayFrame(ecdh, text)
                }

                override fun onClosed(code: Int, reason: String) {
                    handleWsDrop("reconnecting", reason)
                }

                override fun onFailure(message: String) {
                    handleWsDrop("reconnecting", message)
                }
            })
            synchronized(wsLock) { ws = created }
            wsReady.countDown()
            if (created == null) {
                handleWsDrop("reconnecting", "无法连接中继服务器")
                return
            }
            pingTask?.cancel(false)
            pingTask = scheduler.scheduleAtFixedRate({
                if (!closed.get()) {
                    val ok = synchronized(wsLock) { ws?.sendText("""{"t":"ping"}""") == true }
                    if (!ok) handleWsDrop("reconnecting", "心跳发送失败")
                }
            }, 25, 25, TimeUnit.SECONDS)
        }

        private fun handleWsDrop(status: String, reason: String = "") {
            if (closed.get()) return
            peerOnline.set(false)
            val unreachable = everConnected.get() &&
                !relayReached.get() &&
                isRelayServerUnreachable(context, bridge, reason)
            if (unreachable) {
                maintenanceMode.set(true)
                onStatusChange("maintenance")
            } else {
                onStatusChange(if (maintenanceMode.get()) "maintenance" else status)
            }
            synchronized(wsLock) {
                try { ws?.close(1000, "drop") } catch (_: Exception) { }
                ws = null
            }
            for (call in pending.values) call.latch.countDown()
            scheduleReconnect()
        }

        private fun scheduleReconnect() {
            if (closed.get()) return
            try {
                scheduler.schedule({ if (!closed.get()) connectWs() }, 2, TimeUnit.SECONDS)
            } catch (_: Exception) { }
        }

        private fun handleRelayFrame(ecdh: ParentRemoteCrypto.EphemeralEcdh, text: String) {
            val env = try { JSONObject(text) } catch (_: Exception) { return }
            when (env.optString("t")) {
                "ready" -> {
                    relayReached.set(true)
                    maintenanceMode.set(false)
                    everConnected.set(true)
                    val linkKey = ecdh.deriveLinkKey(keys.roomId, env.optString("pub"))
                    if (linkKey == null) {
                        handleWsDrop("error")
                        return
                    }
                    activeLinkKey = linkKey
                    val on = env.optBoolean("online", false)
                    peerOnline.set(on)
                    if (on) {
                        onlineLatchRef.get().countDown()
                        onStatusChange("online")
                    } else {
                        onStatusChange("offline")
                    }
                }
                "peer" -> {
                    val on = env.optBoolean("online", false)
                    peerOnline.set(on)
                    if (on) {
                        onlineLatchRef.get().countDown()
                        onStatusChange("online")
                    } else {
                        onStatusChange("offline")
                    }
                }
                "err" -> {
                    relayReached.set(true)
                    maintenanceMode.set(false)
                    onStatusChange("error")
                }
                "msg" -> {
                    val linkKey = activeLinkKey ?: return
                    val plain = ParentRemoteCrypto.decrypt(linkKey, keys.roomId, "s2c", env.optString("d")) ?: return
                    val obj = try { JSONObject(String(plain, Charsets.UTF_8)) } catch (_: Exception) { return }
                    if (obj.optString("k") != "res") return
                    val reqId = obj.optString("id")
                    val call = pending[reqId] ?: return
                    val idx = obj.optInt("i", 0)
                    val total = obj.optInt("n", 1).coerceIn(1, 128)
                    val chunk = ParentRemoteCrypto.decodeBase64(obj.optString("b")) ?: ByteArray(0)
                    synchronized(call) {
                        if (idx == 0) {
                            call.status = obj.optInt("s", 200)
                            call.contentType = obj.optString("ct", "application/octet-stream")
                            call.gzipped = obj.optBoolean("gz", false)
                        }
                        if (call.chunks == null) {
                            call.totalChunks = total
                            call.chunks = arrayOfNulls(total)
                        }
                        val arr = call.chunks ?: return
                        if (idx in arr.indices && arr[idx] == null) {
                            arr[idx] = chunk
                            call.received++
                        }
                        if (call.received >= call.totalChunks) {
                            val merged = ByteArrayOutputStream()
                            for (part in arr) if (part != null) merged.write(part)
                            val raw = merged.toByteArray()
                            val finalBytes = if (call.gzipped) ParentRemoteCrypto.gunzip(raw) ?: raw else raw
                            call.result = TunnelResponse(call.status, call.contentType, finalBytes)
                            call.latch.countDown()
                        }
                    }
                }
            }
        }

        private fun handleHttpClient(sock: Socket) {
            try {
                sock.soTimeout = 30_000
                val input = BufferedInputStream(sock.getInputStream())
                val reqLine = readLine(input) ?: return
                val parts = reqLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1]
                var contentLength = 0
                var contentType = ""
                var cookieHeader = ""
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val k = line.substring(0, colon).trim().lowercase(Locale.US)
                    val v = line.substring(colon + 1).trim()
                    when (k) {
                        "content-length" -> contentLength = v.toIntOrNull()?.coerceIn(0, ParentRemoteCrypto.MAX_PAYLOAD_BYTES) ?: 0
                        "content-type" -> contentType = v
                        "cookie" -> cookieHeader = v
                    }
                }
                val reqBody = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)

                if (target.startsWith("/__sotv_auth?k=")) {
                    val token = target.substringAfter("?k=").substringBefore('&')
                    if (!ParentRemoteCrypto.constantTimeEquals(token, authSecret)) {
                        writeHttp(sock, 403, "text/plain; charset=utf-8", "forbidden".toByteArray())
                        return
                    }
                    val resp = "HTTP/1.1 302 Found\r\n" +
                        "Location: /admin/\r\n" +
                        "Set-Cookie: sotv_local=$authSecret; Path=/; HttpOnly; SameSite=Strict\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                    sock.getOutputStream().flush()
                    return
                }

                if (!hasValidLocalCookie(cookieHeader)) {
                    writeHttp(sock, 403, "text/plain; charset=utf-8", "forbidden".toByteArray())
                    return
                }

                if (method == "GET") {
                    readCachedAsset(target)?.let { (ct, bytes) ->
                        writeHttp(sock, 200, ct, bytes, immutableCache = true)
                        return
                    }
                }

                val tunnelResp = invokeOverTunnel(method, target, contentType, reqBody)
                if (tunnelResp == null) {
                    val isMaint = maintenanceMode.get()
                    val body = if (target.startsWith("/api/")) {
                        if (isMaint) """{"error":"relay_maintenance","message":"$MAINTENANCE_MESSAGE"}"""
                        else """{"error":"remote_offline","message":"设备暂不在线，请稍后重试"}"""
                    } else {
                        if (isMaint) MAINTENANCE_MESSAGE else "设备暂不在线"
                    }
                    writeHttp(sock, 503, if (target.startsWith("/api/")) "application/json; charset=utf-8" else "text/plain; charset=utf-8", body.toByteArray())
                    return
                }
                if (method == "GET" && tunnelResp.status == 200) {
                    maybeCacheAsset(target, tunnelResp.contentType, tunnelResp.body)
                }
                writeHttp(sock, tunnelResp.status, tunnelResp.contentType, tunnelResp.body, immutableCache = isImmutableAssetPath(target))
            } catch (_: Exception) {
            } finally {
                try { sock.close() } catch (_: Exception) { }
            }
        }

        private fun invokeOverTunnel(method: String, path: String, contentType: String, body: ByteArray): TunnelResponse? {
            if (!peerOnline.get()) {
                try { onlineLatchRef.get().await(5, TimeUnit.SECONDS) } catch (_: InterruptedException) { return null }
                if (!peerOnline.get()) return null
            }
            val reqId = ParentRemoteCrypto.randomHex(8)
            val call = PendingCall()
            pending[reqId] = call
            try {
                val (wireBytes, gz) = ParentRemoteCrypto.gzipIfSmaller(body, contentType)
                val chunkSize = ParentRemoteCrypto.CHUNK_RAW_BYTES
                val total = ((wireBytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
                for (i in 0 until total) {
                    val start = i * chunkSize
                    val end = minOf(wireBytes.size, start + chunkSize)
                    val slice = if (start < end) wireBytes.copyOfRange(start, end) else ByteArray(0)
                    val inner = JSONObject()
                        .put("k", "req")
                        .put("id", reqId)
                        .put("i", i)
                        .put("n", total)
                        .put("b", ParentRemoteCrypto.encodeBase64(slice))
                    if (i == 0) {
                        inner.put("m", method).put("p", path).put("ct", contentType).put("gz", gz)
                    }
                    val linkKey = activeLinkKey ?: return null
                    val cipher = ParentRemoteCrypto.encrypt(linkKey, keys.roomId, "c2s", inner.toString().toByteArray(Charsets.UTF_8))
                    val sent = synchronized(wsLock) { ws?.sendText(JSONObject().put("t", "msg").put("d", cipher).toString()) == true }
                    if (!sent) return null
                }
                val timeoutSec = if (path.startsWith("/api/grading/") || path.startsWith("/api/questions/generate")) 90L else 25L
                call.latch.await(timeoutSec, TimeUnit.SECONDS)
                return call.result
            } catch (_: InterruptedException) {
                return null
            } finally {
                pending.remove(reqId)
            }
        }

        private fun hasValidLocalCookie(cookieHeader: String): Boolean {
            if (cookieHeader.isBlank()) return false
            for (part in cookieHeader.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k == "sotv_local" && ParentRemoteCrypto.constantTimeEquals(v, authSecret)) return true
            }
            return false
        }

        private fun isImmutableAssetPath(path: String): Boolean {
            if (!path.startsWith("/admin/assets/") || path.contains("?") || path.contains("..")) return false
            val name = path.substringAfterLast('/')
            return name.contains('-') && (name.endsWith(".js") || name.endsWith(".mjs") || name.endsWith(".css"))
        }

        private fun cacheFileFor(path: String): File? {
            if (!isImmutableAssetPath(path)) return null
            val safe = path.removePrefix("/admin/assets/").replace('/', '_')
            if (safe.isEmpty() || safe.length > 120 || safe.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '.' && it != '-' && it != '_' }) return null
            return File(cacheDir, safe)
        }

        private fun readCachedAsset(path: String): Pair<String, ByteArray>? {
            val f = cacheFileFor(path) ?: return null
            if (!f.isFile || f.length() <= 0L) return null
            return try {
                val ct = when {
                    path.endsWith(".css") -> "text/css; charset=utf-8"
                    else -> "application/javascript; charset=utf-8"
                }
                ct to f.readBytes()
            } catch (_: Exception) { null }
        }

        private fun maybeCacheAsset(path: String, contentType: String, bytes: ByteArray) {
            val f = cacheFileFor(path) ?: return
            if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return
            if (!contentType.contains("javascript") && !contentType.contains("css")) return
            try {
                val tmp = File(cacheDir, f.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) {
                    f.writeBytes(bytes)
                    tmp.delete()
                }
            } catch (_: Exception) { }
        }

        private fun writeHttp(sock: Socket, status: Int, contentType: String, body: ByteArray, immutableCache: Boolean = false) {
            val reason = when (status) {
                200 -> "OK"
                204 -> "No Content"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                502 -> "Bad Gateway"
                503 -> "Service Unavailable"
                else -> "Status"
            }
            val cacheHeader = if (immutableCache) "public, max-age=31536000, immutable" else "no-store"
            val hdr = "HTTP/1.1 $status $reason\r\n" +
                "Content-Type: ${contentType.ifBlank { "application/octet-stream" }}\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Cache-Control: $cacheHeader\r\n" +
                "Connection: close\r\n\r\n"
            val out = sock.getOutputStream()
            out.write(hdr.toByteArray(Charsets.UTF_8))
            if (body.isNotEmpty()) out.write(body)
            out.flush()
        }

        private fun readLine(input: InputStream): String? {
            val out = ByteArrayOutputStream()
            var prev = -1
            while (true) {
                val b = input.read()
                if (b < 0) return if (out.size() == 0) null else out.toString("UTF-8")
                if (b == '\n'.code) {
                    val arr = out.toByteArray()
                    val len = if (prev == '\r'.code && arr.isNotEmpty()) arr.size - 1 else arr.size
                    return String(arr, 0, len, Charsets.UTF_8)
                }
                out.write(b)
                prev = b
            }
        }

        private fun readExact(input: InputStream, n: Int): ByteArray {
            val buf = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(buf, off, n - off)
                if (r < 0) break
                off += r
            }
            return if (off == n) buf else buf.copyOf(off)
        }
    }
}
