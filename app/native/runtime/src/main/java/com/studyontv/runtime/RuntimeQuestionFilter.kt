package com.studyontv.runtime

import com.studyontv.host.HostBridge
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 热更内核侧题库「仅看已暂停」查询与「一键恢复全部已暂停题目」路由补丁：
 * 让已发版的 `v0.7.3` 设备（hostApi = 5）无需重装主包即可支持 `pausedOnly=1` 与 `allPaused=true`，
 * 并按 500 题分页回环扫描宿主接口，确保超大题库也不会撞上 4 MB 单次响应上限。
 */
internal object RuntimeQuestionFilter {
    private const val CHUNK_SIZE = 500
    private const val MAX_SCAN = 50_000
    private const val PAUSE_BATCH_SIZE = 2_000
    private val FILTER_KEYS = listOf("subject", "level", "bank", "search", "type", "difficulty", "answerStatus", "wrong", "sort", "inlineMedia")

    fun intercept(request: RuntimeApiRequest, bridge: HostBridge?): RuntimeApiResponse? {
        if (!request.isParent || bridge == null) return null
        if (request.method == "GET" && request.path == "/api/questions") {
            val pausedOnly = request.query["pausedOnly"] == "1" || request.query["status"] == "paused"
            if (!pausedOnly) return null
            return handlePausedOnlyList(request, bridge)
        }
        if (request.method == "POST" && request.path == "/api/questions/pause") {
            val input = try { JSONObject(request.body.ifBlank { "{}" }) } catch (_: Exception) { return null }
            if (!input.optBoolean("allPaused", false)) return null
            return handleRestoreAllPaused(request, input, bridge)
        }
        return null
    }

    internal fun buildForwardedQuery(params: Map<String, String>, limit: Int, offset: Int): String {
        val parts = ArrayList<String>(FILTER_KEYS.size + 4)
        parts.add("enabledOnly=false")
        parts.add("limit=$limit")
        parts.add("offset=$offset")
        val rawSort = params["sort"]?.trim().orEmpty()
        val safeSort = if (rawSort.isEmpty() || rawSort == "random") "newest" else rawSort
        parts.add("sort=${URLEncoder.encode(safeSort, "UTF-8")}")
        for (k in FILTER_KEYS) {
            if (k == "sort") continue
            val v = params[k]?.trim().orEmpty()
            if (v.isNotEmpty()) {
                parts.add("${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}")
            }
        }
        return parts.joinToString("&")
    }

    private fun scanPausedQuestions(bridge: HostBridge, filterParams: Map<String, String>): Pair<List<JSONObject>, String>? {
        val matched = ArrayList<JSONObject>()
        var activeChild = ""
        var offset = 0
        while (offset < MAX_SCAN) {
            val q = buildForwardedQuery(filterParams, CHUNK_SIZE, offset)
            val raw = bridge.localApi("GET", "/api/questions?$q", "", asParent = true, bypassIntercept = true)
            val env = try { JSONObject(raw) } catch (_: Exception) { return null }
            if (env.optInt("status", 0) !in 200..299) return null
            val page = try { JSONObject(env.optString("body")) } catch (_: Exception) { return null }
            if (activeChild.isEmpty()) activeChild = page.optString("activeChild", "")
            val items = page.optJSONArray("items") ?: break
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                if (!item.optBoolean("enabled", true)) matched.add(item)
            }
            val total = page.optInt("total", 0)
            offset += items.length()
            if (items.length() < CHUNK_SIZE || offset >= total) break
        }
        return matched to activeChild
    }

    private fun handlePausedOnlyList(request: RuntimeApiRequest, bridge: HostBridge): RuntimeApiResponse? {
        val scanned = scanPausedQuestions(bridge, request.query) ?: return null
        val (pausedItems, activeChild) = scanned
        val limit = (request.query["limit"]?.toIntOrNull() ?: 500).coerceIn(1, MAX_SCAN)
        val offset = (request.query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val sliced = JSONArray()
        val end = minOf(pausedItems.size, offset + limit)
        if (offset < end) {
            for (i in offset until end) sliced.put(pausedItems[i])
        }
        val out = JSONObject()
            .put("items", sliced)
            .put("total", pausedItems.size)
            .put("offset", offset)
            .put("limit", limit)
            .put("activeChild", activeChild)
        return RuntimeApiResponse(200, out.toString())
    }

    private fun handleRestoreAllPaused(
        request: RuntimeApiRequest,
        input: JSONObject,
        bridge: HostBridge
    ): RuntimeApiResponse? {
        val enabled = input.optBoolean("enabled", true)
        val filters = HashMap<String, String>()
        for (k in listOf("subject", "level", "bank", "search", "type", "difficulty", "answerStatus")) {
            val v = input.optString(k).trim()
            if (v.isNotEmpty() && v != "all") filters[k] = v
        }
        if (input.optBoolean("wrong", false) || filters["answerStatus"] == "wrong") {
            filters["wrong"] = "1"
            filters.remove("answerStatus")
        }
        val scanned = scanPausedQuestions(bridge, filters) ?: return null
        val ids = scanned.first.mapNotNull { it.optString("id").takeIf { id -> id.isNotEmpty() } }
        if (ids.isEmpty()) {
            return RuntimeApiResponse(200, JSONObject().put("ok", true).put("updated", 0).toString())
        }
        val expectedChild = request.query["expectedChild"]?.trim().orEmpty()
        val path = if (expectedChild.isNotEmpty()) {
            "/api/questions/pause?expectedChild=${URLEncoder.encode(expectedChild, "UTF-8")}"
        } else {
            "/api/questions/pause"
        }
        var totalUpdated = 0
        var i = 0
        while (i < ids.size) {
            val end = minOf(ids.size, i + PAUSE_BATCH_SIZE)
            val batch = JSONArray()
            for (j in i until end) batch.put(ids[j])
            val body = JSONObject().put("ids", batch).put("enabled", enabled).toString()
            val raw = bridge.localApi("POST", path, body, asParent = true, bypassIntercept = true)
            val env = try { JSONObject(raw) } catch (_: Exception) { return null }
            val status = env.optInt("status", 500)
            if (status !in 200..299) {
                return RuntimeApiResponse(status, env.optString("body").ifBlank { """{"error":"pause_failed"}""" })
            }
            val resObj = try { JSONObject(env.optString("body")) } catch (_: Exception) { JSONObject() }
            totalUpdated += resObj.optInt("updated", 0)
            i = end
        }
        return RuntimeApiResponse(200, JSONObject().put("ok", true).put("updated", totalUpdated).toString())
    }
}
