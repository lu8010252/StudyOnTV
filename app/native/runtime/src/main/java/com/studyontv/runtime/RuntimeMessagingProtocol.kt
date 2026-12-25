package com.studyontv.runtime

import com.studyontv.host.DailyReportInput
import com.studyontv.host.EdgeTtsConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/** 微软 Edge 在线朗读协议参数与每日学习日报渠道渲染/校验，随 runtime-v* 热更生效。 */
internal object RuntimeMessagingProtocol {
    private const val MAX_DAILY_RETRIES = 3

    private val EDGE_CONFIG = EdgeTtsConfig(
        host = "speech.platform.bing.com",
        trustedToken = "6A5AA1D4EAFF4E9FB37E23D68491D6F4",
        chromiumVersion = "143.0.3650.75",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0",
        origin = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold",
        outputFormat = "audio-24khz-48kbitrate-mono-mp3",
        voices = listOf(
            "zh-CN-XiaoxiaoNeural",
            "zh-CN-YunxiNeural",
            "zh-CN-YunjianNeural",
            "zh-CN-XiaoyiNeural",
            "zh-HK-HiuGaaiNeural",
            "zh-TW-HsiaoChenNeural",
            "en-US-JennyNeural",
            "en-GB-SoniaNeural"
        )
    )

    fun edgeTtsConfig(): EdgeTtsConfig = EDGE_CONFIG

    fun defaultEdgeVoice(language: String): String {
        val tag = language.lowercase(Locale.US)
        return when {
            tag.startsWith("zh-hk") || tag.startsWith("yue") -> "zh-HK-HiuGaaiNeural"
            tag.startsWith("zh-tw") -> "zh-TW-HsiaoChenNeural"
            tag.startsWith("en-gb") -> "en-GB-SoniaNeural"
            tag.startsWith("en") -> "en-US-JennyNeural"
            else -> "zh-CN-XiaoxiaoNeural"
        }
    }

    private fun containsCjk(text: String): Boolean {
        for (ch in text) {
            val code = ch.code
            if (code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF) return true
        }
        return false
    }

    fun resolveEdgeVoice(text: String, configuredVoice: String, language: String): String {
        val base = configuredVoice.trim().ifEmpty { defaultEdgeVoice(language) }
        if (base.startsWith("en-", ignoreCase = true) && containsCjk(text)) return "zh-CN-XiaoxiaoNeural"
        return base
    }

    fun buildEdgeConfigMessage(ts: String): String =
        "X-Timestamp:$ts\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"${EDGE_CONFIG.outputFormat}\"}}}}"

    fun buildEdgeSsmlMessage(reqId: String, ts: String, chosenVoice: String, rateStr: String, text: String): String {
        val lang = chosenVoice.split("-").take(2).joinToString("-").ifEmpty { "zh-CN" }
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'>" +
            "<voice name='$chosenVoice'><prosody pitch='+0Hz' rate='$rateStr' volume='+0%'>${escapeXml(text)}</prosody></voice></speak>"
        return "X-RequestId:$reqId\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:$ts\r\n" +
            "Path:ssml\r\n\r\n$ssml"
    }

    fun escapeXml(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
                    out.append(ch).append(s[i + 1]); i += 2
                } else i++
                continue
            }
            if (Character.isLowSurrogate(ch)) { i++; continue }
            val code = ch.code
            val xmlValid = ch == '\t' || ch == '\n' || ch == '\r' ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
            if (xmlValid) {
                when (ch) {
                    '&' -> out.append("&amp;")
                    '<' -> out.append("&lt;")
                    '>' -> out.append("&gt;")
                    '"' -> out.append("&quot;")
                    '\'' -> out.append("&apos;")
                    else -> out.append(ch)
                }
            }
            i++
        }
        return out.toString()
    }

    fun detectReportChannel(rawUrl: String): String {
        val url = try { URL(rawUrl.trim()) } catch (_: Exception) { return "custom" }
        val host = url.host.orEmpty().lowercase(Locale.US)
        return when {
            host == "qyapi.weixin.qq.com" -> "wecom"
            host == "open.feishu.cn" || host == "open.larksuite.com" -> "feishu"
            host == "oapi.dingtalk.com" -> "dingtalk"
            host == "api.day.app" -> "bark"
            host == "sctapi.ftqq.com" || host.endsWith(".ftqq.com") || host.endsWith(".push.ft07.com") -> "serverchan"
            else -> "custom"
        }
    }

    private fun reportTitle(report: DailyReportInput): String = "【学习日报】${report.date} · ${report.device}"

    fun renderReportText(report: DailyReportInput, markdown: Boolean): String = buildString {
        val title = reportTitle(report)
        if (markdown) append("### ").append(title).append("\n\n") else append(title).append("\n")
        if (report.children.isEmpty()) {
            append("今日暂无学习与观看记录")
            return@buildString
        }
        report.children.forEachIndexed { idx, c ->
            if (idx > 0) append("\n")
            append(if (markdown) "**${c.name}**" else "【${c.name}】").append("\n")
            if (c.answered == 0 && c.watchMinutes < 0.5 && c.pendingReviews == 0) {
                append("今日暂无答题和观看记录\n")
            } else {
                if (c.answered > 0) {
                    append("· 答题：").append(c.answered).append(" 题（正确率 ").append(c.accuracy)
                        .append("%，通过 ").append(c.rounds).append(" 组）\n")
                } else {
                    append("· 答题：0 题\n")
                }
                append("· 观看：").append(c.watchMinutes.roundToInt()).append(" 分钟")
                if (c.dailyLimitMinutes > 0) append(" / 上限 ").append(c.dailyLimitMinutes).append(" 分钟")
                append("\n")
                append("· 错题待清：").append(c.wrongCount).append(" 题 · 待复习：").append(c.dueCount)
                    .append(" 题 · 连胜：").append(c.streakDays).append(" 天\n")
                if (c.pendingReviews > 0) append("· 待家长批改：").append(c.pendingReviews).append(" 题\n")
            }
        }
    }.trim()

    fun buildReportPayloadJson(channel: String, report: DailyReportInput): String {
        val title = reportTitle(report)
        val plain = renderReportText(report, markdown = false)
        val md = renderReportText(report, markdown = true)
        val obj = when (channel) {
            "wecom" -> JSONObject().put("msgtype", "markdown").put("markdown", JSONObject().put("content", md))
            "feishu" -> JSONObject().put("msg_type", "text").put("content", JSONObject().put("text", plain))
            "dingtalk" -> JSONObject().put("msgtype", "markdown").put("markdown", JSONObject().put("title", title).put("text", md))
            "bark" -> JSONObject().put("title", title).put("body", plain).put("group", "题了个题")
            "serverchan" -> JSONObject().put("title", title).put("desp", md)
            else -> {
                val arr = JSONArray()
                report.children.forEach { c ->
                    arr.put(
                        JSONObject().put("name", c.name).put("answered", c.answered).put("correct", c.correct)
                            .put("accuracy", c.accuracy).put("rounds", c.rounds)
                            .put("watchMinutes", (c.watchMinutes * 10.0).roundToInt() / 10.0)
                            .put("wrongCount", c.wrongCount).put("dueCount", c.dueCount)
                            .put("streakDays", c.streakDays).put("pendingReviews", c.pendingReviews)
                    )
                }
                JSONObject().put("event", "daily_report").put("date", report.date).put("device", report.device)
                    .put("title", title).put("text", plain).put("children", arr)
            }
        }
        return obj.toString()
    }

    fun verifyReportResponse(channel: String, httpCode: Int, responseBody: String): String? {
        val body = responseBody.trim()
        if (httpCode !in 200..299) {
            val detail = body.take(120)
            return "推送失败（HTTP $httpCode）" + if (detail.isNotEmpty()) "：$detail" else ""
        }
        val json = (if (body.startsWith("{")) try { JSONObject(body) } catch (_: Exception) { null } else null)
            ?: return null
        return when (channel) {
            "wecom", "dingtalk" -> {
                val code = json.optInt("errcode", 0)
                if (code != 0) "推送被拒绝（errcode=$code）：${json.optString("errmsg").take(100)}" else null
            }
            "feishu" -> {
                val code = if (json.has("code")) json.optInt("code", 0) else json.optInt("StatusCode", 0)
                if (code != 0) {
                    val msg = json.optString("msg").ifEmpty { json.optString("StatusMessage") }
                    "飞书推送失败（code=$code）：${msg.take(100)}"
                } else null
            }
            "bark" -> {
                val code = json.optInt("code", 200)
                if (code != 200) "Bark 推送失败（code=$code）：${json.optString("message").take(100)}" else null
            }
            "serverchan" -> {
                val code = json.optInt("code", 0)
                if (code != 0) "Server酱推送失败（code=$code）：${json.optString("message").take(100)}" else null
            }
            else -> null
        }
    }

    fun shouldTriggerReportPush(
        enabled: Boolean,
        hasUrl: Boolean,
        nowHour: Int,
        nowMinute: Int,
        targetHour: Int,
        targetMinute: Int,
        todayKey: String,
        lastSentDay: String,
        retryDay: String,
        retryCount: Int,
        nowElapsed: Long,
        nextRetryAt: Long
    ): Boolean {
        if (!enabled || !hasUrl || todayKey.isEmpty()) return false
        if (lastSentDay == todayKey) return false
        if (nowHour * 60 + nowMinute < targetHour * 60 + targetMinute) return false
        if (retryDay == todayKey && retryCount >= MAX_DAILY_RETRIES) return false
        if (retryDay == todayKey && nowElapsed < nextRetryAt) return false
        return true
    }
}
