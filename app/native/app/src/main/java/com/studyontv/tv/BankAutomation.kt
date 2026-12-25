package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 单线程串行同步，先验证完整批次再提交，失败保留本地题库。 */
object BankAutomation {
    private val worker = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val configLock = Any()
    private var checkedAt = 0L
    @Volatile private var autoAiFailureCount = 0
    @Volatile private var autoAiNextRetryAt = 0L
    @Volatile private var autoAiPausedFingerprint = ""
    private const val TICK_INTERVAL_MS = 15 * 60_000L
    private const val MAX_AI_BACKOFF_MS = 4 * 60 * 60_000L
    private const val MIN_VALID_REFILL_YEAR = 2024
    private val DATE_KEY_PATTERN = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .take(12).joinToString("") { "%02x".format(it.toInt() and 255) }

    /**
     * 区分「配置/鉴权/余额等不可自愈的失败」与「临时网络抖动」：
     * 401/402/404/未配置等错误不会靠每 15 分钟死磕自愈，在家长改配置或手动触发前暂停自动重试。
     */
    internal fun isPermanentAutoAiFailure(e: Throwable): Boolean {
        val msg = e.message.orEmpty()
        return msg.contains("API Key 无效") ||
            msg.contains("余额不足") ||
            msg.contains("HTTP 404") ||
            msg.contains("未配置") ||
            msg.contains("请先填写") ||
            msg.contains("仅本地隐私版")
    }

    internal fun computeAutoAiBackoffMs(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return 0L
        val shift = (consecutiveFailures - 1).coerceAtMost(4)
        return (TICK_INTERVAL_MS shl shift).coerceAtMost(MAX_AI_BACKOFF_MS)
    }

    private fun aiConfigFingerprint(store: LocalStore): String =
        hash(store.get("grading_settings", "{}") + "|" + store.get("bank_automation", "{}"))

    internal data class RefillDecision(
        val shouldGenerate: Boolean,
        val mode: String,
        val skipReason: String = ""
    )

    internal fun localCalendar(millis: Long): java.util.Calendar =
        java.util.Calendar.getInstance(java.util.TimeZone.getDefault()).apply { timeInMillis = millis }

    internal fun todayDateKey(cal: java.util.Calendar): String = "%04d-%02d-%02d".format(
        java.util.Locale.US,
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    internal fun isValidRefillDateKey(dateKey: String): Boolean {
        val m = DATE_KEY_PATTERN.matchEntire(dateKey.trim()) ?: return false
        val year = m.groupValues[1].toIntOrNull() ?: return false
        val month = m.groupValues[2].toIntOrNull() ?: return false
        val day = m.groupValues[3].toIntOrNull() ?: return false
        return year >= MIN_VALID_REFILL_YEAR && month in 1..12 && day in 1..31
    }

    internal fun decideAiRefill(
        dailyRefill: Boolean,
        lastDailyRefillDate: String,
        todayDate: String,
        enabledCount: Int,
        minimum: Int
    ): RefillDecision {
        if (dailyRefill) {
            val today = todayDate.trim()
            val last = lastDailyRefillDate.trim()
            if (!isValidRefillDateKey(today)) {
                if (enabledCount < minimum) return RefillDecision(true, "threshold")
                return RefillDecision(false, "skip", "系统时间尚未校准，暂不触发每日补题")
            }
            if (!isValidRefillDateKey(last) || today > last) return RefillDecision(true, "daily")
            if (enabledCount < minimum) return RefillDecision(true, "threshold")
            return RefillDecision(false, "skip", "今日已完成自动补题")
        }
        if (enabledCount < minimum) return RefillDecision(true, "threshold")
        return RefillDecision(false, "skip", "当前启用题 $enabledCount 道，未低于阈值 $minimum")
    }

    internal fun resetAutoAiCircuit() {
        autoAiFailureCount = 0
        autoAiNextRetryAt = 0L
        autoAiPausedFingerprint = ""
    }
    /** AI 补题可选题型（#125：电视上填空题输入麻烦，家长可以只补单选题） */
    private val QUESTION_TYPES = listOf("single", "multiple", "boolean", "text", "subjective")
    /** 老版本写死的题型，配置里没有 types 时沿用，避免升级后出题行为突然变化 */
    private val LEGACY_TYPES = listOf("single", "text")

    /** 题目禁用/删除的统一协调入口（默认走 LearningEngine 原子修复活跃轮次并刷新门卫；单测可注入替代）。 */
    internal var pauseQuestionsHandler: (LocalStore, List<String>) -> Int = { _, ids ->
        DeviceRuntime.learning.setQuestionsEnabled(ids, false).also { GateService.refreshNow() }
    }
    internal var externalRemovedHandler: (Set<String>) -> Unit = { ids ->
        if (ids.isNotEmpty()) {
            DeviceRuntime.learning.onExternalQuestionsRemoved(ids)
            GateService.refreshNow()
        }
    }

    internal fun formatFailureMessage(prefix: String, fallback: String, e: Throwable): String {
        val detail = e.message?.trim()?.take(160).orEmpty()
        return if (detail.isNotEmpty()) "$prefix：$detail；$fallback" else "$prefix，$fallback"
    }

    /** 与 BankMarket / GradingService 一致：公网远程题库必须走 HTTPS 防篡改，明文 HTTP 只允许局域网或本机地址。 */
    internal fun validateUrl(raw: String): URL {
        val url = try { URL(raw.trim()) } catch (_: Exception) {
            throw IllegalArgumentException("请使用不含用户名密码的 HTTP/HTTPS 地址")
        }
        require(url.protocol in listOf("http", "https") && url.userInfo == null && url.ref == null && url.host.isNotEmpty() && url.toString().length <= 2048) {
            "请使用不含用户名密码的 HTTP/HTTPS 地址"
        }
        LocalOnlyGuard.requireLocalUrl(url.toString(), "远程题库")
        val ok = url.protocol == "https" || (url.protocol == "http" && isPrivateHost(url.host))
        require(ok) { "公网远程题库必须使用 HTTPS；HTTP 只允许局域网或本机地址" }
        return url
    }

    private fun isPrivateHost(host: String): Boolean {
        if (host.equals("localhost", true) || host.endsWith(".local") || host.endsWith(".lan")) return true
        return try {
            val all = InetAddress.getAllByName(host)
            all.isNotEmpty() && all.all { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress }
        } catch (_: Exception) { false }
    }

    fun settings(store: LocalStore): JSONObject {
        val raw = synchronized(configLock) { store.get("bank_automation", "{}") }
        return JSONObject(raw)
            .apply {
                if (!has("sources")) put("sources", JSONArray())
                if (!has("dailyRefill")) put("dailyRefill", false)
                if (!has("lastDailyRefillDate")) put("lastDailyRefillDate", "")
                if (optJSONArray("types") == null || optJSONArray("types")!!.length() == 0) put("types", JSONArray(LEGACY_TYPES))
            }
            .put("running", running.get()).put("status", JSONObject(store.get("bank_automation_status", "{}")))
    }

    fun save(store: LocalStore, input: JSONObject): JSONObject {
        val sources = input.optJSONArray("sources") ?: JSONArray()
        require(sources.length() <= 20) { "最多配置 20 个远程题库" }
        val names = mutableSetOf<String>()
        val urls = mutableSetOf<String>()
        val clean = JSONArray()
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            val name = source.getString("name").trim()
            require(name.length in 1..40 && names.add(name)) { "远程题库名称需唯一，1–40 个字" }
            val url = validateUrl(source.getString("url"))
            require(urls.add(url.toString())) { "同一远程地址只能配置一次" }
            clean.put(JSONObject().put("name", name).put("url", url.toString()).put("enabled", source.optBoolean("enabled", true)))
        }
        val minimum = input.optInt("minimum", 30)
        val batch = input.optInt("batch", 10)
        val attempts = input.optInt("masteryAttempts", 5)
        val accuracy = input.optInt("masteryAccuracy", 90)
        require(minimum in 1..500 && batch in 1..20 && attempts in 1..100 && accuracy in 50..100) { "自动题库参数超出范围" }
        val topic = input.optString("topic").trim()
        require(topic.length <= 2000) { "出题范围不能超过 2000 个字" }
        val types = input.optJSONArray("types")?.let { array ->
            (0 until array.length()).map { array.optString(it) }.filter { it in QUESTION_TYPES }.distinct()
        }
        if (input.has("types")) require(!types.isNullOrEmpty()) { "请选择至少一种自动补题的题型" }
        synchronized(configLock) {
            val existing = try { JSONObject(store.get("bank_automation", "{}")) } catch (_: Exception) { JSONObject() }
            val saved = if (types?.isNotEmpty() == true) types
                else existing.optJSONArray("types")?.let { array -> (0 until array.length()).map { array.optString(it) }.filter { it in QUESTION_TYPES } }.orEmpty()
                    .ifEmpty { LEGACY_TYPES }
            store.set("bank_automation", JSONObject().put("sources", clean).put("autoAi", input.optBoolean("autoAi"))
                .put("dailyRefill", input.optBoolean("dailyRefill", existing.optBoolean("dailyRefill", false)))
                .put("lastDailyRefillDate", existing.optString("lastDailyRefillDate", ""))
                .put("minimum", minimum).put("batch", batch).put("masteryAttempts", attempts).put("masteryAccuracy", accuracy)
                .put("topic", topic).put("types", JSONArray(saved)).toString())
        }
        resetAutoAiCircuit()
        return settings(store)
    }

    @Synchronized fun tick(store: LocalStore) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (checkedAt > 0 && now - checkedAt < TICK_INTERVAL_MS) return
        checkedAt = now
        start(store, manual = false)
    }

    fun start(store: LocalStore, manual: Boolean = true) {
        if (manual) resetAutoAiCircuit()
        if (!running.compareAndSet(false, true)) return
        worker.execute {
            val report = JSONObject().put("at", System.currentTimeMillis())
            try {
                val config = settings(store)
                val results = JSONArray()
                val sources = config.getJSONArray("sources")
                for (i in 0 until sources.length()) {
                    val source = sources.getJSONObject(i)
                    if (!source.optBoolean("enabled", true)) continue
                    if (LocalOnlyGuard.enabled && !LocalOnlyGuard.isLocalUrl(source.optString("url"))) continue
                    val entry = JSONObject().put("name", source.getString("name"))
                    try { entry.put("imported", syncSource(store, source)).put("ok", true) }
                    catch (e: Exception) {
                        Diag.warn("BankAuto", "syncSource failed name=${source.optString("name")}: ${e.javaClass.simpleName}: ${e.message}")
                        entry.put("ok", false).put("message", formatFailureMessage("同步失败", "本地题库已保留", e))
                    }
                    results.put(entry)
                }
                report.put("sources", results).put("skipReason", "")
                if (config.optBoolean("autoAi")) {
                    val fp = aiConfigFingerprint(store)
                    val now = android.os.SystemClock.elapsedRealtime()
                    val pausedByConfig = !manual && autoAiPausedFingerprint.isNotEmpty() && autoAiPausedFingerprint == fp
                    val inBackoff = !manual && autoAiNextRetryAt > now
                    if (pausedByConfig) {
                        val prevMsg = try { JSONObject(store.get("bank_automation_status", "{}")).optString("message") } catch (_: Exception) { "" }
                        report.put("ok", false).put("paused", true)
                            .put("skipReason", "自动补题因上次配置错误已暂停")
                            .put("message", prevMsg.ifEmpty { "自动补题已暂停，请修正模型 API 配置后点击「立即同步 / 补题」" })
                        return@execute
                    }
                    if (inBackoff) {
                        val waitMin = ((autoAiNextRetryAt - now + 59_999L) / 60_000L).coerceAtLeast(1L)
                        report.put("generated", 0).put("skipReason", "上次补题失败，约 $waitMin 分钟后自动重试")
                    } else {
                        val all = store.questions(limit = 50000)
                        val mastered = mutableListOf<String>()
                        for (i in 0 until all.length()) {
                            val q = all.getJSONObject(i); val stats = q.optJSONObject("stats") ?: continue
                            val answered = stats.optInt("answered")
                            if (answered >= config.optInt("masteryAttempts", 5) && stats.optInt("correct") * 100 >= answered * config.optInt("masteryAccuracy", 90)) mastered.add(q.getString("id"))
                        }
                        if (mastered.isNotEmpty()) pauseQuestionsHandler(store, mastered)
                        report.put("pausedMastered", mastered.size)
                        // 使用设备本地日历，避免多孩切换 config.timezone 导致日期跳变反复触发每日补题
                        val todayDate = todayDateKey(localCalendar(store.clockReading().millis))
                        val latestConfig = settings(store)
                        val decision = decideAiRefill(
                            dailyRefill = latestConfig.optBoolean("dailyRefill", false),
                            lastDailyRefillDate = latestConfig.optString("lastDailyRefillDate", ""),
                            todayDate = todayDate,
                            enabledCount = store.countQuestions(),
                            minimum = latestConfig.optInt("minimum", 30)
                        )
                        if (decision.shouldGenerate) {
                            val result = GradingService.generateQuestions(store, JSONObject().put("topic", latestConfig.optString("topic"))
                                .put("count", latestConfig.optInt("batch", 10))
                                .put("types", latestConfig.optJSONArray("types")?.takeIf { it.length() > 0 } ?: JSONArray(LEGACY_TYPES))
                                .put("difficulty", "mixed").put("withTip", true).put("skipDuplicates", true))
                            val items = result.getJSONArray("items")
                            for (i in 0 until items.length()) items.getJSONObject(i).put("bank", "AI补题")
                            val added = if (items.length() > 0) store.importQuestions(items).optInt("added", items.length()) else 0
                            report.put("generated", added)
                            if (added == 0) report.put("skipReason", "本批生成题目与题库重复，未新增")
                            if (isValidRefillDateKey(todayDate)) {
                                synchronized(configLock) {
                                    val latest = try { JSONObject(store.get("bank_automation", "{}")) } catch (_: Exception) { JSONObject() }
                                    val prevDate = latest.optString("lastDailyRefillDate", "").trim()
                                    if (latest.optBoolean("dailyRefill", false) && (!isValidRefillDateKey(prevDate) || todayDate > prevDate)) {
                                        latest.put("lastDailyRefillDate", todayDate)
                                        store.set("bank_automation", latest.toString())
                                    }
                                }
                            }
                        } else {
                            report.put("generated", 0).put("skipReason", decision.skipReason)
                        }
                        resetAutoAiCircuit()
                    }
                }
                report.put("ok", true)
            } catch (e: Exception) {
                Diag.warn("BankAuto", "autoAi failed: ${e.javaClass.simpleName}: ${e.message}")
                if (isPermanentAutoAiFailure(e)) {
                    autoAiPausedFingerprint = aiConfigFingerprint(store)
                    autoAiFailureCount++
                    report.put("paused", true)
                } else {
                    autoAiFailureCount++
                    autoAiNextRetryAt = android.os.SystemClock.elapsedRealtime() + computeAutoAiBackoffMs(autoAiFailureCount)
                }
                report.put("ok", false).put("message", formatFailureMessage("自动补题失败", "已有题目保留", e))
            }
            finally { store.set("bank_automation_status", report.toString()); running.set(false) }
        }
    }

    fun syncSource(store: LocalStore, source: JSONObject): Int {
        var current = validateUrl(source.getString("url"))
        var connection = current.openConnection() as HttpURLConnection
        val text = try {
            var code: Int
            var redirects = 0
            while (true) {
                connection.connectTimeout = 10_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                code = connection.responseCode
                if (code !in listOf(301, 302, 303, 307, 308)) break
                require(redirects++ < 5) { "重定向次数过多" }
                val loc = connection.getHeaderField("Location") ?: break
                val next = validateUrl(URL(current, loc).toString())
                connection.disconnect()
                current = next
                connection = current.openConnection() as HttpURLConnection
            }
            require(code in 200..299)
            connection.inputStream.use { input ->
                val buffer = java.io.ByteArrayOutputStream(); val chunk = ByteArray(8192)
                while (true) { val count = input.read(chunk); if (count < 0) break; buffer.write(chunk, 0, count); require(buffer.size() <= 4_000_000) }
                buffer.toString("UTF-8").removePrefix("\uFEFF").trim()
            }
        } finally { connection.disconnect() }
        val items = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).getJSONArray("items")
        require(items.length() in 1..50000) { "远程题库需要 1–50000 题" }
        val sourceId = hash(source.getString("url"))
        val db = store.writableDatabase
        var committed = false
        var removedIds: Set<String> = emptySet()
        db.beginTransaction()
        try {
            val old = mutableListOf<String>()
            db.rawQuery("SELECT id,details FROM questions", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val rawDetails = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val remoteSource = try { JSONObject(rawDetails).optString("remoteSource") } catch (_: Exception) { "" }
                    if (remoteSource == sourceId) old.add(cursor.getString(0))
                }
            }
            val keep = mutableSetOf<String>()
            for (i in 0 until items.length()) {
                val q = items.getJSONObject(i)
                val id = "remote_${sourceId}_" + hash(q.optString("id").ifBlank { q.getString("q") })
                require(keep.add(id)) { "远程题库存在重复 ID 或题干" }
                q.put("id", id).put("bank", "远程·" + source.getString("name")).put("remoteSource", sourceId)
                store.upsertQuestion(q)
            }
            val removed = old.filter { it !in keep }
            if (removed.isNotEmpty()) {
                store.deleteQuestions(removed)
                removedIds = removed.toSet()
            }
            db.setTransactionSuccessful()
            committed = true
            return items.length()
        } finally {
            db.endTransaction()
            if (committed) {
                if (removedIds.isNotEmpty()) externalRemovedHandler(removedIds)
                store.pruneMedia()
            }
        }
    }
}
