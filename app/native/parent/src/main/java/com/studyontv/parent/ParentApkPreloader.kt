package com.studyontv.parent

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端双路后台预下载与自身直装管理器：
 * 1. 家长端自身更新：Wi-Fi 下静默下载并校验最新家长端 APK，点「立即安装」直接拉起系统安装器；
 * 2. 受控端 TV / 平板安装包：Wi-Fi 下静默预下载到 `cacheDir/apks/`，无线 ADB 装机或升级老设备时直接秒推。
 * EU 仅本地隐私版（BuildConfig.LOCAL_ONLY）严格禁止一切后台外联预下载。
 */
object ParentApkPreloader {
    private const val PREFS = "sotv_parent_update"
    private const val KEY_READY_VER = "ready_parent_ver"
    private const val KEY_READY_SHA = "ready_parent_sha"
    private const val SELF_APK_NAME = "parent-update.apk"
    private const val MAX_SELF_APK_BYTES = 80L * 1024L * 1024L
    private const val MAX_REDIRECTS = 6
    private const val SELF_RETRY_COOLDOWN_MS = 10L * 60L * 1000L
    private const val TARGET_PRELOAD_COOLDOWN_MS = 30L * 60L * 1000L
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; StudyOnTV-Parent) AppleWebKit/537.36"

    private val selfDownloading = AtomicBoolean(false)
    private val targetPreloading = AtomicBoolean(false)
    private val selfReadyListeners = CopyOnWriteArrayList<(String) -> Unit>()

    @Volatile private var lastSelfAttemptAt = 0L
    @Volatile private var lastSelfAttemptVer = ""
    @Volatile private var lastTargetPreloadAt = 0L
    @Volatile private var lastTargetPreloadVer = ""

    @JvmStatic
    fun addSelfReadyListener(listener: (String) -> Unit) {
        selfReadyListeners.addIfAbsent(listener)
    }

    @JvmStatic
    fun removeSelfReadyListener(listener: (String) -> Unit) {
        selfReadyListeners.remove(listener)
    }

    private fun notifySelfReady(version: String) {
        for (l in selfReadyListeners) try { l(version) } catch (_: Throwable) { }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selfApkFile(ctx: Context): File =
        File(File(ctx.cacheDir, ParentApkProvider.CACHE_DIR).apply { mkdirs() }, SELF_APK_NAME)

    internal fun isWifiOrUnmetered(ctx: Context): Boolean = try {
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

    internal fun buildSelfDownloadCandidates(info: ParentUpdater.UpdateInfo, pgyerDirectUrl: String = ""): List<String> {
        val out = LinkedHashSet<String>()
        fun addWithPgyerMirror(raw: String) {
            val u = raw.trim()
            if (!u.startsWith("https://")) return
            out.add(u)
            if (u.startsWith("https://www.pgyer.com/")) out.add(u.replaceFirst("https://www.pgyer.com/", "https://api.pgyer.com/"))
            else if (u.startsWith("https://api.pgyer.com/")) out.add(u.replaceFirst("https://api.pgyer.com/", "https://www.pgyer.com/"))
        }
        addWithPgyerMirror(pgyerDirectUrl)
        addWithPgyerMirror(info.apkUrl)
        if (info.fallbackUrl.endsWith(".apk", ignoreCase = true)) addWithPgyerMirror(info.fallbackUrl)
        val cleanVer = info.version.trim().removePrefix("v").removePrefix("V")
        if (cleanVer.isNotEmpty()) {
            out.add("https://github.com/lu8010252/StudyOnTV/releases/download/parent-v$cleanVer/StudyOnTV-Parent-v$cleanVer.apk")
        }
        return out.toList()
    }

    internal fun checkSelfApkReady(
        fileExists: Boolean,
        fileLength: Long,
        hasZipHeader: Boolean,
        expectedVersion: String,
        expectedSha256: String,
        savedVersion: String,
        savedSha256: String
    ): Boolean {
        if (!fileExists || fileLength < 1024L || !hasZipHeader) return false
        val targetVer = expectedVersion.trim().removePrefix("v").removePrefix("V")
        val cachedVer = savedVersion.trim().removePrefix("v").removePrefix("V")
        if (targetVer.isEmpty() || cachedVer != targetVer) return false
        val expSha = expectedSha256.trim().lowercase(Locale.US)
        return expSha.length != 64 || savedSha256.trim().equals(expSha, ignoreCase = true)
    }

    fun isSelfApkReady(ctx: Context, info: ParentUpdater.UpdateInfo?): Boolean {
        if (BuildConfig.LOCAL_ONLY || info == null) return false
        val f = selfApkFile(ctx)
        val prefs = sp(ctx)
        return checkSelfApkReady(
            fileExists = f.isFile,
            fileLength = if (f.isFile) f.length() else 0L,
            hasZipHeader = ReleaseApkFetcher.hasZipMagic(f),
            expectedVersion = info.version,
            expectedSha256 = info.sha256,
            savedVersion = prefs.getString(KEY_READY_VER, "").orEmpty(),
            savedSha256 = prefs.getString(KEY_READY_SHA, "").orEmpty()
        )
    }

    fun cleanupObsoleteSelfApk(ctx: Context) {
        val prefs = sp(ctx)
        val savedVer = prefs.getString(KEY_READY_VER, "").orEmpty().trim()
        if (savedVer.isEmpty() || ParentUpdater.isNewer(savedVer, BuildConfig.VERSION_NAME)) return
        if (selfDownloading.get()) return
        try {
            val f = selfApkFile(ctx)
            if (f.exists()) f.delete()
        } catch (_: Exception) { }
        prefs.edit().remove(KEY_READY_VER).remove(KEY_READY_SHA).apply()
    }

    private fun resolveSelfCandidates(appCtx: Context, info: ParentUpdater.UpdateInfo): List<String> {
        val pgyerDirect = if (info.apkUrl.contains("pgyer.com/app/installUpdate/")) ""
        else ParentUpdater.fetchPgyerDirectApkUrl(appCtx, info.version).orEmpty()
        return buildSelfDownloadCandidates(info, pgyerDirect)
    }

    /** 仅在非 LOCAL_ONLY 且 Wi-Fi / 不计费网络下后台预下载家长端新版 APK。 */
    fun preDownloadSelfApkIfNeeded(ctx: Context, info: ParentUpdater.UpdateInfo?, forceRetry: Boolean = false) {
        if (BuildConfig.LOCAL_ONLY || info == null) return
        if (!ParentUpdater.isNewer(info.version, BuildConfig.VERSION_NAME)) return
        if (isSelfApkReady(ctx, info)) return
        if (!forceRetry && !isWifiOrUnmetered(ctx)) return
        val now = System.currentTimeMillis()
        if (!forceRetry && lastSelfAttemptVer == info.version && now - lastSelfAttemptAt < SELF_RETRY_COOLDOWN_MS) return
        if (!selfDownloading.compareAndSet(false, true)) return
        lastSelfAttemptAt = now
        lastSelfAttemptVer = info.version
        val appCtx = ctx.applicationContext ?: ctx
        Thread({
            try {
                val candidates = resolveSelfCandidates(appCtx, info)
                if (candidates.isEmpty()) return@Thread
                val sha = downloadVerifiedApk(candidates, selfApkFile(appCtx), info.sha256, MAX_SELF_APK_BYTES) {}
                sp(appCtx).edit()
                    .putString(KEY_READY_VER, info.version.trim().removePrefix("v"))
                    .putString(KEY_READY_SHA, sha)
                    .apply()
                ParentDiag.info("Update", "pre-downloaded parent APK v${info.version} (${selfApkFile(appCtx).length()} bytes)")
                notifySelfReady(info.version)
            } catch (e: Exception) {
                ParentDiag.warn("Update", "parent APK pre-download failed: ${e.message}")
            } finally {
                selfDownloading.set(false)
            }
        }, "sotv-parent-self-preload").apply { isDaemon = true }.start()
    }

    /** 点击「立即安装 / 更新」：已预下载则直接拉起系统安装器，否则应用内下载并校验后安装，失败回退浏览器。 */
    fun installOrDownloadSelfApk(
        activity: Activity,
        info: ParentUpdater.UpdateInfo,
        onProgress: (String) -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        if (BuildConfig.LOCAL_ONLY) return
        if (isSelfApkReady(activity, info)) {
            launchSystemInstaller(activity, selfApkFile(activity), info)
            onFinished()
            return
        }
        if (!selfDownloading.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在下载安装包，请稍候…", Toast.LENGTH_SHORT).show()
            onFinished()
            return
        }
        val appCtx = activity.applicationContext ?: activity
        onProgress("正在下载 v${info.version}…")
        Thread({
            var downloadedOk = false
            try {
                val candidates = resolveSelfCandidates(appCtx, info)
                if (candidates.isNotEmpty()) {
                    val sha = downloadVerifiedApk(candidates, selfApkFile(appCtx), info.sha256, MAX_SELF_APK_BYTES) { pct ->
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                onProgress(if (pct in 0..100) "正在下载 v${info.version} $pct%…" else "正在下载 v${info.version}…")
                            }
                        }
                    }
                    sp(appCtx).edit()
                        .putString(KEY_READY_VER, info.version.trim().removePrefix("v"))
                        .putString(KEY_READY_SHA, sha)
                        .apply()
                    downloadedOk = true
                    notifySelfReady(info.version)
                }
            } catch (e: Exception) {
                ParentDiag.warn("Update", "in-app parent APK download failed: ${e.message}")
            } finally {
                selfDownloading.set(false)
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                onFinished()
                if (downloadedOk) {
                    launchSystemInstaller(activity, selfApkFile(activity), info)
                } else {
                    Toast.makeText(activity, "应用内下载失败，已改用浏览器打开", Toast.LENGTH_SHORT).show()
                    ParentUpdater.openDownloadPage(activity, info)
                }
            }
        }, "sotv-parent-self-dl").apply { isDaemon = true }.start()
    }

    private fun runtimeUpdateInfo(
        version: String,
        apkUrl: String = "",
        pageUrl: String = "",
        sha256: String = "",
        notes: String = ""
    ) = ParentUpdater.UpdateInfo(
        version = version,
        versionCode = 0,
        notes = notes,
        pageUrl = pageUrl,
        fallbackUrl = apkUrl.ifBlank { ParentUpdater.RELEASES_FALLBACK_URL },
        apkUrl = apkUrl,
        sha256 = sha256
    )

    @JvmStatic
    fun installFromRuntime(
        activity: Activity,
        version: String,
        apkUrl: String,
        pageUrl: String,
        sha256: String,
        notes: String,
        onProgress: (String) -> Unit,
        onFinished: () -> Unit
    ) {
        installOrDownloadSelfApk(activity, runtimeUpdateInfo(version, apkUrl, pageUrl, sha256, notes), onProgress, onFinished)
    }

    @JvmStatic
    fun isSelfApkReadyForVersion(ctx: Context, version: String, sha256: String): Boolean =
        isSelfApkReady(ctx, runtimeUpdateInfo(version = version, sha256 = sha256))

    @JvmStatic
    fun preDownloadSelfFromRuntime(ctx: Context, version: String, apkUrl: String, pageUrl: String, sha256: String) {
        preDownloadSelfApkIfNeeded(ctx, runtimeUpdateInfo(version, apkUrl, pageUrl, sha256))
    }

    @JvmStatic
    fun preDownloadTargetsFromRuntime(ctx: Context) {
        preDownloadTargetApksIfNeeded(ctx, force = false)
    }

    private fun launchSystemInstaller(activity: Activity, apkFile: File, fallbackInfo: ParentUpdater.UpdateInfo) {
        if (!apkFile.isFile || !ReleaseApkFetcher.hasZipMagic(apkFile)) {
            ParentUpdater.openDownloadPage(activity, fallbackInfo)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            try {
                Toast.makeText(activity, "请先开启「允许安装未知应用」，返回后再点一次安装", Toast.LENGTH_LONG).show()
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                )
            } catch (_: Exception) {
                ParentUpdater.openDownloadPage(activity, fallbackInfo)
            }
            return
        }
        try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) ParentApkProvider.uriFor(activity, apkFile)
            else Uri.fromFile(apkFile)
            activity.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, ParentApkProvider.MIME_APK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (e: Exception) {
            ParentDiag.warn("Update", "launchSystemInstaller failed: ${e.message}")
            ParentUpdater.openDownloadPage(activity, fallbackInfo)
        }
    }

    /** 根据已存设备列表决策需要后台预下载哪些受控端变体（无线 ADB 装机/升级秒推）。 */
    internal fun resolveTargetFlavorsToPreload(
        devices: List<DeviceStore.SavedDevice>,
        latestDeviceVersion: String
    ): List<TvProvisioner.TargetFlavor> {
        if (devices.isEmpty()) return listOf(TvProvisioner.TargetFlavor.TV)
        val out = LinkedHashSet<TvProvisioner.TargetFlavor>()
        val cleanLatest = latestDeviceVersion.trim().removePrefix("v")
        for (d in devices) {
            val needsUpgrade = cleanLatest.isEmpty() || d.version.isBlank() || ParentUpdater.isNewer(cleanLatest, d.version)
            if (needsUpgrade) out.add(if (d.isTv) TvProvisioner.TargetFlavor.TV else TvProvisioner.TargetFlavor.MOBILE)
        }
        return out.toList()
    }

    /** Wi-Fi 下静默预下载受控端 TV / 手机平板版最新 APK 到 `cacheDir/apks/`，供无线 ADB 秒推。 */
    fun preDownloadTargetApksIfNeeded(ctx: Context, force: Boolean = false) {
        if (BuildConfig.LOCAL_ONLY) return
        if (!force && !isWifiOrUnmetered(ctx)) return
        val appCtx = ctx.applicationContext ?: ctx
        val latestKnown = ParentUpdater.knownLatestDeviceVersion(appCtx)
        val now = System.currentTimeMillis()
        if (!force && latestKnown == lastTargetPreloadVer && now - lastTargetPreloadAt < TARGET_PRELOAD_COOLDOWN_MS) return
        val flavors = resolveTargetFlavorsToPreload(DeviceStore.load(appCtx), latestKnown)
        if (flavors.isEmpty()) return
        if (!targetPreloading.compareAndSet(false, true)) return
        lastTargetPreloadAt = now
        lastTargetPreloadVer = latestKnown
        Thread({
            try {
                for (flavor in flavors) {
                    try {
                        val meta = ReleaseApkFetcher.fetchLatestMeta(flavor)
                        if (ReleaseApkFetcher.isCachedForVersion(appCtx, flavor, meta.version, meta.sha256, meta.expectedSize)) continue
                        val file = ReleaseApkFetcher.downloadApk(appCtx, meta) {}
                        ReleaseApkFetcher.cleanupStaleCachedApks(appCtx, flavor, keepFileName = file.name)
                        ParentDiag.info("Update", "pre-downloaded ${flavor.manifestKey} APK v${meta.version} (${file.length()} bytes)")
                    } catch (e: Exception) {
                        ParentDiag.warn("Update", "pre-download ${flavor.manifestKey} APK failed: ${e.message}")
                    }
                }
            } finally {
                targetPreloading.set(false)
            }
        }, "sotv-parent-target-preload").apply { isDaemon = true }.start()
    }

    internal fun downloadVerifiedApk(
        candidateUrls: List<String>,
        target: File,
        expectedSha256: String,
        maxBytes: Long,
        onProgress: (Int) -> Unit
    ): String {
        val cleanExpected = expectedSha256.trim().lowercase(Locale.US)
        var lastError: Exception? = null
        target.parentFile?.mkdirs()
        for (startUrl in candidateUrls) {
            val tmp = File(target.parentFile, "${target.name}.part")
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
                val active = conn!!
                val total = active.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                var lastPct = -1
                val buf = ByteArray(16 * 1024)
                active.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            written += n
                            if (written > maxBytes) throw IOException("安装包超出体积上限")
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            if (total > 0L) {
                                val pct = ((written * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (written < 1024L || !ReleaseApkFetcher.hasZipMagic(tmp)) throw IOException("下载文件不是有效 APK")
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (cleanExpected.length == 64 && !actualSha.equals(cleanExpected, ignoreCase = true)) {
                    throw IOException("安装包 SHA-256 校验失败")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                onProgress(100)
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
}
