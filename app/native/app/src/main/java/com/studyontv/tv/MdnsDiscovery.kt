package com.studyontv.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.concurrent.Executors

/**
 * 局域网 mDNS / DNS-SD（`_studyontv._tcp.`）自动发现与广播，与 UDP 18099 互补并行。
 *
 * 特点：
 * - 零三方依赖，仅调用 Android 系统 `NsdManager`（走系统 `mdnsd` / Connectivity，无需多播权限）；
 * - 严格校验解析出的 IPv4 为 RFC1918 私有局域网地址，保持与 UDP 通道一致的安全边界；
 * - 兼容 API 21–33（串行化 `resolveService` 避免 `FAILURE_ALREADY_ACTIVE`）与 API 34+（`registerServiceInfoCallback`）；
 * - 老旧精简电视 ROM 缺少或异常中止 `mdnsd` 时全部 `runCatching` 静默降级，绝不影响 UDP 通道。
 */
object MdnsDiscovery {
    const val SERVICE_TYPE = "_studyontv._tcp."
    private const val SERVICE_NAME_PREFIX = "StudyOnTV-"

    private val lock = Any()
    private val resolveExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sotv-mdns-resolve").apply { isDaemon = true }
    }

    private var nsdManager: NsdManager? = null
    private var appContext: Context? = null
    private var localStore: LocalStore? = null
    private var portProvider: (() -> Int)? = null
    private var ipProvider: (() -> String?)? = null

    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null
    private var lastRegisteredMeta: String? = null
    private var pendingReregister = false
    private var started = false

    // API < 34: resolveService 严禁并发调用，串行排队
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolvingLegacy = false

    // API 34+: 跟踪活跃的 ServiceInfoCallback，拿到地址或 stop 时及时反注册防泄漏
    private val activeCallbacks = LinkedHashSet<Any>()

    internal fun buildServiceName(deviceId: String): String {
        val clean = deviceId.trim().replace(Regex("[^A-Za-z0-9_-]"), "").take(12)
        return if (clean.isNotEmpty()) "$SERVICE_NAME_PREFIX$clean" else "${SERVICE_NAME_PREFIX}node"
    }

    internal fun pickPrivateIpv4(addresses: Iterable<InetAddress?>): String? {
        for (addr in addresses) {
            if (addr is Inet4Address) {
                val ip = addr.hostAddress.orEmpty()
                if (PeerDiscovery.isPrivateLanIp(ip)) return ip
            }
        }
        return null
    }

    internal fun parseServiceRecord(
        hostIp: String,
        port: Int,
        attrs: Map<String, ByteArray?>,
        fallbackName: String,
        nowMs: Long = System.currentTimeMillis()
    ): PeerDiscovery.PeerInfo? {
        if (!PeerDiscovery.isPrivateLanIp(hostIp)) return null
        if (port !in 1024..65535) return null
        fun attr(key: String): String =
            attrs[key]?.let { String(it, Charsets.UTF_8).trim() }.orEmpty()

        val id = attr("id").take(32).ifEmpty { "$hostIp:$port" }
        val name = attr("name").take(32).ifEmpty {
            fallbackName.removePrefix(SERVICE_NAME_PREFIX).trim().take(32).ifEmpty { hostIp }
        }
        val version = attr("ver").take(24)
        val isTv = attr("tv").let { it.isEmpty() || it == "1" || it.equals("true", ignoreCase = true) }
        val questions = attr("q").toIntOrNull()?.coerceAtLeast(0) ?: 0
        return PeerDiscovery.PeerInfo(
            id = id,
            name = name,
            ip = hostIp,
            port = port,
            version = version,
            isTv = isTv,
            questions = questions,
            lastSeenAt = nowMs
        )
    }

    fun start(
        context: Context,
        store: LocalStore,
        portProvider: (() -> Int)? = null,
        ipProvider: (() -> String?)? = null
    ) {
        synchronized(lock) {
            appContext = context.applicationContext
            localStore = store
            if (portProvider != null) this.portProvider = portProvider
            if (ipProvider != null) this.ipProvider = ipProvider
            if (started) return
            val mgr = runCatching {
                context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            }.getOrNull() ?: return
            nsdManager = mgr
            started = true
            registerLocked(mgr)
            startBrowseLocked(mgr)
        }
    }

    /** 主动刷新一次 mDNS 浏览（例如用户在多设备页点击扫描，或网络重连后）。 */
    fun refresh() {
        synchronized(lock) {
            if (!started) return
            val mgr = nsdManager ?: return
            stopBrowseLocked(mgr)
            startBrowseLocked(mgr)
        }
    }

    /** 题数或设备名变更后刷新本机 mDNS TXT 属性，避免家长端发现停留在启动时旧题数。 */
    fun refreshRegistration() {
        val (ctx, store) = synchronized(lock) {
            if (!started) return
            appContext to localStore
        }
        val safeCtx = ctx ?: return
        val name = Prefs.deviceName(safeCtx).take(32)
        val port = currentPort()
        val questions = runCatching { store?.countQuestions() ?: 0 }.getOrDefault(0)
        val fp = registrationFingerprint(name, port, questions)
        synchronized(lock) {
            if (!started || fp == lastRegisteredMeta) return
            val mgr = nsdManager ?: return
            if (regListener != null) {
                pendingReregister = true
                unregisterLocked(mgr)
            } else if (!pendingReregister) {
                registerLocked(mgr)
            }
        }
    }

    internal fun registrationFingerprint(name: String, port: Int, questions: Int): String =
        "$name|$port|$questions"

    fun stop() {
        synchronized(lock) {
            started = false
            pendingReregister = false
            lastRegisteredMeta = null
            val mgr = nsdManager
            if (mgr != null) {
                stopBrowseLocked(mgr)
                unregisterLocked(mgr)
            }
            resolveQueue.clear()
            resolvingLegacy = false
            nsdManager = null
        }
    }

    private fun currentPort(): Int {
        val provided = runCatching { portProvider?.invoke() }.getOrNull()
        if (provided != null && provided in 1024..65535) return provided
        return appContext?.let { Prefs.localPort(it) } ?: PeerDiscovery.DEFAULT_HTTP_PORT
    }

    private fun registerLocked(mgr: NsdManager) {
        val ctx = appContext ?: return
        val id = Prefs.deviceId(ctx)
        val name = Prefs.deviceName(ctx).take(32)
        val port = currentPort()
        val questions = runCatching { localStore?.countQuestions() ?: 0 }.getOrDefault(0)
        lastRegisteredMeta = registrationFingerprint(name, port, questions)
        val info = NsdServiceInfo().apply {
            serviceName = buildServiceName(id)
            serviceType = SERVICE_TYPE
            setPort(port)
            runCatching {
                setAttribute("id", id.take(32))
                setAttribute("name", name)
                setAttribute("ver", BuildConfig.VERSION_NAME.take(24))
                setAttribute("tv", if (BuildConfig.FLAVOR == "tv") "1" else "0")
                setAttribute("q", questions.toString())
            }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                synchronized(lock) { registeredServiceName = serviceInfo.serviceName }
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Diag.warn("Mdns", "register failed code=$errorCode")
                synchronized(lock) {
                    if (regListener === this) regListener = null
                }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    registeredServiceName = null
                    if (started && pendingReregister) {
                        pendingReregister = false
                        nsdManager?.let { registerLocked(it) }
                    }
                }
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(lock) { pendingReregister = false }
            }
        }
        regListener = listener
        runCatching {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            regListener = null
            Diag.warn("Mdns", "registerService unavailable: ${it.message}")
        }
    }

    private fun unregisterLocked(mgr: NsdManager) {
        val listener = regListener ?: return
        regListener = null
        registeredServiceName = null
        runCatching { mgr.unregisterService(listener) }
    }

    private fun startBrowseLocked(mgr: NsdManager) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Diag.warn("Mdns", "startDiscovery failed code=$errorCode")
                synchronized(lock) {
                    if (discListener === this) discListener = null
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val ownName = synchronized(lock) { registeredServiceName }
                if (!ownName.isNullOrEmpty() && serviceInfo.serviceName == ownName) return
                enqueueResolve(mgr, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
        }
        discListener = listener
        runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            discListener = null
            Diag.warn("Mdns", "discoverServices unavailable: ${it.message}")
        }
    }

    private fun stopBrowseLocked(mgr: NsdManager) {
        val listener = discListener
        discListener = null
        if (listener != null) {
            runCatching { mgr.stopServiceDiscovery(listener) }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            for (cb in activeCallbacks.toList()) {
                runCatching {
                    mgr.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                }
            }
            activeCallbacks.clear()
        }
    }

    private fun enqueueResolve(mgr: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            resolveApi34(mgr, serviceInfo)
            return
        }
        synchronized(lock) {
            if (!started) return
            resolveQueue.addLast(serviceInfo)
            if (!resolvingLegacy) {
                resolvingLegacy = true
                drainLegacyQueueLocked(mgr)
            }
        }
    }

    private fun resolveApi34(mgr: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT < 34) return
        val cb = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                synchronized(lock) { activeCallbacks.remove(this) }
            }

            override fun onServiceUpdated(resolved: NsdServiceInfo) {
                val ip = pickPrivateIpv4(resolved.hostAddresses) ?: return
                val peer = parseServiceRecord(ip, resolved.port, resolved.attributes, resolved.serviceName.orEmpty())
                if (peer != null) PeerDiscovery.recordProbedPeer(peer)
                synchronized(lock) { activeCallbacks.remove(this) }
                runCatching { mgr.unregisterServiceInfoCallback(this) }
            }

            override fun onServiceLost() {
                synchronized(lock) { activeCallbacks.remove(this) }
                runCatching { mgr.unregisterServiceInfoCallback(this) }
            }

            override fun onServiceInfoCallbackUnregistered() {
                synchronized(lock) { activeCallbacks.remove(this) }
            }
        }
        synchronized(lock) {
            if (!started) return
            activeCallbacks.add(cb)
        }
        runCatching {
            mgr.registerServiceInfoCallback(serviceInfo, resolveExecutor, cb)
        }.onFailure {
            synchronized(lock) { activeCallbacks.remove(cb) }
        }
    }

    private fun drainLegacyQueueLocked(mgr: NsdManager) {
        val next = resolveQueue.pollFirst()
        if (next == null || !started) {
            resolvingLegacy = false
            return
        }
        @Suppress("DEPRECATION")
        runCatching {
            mgr.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    synchronized(lock) { drainLegacyQueueLocked(mgr) }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val ip = pickPrivateIpv4(listOf(resolved.host))
                    if (ip != null) {
                        val peer = parseServiceRecord(
                            ip,
                            resolved.port,
                            resolved.attributes,
                            resolved.serviceName.orEmpty()
                        )
                        if (peer != null) PeerDiscovery.recordProbedPeer(peer)
                    }
                    synchronized(lock) { drainLegacyQueueLocked(mgr) }
                }
            })
        }.onFailure {
            resolvingLegacy = false
        }
    }
}
