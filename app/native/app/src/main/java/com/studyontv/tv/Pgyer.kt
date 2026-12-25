package com.studyontv.tv

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 蒲公英应用内更新。官方 Android SDK 已停止维护，这里使用 SDK 相同的公开检查接口
 * （appKey + 当前版本，不使用账户 API Key），主域名被 DNS 污染时自动切备用域名 `api.pgyer.com`。
 */
object Pgyer {
    private val shortcut get() = if (BuildConfig.FLAVOR == "tv") "StudyOnTVTV" else "StudyOnTVMobile"
    private val appKey get() = if (BuildConfig.FLAVOR == "tv") "5c78c116f305ded2cd7f34edb69a70ec" else "9fa3ea546ca7601e842e3ead0be1679c"
    /** 独立热更包 com.studyontv.runtime 的蒲公英 appKey，同时支持从 runtime.json 同步更新。 */
    const val RUNTIME_APP_KEY = "e15bb53f548ca68a5375c88b84933048"
    val pageUrl get() = "https://www.pgyer.com/$shortcut"
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 5.0; StudyOnTV) AppleWebKit/537.36 StudyOnTV-Updater"
    const val PRIMARY_HOST = "www.pgyer.com"
    const val FALLBACK_HOST = "api.pgyer.com"

    // 蒲公英 Android SDK 3.0.10 内置的公共检查 Key，仅用于 appKey + 版本查询，不是账户 API Key。
    private const val SDK_API_KEY = "305092bc73c180b55c26012a94809131"

    fun runtimeAppKey(ctx: Context): String = RUNTIME_APP_KEY.ifBlank { Prefs.runtimePgyerAppKey(ctx) }

    internal fun alternateHostUrl(url: String): String? = when {
        url.startsWith("https://$PRIMARY_HOST/") -> url.replaceFirst("https://$PRIMARY_HOST/", "https://$FALLBACK_HOST/")
        url.startsWith("https://$FALLBACK_HOST/") -> url.replaceFirst("https://$FALLBACK_HOST/", "https://$PRIMARY_HOST/")
        else -> null
    }

    fun info(context: Context, current: String, currentCode: Int, host: String = PRIMARY_HOST): Updater.Info? {
        if (LocalOnlyGuard.enabled) return null
        val checkUrl = "https://$host/apiv1/update/check"
        val form = listOf(
            "_api_key" to SDK_API_KEY,
            "agKey" to appKey,
            "version" to current,
            "build" to currentCode.toString(),
            "sdkapi" to android.os.Build.VERSION.SDK_INT.toString()
        ).joinToString("&") { (key, value) -> key + "=" + URLEncoder.encode(value, "UTF-8") }

        val connection = (URL(checkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6000
            readTimeout = 8000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            require(code in 200..299) { "蒲公英返回 HTTP $code" }
            require(text.length < 1_000_000) { "蒲公英响应过大" }
            val root = JSONObject(text)
            require(root.optInt("code", 0) == 0) { root.optString("message").ifEmpty { "蒲公英检查更新失败" } }
            val data = root.optJSONObject("data") ?: return null
            if (!data.optBoolean("haveNewVersion", false)) return null
            val version = data.optString("version").trim().removePrefix("v")
            if (version.isEmpty() || !Updater.isNewer(version, current)) return null
            var url = data.optString("downloadURL").trim()
                .replaceFirst("http://", "https://")
            val validPgyerUrl = url.startsWith("https://$PRIMARY_HOST/app/installUpdate/") ||
                url.startsWith("https://$FALLBACK_HOST/app/installUpdate/")
            require(validPgyerUrl) { "蒲公英没有返回可用的安装地址" }
            if (host == FALLBACK_HOST && url.startsWith("https://$PRIMARY_HOST/")) {
                url = url.replaceFirst("https://$PRIMARY_HOST/", "https://$FALLBACK_HOST/")
            }
            val notes = data.optString("releaseNote").ifEmpty { "Update" }
            val sourceLabel = if (host == PRIMARY_HOST) "蒲公英" else "蒲公英备用"
            Diag.info("Update", "Pgyer($host) found v$version build=${data.optString("build")} force=${data.optBoolean("needForceUpdate")}")
            return Updater.Info(version, current, data.optBoolean("needForceUpdate", false),
                notes, url, data.optString("sha256", ""), source = sourceLabel)
        } finally {
            connection.disconnect()
        }
    }

    /** 查询蒲公英独立热更应用 `com.studyontv.runtime` 的最新版本。 */
    internal fun runtimeInfo(
        runtimeKey: String,
        currentVersion: String,
        currentCode: Int,
        host: String = PRIMARY_HOST
    ): RuntimeVerify.RuntimeRelease? {
        if (LocalOnlyGuard.enabled || runtimeKey.isBlank()) return null
        val checkUrl = "https://$host/apiv1/update/check"
        val form = listOf(
            "_api_key" to SDK_API_KEY,
            "agKey" to runtimeKey,
            "version" to currentVersion,
            "build" to currentCode.toString(),
            "sdkapi" to android.os.Build.VERSION.SDK_INT.toString()
        ).joinToString("&") { (key, value) -> key + "=" + URLEncoder.encode(value, "UTF-8") }

        val connection = (URL(checkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6000
            readTimeout = 8000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            require(code in 200..299) { "蒲公英返回 HTTP $code" }
            val root = JSONObject(text)
            require(root.optInt("code", 0) == 0) { root.optString("message").ifEmpty { "蒲公英内核检查失败" } }
            val data = root.optJSONObject("data") ?: return null
            if (!data.optBoolean("haveNewVersion", false)) return null
            val version = data.optString("version").trim().removePrefix("v").removePrefix("V")
            val notes = data.optString("releaseNote").trim()
            val buildCode = RuntimeVerify.parseRuntimeCodeTag(notes)
                ?: data.optString("build").trim().toIntOrNull()
                ?: 0
            if (version.isEmpty() || buildCode <= currentCode) return null
            var url = data.optString("downloadURL").trim().replaceFirst("http://", "https://")
            val valid = url.startsWith("https://$PRIMARY_HOST/app/installUpdate/") ||
                url.startsWith("https://$FALLBACK_HOST/app/installUpdate/")
            require(valid) { "蒲公英未返回有效热更包地址" }
            if (host == FALLBACK_HOST && url.startsWith("https://$PRIMARY_HOST/")) {
                url = url.replaceFirst("https://$PRIMARY_HOST/", "https://$FALLBACK_HOST/")
            }
            val (minApi, maxApi) = RuntimeVerify.parseHostApiRange(notes) ?: (1 to 1)
            val sourceLabel = if (host == PRIMARY_HOST) "蒲公英" else "蒲公英备用"
            return RuntimeVerify.RuntimeRelease(
                version = version,
                code = buildCode,
                minHostApi = minApi,
                maxHostApi = maxApi,
                notes = notes,
                downloadUrls = listOf(sourceLabel to url),
                sha256 = data.optString("sha256", "").trim().lowercase(java.util.Locale.US),
                pgyerAppKey = runtimeKey,
                source = sourceLabel
            )
        } finally {
            connection.disconnect()
        }
    }
}
