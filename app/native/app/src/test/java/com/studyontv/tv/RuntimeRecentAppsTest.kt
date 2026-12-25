package com.studyontv.tv

import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.runtime.RuntimeEntryImpl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRecentAppsTest {

    private class FakeBridge(
        private val hostApps: List<Pair<String, String>>,
        var liveForeground: String = ""
    ) : HostBridge {
        val kv = LinkedHashMap<String, String>()
        var kvWriteCount = 0
        override val env = HostEnv("tv", "0.7.6", 85, localOnly = true, debug = false)
        override fun log(level: String, tag: String, message: String) {}
        override fun configJson(): String = "{}"
        override fun isTv(): Boolean = true
        override fun showGate(reason: String): Boolean = false
        override fun hideGates() {}
        override fun refreshGateNow() {}
        override fun kvGet(key: String, childScoped: Boolean): String = kv[key].orEmpty()
        override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean {
            kv[key] = value
            kvWriteCount++
            return true
        }
        override fun deviceSnapshotJson(): String = JSONObject().put("foreground", liveForeground).toString()
        override fun localApi(method: String, path: String, bodyJson: String, asParent: Boolean, bypassIntercept: Boolean): String {
            if (method == "GET" && path == "/api/apps" && bypassIntercept) {
                val arr = JSONArray()
                for ((pkg, name) in hostApps) {
                    arr.put(JSONObject().put("package", pkg).put("name", name))
                }
                return JSONObject().put("status", 200).put("body", JSONObject().put("items", arr).toString()).toString()
            }
            return """{"status":404,"body":"{}"}"""
        }
    }

    private fun tick(
        pkg: String?,
        isLauncher: Boolean = false,
        isTransient: Boolean = false,
        isExempt: Boolean = false,
        ownForeground: Boolean = false
    ) = GateTickInput(
        awake = true,
        monitoring = true,
        ownForeground = ownForeground,
        isTv = true,
        pkg = pkg,
        ownPackage = "com.studyontv.tv",
        whitelistedNow = false,
        isExempt = isExempt,
        isExemptNonSettings = false,
        isLauncher = isLauncher,
        launcherPlaying = false,
        isTransient = isTransient,
        trafficAssistPlaying = false,
        free = false,
        settingsBlocked = false,
        appRestricted = false,
        reason = "",
        pendingFeedback = false,
        practiceMode = false,
        hasGate = false
    )

    @Test
    fun recordsHiddenIptvForegroundAppsAndMergesIntoAppsListWithoutLeakingSystemPackages() {
        val bridge = FakeBridge(
            hostApps = listOf(
                "com.alpha.app" to "Alpha",
                "com.example.livetv" to "电视直播",
                "com.zeta.app" to "Zeta"
            )
        )
        val entry = RuntimeEntryImpl()
        entry.onStart(bridge)

        // 桌面、系统临时窗、设置和自身包名绝不写入最近应用
        entry.gate.evaluateTick(tick("com.mitv.tvhome", isLauncher = true, isExempt = true))
        entry.gate.evaluateTick(tick("com.android.systemui", isTransient = true, isExempt = true))
        entry.gate.evaluateTick(tick("com.android.tv.settings", isExempt = true))
        entry.gate.evaluateTick(tick("com.studyontv.tv", ownForeground = true, isExempt = true))
        assertEquals(0, bridge.kvWriteCount)

        // 先打开已在列表中的普通直播，再打开宿主 /api/apps 枚举不到的无图标运营商 IPTV（连刷两拍只写一次 KV）
        entry.gate.evaluateTick(tick("com.example.livetv"))
        entry.gate.evaluateTick(tick("com.cmcc.iptv.player"))
        entry.gate.evaluateTick(tick("com.cmcc.iptv.player"))
        assertEquals(2, bridge.kvWriteCount)

        // 模拟进程重启后重新加载热更内核，校验持久化最近列表能正确恢复并合并到 /api/apps 顶部
        val restarted = RuntimeEntryImpl()
        restarted.onStart(bridge)
        bridge.liveForeground = "com.android.systemui"
        val resp = restarted.lan.interceptApi(
            RuntimeApiRequest("GET", "/api/apps", emptyMap(), "", isParent = true, isDevice = false, isLocal = true)
        )
        assertNotNull(resp)
        assertEquals(200, resp!!.statusCode)
        val items = JSONObject(resp.jsonBody).getJSONArray("items")
        assertEquals(4, items.length())

        // 无图标 IPTV 排第一，其次是刚打开过的电视直播（保留原中文名），其余宿主应用按原顺序跟在后面
        assertEquals("com.cmcc.iptv.player", items.getJSONObject(0).getString("package"))
        assertEquals("com.cmcc.iptv.player", items.getJSONObject(0).getString("name"))
        assertTrue(items.getJSONObject(0).optBoolean("recent"))

        assertEquals("com.example.livetv", items.getJSONObject(1).getString("package"))
        assertEquals("电视直播", items.getJSONObject(1).getString("name"))
        assertTrue(items.getJSONObject(1).optBoolean("recent"))

        assertEquals("com.alpha.app", items.getJSONObject(2).getString("package"))
        assertFalse(items.getJSONObject(2).optBoolean("recent"))
        assertEquals("com.zeta.app", items.getJSONObject(3).getString("package"))
    }
}
