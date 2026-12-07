package com.studyontv.parent

import android.content.Context
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 家长端多通道局域网设备扫描器：
 * 并行运行 UDP 18099 广播、mDNS（`_studyontv._tcp.`）浏览与已存设备并发直连探测，
 * 每发现一台设备立即流式回调，避免干等整轮扫描超时。
 */
object ParentLanScanner {
    data class ScanResult(
        val merged: List<DeviceStore.SavedDevice>,
        val liveIds: Set<String>,
        val udpCount: Int,
        val mdnsCount: Int
    )

    fun scan(
        context: Context,
        onStreamUpdate: (merged: List<DeviceStore.SavedDevice>, liveIds: Set<String>) -> Unit
    ): ScanResult {
        val foundLock = Any()
        val foundMap = LinkedHashMap<String, LanNet.DiscoveredDevice>()
        val savedSnapshot = DeviceStore.load(context)
        val scanPool = Executors.newFixedThreadPool(4)

        fun onDeviceStreamed(dev: LanNet.DiscoveredDevice) {
            val liveSnapshot: List<LanNet.DiscoveredDevice>
            val liveIds: Set<String>
            synchronized(foundLock) {
                val prev = foundMap.put(dev.id, dev)
                if (prev != null && prev.ip == dev.ip && prev.port == dev.port && prev.name == dev.name) return
                liveSnapshot = foundMap.values.toList()
                liveIds = foundMap.keys.toSet()
            }
            val merged = DeviceStore.recordDiscovered(context, liveSnapshot)
            onStreamUpdate(merged, liveIds)
        }

        var udpCount = 0
        var mdnsCount = 0
        try {
            val probeTargets = savedSnapshot.take(8)
            val latch = CountDownLatch(2 + probeTargets.size)
            scanPool.execute {
                try {
                    udpCount = LanNet.discoverStudyOnTvDevices(timeoutMs = 1200L, onFound = ::onDeviceStreamed).size
                } finally {
                    latch.countDown()
                }
            }
            scanPool.execute {
                try {
                    mdnsCount = ParentMdnsDiscovery.browse(context, timeoutMs = 1200L, onFound = ::onDeviceStreamed).size
                } finally {
                    latch.countDown()
                }
            }
            for (saved in probeTargets) {
                scanPool.execute {
                    try {
                        val alreadyFound = synchronized(foundLock) { saved.id in foundMap }
                        if (!alreadyFound) {
                            LanNet.probeHello(saved.ip, saved.port, timeoutMs = 1200, scheme = saved.scheme)
                                ?.let(::onDeviceStreamed)
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            latch.await(2600L, TimeUnit.MILLISECONDS)
        } finally {
            scanPool.shutdownNow()
        }

        val finalFound = synchronized(foundLock) { foundMap.values.toList() }
        val merged = if (finalFound.isNotEmpty()) {
            DeviceStore.recordDiscovered(context, finalFound)
        } else {
            savedSnapshot
        }
        return ScanResult(
            merged = merged,
            liveIds = finalFound.map { it.id }.toSet(),
            udpCount = udpCount,
            mdnsCount = mdnsCount
        )
    }
}
