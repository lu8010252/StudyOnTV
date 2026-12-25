package com.studyontv.tv

import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.runtime.RuntimeEntryImpl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigCompatTest {

    private class FakeBridge(
        private val hostSupportsLookFields: Boolean
    ) : HostBridge {
        override val env = HostEnv("tv", "0.7.4", 83, localOnly = true, debug = false)
        var activeChild = "child-a"
        val kv = mutableMapOf<String, String>()
        var hostConfig = JSONObject().put("theme", "dark").put("version", 1)

        override fun log(level: String, tag: String, message: String) {}
        override fun configJson(): String = hostConfig.toString()
        override fun isTv(): Boolean = true
        override fun showGate(reason: String): Boolean = false
        override fun hideGates() {}
        override fun refreshGateNow() {}

        override fun kvGet(key: String, childScoped: Boolean): String =
            kv[if (childScoped) "$activeChild:$key" else key].orEmpty()

        override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean {
            kv[if (childScoped) "$activeChild:$key" else key] = value
            return true
        }

        override fun kvRemove(key: String, childScoped: Boolean): Boolean {
            kv.remove(if (childScoped) "$activeChild:$key" else key)
            return true
        }

        override fun localApi(
            method: String,
            path: String,
            bodyJson: String,
            asParent: Boolean,
            bypassIntercept: Boolean
        ): String {
            assertTrue(bypassIntercept)
            if (method == "PUT" && path == "/api/config") {
                val input = JSONObject(bodyJson)
                hostConfig.put("version", hostConfig.optInt("version", 1) + 1)
                if (hostSupportsLookFields) {
                    if (input.has("learningColor")) hostConfig.put("learningColor", input.getString("learningColor"))
                    if (input.has("learningStyle")) hostConfig.put("learningStyle", input.getString("learningStyle"))
                }
                return JSONObject()
                    .put("status", 200)
                    .put("body", JSONObject().put("config", JSONObject(hostConfig.toString())).toString())
                    .toString()
            }
            if (method == "GET" && (path.startsWith("/api/state") || path.startsWith("/api/learning/state"))) {
                if (path.startsWith("/api/learning/state")) assertEquals(false, asParent)
                return JSONObject()
                    .put("status", 200)
                    .put("body", JSONObject().put("config", JSONObject(hostConfig.toString())).toString())
                    .toString()
            }
            return JSONObject().put("status", 404).put("body", "{}").toString()
        }
    }

    @Test
    fun persistsAndInjectsLearningColorAndStyleOnLegacyHostPerChild() {
        val bridge = FakeBridge(hostSupportsLookFields = false)
        val entry = RuntimeEntryImpl()
        entry.onStart(bridge)

        // 未保存过外观字段时 GET 走零开销快路径（不拦截）
        assertNull(
            entry.lan.interceptApi(
                RuntimeApiRequest("GET", "/api/learning/state", emptyMap(), "", isParent = false, isDevice = true, isLocal = true)
            )
        )

        // 非法色值直接 400 拒绝
        val bad = entry.lan.interceptApi(
            RuntimeApiRequest("PUT", "/api/config", emptyMap(), """{"learningColor":"rainbow"}""", isParent = true, isDevice = false, isLocal = true)
        )
        assertEquals(400, bad?.statusCode)

        // 老宿主保存 learningColor 与 learningStyle 后，响应与后续轮询状态均正确回填
        val put = entry.lan.interceptApi(
            RuntimeApiRequest("PUT", "/api/config", emptyMap(), """{"learningColor":"blue","learningStyle":"cards"}""", isParent = true, isDevice = false, isLocal = true)
        )!!
        assertEquals(200, put.statusCode)
        val putCfg = JSONObject(put.jsonBody).getJSONObject("config")
        assertEquals("blue", putCfg.getString("learningColor"))
        assertEquals("cards", putCfg.getString("learningStyle"))

        val devicePoll = entry.lan.interceptApi(
            RuntimeApiRequest("GET", "/api/learning/state", mapOf("study" to "1"), "", isParent = false, isDevice = true, isLocal = true)
        )!!
        val pollCfg = JSONObject(devicePoll.jsonBody).getJSONObject("config")
        assertEquals("blue", pollCfg.getString("learningColor"))
        assertEquals("cards", pollCfg.getString("learningStyle"))

        // 切到第二个孩子后互相隔离，不串色
        bridge.activeChild = "child-b"
        assertNull(
            entry.lan.interceptApi(
                RuntimeApiRequest("GET", "/api/state", emptyMap(), "", isParent = true, isDevice = false, isLocal = true)
            )
        )
    }

    @Test
    fun yieldsToNativeHostAndClearsLegacyKvWhenHostSupportsLookFields() {
        val bridge = FakeBridge(hostSupportsLookFields = true)
        bridge.hostConfig.put("learningColor", "green").put("learningStyle", "lines")
        bridge.kvSet("cfg_learning_color", "violet", childScoped = true)
        val entry = RuntimeEntryImpl()
        entry.onStart(bridge)

        val put = entry.lan.interceptApi(
            RuntimeApiRequest("PUT", "/api/config", emptyMap(), """{"learningColor":"honey","learningStyle":"book"}""", isParent = true, isDevice = false, isLocal = true)
        )!!
        assertEquals(200, put.statusCode)
        val cfg = JSONObject(put.jsonBody).getJSONObject("config")
        assertEquals("honey", cfg.getString("learningColor"))
        assertEquals("book", cfg.getString("learningStyle"))
        assertEquals("", bridge.kvGet("cfg_learning_color", childScoped = true))
    }
}
