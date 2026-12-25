package com.studyontv.tv

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 可选的 Webhook 每日学习日报推送服务：
 * 负责本地脱敏配置、多孩子当日学情汇总、HTTP 发送、测试推送与后台定时防重调度。
 */
object DailyReportWebhook {
    private val worker = Executors.newSingleThreadExecutor()
    private val sending = AtomicBoolean(false)
    private const val CHECK_INTERVAL_MS = 60_000L
    private val RETRY_DELAYS_MS = longArrayOf(5 * 60_000L, 15 * 60_000L, 45 * 60_000L)

    @Volatile private var lastTickAt = 0L
    @Volatile private var retryDay = ""
    @Volatile private var retryCount = 0
    @Volatile private var nextRetryAt = 0L

    internal fun detectChannel(rawUrl: String): String = DailyReportFormatter.detectChannel(rawUrl)
    internal fun validateUrl(raw: String, localOnly: Boolean = LocalOnlyGuard.enabled): URL =
        DailyReportFormatter.validateUrl(raw, localOnly)
    internal fun maskUrl(raw: String): String = DailyReportFormatter.maskUrl(raw)
    internal fun signDingTalkUrl(rawUrl: String, secret: String, timestampMs: Long): String =
        DailyReportFormatter.signDingTalkUrl(rawUrl, secret, timestampMs)
    internal fun buildPayload(channel: String, report: DailyReportFormatter.ReportData): JSONObject =
        DailyReportFormatter.buildPayload(channel, report)
    internal fun verifyProviderResponse(channel: String, httpCode: Int, responseBody: String): String? =
        DailyReportFormatter.verifyProviderResponse(channel, httpCode, responseBody)
    internal fun shouldTriggerScheduledPush(
        enabled: Boolean, hasUrl: Boolean, nowHour: Int, nowMinute: Int,
        targetHour: Int, targetMinute: Int, todayKey: String, lastSentDay: String,
        retryDay: String, retryCount: Int, nowElapsed: Long, nextRetryAt: Long
    ): Boolean = DailyReportFormatter.shouldTriggerScheduledPush(
        enabled, hasUrl, nowHour, nowMinute, targetHour, targetMinute,
        todayKey, lastSentDay, retryDay, retryCount, nowElapsed, nextRetryAt
    )

    private fun rawSettings(store: LocalStore): JSONObject {
        val base = JSONObject()
            .put("enabled", false).put("channel", "auto").put("url", "").put("secret", "")
            .put("hour", 21).put("minute", 0).put("skipIfIdle", false)
        val saved = try { JSONObject(store.get("daily_report_settings", "{}")) } catch (_: Exception) { JSONObject() }
        saved.keys().forEach { base.put(it, saved.get(it)) }
        return base
    }

    private fun statusOf(store: LocalStore): JSONObject =
        try { JSONObject(store.get("daily_report_status", "{}")) } catch (_: Exception) { JSONObject() }

    /** 对外返回脱敏设置：不下发明文 url 与 secret，仅返回 hasUrl / urlHint / hasSecret。 */
    fun settings(store: LocalStore): JSONObject {
        val raw = rawSettings(store)
        val url = raw.optString("url").trim()
        val channel = raw.optString("channel", "auto").ifBlank { "auto" }
        return JSONObject()
            .put("enabled", raw.optBoolean("enabled", false))
            .put("channel", channel)
            .put("detectedChannel", if (url.isNotEmpty()) DailyReportFormatter.resolveChannel(channel, url) else "")
            .put("hasUrl", url.isNotEmpty())
            .put("urlHint", DailyReportFormatter.maskUrl(url))
            .put("hasSecret", raw.optString("secret").trim().isNotEmpty())
            .put("hour", raw.optInt("hour", 21).coerceIn(0, 23))
            .put("minute", raw.optInt("minute", 0).coerceIn(0, 59))
            .put("skipIfIdle", raw.optBoolean("skipIfIdle", false))
            .put("status", statusOf(store))
    }

    @Synchronized
    fun save(store: LocalStore, input: JSONObject): JSONObject {
        val next = rawSettings(store)
        if (input.has("enabled")) next.put("enabled", input.optBoolean("enabled", false))
        if (input.has("channel")) {
            val ch = input.optString("channel", "auto").trim().lowercase(Locale.US)
            require(ch in DailyReportFormatter.CHANNELS) { "不支持的推送渠道" }
            next.put("channel", ch)
        }
        if (input.has("hour")) {
            val h = input.optInt("hour", -1)
            require(h in 0..23) { "推送小时需要在 0–23 之间" }
            next.put("hour", h)
        }
        if (input.has("minute")) {
            val m = input.optInt("minute", -1)
            require(m in 0..59) { "推送分钟需要在 0–59 之间" }
            next.put("minute", m)
        }
        if (input.has("skipIfIdle")) next.put("skipIfIdle", input.optBoolean("skipIfIdle", false))
        if (input.optBoolean("clearUrl")) next.put("url", "")
        if (input.optString("url").isNotBlank()) {
            next.put("url", DailyReportFormatter.validateUrl(input.getString("url")).toString())
        }
        if (input.optBoolean("clearSecret")) next.put("secret", "")
        if (input.optString("secret").isNotBlank()) {
            val sec = input.getString("secret").trim()
            require(sec.length <= 256) { "加签密钥过长" }
            next.put("secret", sec)
        }
        val finalUrl = next.optString("url").trim()
        if (finalUrl.isNotEmpty()) {
            DailyReportFormatter.validateUrl(finalUrl)
        }
        store.set("daily_report_settings", next.toString())
        retryDay = ""; retryCount = 0; nextRetryAt = 0L
        val host = if (finalUrl.isNotEmpty()) try { URL(finalUrl).host } catch (_: Exception) { "" } else ""
        Diag.info(
            "DailyReport",
            "settings saved enabled=${next.optBoolean("enabled")} channel=${next.optString("channel")} host=$host time=${next.optInt("hour")}:${"%02d".format(Locale.US, next.optInt("minute"))}"
        )
        return settings(store)
    }

    internal fun buildReport(context: Context, store: LocalStore): DailyReportFormatter.ReportData {
        val cal = store.calendarFor(store.activeChild())
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cal.timeZone }.format(Date(cal.timeInMillis))
        val deviceName = Prefs.deviceName(context)
        val childrenArr = store.children()
        val snapshots = ArrayList<DailyReportFormatter.ChildSnapshot>()
        for (i in 0 until childrenArr.length()) {
            val c = childrenArr.optJSONObject(i) ?: continue
            val cid = c.optString("id")
            val name = c.optString("name").ifBlank { "孩子${i + 1}" }
            val start = store.startOfToday(cid)
            val stats = store.statsFor(start, store.nextDayStart(start, cid), cid)
            val summary = store.studySummary(cid)
            val cfg = store.config(cid)
            val limit = if (cfg.optBoolean("supervisionEnabled", true) && cfg.optBoolean("dailyLimitEnabled", true)) {
                val childCal = store.calendarFor(cid)
                val rawDay = (childCal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                val holiday = try { HolidayService.isHoliday(context, childCal) } catch (_: Throwable) { false }
                RuntimeManager.withFallback { it.learning.resolveDailyLimitMinutes(cfg.toString(), rawDay, holiday) }
            } else 0
            snapshots.add(
                DailyReportFormatter.ChildSnapshot(
                    name = name,
                    answered = stats.optInt("answered"),
                    correct = stats.optInt("correct"),
                    accuracy = stats.optInt("accuracy"),
                    rounds = store.roundsDoneTodayFor(cid),
                    watchMinutes = stats.optDouble("usedMinutes", 0.0),
                    dailyLimitMinutes = limit,
                    wrongCount = summary.optInt("wrongCount"),
                    dueCount = summary.optInt("dueCount"),
                    streakDays = summary.optInt("streakDays"),
                    pendingReviews = store.reviews("pending", cid).length()
                )
            )
        }
        return DailyReportFormatter.ReportData(date = dateStr, device = deviceName, children = snapshots)
    }

    private fun postJson(targetUrl: String, channel: String, payload: JSONObject) {
        LocalOnlyGuard.requireLocalUrl(targetUrl, "学习日报推送服务")
        val parsed = URL(targetUrl)
        val conn = (if (LocalOnlyGuard.isLocalHost(parsed.host)) {
            parsed.openConnection(Proxy.NO_PROXY)
        } else {
            parsed.openConnection()
        }) as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("User-Agent", "StudyOnTV")
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var n: Int
                while (input.read(buf).also { n = it } >= 0 && out.size() < 65_536) out.write(buf, 0, n)
                String(out.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
            DailyReportFormatter.verifyProviderResponse(channel, code, body)?.let { throw IllegalStateException(it) }
        } finally {
            conn.disconnect()
        }
    }

    /** 家长手动点击「立即推送今日日报」；支持未保存草稿地址与渠道临时试发。 */
    fun sendTest(context: Context, store: LocalStore, draft: JSONObject): JSONObject {
        try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
        val saved = rawSettings(store)
        val urlStr = if (draft.optBoolean("clearUrl")) draft.optString("url").trim()
        else draft.optString("url").trim().ifEmpty { saved.optString("url").trim() }
        require(urlStr.isNotEmpty()) { "请先填写 Webhook 地址" }
        val validated = DailyReportFormatter.validateUrl(urlStr)
        val channel = DailyReportFormatter.resolveChannel(
            draft.optString("channel").ifBlank { saved.optString("channel", "auto") },
            validated.toString()
        )
        val secret = if (draft.optBoolean("clearSecret")) ""
        else draft.optString("secret").trim().ifEmpty { saved.optString("secret").trim() }
        val report = buildReport(context, store)
        val target = if (channel == "dingtalk") {
            DailyReportFormatter.signDingTalkUrl(validated.toString(), secret, System.currentTimeMillis())
        } else validated.toString()
        val payload = DailyReportFormatter.buildPayload(channel, report)
        return try {
            postJson(target, channel, payload)
            Diag.info("DailyReport", "test ok channel=$channel host=${validated.host}")
            JSONObject()
                .put("ok", true)
                .put("channel", channel)
                .put("message", "已推送今日学习日报")
                .put("preview", DailyReportFormatter.renderText(report, markdown = false))
        } catch (e: Exception) {
            val msg = (e.message ?: e.javaClass.simpleName).take(160)
            Diag.warn("DailyReport", "test failed channel=$channel host=${validated.host} detail=$msg")
            JSONObject().put("ok", false).put("channel", channel).put("message", msg)
        }
    }

    /** 后台心跳入口（每分钟最多检查一次）：到点且当天未发时在单线程里异步发送。 */
    fun tick(context: Context, store: LocalStore) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (lastTickAt > 0L && nowElapsed - lastTickAt < CHECK_INTERVAL_MS) return
        lastTickAt = nowElapsed
        val raw = rawSettings(store)
        val enabled = raw.optBoolean("enabled", false)
        val urlStr = raw.optString("url").trim()
        if (!enabled || urlStr.isEmpty()) return
        val cal = store.calendarFor(store.activeChild())
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cal.timeZone }.format(Date(cal.timeInMillis))
        val status = statusOf(store)
        val shouldSend = shouldTriggerScheduledPush(
            enabled = enabled,
            hasUrl = urlStr.isNotEmpty(),
            nowHour = cal.get(Calendar.HOUR_OF_DAY),
            nowMinute = cal.get(Calendar.MINUTE),
            targetHour = raw.optInt("hour", 21).coerceIn(0, 23),
            targetMinute = raw.optInt("minute", 0).coerceIn(0, 59),
            todayKey = todayKey,
            lastSentDay = status.optString("lastSentDay"),
            retryDay = retryDay,
            retryCount = retryCount,
            nowElapsed = nowElapsed,
            nextRetryAt = nextRetryAt
        )
        if (!shouldSend || !sending.compareAndSet(false, true)) return
        worker.execute {
            try {
                try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
                val report = buildReport(context, store)
                if (raw.optBoolean("skipIfIdle", false) && !report.hasActivity) {
                    store.set(
                        "daily_report_status",
                        JSONObject()
                            .put("lastSentDay", todayKey)
                            .put("lastAttemptAt", System.currentTimeMillis())
                            .put("ok", true).put("skipped", true)
                            .put("message", "今日暂无学习与观看记录，已按设置跳过")
                            .toString()
                    )
                    Diag.info("DailyReport", "scheduled skipped (idle) day=$todayKey")
                    return@execute
                }
                val validated = DailyReportFormatter.validateUrl(urlStr)
                val channel = DailyReportFormatter.resolveChannel(raw.optString("channel", "auto"), validated.toString())
                val secret = raw.optString("secret").trim()
                val target = if (channel == "dingtalk") {
                    DailyReportFormatter.signDingTalkUrl(validated.toString(), secret, System.currentTimeMillis())
                } else validated.toString()
                postJson(target, channel, DailyReportFormatter.buildPayload(channel, report))
                retryDay = ""; retryCount = 0; nextRetryAt = 0L
                store.set(
                    "daily_report_status",
                    JSONObject()
                        .put("lastSentDay", todayKey)
                        .put("lastAttemptAt", System.currentTimeMillis())
                        .put("ok", true).put("channel", channel)
                        .put("message", "已推送 $todayKey 学习日报")
                        .toString()
                )
                Diag.info("DailyReport", "scheduled ok day=$todayKey channel=$channel host=${validated.host}")
            } catch (e: Exception) {
                val msg = (e.message ?: e.javaClass.simpleName).take(160)
                if (retryDay != todayKey) { retryDay = todayKey; retryCount = 0 }
                val delay = RETRY_DELAYS_MS[retryCount.coerceAtMost(RETRY_DELAYS_MS.lastIndex)]
                retryCount++
                nextRetryAt = SystemClock.elapsedRealtime() + delay
                val prevSent = statusOf(store).optString("lastSentDay")
                store.set(
                    "daily_report_status",
                    JSONObject()
                        .put("lastSentDay", prevSent)
                        .put("lastAttemptAt", System.currentTimeMillis())
                        .put("ok", false).put("message", msg)
                        .toString()
                )
                Diag.warn("DailyReport", "scheduled failed day=$todayKey retry=$retryCount detail=$msg")
            } finally {
                sending.set(false)
            }
        }
    }
}
