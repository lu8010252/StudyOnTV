package com.studyontv.parent

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import java.util.Locale

/**
 * 家长端独立 App 的轻量多语言运行时（零三方依赖，遵守双权限红线）：
 * - 默认 `"system"` 跟随手机系统语言；
 * - 家长可在首页语言菜单手动切换为 12 种语言之一并持久化。
 */
object ParentLocale {
    private const val PREF_FILE = "sotv_parent_prefs"
    private const val KEY_LANGUAGE = "language"
    const val SYSTEM = "system"

    data class Option(val code: String, val nativeLabel: String)

    val OPTIONS = listOf(
        Option("zh-CN", "简体中文"),
        Option("zh-TW", "繁體中文"),
        Option("en", "English"),
        Option("vi", "Tiếng Việt"),
        Option("ja", "日本語"),
        Option("ko", "한국어"),
        Option("es", "Español"),
        Option("fr", "Français"),
        Option("de", "Deutsch"),
        Option("ru", "Русский"),
        Option("th", "ไทย"),
        Option("id", "Bahasa Indonesia")
    )

    val SUPPORTED = OPTIONS.map { it.code }

    fun getSetting(context: Context): String {
        val raw = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, SYSTEM)
        return normalizeSetting(raw)
    }

    fun setSetting(context: Context, value: String) {
        context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalizeSetting(value))
            .apply()
    }

    fun normalizeSetting(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals(SYSTEM, ignoreCase = true)) return SYSTEM
        return matchSupported(trimmed) ?: SYSTEM
    }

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

    fun effectiveCode(context: Context): String {
        val setting = getSetting(context)
        if (setting != SYSTEM) return setting
        val sys = systemLocale()
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) sys.toLanguageTag() else "${sys.language}-${sys.country}"
        return matchSupported(tag) ?: matchSupported(sys.language) ?: "en"
    }

    private fun systemLocale(): Locale {
        val cfg = Resources.getSystem().configuration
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

    fun wrap(base: Context): Context {
        val setting = try { getSetting(base) } catch (_: Throwable) { SYSTEM }
        if (setting == SYSTEM) return base
        val target = toJavaLocale(setting)
        Locale.setDefault(target)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(target)
        return base.createConfigurationContext(cfg)
    }
}
