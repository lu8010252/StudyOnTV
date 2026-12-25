package com.studyontv.parent.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 热更内核侧受控端 APK 后台静默预下载器：
 * 在尚未升级至新主包的旧版家长端上，也可通过热更提前把 TV / 平板安装包缓存到 `cacheDir/apks/`，
 * 与 `ReleaseApkFetcher` 共享完全一致的命名与校验规则，点击无线 ADB 装机/升级直接秒推。
 */
object TargetApkPreloader {
    private const val PGYER_CHECK_URL = "https://www.pgyer.com/apiv1/update/check"
    private const val PGYER_SDK_API_KEY = "305092bc73c180b55c26012a94809131"
    private const val TV_PGYER_KEY = "5c78c116f305ded2cd7f34edb69a70ec"
    private const val MOBILE_PGYER_KEY = "9fa3ea546ca7601e842e3ead0be1679c"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; StudyOnTV-Parent) AppleWebKit/537.36"
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L
    private const val MAX_REDIRECTS = 6
    private const val COOLDOWN_MS = 30L * 60L * 1000L

    private val running = AtomicBoolean(false)
    @Volatile private var lastRunAt = 0L
    @Volatile private var lastRunVersion = ""

    data class TargetApkAsset(
        val flavor: String,
        val version: String,
        val url: String,
        val sha256: String,
        val size: Long
    )

    fun parseTargetAssets(jsonText: String): Map<String, TargetApkAsset> {
        val root = JSONObject(jsonText)
        val version = LanDeviceUpgrader.cleanVersion(root.optString("version"))
        if (version.isEmpty()) return emptyMap()
        val assets = root.optJSONObject("assets") ?: return emptyMap()
        val out = LinkedHashMap<String, TargetApkAsset>()
        for (flavor in listOf("tv", "mobile")) {
            val item = assets.optJSONObject(flavor) ?: continue
            val url = item.optString("url").trim()
            if (!url.startsWith("https://")) continue
            out[flavor] = TargetApkAsset(
                flavor = flavor,
                version = version,
                url = url,
                sha256 = item.optString("sha256").trim().lowercase(Locale.US),
                size = item.optLong("size", 0L).coerceAtLeast(0L)
            )
        }
        return out
    }

    fun selectFlavorsToPreload(devices: List<Pair<Boolean, String>>, latestVersion: String): List<String> {
        if (devices.isEmpty()) return listOf("tv")
        val cleanLatest = LanDeviceUpgrader.cleanVersion(latestVersion)
        val out = LinkedHashSet<String>()
        for ((isTv, rawVer) in devices) {
            val cleanDev = LanDeviceUpgrader.cleanVersion(rawVer)
            val outdated = cleanLatest.isEmpty() || cleanDev.isEmpty() || LanDeviceUpgrader.isNewerVersion(cleanLatest, cleanDev)
            if (outdated) out.add(if (isTv) "tv" else "mobile")
        }
        return out.toList()
    }

    fun cachedApkFile(cacheDir: File, flavor: String, version: String): File {
        val dir = File(cacheDir, "apks").apply { mkdirs() }
        val safeVer = LanDeviceUpgrader.cleanVersion(version).replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dir, "studyontv-$flavor-v$safeVer.apk")
    }

    fun hasZipMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        val hdr = ByteArray(4)
        FileInputStream(file).use { fis -> if (fis.read(hdr) != 4) return false }
        return hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte() && hdr[2] == 0x03.toByte() && hdr[3] == 0x04.toByte()
    }

    fun isValidCachedApk(file: File, expectedSha256: String, expectedSize: Long): Boolean {
        if (!file.isFile || file.length() < 1024L || !hasZipMagic(file)) return false
        if (expectedSize > 0L && file.length() != expectedSize) return false
        val exp = expectedSha256.trim().lowercase(Locale.US)
        if (exp.length == 64 && !sha256Hex(file).equals(exp, ignoreCase = true)) return false
        return true
    }

    fun cleanupStaleCachedApks(cacheDir: File, flavor: String, keepFileName: String) {
        val dir = File(cacheDir, "apks")
        if (!dir.isDirectory) return
        val prefix = "studyontv-$flavor-v"
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(prefix) && f.name.endsWith(".apk") && f.name != keepFileName) {
                try { f.delete() } catch (_: Exception) { }
            }
        }
    }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isWifiOrUnmetered(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) false
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                )
        } else {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            info != null && info.isConnected &&
                (info.type == ConnectivityManager.TYPE_WIFI || info.type == ConnectivityManager.TYPE_ETHERNET)
        }
    } catch (_: Exception) {
        false
    }

    private fun fetchPgyerDirectUrl(flavor: String, expectedVersion: String): String? {
        val agKey = if (flavor == "tv") TV_PGYER_KEY else MOBILE_PGYER_KEY
        val form = listOf(
            "_api_key" to PGYER_SDK_API_KEY,
            "agKey" to agKey,
            "version" to "0.0.0",
            "build" to "0",
            "sdkapi" to "30"
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = (URL(PGYER_CHECK_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val root = JSONObject(body)
            if (root.optInt("code", -1) != 0) return null
            val data = root.optJSONObject("data") ?: return null
            val ver = LanDeviceUpgrader.cleanVersion(data.optString("version"))
            if (!ver.equals(LanDeviceUpgrader.cleanVersion(expectedVersion), ignoreCase = true)) return null
            val dl = data.optString("downloadURL").trim().replaceFirst("http://", "https://")
            if (dl.startsWith("https://")) dl else null
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun buildDownloadCandidates(asset: TargetApkAsset, pgyerDirectUrl: String = ""): List<String> {
        val out = LinkedHashSet<String>()
        fun addWithMirror(raw: String) {
            val u = raw.trim()
            if (!u.startsWith("https://")) return
            out.add(u)
            if (u.startsWith("https://www.pgyer.com/")) out.add(u.replaceFirst("https://www.pgyer.com/", "https://api.pgyer.com/"))
            else if (u.startsWith("https://api.pgyer.com/")) out.add(u.replaceFirst("https://api.pgyer.com/", "https://www.pgyer.com/"))
        }
        addWithMirror(pgyerDirectUrl)
        addWithMirror(asset.url)
        return out.toList()
    }

    fun downloadVerifiedApk(candidateUrls: List<String>, target: File, expectedSha256: String, maxBytes: Long = MAX_APK_BYTES): String {
        val cleanExpected = expectedSha256.trim().lowercase(Locale.US)
        var lastError: Exception? = null
        target.parentFile?.mkdirs()
        for (startUrl in candidateUrls) {
            val tmp = File(target.parentFile, "${target.name}.downloading")
            if (tmp.exists()) tmp.delete()
            var conn: HttpURLConnection? = null
            try {
                var currentUrl = startUrl.trim()
                var redirects = 0
                while (true) {
                    val u = URL(currentUrl)
                    require(u.protocol == "https") { "仅允许通过 HTTPS 下载安装包" }
                    val c = (u.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 10_000
                        readTimeout = 25_000
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", USER_AGENT)
                    }
                    val code = c.responseCode
                    if (code in 301..308) {
                        val loc = c.getHeaderField("Location").orEmpty().trim()
                        c.disconnect()
                        if (loc.isEmpty() || ++redirects > MAX_REDIRECTS) throw IOException("重定向异常 HTTP $code")
                        currentUrl = URL(u, loc).toString()
                        continue
                    }
                    if (code !in 200..299) {
                        c.disconnect()
                        throw IOException("HTTP $code")
                    }
                    conn = c
                    break
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                val buf = ByteArray(16 * 1024)
                conn!!.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            written += n
                            if (written > maxBytes) throw IOException("安装包超出体积上限")
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                        }
                    }
                }
                if (written < 1024L || !hasZipMagic(tmp)) throw IOException("下载文件不是有效 APK")
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (cleanExpected.length == 64 && !actualSha.equals(cleanExpected, ignoreCase = true)) {
                    throw IOException("安装包 SHA-256 校验失败")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return actualSha
            } catch (e: Exception) {
                lastError = e
                if (tmp.exists()) tmp.delete()
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: IOException("下载失败")
    }

    fun preDownloadIfNeeded(
        ctx: Context,
        localOnly: Boolean,
        devices: List<Pair<Boolean, String>>,
        latestVersion: String,
        assets: Map<String, TargetApkAsset>,
        log: (level: String, msg: String) -> Unit
    ) {
        if (localOnly || assets.isEmpty()) return
        if (!isWifiOrUnmetered(ctx)) return
        val cleanVer = LanDeviceUpgrader.cleanVersion(latestVersion)
        val now = System.currentTimeMillis()
        if (cleanVer == lastRunVersion && now - lastRunAt < COOLDOWN_MS) return
        val flavors = selectFlavorsToPreload(devices, cleanVer)
        if (flavors.isEmpty()) return
        if (!running.compareAndSet(false, true)) return
        lastRunAt = now
        lastRunVersion = cleanVer
        val cacheDir = (ctx.applicationContext ?: ctx).cacheDir
        Thread({
            try {
                for (flavor in flavors) {
                    val asset = assets[flavor] ?: continue
                    val target = cachedApkFile(cacheDir, flavor, asset.version)
                    if (isValidCachedApk(target, asset.sha256, asset.size)) continue
                    try {
                        val pgyerUrl = fetchPgyerDirectUrl(flavor, asset.version).orEmpty()
                        val candidates = buildDownloadCandidates(asset, pgyerUrl)
                        downloadVerifiedApk(candidates, target, asset.sha256)
                        cleanupStaleCachedApks(cacheDir, flavor, target.name)
                        log("info", "pre-downloaded $flavor APK v${asset.version} (${target.length()} bytes)")
                    } catch (e: Exception) {
                        log("warn", "pre-download $flavor APK failed: ${e.message}")
                    }
                }
            } finally {
                running.set(false)
            }
        }, "sotv-rt-target-preload").apply { isDaemon = true }.start()
    }
}
