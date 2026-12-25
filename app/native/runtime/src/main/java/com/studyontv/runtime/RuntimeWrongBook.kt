package com.studyontv.runtime

import com.studyontv.host.HostBridge
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 热更内核侧错题本扩展路由：
 * 补齐 `v0.7.3` 宿主尚不支持的 `scope=ever`（历史全部曾错题）、`subject=__uncategorized__`（未分类）
 * 与 `all=1`（突破 500 题截断，供一键提取给 AI / 导出文档），按 500 题分块回环扫描宿主接口，
 * 避免单次响应撞上 4 MB 限制。
 */
internal object RuntimeWrongBook {
    private const val CHUNK_SIZE = 500
    private const val MAX_SCAN = 50_000
    private const val MAX_OUTPUT = 5_000
    const val UNCATEGORIZED = "__uncategorized__"

    private val learningPolicy = RuntimeLearningPolicy()

    fun intercept(request: RuntimeApiRequest, bridge: HostBridge?): RuntimeApiResponse? {
        if (!request.isParent || bridge == null) return null
        if (request.method != "GET" || request.path != "/api/wrong-questions") return null
        val scope = if (request.query["scope"] == "ever") "ever" else "current"
        val subject = request.query["subject"]?.trim().orEmpty()
        val all = request.query["all"] == "1"
        if (scope != "ever" && subject != UNCATEGORIZED && !all) return null
        return buildWrongList(request.query, scope, subject, bridge)
    }

    internal fun buildQuestionsQuery(
        scope: String,
        subject: String,
        level: String,
        bank: String,
        keyword: String,
        limit: Int,
        offset: Int
    ): String {
        val parts = ArrayList<String>(10)
        parts.add("enabledOnly=true")
        parts.add("sort=newest")
        parts.add("limit=$limit")
        parts.add("offset=$offset")
        if (scope != "ever") parts.add("wrong=1")
        if (subject.isNotEmpty() && subject != UNCATEGORIZED) {
            parts.add("subject=${URLEncoder.encode(subject, "UTF-8")}")
        }
        if (level.isNotEmpty()) parts.add("level=${URLEncoder.encode(level, "UTF-8")}")
        if (bank.isNotEmpty() && bank != "默认题库") parts.add("bank=${URLEncoder.encode(bank, "UTF-8")}")
        if (keyword.isNotEmpty()) parts.add("search=${URLEncoder.encode(keyword, "UTF-8")}")
        return parts.joinToString("&")
    }

    private fun fetchCurrentMeta(bridge: HostBridge): Pair<Pair<Long, JSONArray>, Pair<Map<String, Long>, Map<String, String>>> {
        val empty = (0L to JSONArray()) to (emptyMap<String, Long>() to emptyMap<String, String>())
        val raw = bridge.localApi("GET", "/api/wrong-questions", "", asParent = true, bypassIntercept = true)
        val env = try { JSONObject(raw) } catch (_: Exception) { return empty }
        if (env.optInt("status", 0) !in 200..299) return empty
        val body = try { JSONObject(env.optString("body")) } catch (_: Exception) { return empty }
        val extraPool = body.optLong("extraPool", 0L)
        val extraQueueIds = body.optJSONArray("extraQueueIds") ?: JSONArray()
        val lastAtMap = HashMap<String, Long>()
        val lastWrongMap = HashMap<String, String>()
        val items = body.optJSONArray("items")
        if (items != null) {
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val id = it.optString("id")
                val ts = it.optLong("lastAt", 0L)
                val lw = it.optString("lastWrongAnswer").trim()
                if (id.isNotEmpty() && ts > 0L) lastAtMap[id] = ts
                if (id.isNotEmpty() && lw.isNotEmpty()) lastWrongMap[id] = lw
            }
        }
        return (extraPool to extraQueueIds) to (lastAtMap to lastWrongMap)
    }

    private fun buildWrongList(
        query: Map<String, String>,
        scope: String,
        subject: String,
        bridge: HostBridge
    ): RuntimeApiResponse? {
        val level = query["level"]?.trim().orEmpty()
        val bank = query["bank"]?.trim().orEmpty()
        val keyword = query["q"]?.trim().orEmpty()
        val (extraMeta, lookupMeta) = fetchCurrentMeta(bridge)
        val (extraPool, extraQueueIds) = extraMeta
        val (lastAtById, lastWrongById) = lookupMeta

        val rows = ArrayList<JSONObject>()
        var offset = 0
        while (offset < MAX_SCAN) {
            val qs = buildQuestionsQuery(scope, subject, level, bank, keyword, CHUNK_SIZE, offset)
            val raw = bridge.localApi("GET", "/api/questions?$qs", "", asParent = true, bypassIntercept = true)
            val env = try { JSONObject(raw) } catch (_: Exception) { return null }
            if (env.optInt("status", 0) !in 200..299) return null
            val page = try { JSONObject(env.optString("body")) } catch (_: Exception) { return null }
            val items = page.optJSONArray("items") ?: break
            for (i in 0 until items.length()) {
                val q = items.optJSONObject(i) ?: continue
                if (!q.optBoolean("enabled", true)) continue
                val stats = q.optJSONObject("stats") ?: continue
                val answered = stats.optInt("answered", 0)
                val correct = stats.optInt("correct", 0)
                val lastCorrectVal = stats.opt("lastCorrect")
                val lastCorrectIsFalse = lastCorrectVal == false
                val lastCorrectIsTrue = lastCorrectVal == true
                val isMatch = if (scope == "ever") {
                    lastCorrectIsFalse || answered > correct
                } else {
                    lastCorrectIsFalse
                }
                if (!isMatch) continue
                val subj = q.optString("subject").trim()
                if (subject == UNCATEGORIZED && subj.isNotEmpty() && subj != "未分类") continue
                val bankName = q.optString("bank").trim().ifEmpty { "默认题库" }
                if (bank == "默认题库" && bankName != "默认题库") continue

                val id = q.optString("id")
                val wrongCount = (answered - correct).coerceAtLeast(if (lastCorrectIsFalse) 1 else 0)
                val lastAt = lastAtById[id] ?: 0L
                val lastWrongAnswer = stats.optString("lastWrongAnswer").trim().ifEmpty { lastWrongById[id].orEmpty() }
                val options = q.optJSONArray("a") ?: JSONArray()
                val answer = try { learningPolicy.formatAnswerDisplay(q.toString()) } catch (_: Exception) { "" }
                rows.add(
                    JSONObject()
                        .put("id", id)
                        .put("q", q.optString("q"))
                        .put("type", q.optString("type").ifBlank { "single" })
                        .put("subject", subj)
                        .put("level", q.optString("level").trim())
                        .put("bank", bankName)
                        .put("options", options)
                        .put("answer", answer)
                        .put("explain", q.optString("tip"))
                        .put("answered", answered)
                        .put("correct", correct)
                        .put("wrongCount", wrongCount)
                        .put("lastAt", lastAt)
                        .put("lastCorrect", lastCorrectIsTrue)
                        .apply { if (lastWrongAnswer.isNotEmpty()) put("lastWrongAnswer", lastWrongAnswer) }
                )
            }
            val total = page.optInt("total", 0)
            offset += items.length()
            if (items.length() < CHUNK_SIZE || offset >= total) break
        }

        rows.sortWith(
            compareBy<JSONObject> { it.optBoolean("lastCorrect", false) }
                .thenByDescending { it.optLong("lastAt", 0L) }
                .thenByDescending { it.optInt("wrongCount", 0) }
        )
        val outItems = JSONArray()
        for (i in 0 until minOf(rows.size, MAX_OUTPUT)) outItems.put(rows[i])
        val payload = JSONObject()
            .put("items", outItems)
            .put("total", rows.size)
            .put("extraPool", extraPool)
            .put("extraQueueIds", extraQueueIds)
            .put("scope", scope)
        return RuntimeApiResponse(200, payload.toString())
    }
}
