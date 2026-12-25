package com.studyontv.tv

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/**
 * 版本检查：只读二改版自己的 GitHub Release（OWNER_REPO），可走家长配置的自定义源/镜像。
 * 上游的蒲公英账号会把上游包推给二改版，所以这里不用；Pgyer.kt 保留但不再调用，方便以后合并上游。
 */
object Updater {
    const val OWNER_REPO = "lu8010252/StudyOnTV"
    const val GITHUB_RELEASES_API = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    val DEFAULT_MIRRORS = emptyList<String>()
    private const val CACHE_MS = 6L * 60 * 60 * 1000

    data class Info(
        val latest: String,
        val current: String,
        val force: Boolean,
        val notes: String,
        val url: String,
        val sha256: String = "",
        val source: String = ""
    )

    fun api(ctx: Context): String = Prefs.updateApi(ctx)

    internal fun normalizeMirrorPrefix(raw: String): String {
        val clean = raw.trim()
        if (!clean.startsWith("https://")) return ""
        return if (clean.contains('?') || clean.endsWith("/")) clean else "$clean/"
    }

    internal fun applyMirror(mirror: String, targetUrl: String): String {
        val prefix = normalizeMirrorPrefix(mirror)
        return if (prefix.isEmpty()) "" else "$prefix$targetUrl"
    }

    fun mirrors(ctx: Context): List<String> {
        val saved = Prefs.updateMirrors(ctx) ?: return DEFAULT_MIRRORS
        return saved.split('\n', ',', ' ').map { normalizeMirrorPrefix(it) }.filter { it.isNotEmpty() }.distinct()
    }

    internal fun githubReleaseApkUrl(version: String, flavor: String = BuildConfig.FLAVOR): String {
        val clean = version.trim().removePrefix("v").removePrefix("V")
        val prefix = if (flavor == "tv") "StudyOnTV-Android-TV" else "StudyOnTV-Mobile"
        return "https://github.com/$OWNER_REPO/releases/download/v$clean/$prefix-v$clean.apk"
    }

    internal fun buildDownloadCandidates(
        url: String,
        mirrors: List<String>,
        flavor: String = BuildConfig.FLAVOR,
        version: String = ""
    ): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val seen = LinkedHashSet<String>()
        fun add(label: String, candidate: String) {
            val clean = candidate.trim()
            if (clean.startsWith("https://") && seen.add(clean)) out.add(label to clean)
        }
        val cleanUrl = url.trim()
        // (二改) 不走上游蒲公英通道，只用二改仓库 GitHub Release / 家长配置的镜像
        val primaryLabel = if (cleanUrl.startsWith("https://github.com/")) "GitHub" else "直连"
        if (!cleanUrl.contains("pgyer.com/", ignoreCase = true)) add(primaryLabel, cleanUrl)
        if (cleanUrl.startsWith("https://github.com/") || cleanUrl.startsWith("https://objects.githubusercontent.com/")) {
            mirrors.forEach { m -> add("镜像", applyMirror(m, cleanUrl)) }
        } else if (version.isNotBlank()) {
            val ghUrl = githubReleaseApkUrl(version, flavor)
            mirrors.forEach { m -> add("镜像", applyMirror(m, ghUrl)) }
            add("GitHub", ghUrl)
        }
        return out
    }

    /** 可用的 APK 下载候选（已配置镜像与二改仓库 GitHub Release 回退） */
    fun downloadCandidates(ctx: Context, url: String): List<Pair<String, String>> =
        buildDownloadCandidates(url, mirrors(ctx), BuildConfig.FLAVOR, cachedInfo(ctx)?.latest.orEmpty())

    fun check(ctx: Context, forceRefresh: Boolean = false, onResult: (Info?) -> Unit) {
        if (LocalOnlyGuard.enabled) {
            onResult(null)
            return
        }
        val cachedAt = Prefs.updateCheckedAt(ctx)
        val cached = cachedInfo(ctx)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cachedAt < CACHE_MS) {
            preDownloadIfNeeded(ctx, cached)
            onResult(cached)
            return
        }
        Thread { onResult(checkNow(ctx).first) }.apply { isDaemon = true }.start()
    }

    private val checkingFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    val checking: Boolean get() = checkingFlag.get()

    /** Web 端一键在线更新的线程安全状态机快照（ST-603 / #184 / #225）。 */
    data class InstallSnapshot(
        val state: String = "idle",      // "idle" | "downloading" | "installing" | "error"
        val progress: Int = 0,           // 0..100
        val message: String = "",
        val version: String = "",
        val updatedAtMs: Long = 0L,
        val waitingUser: Boolean = false
    )

    internal const val INSTALLING_TTL_MS = 60_000L
    internal const val CONFIRM_TTL_MS = 15 * 60 * 1000L
    internal const val HANDOFF_RESTORE_GRACE_MS = 3 * 60 * 1000L
    internal const val INSTALLING_RETRY_COOLDOWN_MS = 15_000L

    const val SILENT_DEVICE_OWNER = "device_owner"
    const val SILENT_SELF_UPDATE = "self_update"
    const val SILENT_CONFIRM = "confirm"

    /**
     * 判断当前设备的官方合规静默更新能力（ST-607）：
     * Device Owner -> "device_owner"；Android 12+ 且同源安装 -> "self_update"；其余 -> "confirm"。
     */
    internal fun resolveSilentCapability(
        isDeviceOwner: Boolean,
        sdkInt: Int,
        installerPackage: String?,
        ownPackage: String
    ): String = when {
        isDeviceOwner -> SILENT_DEVICE_OWNER
        sdkInt >= 31 && ownPackage.isNotBlank() && installerPackage == ownPackage -> SILENT_SELF_UPDATE
        else -> SILENT_CONFIRM
    }

    fun silentCapability(ctx: Context): String {
        val isOwner = try { UninstallGuard.owner(ctx) } catch (_: Exception) { false }
        val ownPkg = try { ctx.packageName.orEmpty() } catch (_: Exception) { "" }
        val installerPkg = if (Build.VERSION.SDK_INT >= 30 && ownPkg.isNotEmpty()) {
            try {
                ctx.packageManager.getInstallSourceInfo(ownPkg).installingPackageName
            } catch (_: Exception) {
                null
            }
        } else null
        return resolveSilentCapability(isOwner, Build.VERSION.SDK_INT, installerPkg, ownPkg)
    }

    internal fun checkApkReady(
        fileExists: Boolean,
        fileLength: Long,
        expectedVersion: String,
        expectedSha256: String,
        savedVersion: String,
        savedSha256: String
    ): Boolean = UpdateDownload.checkApkReady(fileExists, fileLength, expectedVersion, expectedSha256, savedVersion, savedSha256)

    fun isApkReady(ctx: Context, info: Info?): Boolean = UpdateDownload.isApkReady(ctx, info)
    internal fun markApkReady(ctx: Context, version: String, sha256: String) = UpdateDownload.markApkReady(ctx, version, sha256)
    internal fun clearReadyApk(ctx: Context) = UpdateDownload.clearReadyApk(ctx)
    internal fun resolveAutoDownloadSetting(requested: Boolean, localOnly: Boolean): Boolean =
        UpdateDownload.resolveAutoDownloadSetting(requested, localOnly)
    internal fun shouldPreDownload(localOnly: Boolean, autoDownload: Boolean, newerInfo: Info?, apkReady: Boolean): Boolean =
        UpdateDownload.shouldPreDownload(localOnly, autoDownload, newerInfo, apkReady)
    internal fun shouldPromptOnDevice(autoDownload: Boolean, apkReady: Boolean, force: Boolean, devicePrompt: Boolean = true): Boolean =
        UpdateDownload.shouldPromptOnDevice(autoDownload, apkReady, force, devicePrompt)
    internal fun canRetryPreDownload(lastAttemptMs: Long, lastVersion: String, targetVersion: String, nowMs: Long): Boolean =
        UpdateDownload.canRetryPreDownload(lastAttemptMs, lastVersion, targetVersion, nowMs)
    fun addApkReadyListener(listener: (Info) -> Unit) = UpdateDownload.addApkReadyListener(listener)
    fun removeApkReadyListener(listener: (Info) -> Unit) = UpdateDownload.removeApkReadyListener(listener)

    internal fun currentInstallSnapshot(nowMs: Long = System.currentTimeMillis()): InstallSnapshot =
        UpdateDownload.currentInstallSnapshot(nowMs)
    internal fun resetInstallState() = UpdateDownload.resetInstallState()
    internal fun restoreInstallState(ctx: Context) = UpdateDownload.restoreInstallState(ctx)
    internal fun updateInstallState(
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): InstallSnapshot = UpdateDownload.updateInstallState(state, progress, message, version, nowMs, waitingUser)
    internal fun compareAndUpdateInstallState(
        expected: InstallSnapshot,
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): Boolean = UpdateDownload.compareAndUpdateInstallState(expected, state, progress, message, version, nowMs, waitingUser)
    internal fun onInstallPendingUserAction(nowMs: Long = System.currentTimeMillis(), version: String = "") =
        UpdateDownload.onInstallPendingUserAction(nowMs, version)
    internal fun onInstallResult(success: Boolean, message: String = "", nowMs: Long = System.currentTimeMillis()) =
        UpdateDownload.onInstallResult(success, message, nowMs)
    internal fun validateRemoteInstallPrecondition(localOnly: Boolean, newerInfo: Info?): Pair<Int, String>? =
        UpdateDownload.validateRemoteInstallPrecondition(localOnly, newerInfo)
    internal fun tryBeginInstall(
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        message: String = "正在准备下载 v$version…"
    ): Boolean = UpdateDownload.tryBeginInstall(version, nowMs, message)
    fun preDownloadIfNeeded(ctx: Context, info: Info?, forceRetry: Boolean = false) =
        UpdateDownload.preDownloadIfNeeded(ctx, info, forceRetry)
    internal fun appendInstallStatus(target: JSONObject, snap: InstallSnapshot = currentInstallSnapshot()): JSONObject =
        UpdateDownload.appendInstallStatus(target, snap)
    fun startRemoteInstall(ctx: Context): Pair<Int, JSONObject> = UpdateDownload.startRemoteInstall(ctx)
    fun cancelPendingInstall(ctx: Context): Pair<Int, JSONObject> = UpdateDownload.cancelPendingInstall(ctx)

    /** 管理面板“立即检查”：后台执行，面板轮询 status()（不能加锁，否则会等正在进行的检查） */
    fun startCheck(ctx: Context) {
        if (LocalOnlyGuard.enabled) return
        if (!checkingFlag.compareAndSet(false, true)) return
        Thread { try { checkNow(ctx) } finally { checkingFlag.set(false) } }.apply { isDaemon = true }.start()
    }

    /** 解析 GitHub Releases API 或自定义 update.json 清单响应；非更新版本返回 null。 */
    internal fun parseReleaseJson(
        jsonText: String,
        current: String,
        flavor: String = BuildConfig.FLAVOR,
        source: String = "GitHub Release"
    ): Info? {
        val obj = JSONObject(jsonText)
        val manifestAssets = obj.optJSONObject("assets")
        if (manifestAssets != null) {
            val latest = obj.optString("version").trim().removePrefix("v").removePrefix("V")
            if (latest.isEmpty() || !isNewer(latest, current)) return null
            val item = manifestAssets.optJSONObject(flavor) ?: return null
            val url = item.optString("url").trim()
            if (!url.startsWith("https://")) return null
            val notes = obj.optString("notes").trim().ifEmpty { "Update" }
            return Info(latest, current, obj.optBoolean("force", false) || notes.contains("[force]", true),
                notes, url, item.optString("sha256").trim(), source)
        }
        val latest = obj.optString("tag_name").trim().removePrefix("v").removePrefix("V")
        if (latest.isEmpty() || !isNewer(latest, current)) return null
        val assets = obj.optJSONArray("assets") ?: return null
        val prefix = if (flavor == "tv") "StudyOnTV-Android-TV-" else "StudyOnTV-Mobile-"
        var matchedUrl = ""
        var matchedSha = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            if (name.startsWith(prefix, ignoreCase = true) && name.endsWith(".apk", ignoreCase = true) &&
                !name.contains("LocalOnly", ignoreCase = true) && !name.contains("Parent", ignoreCase = true)
            ) {
                val dl = asset.optString("browser_download_url").trim()
                if (dl.startsWith("https://")) {
                    matchedUrl = dl
                    // GitHub 会给 Release 附件计算 digest（sha256:...），用于校验镜像下载的文件
                    matchedSha = asset.optString("digest").takeIf { it.startsWith("sha256:", true) }?.substring(7)?.lowercase().orEmpty()
                    break
                }
            }
        }
        if (matchedUrl.isEmpty()) return null
        val rawBody = obj.optString("body").trim()
        val force = rawBody.contains("[force]", ignoreCase = true)
        val notes = rawBody.substringBefore("\n---").trim().ifEmpty { "Update" }
        return Info(latest, current, force, notes, matchedUrl, matchedSha, source)
    }

    private fun fetchReleaseFromUrl(url: String, current: String, source: String): Info? {
        if (LocalOnlyGuard.enabled) return null
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("User-Agent", "StudyOnTV-Updater")
            setRequestProperty("Accept", "application/vnd.github+json, application/json")
        }
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            require(code in 200..299) { "$source 返回 HTTP $code" }
            require(text.length < 1_000_000) { "$source 响应过大" }
            return parseReleaseJson(text, current, BuildConfig.FLAVOR, source)
        } finally {
            conn.disconnect()
        }
    }

    internal data class CheckSource(val label: String, val kind: String, val target: String)

    /** 构造更新检查来源顺序：家长显式配置的自定义源优先，其次镜像，最后二改仓库 GitHub Release。(二改) 不查上游蒲公英。 */
    internal fun planCheckSources(customApi: String, mirrors: List<String>): List<CheckSource> {
        val out = ArrayList<CheckSource>()
        val cleanCustom = customApi.trim()
        if (cleanCustom.startsWith("https://")) {
            out.add(CheckSource("自定义源", "custom", cleanCustom))
        }
        mirrors.forEach { mirror ->
            val url = applyMirror(mirror, GITHUB_RELEASES_API)
            if (url.isNotEmpty()) out.add(CheckSource("镜像", "mirror", url))
        }
        out.add(CheckSource("GitHub Release", "github", GITHUB_RELEASES_API))
        return out
    }

    /** 同步检查；返回结果和每个来源的尝试记录（给管理面板显示） */
    @Synchronized
    fun checkNow(ctx: Context): Pair<Info?, JSONArray> {
        val log = JSONArray()
        if (LocalOnlyGuard.enabled) {
            log.put(JSONObject().put("source", "LocalOnly").put("ok", false).put("ms", 0)
                .put("message", "仅本地隐私版（EU Local-Only）已禁用在线更新"))
            Prefs.setUpdateInfo(ctx, "")
            Prefs.setUpdateCheckedAt(ctx, System.currentTimeMillis())
            Prefs.setUpdateLog(ctx, JSONObject().put("at", System.currentTimeMillis()).put("items", log).toString())
            return null to log
        }
        UpdateDownload.cleanupObsoleteApk(ctx)
        val current = currentVersion(ctx)
        val currentCode = currentVersionCode(ctx)
        var info: Info? = null
        var succeeded = false
        val sources = planCheckSources(api(ctx), mirrors(ctx)).map { src ->
            val fetcher: () -> Info? = { fetchReleaseFromUrl(src.target, current, src.label) }
            src.label to fetcher
        }

        for ((label, fetcher) in sources) {
            val started = System.currentTimeMillis()
            try {
                info = fetcher()
                succeeded = true
                log.put(JSONObject().put("source", label).put("ok", true).put("ms", System.currentTimeMillis() - started)
                    .put("message", if (info == null) "当前已是最新版本" else "v" + info.latest))
                break
            } catch (e: Exception) {
                Diag.warn("Update", "$label check failed: ${e.javaClass.simpleName}: ${e.message}")
                log.put(JSONObject().put("source", label).put("ok", false).put("ms", System.currentTimeMillis() - started)
                    .put("message", e.message?.take(160) ?: e.javaClass.simpleName))
            }
        }
        if (succeeded) {
            Prefs.setUpdateInfo(ctx, info?.let { toJson(it).toString() } ?: "")
            UpdateDownload.cleanupObsoleteApk(ctx, info?.latest ?: "")
        }
        Prefs.setUpdateCheckedAt(ctx, System.currentTimeMillis())
        Prefs.setUpdateLog(ctx, JSONObject().put("at", System.currentTimeMillis()).put("items", log).toString())
        preDownloadIfNeeded(ctx, info)
        return info to log
    }

    fun toJson(info: Info): JSONObject = JSONObject()
        .put("latest", info.latest).put("current", info.current).put("force", info.force)
        .put("notes", info.notes).put("url", info.url).put("sha256", info.sha256).put("source", info.source)

    internal fun effectiveCachedInfo(cached: Info?, localOnly: Boolean): Info? = if (localOnly) null else cached

    fun cachedInfo(ctx: Context): Info? {
        if (LocalOnlyGuard.enabled) return null
        val raw = Prefs.updateInfo(ctx)
        if (raw.isEmpty()) return null
        return try {
            val o = JSONObject(raw)
            Info(o.optString("latest"), o.optString("current"), o.optBoolean("force"),
                o.optString("notes"), o.optString("url"), o.optString("sha256"), o.optString("source"))
        } catch (e: Exception) {
            null
        }
    }

    fun isNewer(latest: String, current: String): Boolean {
        val remoteClean = latest.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val localClean = current.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        if (remoteClean.isEmpty()) return false
        val remoteCore = remoteClean.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val localCore = localClean.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(remoteCore.size, localCore.size)) {
            val x = remoteCore.getOrElse(i) { 0 }
            val y = localCore.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val remotePre = remoteClean.substringAfter('-', "")
        val localPre = localClean.substringAfter('-', "")
        if (remotePre.isEmpty() && localPre.isEmpty()) return false
        if (remotePre.isEmpty() && localPre.isNotEmpty()) return true
        if (remotePre.isNotEmpty() && localPre.isEmpty()) return false
        val rParts = remotePre.split('.', '-')
        val lParts = localPre.split('.', '-')
        for (i in 0 until minOf(rParts.size, lParts.size)) {
            val rp = rParts[i]
            val lp = lParts[i]
            if (rp == lp) continue
            val rn = rp.toIntOrNull()
            val ln = lp.toIntOrNull()
            return when {
                rn != null && ln != null -> rn > ln
                rn != null -> false
                ln != null -> true
                else -> rp > lp
            }
        }
        return rParts.size > lParts.size
    }

    fun currentVersion(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0.0.0" } catch (e: Exception) { "0.0.0" }

    fun currentVersionCode(ctx: Context): Int = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    } catch (_: Exception) { 0 }

    fun newerThanCurrent(ctx: Context, info: Info?): Info? =
        if (info != null && isNewer(info.latest, currentVersion(ctx))) info else null

    /** 管理面板用：当前状态 */
    fun status(ctx: Context): JSONObject {
        val info = effectiveCachedInfo(cachedInfo(ctx), LocalOnlyGuard.enabled)
        val hasUpdate = newerThanCurrent(ctx, info) != null
        val snap = currentInstallSnapshot().let { cur ->
            // 当前版本已经追上快照里的目标版本（安装成功），或快照没有目标版本且已经无更新可装：
            // 清掉旧状态，避免成功更新后还显示「等待确认 / 安装未完成」。
            val targetInstalled = cur.version.isNotBlank() && !isNewer(cur.version, currentVersion(ctx))
            val staleWithoutTarget = !hasUpdate && cur.version.isBlank()
            if (cur.state != "idle" && (targetInstalled || staleWithoutTarget)) {
                resetInstallState()
                InstallSnapshot()
            } else cur
        }
        val autoDownload = resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(ctx), LocalOnlyGuard.enabled)
        val apkReady = hasUpdate && isApkReady(ctx, info)
        val downloadedVersion = if (apkReady) info?.latest.orEmpty() else ""
        val log = try { JSONObject(Prefs.updateLog(ctx)) } catch (_: Exception) { JSONObject() }
        return appendInstallStatus(
            JSONObject().put("current", currentVersion(ctx))
                .put("latest", info?.latest ?: "").put("hasUpdate", hasUpdate)
                .put("notes", info?.notes ?: "").put("source", info?.source ?: "")
                // 面板要给出「手动下载 / 用电脑 adb 安装」的地址，否则家长在山寨电视上装不上时无从下手
                .put("url", info?.url ?: "")
                .put("checkedAt", Prefs.updateCheckedAt(ctx)).put("checking", checking)
                .put("logAt", log.optLong("at"))
                .put("api", api(ctx)).put("mirrors", JSONArray(mirrors(ctx))).put("defaultMirrors", JSONArray(DEFAULT_MIRRORS))
                .put("lastDownloadSource", Prefs.updateLastSource(ctx))
                // 「能下不能装」是电视上最常见的一类反馈：把系统原话和授权状态直接给面板
                .put("canInstall", ApkInstaller.canInstall(ctx))
                .put("installError", Prefs.updateInstallError(ctx))
                .put("autoDownload", autoDownload)
                .put("deviceUpdatePrompt", Prefs.deviceUpdatePrompt(ctx))
                .put("apkReady", apkReady)
                .put("downloadedVersion", downloadedVersion)
                .put("silentCapability", silentCapability(ctx))
                .put("runtime", RuntimeManager.status(ctx))
                .put("log", log.optJSONArray("items") ?: JSONArray()),
            snap
        )
    }

    fun saveSettings(ctx: Context, input: JSONObject): JSONObject {
        if (input.has("api")) {
            val api = input.optString("api").trim()
            require(api.isEmpty() || api.startsWith("https://")) { "自定义更新地址需要以 https:// 开头" }
            Prefs.setUpdateApi(ctx, api)
        }
        if (input.has("mirrors")) {
            val raw = input.get("mirrors")
            val list = if (raw is JSONArray) (0 until raw.length()).map { raw.optString(it) } else raw.toString().split('\n', ',')
            val clean = list.map { it.trim() }.filter { it.isNotEmpty() }
            clean.forEach { require(it.startsWith("https://")) { "镜像地址需要以 https:// 开头：$it" } }
            require(clean.size <= 10) { "最多填写 10 个镜像" }
            Prefs.setUpdateMirrors(ctx, if (input.optBoolean("resetMirrors")) null else clean.joinToString("\n"))
        }
        if (input.has("autoDownload")) {
            val effective = resolveAutoDownloadSetting(input.optBoolean("autoDownload", false), LocalOnlyGuard.enabled)
            Prefs.setAutoDownloadUpdate(ctx, effective)
            if (effective) {
                preDownloadIfNeeded(ctx, cachedInfo(ctx), forceRetry = true)
                RuntimeManager.autoApplyIfReady(ctx)
            }
        }
        if (input.has("deviceUpdatePrompt")) {
            Prefs.setDeviceUpdatePrompt(ctx, input.optBoolean("deviceUpdatePrompt", true))
        }
        if (input.has("api") || input.has("mirrors")) {
            Prefs.setUpdateCheckedAt(ctx, 0)
        }
        return status(ctx)
    }
}
