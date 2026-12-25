package com.studyontv.tv

import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.runtime.RuntimeEntryImpl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class RuntimeWrongBookTest {

    @Test
    fun runtimeWrongBookSupportsEverScopeUncategorizedAndChunkedFullExtract() {
        val entry = RuntimeEntryImpl()
        // 构造 620 道启用题，覆盖跨 500 题分块、当前未掌握、历史曾错后答对、未分类学科与全对题
        val bank = (1..620).map { i ->
            val subject = when {
                i % 10 == 0 -> ""
                i % 2 == 0 -> "数学"
                else -> "英语"
            }
            val (answered, correct, lastCorrect) = when {
                i % 6 == 0 -> Triple(3, 1, false)       // 当前未掌握（103 题）
                i % 6 == 1 -> Triple(4, 2, true)        // 曾错后最近答对（104 题）
                else -> Triple(2, 2, true)              // 从未答错
            }
            JSONObject()
                .put("id", "q$i")
                .put("q", "第 $i 题干")
                .put("type", "single")
                .put("subject", subject)
                .put("level", "三年级")
                .put("bank", "默认题库")
                .put("a", JSONArray(listOf("选项1", "选项2")))
                .put("k", 1)
                .put("tip", "解析 $i")
                .put("enabled", true)
                .put(
                    "stats",
                    JSONObject()
                        .put("presented", answered)
                        .put("answered", answered)
                        .put("correct", correct)
                        .put("lastCorrect", lastCorrect)
                        .apply { if (i == 6) put("lastWrongAnswer", "A. 选项1") }
                )
        }

        val fakeBridge = object : HostBridge {
            override val env = HostEnv("tv", "0.7.3", 82, localOnly = false, debug = true)
            override fun log(level: String, tag: String, message: String) {}
            override fun configJson(): String = "{}"
            override fun isTv(): Boolean = true
            override fun showGate(reason: String): Boolean = false
            override fun hideGates() {}
            override fun refreshGateNow() {}

            override fun localApi(
                method: String,
                path: String,
                bodyJson: String,
                asParent: Boolean,
                bypassIntercept: Boolean
            ): String {
                assertTrue(asParent)
                assertTrue(bypassIntercept)
                if (method == "GET" && path == "/api/wrong-questions") {
                    val meta = JSONObject()
                        .put("extraPool", 5)
                        .put("extraQueueIds", JSONArray(listOf("q6")))
                        .put("items", JSONArray().put(JSONObject().put("id", "q6").put("lastAt", 1_700_000_999_000L)))
                    return JSONObject().put("status", 200).put("body", meta.toString()).toString()
                }
                if (method == "GET" && path.startsWith("/api/questions?")) {
                    val qs = path.substringAfter("?").split("&").associate {
                        val kv = it.split("=", limit = 2)
                        URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
                    }
                    val wrongOnly = qs["wrong"] == "1"
                    val subj = qs["subject"].orEmpty()
                    val filtered = bank.filter { q ->
                        val stats = q.getJSONObject("stats")
                        (!wrongOnly || stats.opt("lastCorrect") == false) &&
                            (subj.isEmpty() || q.optString("subject") == subj)
                    }
                    val limit = qs["limit"]?.toInt() ?: 500
                    val offset = qs["offset"]?.toInt() ?: 0
                    val slice = JSONArray()
                    for (j in offset until minOf(filtered.size, offset + limit)) slice.put(filtered[j])
                    val body = JSONObject()
                        .put("items", slice)
                        .put("total", filtered.size)
                        .put("offset", offset)
                        .put("limit", limit)
                        .toString()
                    return JSONObject().put("status", 200).put("body", body).toString()
                }
                return JSONObject().put("status", 404).put("body", "{}").toString()
            }
        }
        entry.onStart(fakeBridge)

        // 1. 非家长请求不拦截；常规未带扩展参数的请求透传宿主 SQL
        assertNull(entry.lan.interceptApi(RuntimeApiRequest("GET", "/api/wrong-questions", mapOf("scope" to "ever"), "", isParent = false, isDevice = true, isLocal = true)))
        assertNull(entry.lan.interceptApi(RuntimeApiRequest("GET", "/api/wrong-questions", mapOf("subject" to "数学"), "", isParent = true, isDevice = false, isLocal = true)))

        // 2. scope=ever 应跨分块拉出全部当前未掌握（103）+ 历史曾错后答对（104）= 207 题，且未掌握优先并保留 q6 的 lastAt
        val everResp = entry.lan.interceptApi(
            RuntimeApiRequest("GET", "/api/wrong-questions", mapOf("scope" to "ever"), "", isParent = true, isDevice = false, isLocal = true)
        )
        assertNotNull(everResp)
        assertEquals(200, everResp!!.statusCode)
        val everJson = JSONObject(everResp.jsonBody)
        assertEquals("ever", everJson.getString("scope"))
        assertEquals(207, everJson.getInt("total"))
        assertEquals(5, everJson.getInt("extraPool"))
        val everItems = everJson.getJSONArray("items")
        assertEquals(207, everItems.length())
        // q6 既未掌握又有最新 lastAt，应排在首位，答案格式由 RuntimeLearningPolicy 统一产出
        assertEquals("q6", everItems.getJSONObject(0).getString("id"))
        assertEquals(1_700_000_999_000L, everItems.getJSONObject(0).getLong("lastAt"))
        assertEquals("B. 选项2", everItems.getJSONObject(0).getString("answer"))
        assertEquals("A. 选项1", everItems.getJSONObject(0).getString("lastWrongAnswer"))
        assertFalse(everItems.getJSONObject(0).getBoolean("lastCorrect"))
        // 排在后面的历史曾错题 lastCorrect 应为 true
        assertTrue(everItems.getJSONObject(206).getBoolean("lastCorrect"))

        // 3. subject=__uncategorized__ 只返回空学科/未分类的当前未掌握错题（6 与 10 的公倍数：30,60,...,600 共 20 题）
        val uncatResp = entry.lan.interceptApi(
            RuntimeApiRequest("GET", "/api/wrong-questions", mapOf("subject" to "__uncategorized__"), "", isParent = true, isDevice = false, isLocal = true)
        )
        assertNotNull(uncatResp)
        val uncatItems = JSONObject(uncatResp!!.jsonBody).getJSONArray("items")
        assertEquals(20, uncatItems.length())
        for (k in 0 until uncatItems.length()) {
            assertEquals("", uncatItems.getJSONObject(k).getString("subject"))
        }

        // 4. all=1 在 current 模式下走 wrong=1 快速路径并完整返回全部 103 题
        val allResp = entry.lan.interceptApi(
            RuntimeApiRequest("GET", "/api/wrong-questions", mapOf("all" to "1"), "", isParent = true, isDevice = false, isLocal = true)
        )
        assertNotNull(allResp)
        assertEquals(103, JSONObject(allResp!!.jsonBody).getInt("total"))
    }
}
