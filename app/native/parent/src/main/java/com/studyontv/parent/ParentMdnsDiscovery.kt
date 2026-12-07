package com.studyontv.parent

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 家长端 mDNS / DNS-SD（`_studyontv._tcp.`）局域网发现，与 UDP 18099 并行互补。
 *
 * 严格零三方依赖、零新增权限（`NsdManager` 通过 Binder 委托系统服务处理组播，
 * 家长端清单保持仅 `INTERNET` + `ACCESS_NETWORK_STATE`）。
 */
object ParentMdnsDiscovery {
    const val SERVICE_TYPE = "_studyontv._tcp."
    private const val SERVICE_NAME_PREFIX = "StudyOnTV-"

    internal fun pickPrivateIpv4(addresses: Iterable<InetAddress?>): String? {
        for (addr in addresses) {
            if (addr is Inet4Address) {
                val ip = addr.hostAddress.orEmpty()
                if (LanNet.isPrivateLanIp(ip)) return ip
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
    ): LanNet.DiscoveredDevice? {
        if (!LanNet.isPrivateLanIp(hostIp)) return null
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
        return LanNet.DiscoveredDevice(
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

    /**
     * 在限定时间窗内流式浏览局域网中的 `_studyontv._tcp.` 设备，每解析出一台立即回调 [onFound]。
     * 设备不支持或系统 `mdnsd` 异常时静默返回空列表，不影响 UDP 通道。
     */
    fun browse(
        context: Context,
        timeoutMs: Long = 1200L,
        onFound: ((LanNet.DiscoveredDevice) -> Unit)? = null
    ): List<LanNet.DiscoveredDevice> {
        val waitMs = timeoutMs.coerceIn(300L, 4000L)
        val mgr = runCatching {
            context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        }.getOrNull() ?: return emptyList()

        val lock = Any()
        val found = LinkedHashMap<String, LanNet.DiscoveredDevice>()
        val resolveQueue = ArrayDeque<NsdServiceInfo>()
        var resolvingLegacy = false
        var stopped = false
        val activeCallbacks = LinkedHashSet<Any>()
        val exec = Executors.newSingleThreadExecutor { r ->
            Thread(r, "parent-mdns-resolve").apply { isDaemon = true }
        }
        val doneLatch = CountDownLatch(1)

        fun emit(dev: LanNet.DiscoveredDevice) {
            val fresh = synchronized(lock) {
                val prev = found[dev.id]
                found[dev.id] = dev
                prev == null || prev.ip != dev.ip || prev.port != dev.port
            }
            if (fresh) onFound?.invoke(dev)
        }

        fun drainLegacyLocked() {
            val next = resolveQueue.pollFirst()
            if (next == null || stopped) {
                resolvingLegacy = false
                return
            }
            @Suppress("DEPRECATION")
            runCatching {
                mgr.resolveService(next, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        synchronized(lock) { drainLegacyLocked() }
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val ip = pickPrivateIpv4(listOf(resolved.host))
                        if (ip != null) {
                            parseServiceRecord(ip, resolved.port, resolved.attributes, resolved.serviceName.orEmpty())
                                ?.let(::emit)
                        }
                        synchronized(lock) { drainLegacyLocked() }
                    }
                })
            }.onFailure {
                resolvingLegacy = false
            }
        }

        fun resolveService(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= 34) {
                val cb = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        synchronized(lock) { activeCallbacks.remove(this) }
                    }

                    override fun onServiceUpdated(resolved: NsdServiceInfo) {
                        val ip = pickPrivateIpv4(resolved.hostAddresses) ?: return
                        parseServiceRecord(ip, resolved.port, resolved.attributes, resolved.serviceName.orEmpty())
                            ?.let(::emit)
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
                    if (stopped) return
                    activeCallbacks.add(cb)
                }
                runCatching { mgr.registerServiceInfoCallback(info, exec, cb) }
                    .onFailure { synchronized(lock) { activeCallbacks.remove(cb) } }
            } else {
                synchronized(lock) {
                    if (stopped) return
                    resolveQueue.addLast(info)
                    if (!resolvingLegacy) {
                        resolvingLegacy = true
                        drainLegacyLocked()
                    }
                }
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                doneLatch.countDown()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolveService(serviceInfo)
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
        }

        val started = runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            true
        }.getOrDefault(false)

        if (started) {
            try {
                doneLatch.await(waitMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
            } finally {
                synchronized(lock) {
                    stopped = true
                    resolveQueue.clear()
                }
                runCatching { mgr.stopServiceDiscovery(listener) }
                if (Build.VERSION.SDK_INT >= 34) {
                    val cbs = synchronized(lock) {
                        val copy = activeCallbacks.toList()
                        activeCallbacks.clear()
                        copy
                    }
                    for (cb in cbs) {
                        runCatching { mgr.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }
                    }
                }
            }
        }
        exec.shutdownNow()
        return synchronized(lock) { found.values.toList() }
    }
}
