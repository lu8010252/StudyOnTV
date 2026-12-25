package com.studyontv.tv

import org.json.JSONObject

/**
 * 脱敏使用概览与高频功能入口计数（不含任何密码、密钥、网址、题库内容与孩子姓名）。
 *
 * EU 仅本地隐私版（LocalOnlyGuard.enabled）下完全跳过计数写入，确保零额外状态留存。
 */
internal object UsageTelemetrySummary {
    const val KV_KEY = "feature_usage_counts"
    private const val MAX_COUNT = 100_000
    private const val TV_REMOTE_THROTTLE_MS = 60_000L

    private val lock = Any()
    @Volatile private var lastTvRemoteAt = 0L

    internal val ALLOWED_EVENTS = setOf(
        "remote_unlock",
        "remote_lock",
        "remote_credit",
        "remote_indefinite",
        "remote_cancel",
        "remote_reminder",
        "tv_remote_use",
        "bank_import",
        "bank_market_fetch",
        "bank_ai_generate",
        "wrong_extra_add",
        "child_switch"
    )

    fun record(store: LocalStore, event: String) {
        if (LocalOnlyGuard.enabled || event !in ALLOWED_EVENTS) return
        if (event == "tv_remote_use") {
            val now = System.currentTimeMillis()
            if (now - lastTvRemoteAt < TV_REMOTE_THROTTLE_MS) return
            lastTvRemoteAt = now
        }
        synchronized(lock) {
            try {
                val counts = parseCounts(store.get(KV_KEY, "{}"))
                val next = (counts.optInt(event, 0) + 1).coerceAtMost(MAX_COUNT)
                counts.put(event, next)
                store.set(KV_KEY, counts.toString())
            } catch (_: Throwable) { }
        }
    }

    internal fun parseCounts(raw: String): JSONObject {
        val parsed = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        val clean = JSONObject()
        for (key in ALLOWED_EVENTS) {
            val value = parsed.optInt(key, 0)
            if (value > 0) clean.put(key, value.coerceAtMost(MAX_COUNT))
        }
        return clean
    }

    fun build(store: LocalStore): JSONObject {
        val out = JSONObject()
        try {
            val cfg = store.config()
            val speech = SpeechReader.settings(store)
            val dailyReport = DailyReportWebhook.settings(store)
            val bankAuto = BankAutomation.settings(store)
            val bankAutoSources = bankAuto.optJSONArray("sources")?.length() ?: 0
            out.put("supervisionEnabled", cfg.optBoolean("supervisionEnabled", true))
                .put("playMode", cfg.optString("playMode", "round"))
                .put("memorizeFirst", cfg.optBoolean("memorizeFirst", false))
                .put("spacedRepetitionEnabled", cfg.optBoolean("spacedRepetitionEnabled", false))
                .put("spacedScope", cfg.optString("spacedScope", "all"))
                .put("shuffleOptions", cfg.optBoolean("shuffleOptions", true))
                .put("coverageFirst", cfg.optBoolean("coverageFirst", true))
                .put("newFirst", cfg.optBoolean("newFirst", false))
                .put("wrongFirst", cfg.optBoolean("wrongFirst", false))
                .put("extraEnabled", cfg.optBoolean("extraEnabled", true))
                .put("difficultyRewardEnabled", cfg.optBoolean("difficultyRewardEnabled", false))
                .put("restEnabled", cfg.optBoolean("restEnabled", false))
                .put("learningContent", cfg.optString("learningContent", "quiz"))
                .put("scheduleMode", cfg.optString("scheduleMode", "allow"))
                .put("allDay", cfg.optBoolean("allDay", true))
                .put("forceFullscreenGate", cfg.optBoolean("forceFullscreenGate", false))
                .put("whitelistCount", cfg.optJSONArray("watchWhitelist")?.length() ?: 0)
                .put("appAccessMode", cfg.optString("appAccessMode", AppAccessPolicy.MODE_NONE))
                .put("restrictedAppsCount", cfg.optJSONArray("restrictedApps")?.length() ?: 0)
                .put("questionsCount", store.countQuestions())
                .put("childrenCount", store.children().length())
                .put("study", store.studySummary())
                .put("autoRead", speech.optBoolean("autoRead", false))
                .put("readScope", speech.optString("readScope", "question"))
                .put("speechMode", speech.optString("mode", "system"))
                .put("gradingMode", GradingService.settings(store).optString("mode", "manual"))
                .put("dailyReportEnabled", dailyReport.optBoolean("enabled", false))
                .put("bankAutoAiEnabled", bankAuto.optBoolean("autoAi", false))
                .put("bankAutoSourcesCount", bankAutoSources)
                .put("extraPoolCount", store.extraQueue().size)
                .put("featureUsage", parseCounts(store.get(KV_KEY, "{}")))
        } catch (_: Throwable) { }
        return out
    }
}
