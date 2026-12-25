package com.studyontv.parent

import android.content.Context
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端多通道局域网设备扫描器：
 * 并行运行 UDP 18099 广播、mDNS（`_studyontv._tcp.`）浏览与已存设备并发直连探测，
 * 每发现一台设备立即流式回调，避免干等整轮扫描超时。
 */
object ParentLanScanner {
    internal const val SOURCE_MDNS = 1
    internal const val SOURCE_UDP = 2
    internal const val SOURCE_HELLO = 3

    internal data class Candidate(
        val device: LanNet.DiscoveredDevice,
        val source: Int
    )

    data class ScanResult(
        val merged: List<DeviceStore.SavedDevice>,
        val liveIds: Set<String>,
        val udpCount: Int,
        val mdnsCount: Int,
        val subnetCount: Int = 0
    )

    internal fun computeScanPoolSize(probeTargetCount: Int): Int =
        (2 + probeTargetCount.coerceAtLeast(0)).coerceIn(4, 12)

    internal fun shouldRunSubnetFallback(savedIds: Set<String>, liveIds: Set<String>): Boolean =
        liveIds.isEmpty() || (savedIds.isNotEmpty() && !liveIds.containsAll(savedIds))

    // mDNS TXT 属性可能滞后于实时状态，不允许低优先级通道覆盖 UDP / HTTP /api/hello 的最新字段
    internal fun shouldAcceptCandidate(prev: Candidate?, incoming: Candidate): Boolean =
        prev == null || incoming.source >= prev.source

    internal fun shouldSkipHelloProbe(existing: Candidate?): Boolean =
        existing != null && existing.source >= SOURCE_UDP

    internal fun hasDisplayChange(prev: LanNet.DiscoveredDevice?, next: LanNet.DiscoveredDevice): Boolean =
        prev == null ||
            prev.ip != next.ip ||
            prev.port != next.port ||
            prev.scheme != next.scheme ||
            prev.name != next.name ||
            prev.version != next.version ||
            prev.isTv != next.isTv ||
            prev.questions != next.questions

    fun scan(
        context: Context,
        onStreamUpdate: (merged: List<DeviceStore.SavedDevice>, liveIds: Set<String>) -> Unit
    ): ScanResult {
        val foundLock = Any()
        val foundMap = LinkedHashMap<String, Candidate>()
        val finished = AtomicBoolean(false)
        val savedSnapshot = DeviceStore.load(context)
        val probeTargets = savedSnapshot.take(10)
        // 按目标数动态开并发，避免多台离线设备占满固定 4 线程池阻塞 UDP/mDNS 与在线设备探测
        val scanPool = Executors.newFixedThreadPool(computeScanPoolSize(probeTargets.size))

        fun onDeviceStreamed(dev: LanNet.DiscoveredDevice, source: Int) {
            synchronized(foundLock) {
                if (finished.get()) return
                val prev = foundMap[dev.id]
                val incoming = Candidate(dev, source)
                if (!shouldAcceptCandidate(prev, incoming)) return
                foundMap[dev.id] = incoming
                if (!hasDisplayChange(prev?.device, dev)) return
                val liveSnapshot = foundMap.values.map { it.device }
                val liveIds = foundMap.keys.toSet()
                val merged = DeviceStore.recordDiscovered(context, liveSnapshot)
                onStreamUpdate(merged, liveIds)
            }
        }

        var udpCount = 0
        var mdnsCount = 0
        var subnetCount = 0
        try {
            try {
                val latch = CountDownLatch(2 + probeTargets.size)
                scanPool.execute {
                    try {
                        udpCount = LanNet.discoverStudyOnTvDevices(timeoutMs = 1200L) { dev ->
                            onDeviceStreamed(dev, SOURCE_UDP)
                        }.size
                    } finally {
                        latch.countDown()
                    }
                }
                scanPool.execute {
                    try {
                        mdnsCount = ParentMdnsDiscovery.browse(context, timeoutMs = 1200L) { dev ->
                            onDeviceStreamed(dev, SOURCE_MDNS)
                        }.size
                    } finally {
                        latch.countDown()
                    }
                }
                for (saved in probeTargets) {
                    scanPool.execute {
                        try {
                            val skip = synchronized(foundLock) {
                                finished.get() || shouldSkipHelloProbe(foundMap[saved.id])
                            }
                            if (!skip) {
                                LanNet.probeHello(saved.ip, saved.port, timeoutMs = 1200, scheme = saved.scheme)
                                    ?.let { dev -> onDeviceStreamed(dev, SOURCE_HELLO) }
                            }
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                latch.await(2000L, TimeUnit.MILLISECONDS)
            } finally {
                scanPool.shutdownNow()
            }

            val (liveAfterPrimary, foundIps) = synchronized(foundLock) {
                foundMap.keys.toSet() to foundMap.values.map { it.device.ip }.toSet()
            }
            val savedLanIds = savedSnapshot.filter { LanNet.isPrivateLanIp(it.ip) }.map { it.id }.toSet()
            if (shouldRunSubnetFallback(savedLanIds, liveAfterPrimary)) {
                subnetCount = LanNet.scanStudyOnTvSubnet(
                    port = LanNet.DEFAULT_HTTP_PORT,
                    connectTimeoutMs = 220,
                    maxTotalMs = 1800L,
                    skipIps = foundIps,
                    onFound = { dev -> onDeviceStreamed(dev, SOURCE_HELLO) }
                ).size
            }

            val (finalFound, merged) = synchronized(foundLock) {
                finished.set(true)
                val found = foundMap.values.map { it.device }
                val resultMerged = if (found.isNotEmpty()) {
                    DeviceStore.recordDiscovered(context, found)
                } else {
                    savedSnapshot
                }
                found to resultMerged
            }
            return ScanResult(
                merged = merged,
                liveIds = finalFound.map { it.id }.toSet(),
                udpCount = udpCount,
                mdnsCount = mdnsCount,
                subnetCount = subnetCount
            )
        } finally {
            synchronized(foundLock) { finished.set(true) }
        }
    }
}
