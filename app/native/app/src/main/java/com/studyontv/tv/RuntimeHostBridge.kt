package com.studyontv.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.HostWebSocket
import com.studyontv.host.HostWebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/** 宿主向热更内核暴露的通用原子底座桥接（hostApi = 4），所有外联与写入均经宿主安全守卫。 */
internal class RuntimeHostBridge(private val appCtx: Context) : HostBridge {
    override val env: HostEnv = HostEnv(
        flavor = BuildConfig.FLAVOR,
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        localOnly = LocalOnlyGuard.enabled,
        debug = BuildConfig.DEBUG
    )

    override fun log(level: String, tag: String, message: String) {
        when (level.lowercase(java.util.Locale.US)) {
            "error" -> Diag.error(tag, message)
            "warn" -> Diag.warn(tag, message)
            else -> Diag.info(tag, message)
        }
    }

    override fun configJson(): String = try { DeviceRuntime.store.config().toString() } catch (_: Throwable) { "{}" }
    override fun isTv(): Boolean = try { DeviceBridge.isTv(appCtx) } catch (_: Throwable) { BuildConfig.FLAVOR == "tv" }
    override fun showGate(reason: String): Boolean = WatchAccessibilityService.showGate(reason)
    override fun hideGates() = GateService.hideGates()
    override fun refreshGateNow() = GateService.refreshNow()

    override fun kvGet(key: String, childScoped: Boolean): String =
        try { DeviceRuntime.store.rtKvGet(key, childScoped) } catch (_: Throwable) { "" }

    override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean =
        try { DeviceRuntime.store.rtKvSet(key, value, childScoped) } catch (_: Throwable) { false }

    override fun kvRemove(key: String, childScoped: Boolean): Boolean =
        try { DeviceRuntime.store.rtKvRemove(key, childScoped) } catch (_: Throwable) { false }

    override fun docPut(ns: String, id: String, dataJson: String, tag: String, sortKey: Long, childScoped: Boolean): Boolean =
        try { DeviceRuntime.store.rtDocPut(ns, id, dataJson, tag, sortKey, childScoped) } catch (_: Throwable) { false }

    override fun docGet(ns: String, id: String, childScoped: Boolean): String? =
        try { DeviceRuntime.store.rtDocGet(ns, id, childScoped) } catch (_: Throwable) { null }

    override fun docQuery(ns: String, tag: String, limit: Int, offset: Int, descending: Boolean, childScoped: Boolean): String =
        try { DeviceRuntime.store.rtDocQuery(ns, tag, limit, offset, descending, childScoped) } catch (_: Throwable) { "[]" }

    override fun docDelete(ns: String, id: String, childScoped: Boolean): Boolean =
        try { DeviceRuntime.store.rtDocDelete(ns, id, childScoped) } catch (_: Throwable) { false }

    override fun saveMedia(dataUrlOrBase64: String, mime: String): String = try {
        val raw = if (dataUrlOrBase64.startsWith("data:")) dataUrlOrBase64 else "data:$mime;base64,$dataUrlOrBase64"
        MediaStore.sanitizeDrawingRef(DeviceRuntime.store.mediaDir, raw)
    } catch (_: Throwable) { "" }

    override fun readMediaDataUrl(ref: String): String =
        try { MediaStore.toDataUrl(DeviceRuntime.store.mediaDir, ref) } catch (_: Throwable) { "" }

    override fun queryQuestionsJson(filterJson: String): String =
        try { DeviceRuntime.store.queryQuestionsByFilterJson(filterJson) } catch (_: Throwable) { "[]" }

    override fun questionStatsJson(filterJson: String): String =
        try { DeviceRuntime.store.questionStatsByFilterJson(filterJson) } catch (_: Throwable) { "{}" }

    override fun httpRequest(reqJson: String): String = RuntimeHostNet.httpRequest(reqJson)

    override fun openWebSocket(url: String, headersJson: String, listener: HostWebSocketListener): HostWebSocket? =
        RuntimeHostNet.openWebSocket(url, headersJson, listener)

    override fun localApi(method: String, path: String, bodyJson: String, asParent: Boolean, bypassIntercept: Boolean): String =
        RuntimeHostNet.localApi(appCtx, method, path, bodyJson, asParent, bypassIntercept)

    override fun deviceSnapshotJson(): String = try {
        val status = DeviceRuntime.learning.status()
        JSONObject()
            .put("flavor", BuildConfig.FLAVOR)
            .put("model", Build.MODEL.orEmpty())
            .put("sdk", Build.VERSION.SDK_INT)
            .put("localPort", Prefs.localPort(appCtx))
            .put("activeChild", DeviceRuntime.store.activeChild())
            .put("foreground", Foreground.current(appCtx).orEmpty())
            .put("hasGate", GateService.hasGate())
            .put("free", status.optBoolean("free"))
            .put("reason", status.optString("reason"))
            .put("remainingSeconds", status.optLong("remainingSeconds"))
            .toString()
    } catch (_: Throwable) { "{}" }

    override fun installedAppsJson(): String = try {
        val pm = appCtx.packageManager
        val queries = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        )
        val seen = HashSet<String>()
        val out = JSONArray()
        queries.asSequence()
            .flatMap { pm.queryIntentActivities(it, 0).asSequence() }
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == appCtx.packageName || !seen.add(pkg)) return@mapNotNull null
                pkg to info.loadLabel(pm).toString().trim().take(60)
            }
            .sortedBy { it.second }
            .take(500)
            .forEach { (pkg, label) -> out.put(JSONObject().put("packageName", pkg).put("label", label)) }
        out.toString()
    } catch (_: Throwable) { "[]" }

    override fun performControlAction(action: String, payloadJson: String): String = try {
        val payload = JSONObject(payloadJson.ifBlank { "{}" })
        when (action) {
            "go_home" -> {
                val ok = try {
                    appCtx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                } catch (_: Exception) { false }
                JSONObject().put("ok", ok).toString()
            }
            "launch_app" -> {
                val pkg = payload.optString("packageName").trim()
                val ok = pkg.isNotEmpty() && DeviceBridge.launchPackage(appCtx, pkg)
                JSONObject().put("ok", ok).toString()
            }
            "remote_key" -> TvRemoteService.sendKey(appCtx, DeviceRuntime.store, payload.optInt("keyCode", -1)).toString()
            "capture_screen" -> TvRemoteService.captureScreenshot(appCtx, DeviceRuntime.store).toString()
            else -> JSONObject().put("ok", false).put("error", "unsupported_action").toString()
        }
    } catch (e: Exception) {
        JSONObject().put("ok", false).put("error", (e.message ?: e.javaClass.simpleName).take(120)).toString()
    }

    override fun speak(text: String, language: String) {
        if (text.isNotBlank()) SpeechReader.read(appCtx, text.take(500), language)
    }

    override fun showReminder(text: String) {
        if (text.isNotBlank()) GateService.showReminder(appCtx, text.take(120), 6)
    }

    override fun notifyDevice(title: String, body: String) {
        if (body.isNotBlank()) GateService.showReminder(appCtx, "${title.take(30)}：${body.take(120)}".trimStart('：'), 6)
    }
}

/** 热更内核本地目录、签名白名单与指针落盘读写，供 RuntimeManager 复用。 */
internal object RuntimeStorage {
    fun runtimeDir(ctx: Context): java.io.File = java.io.File(ctx.filesDir, "runtime").apply { mkdirs() }
    fun optDir(ctx: Context): java.io.File = java.io.File(ctx.codeCacheDir, "runtime-opt").apply { mkdirs() }
    fun activePointer(ctx: Context): java.io.File = java.io.File(runtimeDir(ctx), "active.json")

    fun allowedCerts(ctx: Context): Set<String> {
        val set = LinkedHashSet<String>()
        set.add(RuntimeVerify.RELEASE_CERT_SHA256)
        if (BuildConfig.DEBUG) set.addAll(installedCertSha256s(ctx))
        return set
    }

    @Suppress("DEPRECATION")
    private fun installedCertSha256s(ctx: Context): Set<String> = try {
        val flags = if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES or android.content.pm.PackageManager.GET_SIGNATURES
        } else {
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, flags)
        val out = LinkedHashSet<String>()
        info.signatures?.forEach { out.add(RuntimeVerify.sha256Hex(it.toByteArray())) }
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners?.forEach { out.add(RuntimeVerify.sha256Hex(it.toByteArray())) }
        }
        out
    } catch (_: Exception) {
        emptySet()
    }

    fun readPointer(ctx: Context): org.json.JSONObject? {
        val f = activePointer(ctx)
        if (!f.isFile) return null
        return try { org.json.JSONObject(f.readText(Charsets.UTF_8)) } catch (_: Exception) { null }
    }

    fun writePointer(ctx: Context, verified: RuntimeVerify.VerifiedRuntime) {
        val tmp = java.io.File(runtimeDir(ctx), "active.json.tmp")
        val target = activePointer(ctx)
        val json = org.json.JSONObject()
            .put("version", verified.runtimeVersion)
            .put("code", verified.runtimeCode)
            .put("dexSha256", verified.dexSha256)
            .put("assetsSha256", verified.assetsSha256)
            .toString()
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun clearPointerAndCleanup(ctx: Context, keepCode: Int) {
        activePointer(ctx).delete()
        cleanupOldDirs(ctx, if (keepCode > 0) setOf(keepCode) else emptySet())
    }

    fun cleanupOldDirs(ctx: Context, keepCodes: Set<Int>) {
        val keepNames = keepCodes.map { "r$it" }.toSet()
        for (parent in listOf(runtimeDir(ctx), optDir(ctx))) {
            parent.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name.startsWith("r") && child.name !in keepNames) {
                    child.walkBottomUp().forEach { it.setWritable(true); it.delete() }
                }
            }
        }
    }
}

/** 热更内核启动守卫与异常归因：启动完成即清零计数，仅把源自热更包的未捕获崩溃计入回滚。 */
internal object RuntimeBootGuard {
    @Volatile private var pendingCode: Int = 0

    fun reset() { pendingCode = 0 }
    fun markPending(code: Int) { pendingCode = code }

    /** 已验证通过且未记录运行期崩溃的不可变热更包，冷启不再重新挂起防崩计次，避免系统连杀误拉黑。 */
    internal fun shouldArmBootProbation(code: Int, verifiedCode: Int, failCount: Int): Boolean =
        code > 0 && (verifiedCode != code || failCount > 0)

    fun markHealthy(ctx: Context, activeSource: String, activeCode: Int) {
        val code = pendingCode
        if (code <= 0 || activeSource != "hot" || activeCode != code) return
        pendingCode = 0
        val appCtx = ctx.applicationContext ?: ctx
        Prefs.setRuntimeVerifiedCode(appCtx, code)
        Prefs.clearRuntimeBootGuard(appCtx)
        Thread {
            try { RuntimeStorage.cleanupOldDirs(appCtx, setOf(code)) } catch (_: Throwable) { }
        }.apply { isDaemon = true; name = "sotv-runtime-clean" }.start()
    }

    internal fun isHotRuntimeCrash(throwable: Throwable?): Boolean {
        var cur = throwable
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur.stackTrace.any { it.className.startsWith("com.studyontv.runtime.") }) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    fun noteUncaughtCrash(ctx: Context, activeSource: String, activeCode: Int, throwable: Throwable?) {
        if (activeSource != "hot" || activeCode <= BuildConfig.RUNTIME_CODE || !isHotRuntimeCrash(throwable)) return
        // 启动阶段尚未清零的尝试已在 init() 里计过一次，这里不再重复加 1
        if (pendingCode == activeCode) return
        val appCtx = ctx.applicationContext ?: ctx
        if (Prefs.runtimeVerifiedCode(appCtx) == activeCode) Prefs.setRuntimeVerifiedCode(appCtx, 0)
        val prevCount = if (Prefs.runtimeBootPendingCode(appCtx) == activeCode) Prefs.runtimeBootFailCount(appCtx) else 0
        Prefs.recordRuntimeBootAttempt(appCtx, activeCode, prevCount + 1)
    }
}
