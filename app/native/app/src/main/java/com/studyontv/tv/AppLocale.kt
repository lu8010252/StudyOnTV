package com.studyontv.tv

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/**
 * 统一多语言运行时（零三方依赖，兼容 API 21+）：
 * - 默认 `"system"` 跟随设备系统语言；
 * - 设置页可手动切换为 12 种支持语言之一，实时作用于原生页面、WebView 学习页与局域网家长面板；
 * - 回退链：精确匹配 → 主语言匹配 → 英文 (`en`)。
 */
object AppLocale {
    const val SYSTEM = "system"

    val SUPPORTED = listOf(
        "zh-CN", "zh-TW", "en", "vi", "ja", "ko",
        "es", "fr", "de", "ru", "th", "id"
    )

    val VALID_SETTINGS = listOf(SYSTEM) + SUPPORTED

    /** 归一化配置值；非法值统一回落到 `"system"`。 */
    fun normalizeSetting(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals(SYSTEM, ignoreCase = true)) return SYSTEM
        return matchSupported(trimmed) ?: SYSTEM
    }

    /** 把任意 BCP-47 / Android Locale 标识映射到 12 种支持语言之一；未收录语言返回 null。 */
    fun matchSupported(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        val normalized = tag.trim().replace('_', '-')
        SUPPORTED.firstOrNull { it.equals(normalized, ignoreCase = true) }?.let { return it }
        val lower = normalized.lowercase(Locale.ROOT)
        val parts = lower.split('-')
        val lang = parts.firstOrNull().orEmpty()
        if (lang == "zh") {
            val traditional = parts.any { it in setOf("tw", "hk", "mo", "hant") }
            return if (traditional) "zh-TW" else "zh-CN"
        }
        if (lang == "in" || lang == "id") return "id"
        return SUPPORTED.firstOrNull { it.equals(lang, ignoreCase = true) }
    }

    /** 读取系统当前语言并解析为 12 种支持语言之一（未知语言回退 `en`）。 */
    fun resolveLocaleCode(setting: String?, systemLocale: Locale = systemLocale()): String {
        val clean = normalizeSetting(setting)
        if (clean != SYSTEM) return clean
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            systemLocale.toLanguageTag()
        } else {
            "${systemLocale.language}-${systemLocale.country}"
        }
        return matchSupported(tag) ?: matchSupported(systemLocale.language) ?: "en"
    }

    /** 当前设备生效的语言代码（供 WebView 与局域网接口读取）。 */
    fun effectiveCode(context: Context): String = resolveLocaleCode(Prefs.language(context))

    fun systemLocale(): Locale {
        val cfg = android.content.res.Resources.getSystem().configuration
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (!cfg.locales.isEmpty) cfg.locales.get(0) else Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            cfg.locale ?: Locale.getDefault()
        }
    }

    fun toJavaLocale(code: String): Locale = when (code) {
        "zh-CN" -> Locale.SIMPLIFIED_CHINESE
        "zh-TW" -> Locale.TRADITIONAL_CHINESE
        "id" -> Locale("in", "ID")
        else -> Locale(code)
    }

    /** 在 Activity.attachBaseContext() 调用：按用户设置覆写语言；`"system"` 时直接透传系统上下文。 */
    fun wrap(base: Context): Context {
        val setting = try { Prefs.language(base) } catch (_: Throwable) { SYSTEM }
        val clean = normalizeSetting(setting)
        if (clean == SYSTEM) return base
        val target = toJavaLocale(clean)
        Locale.setDefault(target)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(target)
        return base.createConfigurationContext(cfg)
    }
}
