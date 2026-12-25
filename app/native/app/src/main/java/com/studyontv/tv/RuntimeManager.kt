package com.studyontv.tv

import android.content.Context
import android.os.Build
import com.studyontv.host.AccessControlPolicy
import com.studyontv.host.AccessibilityPolicy
import com.studyontv.host.GatePolicy
import com.studyontv.host.HostContract
import com.studyontv.host.RuntimeModule
import com.studyontv.runtime.RuntimeEntryImpl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 热更内核生命周期管理：负责启动防崩回滚、双源检查、签名校验、只读落盘、Web 秒更与回退内置。
 */
internal object RuntimeManager {
    /**
     * (二改) 热更关闭：上游热更通道（GitHub/Pgyer）会把上游内核推到二改版上，冲掉二改功能。
     * 只用主包内置 runtime；重新开启前需先在二改仓库建自己的 runtime 发布通道，见 docs/sync-v0.7.7.md。
     */
    const val FORK_HOT_UPDATE_ENABLED = false

    private const val RUNTIME_JSON_RAW = "https://raw.githubusercontent.com/${Updater.OWNER_REPO}/main/runtime.json"
    private const val RUNTIME_JSON_JSDELIVR = "https://cdn.jsdelivr.net/gh/${Updater.OWNER_REPO}@main/runtime.json"
    private const val GITHUB_RELEASES_LIST = "https://api.github.com/repos/${Updater.OWNER_REPO}/releases?per_page=10"
    private const val MAX_BOOT_FAILS = 3

    private val builtinModule: RuntimeModule = RuntimeEntryImpl()
    @Volatile private var activeModule: RuntimeModule = builtinModule
    @Volatile private var activeVersionOverride: String = ""
    @Volatile private var activeCodeOverride: Int = 0
    @Volatile private var activeSource: String = "builtin"
    @Volatile private var activeDexSha256: String = ""
    @Volatile private var activeAssetsRoot: File? = null
    @Volatile private var prevAssetsRoot: File? = null
    @Volatile private var stagedVersion: String = ""
    @Volatile private var stagedCode: Int = 0
    @Volatile private var latestRelease: RuntimeVerify.RuntimeRelease? = null
    @Volatile private var lastError: String = ""
    @Volatile private var lastSource: String = ""
    @Volatile private var lastCheckedAt: Long = 0L
    @Volatile private var lastLog: JSONArray = JSONArray()

    private val checkingFlag = AtomicBoolean(false)
    private val updatingFlag = AtomicBoolean(false)
    private val assetsGen = java.util.concurrent.atomic.AtomicLong(0L)
    private val assetsListeners = CopyOnWriteArrayList<() -> Unit>()

    fun addAssetsChangedListener(listener: () -> Unit) {
        assetsListeners.addIfAbsent(listener)
    }

    private fun notifyAssetsChanged() {
        assetsGen.incrementAndGet()
        for (l in assetsListeners) try { l() } catch (_: Throwable) { }
    }

    fun active(): RuntimeModule = activeModule
    fun accessibility(): AccessibilityPolicy = activeModule.accessibility
    fun gate(): GatePolicy = activeModule.gate
    fun accessControl(): AccessControlPolicy = activeModule.accessControl
    fun lan(): com.studyontv.host.LanServerPolicy = activeModule.lan

    /** 兜底执行热更策略：若动态模块抛异常，自动降级回主包内置实现，绝不拖垮无障碍或门卫服务。 */
    internal inline fun <T> withFallback(block: (RuntimeModule) -> T): T = try {
        block(activeModule)
    } catch (t: Throwable) {
        if (activeModule !== builtinModule) {
            Diag.error("Runtime", "hot runtime policy threw, falling back to builtin", t)
            block(builtinModule)
        } else throw t
    }

    /** 仅测试注入用：模拟热更模块在线切换。 */
    internal fun overrideForTest(module: RuntimeModule?) {
        activeModule = module ?: builtinModule
    }

    fun activeVersion(): String = activeVersionOverride.ifEmpty { activeModule.runtimeVersion }
    fun activeCode(): Int = if (activeCodeOverride > 0) activeCodeOverride else activeModule.runtimeCode
    fun activeSourceLabel(): String = activeSource
    fun activeAssetsDir(): File? = activeAssetsRoot?.takeIf { it.isDirectory }
    fun previousAssetsDir(): File? = prevAssetsRoot?.takeIf { it.isDirectory }
    fun activeVersionTag(): String = "${activeSource}-${activeCode()}-a${assetsGen.get()}"

    /** 通知当前热更内核系统关键事件（网络恢复、配置变更、答题完成等），单模块抛错不影响宿主主链路。 */
    fun notifyEvent(type: String, payloadJson: String = "{}") {
        try { activeModule.onEvent(type, payloadJson) } catch (t: Throwable) {
            Diag.warn("Runtime", "onEvent($type) failed: ${t.javaClass.simpleName}")
        }
    }

    private fun runtimeDir(ctx: Context): File = RuntimeStorage.runtimeDir(ctx)
    private fun optDir(ctx: Context): File = RuntimeStorage.optDir(ctx)
    private fun activePointer(ctx: Context): File = RuntimeStorage.activePointer(ctx)
    private fun allowedCerts(ctx: Context): Set<String> = RuntimeStorage.allowedCerts(ctx)

    private fun instantiateHotModule(appCtx: Context, apkFile: File, expectedCode: Int): RuntimeModule {
        val opt = File(optDir(appCtx), "r$expectedCode").apply { mkdirs() }
        val loader = RuntimeVerify.RuntimeClassLoader(apkFile.absolutePath, opt.absolutePath, RuntimeManager::class.java.classLoader!!)
        val clazz = loader.loadClass(HostContract.ENTRY_CLASS)
        val loaded = clazz.getDeclaredConstructor().newInstance() as RuntimeModule
        require(loaded.hostApiVersion() == HostContract.HOST_API_VERSION && loaded.runtimeCode == expectedCode) {
            "runtime contract mismatch hostApi=${loaded.hostApiVersion()} code=${loaded.runtimeCode}"
        }
        return loaded
    }

    private fun activateModule(appCtx: Context, next: RuntimeModule): Boolean {
        val prev = activeModule
        if (prev !== next) {
            try { prev.onStop() } catch (_: Throwable) { }
        }
        activeModule = next
        return try {
            next.onStart(RuntimeHostBridge(appCtx))
            true
        } catch (t: Throwable) {
            Diag.error("Runtime", "onStart failed for runtime=${next.runtimeCode}, reverting to builtin", t)
            if (next !== builtinModule) {
                try { next.onStop() } catch (_: Throwable) { }
                activeModule = builtinModule
                activeSource = "builtin"
                try { builtinModule.onStart(RuntimeHostBridge(appCtx)) } catch (_: Throwable) { }
            }
            false
        }
    }

    /** 进程启动时调用：按需加载已验签的只读热更内核，带两次快崩自动拉黑回退守卫。 */
    fun init(ctx: Context) {
        val appCtx = ctx.applicationContext ?: ctx
        activeVersionOverride = ""
        activeCodeOverride = 0
        activeSource = "builtin"
        activeAssetsRoot = null
        activeDexSha256 = ""
        RuntimeBootGuard.reset()
        stagedVersion = ""
        stagedCode = 0
        activateModule(appCtx, builtinModule)
        // (二改) 热更关闭：不加载磁盘上任何已下载的热更内核，始终用内置版
        if (!FORK_HOT_UPDATE_ENABLED) return
        if (LocalOnlyGuard.enabled) return

        val ptr = RuntimeStorage.readPointer(appCtx) ?: return
        val code = ptr.optInt("code", 0)
        val apkFile = File(runtimeDir(appCtx), "r$code/runtime.apk")
        val assetsDir = File(runtimeDir(appCtx), "r$code/assets")
        if (code <= BuildConfig.RUNTIME_CODE || !apkFile.isFile) {
            RuntimeStorage.clearPointerAndCleanup(appCtx, keepCode = -1)
            return
        }
        if (code in Prefs.runtimeBlacklist(appCtx)) {
            Diag.warn("Runtime", "skipping blacklisted runtime code=$code")
            RuntimeStorage.clearPointerAndCleanup(appCtx, keepCode = -1)
            return
        }
        val prevPending = Prefs.runtimeBootPendingCode(appCtx)
        val failCount = if (prevPending == code) Prefs.runtimeBootFailCount(appCtx) else 0
        if (failCount >= MAX_BOOT_FAILS) {
            Diag.error("Runtime", "runtime code=$code crashed $failCount times during boot, blacklisting and rolling back")
            Prefs.addRuntimeBlacklist(appCtx, code)
            Prefs.clearRuntimeBootGuard(appCtx)
            if (Prefs.runtimeVerifiedCode(appCtx) == code) Prefs.setRuntimeVerifiedCode(appCtx, 0)
            RuntimeStorage.clearPointerAndCleanup(appCtx, keepCode = -1)
            return
        }
        try {
            apkFile.setReadOnly()
            // 先完成纯文件验签，再对未验证的新内核挂起启动计次，避免验签 I/O 期间被系统杀进程误拉黑
            val verified = RuntimeVerify.verifySignedRuntimeApk(apkFile, allowedCerts(appCtx), HostContract.HOST_API_VERSION)
                ?: throw SecurityException("runtime signature or manifest verification failed")
            if (verified.runtimeCode != code) throw IllegalStateException("runtime code mismatch")
            val armProbation = RuntimeBootGuard.shouldArmBootProbation(code, Prefs.runtimeVerifiedCode(appCtx), failCount)
            if (armProbation) {
                Prefs.recordRuntimeBootAttempt(appCtx, code, failCount + 1)
                RuntimeBootGuard.markPending(code)
            }
            val loaded = instantiateHotModule(appCtx, apkFile, code)
            activeSource = "hot"
            activeDexSha256 = verified.dexSha256
            activeAssetsRoot = if (assetsDir.isDirectory) assetsDir else null
            if (!activateModule(appCtx, loaded)) {
                throw IllegalStateException("hot runtime onStart failed")
            }
            if (armProbation) markBootHealthy(appCtx)
            notifyAssetsChanged()
        } catch (t: Throwable) {
            Diag.error("Runtime", "failed to boot hot runtime code=$code, falling back to builtin", t)
            RuntimeBootGuard.reset()
            Prefs.addRuntimeBlacklist(appCtx, code)
            Prefs.clearRuntimeBootGuard(appCtx)
            if (Prefs.runtimeVerifiedCode(appCtx) == code) Prefs.setRuntimeVerifiedCode(appCtx, 0)
            activeSource = "builtin"
            activeAssetsRoot = null
            activateModule(appCtx, builtinModule)
            RuntimeStorage.clearPointerAndCleanup(appCtx, keepCode = -1)
        }
    }

    fun markBootHealthy(ctx: Context) = RuntimeBootGuard.markHealthy(ctx, activeSource, activeCode())
    fun noteUncaughtCrash(ctx: Context, throwable: Throwable?) = RuntimeBootGuard.noteUncaughtCrash(ctx, activeSource, activeCode(), throwable)

    fun startCheck(ctx: Context) {
        if (!FORK_HOT_UPDATE_ENABLED) return // (二改) 热更关闭，不联网检查
        if (LocalOnlyGuard.enabled) return
        if (!checkingFlag.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext ?: ctx
        Thread { try { checkNow(appCtx) } finally { checkingFlag.set(false) } }.apply { isDaemon = true }.start()
    }

    /** 双源检查热更内核：同时探测蒲公英与 GitHub，合并下载候选，保证国内外均可拉取。 */
    @Synchronized
    fun checkNow(ctx: Context): RuntimeVerify.RuntimeRelease? {
        if (!FORK_HOT_UPDATE_ENABLED) { lastLog = JSONArray(); return null } // (二改) 热更关闭
        val log = JSONArray()
        if (LocalOnlyGuard.enabled) {
            lastLog = log
            return null
        }
        val appCtx = ctx.applicationContext ?: ctx
        val currentCode = maxOf(activeCode(), stagedCode)
        val currentVer = if (stagedCode > activeCode()) stagedVersion else activeVersion()
        val hostApi = HostContract.HOST_API_VERSION

        // 并发查询蒲公英与 GitHub 双源，国内外网络互不阻塞
        val pgyerLogs = java.util.Collections.synchronizedList(ArrayList<JSONObject>())
        val githubLogs = ArrayList<JSONObject>()
        var pgyerRelease: RuntimeVerify.RuntimeRelease? = null
        val initialPgyerKey = Pgyer.runtimeAppKey(appCtx)
        fun probePgyer(key: String): RuntimeVerify.RuntimeRelease? {
            if (key.isEmpty()) return null
            for ((label, host) in listOf("蒲公英内核" to Pgyer.PRIMARY_HOST, "蒲公英内核备用" to Pgyer.FALLBACK_HOST)) {
                val t0 = System.currentTimeMillis()
                try {
                    val info = Pgyer.runtimeInfo(key, currentVer, currentCode, host)
                    pgyerLogs.add(JSONObject().put("source", label).put("ok", true).put("ms", System.currentTimeMillis() - t0)
                        .put("message", if (info == null) "当前已是最新内核" else "v${info.version} (#${info.code})"))
                    return info
                } catch (e: Exception) {
                    pgyerLogs.add(JSONObject().put("source", label).put("ok", false).put("ms", System.currentTimeMillis() - t0)
                        .put("message", (e.message ?: e.javaClass.simpleName).take(120)))
                }
            }
            return null
        }
        val pgyerThread = if (initialPgyerKey.isNotEmpty()) {
            Thread { pgyerRelease = probePgyer(initialPgyerKey) }.apply { isDaemon = true; start() }
        } else null

        var githubRelease: RuntimeVerify.RuntimeRelease? = null
        val mirrors = Updater.mirrors(appCtx)
        val githubUrls = ArrayList<Pair<String, String>>()
        mirrors.forEach { m ->
            val u = Updater.applyMirror(m, RUNTIME_JSON_RAW)
            if (u.isNotEmpty()) githubUrls.add("镜像清单" to u)
        }
        githubUrls.add("jsDelivr 清单" to RUNTIME_JSON_JSDELIVR)
        githubUrls.add("GitHub 清单" to RUNTIME_JSON_RAW)
        for ((label, url) in githubUrls) {
            val t0 = System.currentTimeMillis()
            try {
                val body = RuntimeVerify.httpGet(url)
                val parsed = RuntimeVerify.parseRuntimeManifestJson(body, label)
                if (parsed != null) {
                    if (parsed.pgyerAppKey.isNotEmpty()) Prefs.setRuntimePgyerAppKey(appCtx, parsed.pgyerAppKey)
                    githubRelease = parsed
                    githubLogs.add(JSONObject().put("source", label).put("ok", true).put("ms", System.currentTimeMillis() - t0)
                        .put("message", "v${parsed.version} (#${parsed.code})"))
                    break
                }
            } catch (e: Exception) {
                githubLogs.add(JSONObject().put("source", label).put("ok", false).put("ms", System.currentTimeMillis() - t0)
                    .put("message", (e.message ?: e.javaClass.simpleName).take(120)))
            }
        }
        if (githubRelease == null) {
            val t0 = System.currentTimeMillis()
            try {
                val body = RuntimeVerify.httpGet(GITHUB_RELEASES_LIST)
                val parsed = RuntimeVerify.parseGitHubRuntimeReleasesJson(body, hostApi)
                githubRelease = parsed
                githubLogs.add(JSONObject().put("source", "GitHub Release").put("ok", true).put("ms", System.currentTimeMillis() - t0)
                    .put("message", if (parsed == null) "当前已是最新内核" else "v${parsed.version} (#${parsed.code})"))
            } catch (e: Exception) {
                githubLogs.add(JSONObject().put("source", "GitHub Release").put("ok", false).put("ms", System.currentTimeMillis() - t0)
                    .put("message", (e.message ?: e.javaClass.simpleName).take(120)))
            }
        }

        if (pgyerThread != null) {
            try { pgyerThread.join(18_000L) } catch (_: InterruptedException) { }
        } else {
            val discoveredKey = Pgyer.runtimeAppKey(appCtx)
            if (discoveredKey.isNotEmpty()) pgyerRelease = probePgyer(discoveredKey)
        }
        pgyerLogs.forEach { log.put(it) }
        githubLogs.forEach { log.put(it) }

        val merged = RuntimeVerify.mergeDualSourceReleases(pgyerRelease, githubRelease, hostApi, currentCode, mirrors)
        latestRelease = merged
        lastCheckedAt = System.currentTimeMillis()
        lastLog = log
        autoApplyIfReady(appCtx)
        return merged
    }

    /** 查到兼容新内核且允许自动下载时，后台直接拉取并原地热切生效。 */
    fun autoApplyIfReady(ctx: Context) {
        if (!FORK_HOT_UPDATE_ENABLED) return // (二改) 热更关闭
        val appCtx = ctx.applicationContext ?: ctx
        if (RuntimeVerify.shouldAutoApplyRuntime(
                localOnly = LocalOnlyGuard.enabled,
                autoDownload = Prefs.autoDownloadUpdate(appCtx),
                release = latestRelease,
                blacklist = Prefs.runtimeBlacklist(appCtx),
                skippedAutoCode = Prefs.runtimeSkippedAutoCode(appCtx),
            )
        ) {
            startUpdate(appCtx, autoTriggered = true)
        }
    }

    fun startUpdate(ctx: Context, autoTriggered: Boolean = false): Pair<Int, JSONObject> {
        if (!FORK_HOT_UPDATE_ENABLED) return 403 to JSONObject().put("error", "fork_disabled").put("message", "二改版已关闭热更新，内核随整包更新")
        if (LocalOnlyGuard.enabled) return 403 to JSONObject().put("error", "纯本地版本不支持在线热更新")
        val appCtx = ctx.applicationContext ?: ctx
        if (!autoTriggered) Prefs.setRuntimeSkippedAutoCode(appCtx, 0)
        if (!updatingFlag.compareAndSet(false, true)) return 200 to status(appCtx)
        lastError = ""
        Thread {
            try {
                val release = latestRelease ?: checkNow(appCtx)
                if (release == null || release.downloadUrls.isEmpty()) {
                    lastError = "当前已是最新内核"
                    return@Thread
                }
                if (release.code in Prefs.runtimeBlacklist(appCtx)) {
                    lastError = "该内核版本 v${release.version} 曾启动失败已自动隔离"
                    return@Thread
                }
                val tmp = File(runtimeDir(appCtx), "download-${release.code}.tmp")
                try {
                    val downloadedFrom = downloadRuntimeApk(release, tmp)
                    if (downloadedFrom == null) {
                        if (lastError.isEmpty()) lastError = "内核包下载失败，请检查网络"
                        return@Thread
                    }
                    val verified = RuntimeVerify.verifySignedRuntimeApk(tmp, allowedCerts(appCtx), HostContract.HOST_API_VERSION)
                    if (verified == null) {
                        lastError = "内核包签名或兼容性校验未通过，已拒绝加载"
                        Diag.error("Runtime", "rejected untrusted runtime apk from $downloadedFrom")
                        return@Thread
                    }
                    val targetDir = File(runtimeDir(appCtx), "r${verified.runtimeCode}").apply { mkdirs() }
                    val targetApk = File(targetDir, "runtime.apk")
                    val targetAssets = File(targetDir, "assets")
                    if (targetApk.exists()) { targetApk.setWritable(true); targetApk.delete() }
                    if (!tmp.renameTo(targetApk)) {
                        tmp.copyTo(targetApk, overwrite = true)
                        tmp.delete()
                    }
                    RuntimeVerify.unpackAssets(targetApk, targetAssets)
                    targetApk.setReadOnly()
                    RuntimeStorage.writePointer(appCtx, verified)
                    lastSource = downloadedFrom
                    lastError = ""
                    val oldAssets = activeAssetsRoot
                    if (oldAssets != null && oldAssets.absolutePath != targetAssets.absolutePath) prevAssetsRoot = oldAssets
                    activeAssetsRoot = targetAssets
                    if (activeDexSha256.isNotEmpty() && verified.dexSha256 == activeDexSha256) {
                        activeVersionOverride = verified.runtimeVersion
                        activeCodeOverride = verified.runtimeCode
                        activeSource = "hot"
                        stagedVersion = ""
                        stagedCode = 0
                        Prefs.setRuntimeVerifiedCode(appCtx, verified.runtimeCode)
                        Prefs.clearRuntimeBootGuard(appCtx)
                        Diag.info("Runtime", "hot-swapped web assets immediately to v${verified.runtimeVersion} (#${verified.runtimeCode})")
                    } else {
                        val liveLoaded = try {
                            instantiateHotModule(appCtx, targetApk, verified.runtimeCode)
                        } catch (t: Throwable) {
                            Diag.warn("Runtime", "live DEX swap deferred to next launch: ${t.javaClass.simpleName}")
                            null
                        }
                        if (liveLoaded != null && activateModule(appCtx, liveLoaded)) {
                            activeVersionOverride = ""
                            activeCodeOverride = 0
                            activeSource = "hot"
                            activeDexSha256 = verified.dexSha256
                            stagedVersion = ""
                            stagedCode = 0
                            Prefs.setRuntimeVerifiedCode(appCtx, verified.runtimeCode)
                            Prefs.clearRuntimeBootGuard(appCtx)
                            Diag.info("Runtime", "live hot-swapped runtime v${verified.runtimeVersion} (#${verified.runtimeCode}) from $downloadedFrom")
                        } else {
                            stagedVersion = verified.runtimeVersion
                            stagedCode = verified.runtimeCode
                            Diag.info("Runtime", "staged runtime v${verified.runtimeVersion} (#${verified.runtimeCode}) from $downloadedFrom")
                        }
                    }
                    // 所有状态与版本号更新完后再递增资源代次并清缓存；旧目录延后 60 秒清理，避免正在浏览的后台旧分包 404
                    notifyAssetsChanged()
                    latestRelease = null
                    val keepCodes = setOf(activeCode(), verified.runtimeCode)
                    Thread({
                        try { Thread.sleep(60_000L) } catch (_: InterruptedException) { }
                        prevAssetsRoot = null
                        RuntimeStorage.cleanupOldDirs(appCtx, keepCodes + activeCode())
                    }, "sotv-rt-gc").apply { isDaemon = true }.start()
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            } catch (e: Exception) {
                lastError = "内核更新失败：${e.message ?: e.javaClass.simpleName}"
                Diag.error("Runtime", "runtime update failed", e)
            } finally {
                updatingFlag.set(false)
            }
        }.apply { isDaemon = true }.start()
        return 200 to status(appCtx)
    }

    fun rollbackToBuiltin(ctx: Context): JSONObject {
        val appCtx = ctx.applicationContext ?: ctx
        val prevCode = maxOf(activeCode(), stagedCode)
        if (prevCode > BuildConfig.RUNTIME_CODE) Prefs.setRuntimeSkippedAutoCode(appCtx, prevCode)
        Prefs.setRuntimeVerifiedCode(appCtx, 0)
        Prefs.clearRuntimeBootGuard(appCtx)
        RuntimeStorage.clearPointerAndCleanup(appCtx, keepCode = -1)
        activeVersionOverride = ""
        activeCodeOverride = 0
        activeSource = "builtin"
        activeDexSha256 = ""
        activeAssetsRoot = null
        stagedVersion = ""
        stagedCode = 0
        lastError = ""
        activateModule(appCtx, builtinModule)
        notifyAssetsChanged()
        Diag.info("Runtime", "rolled back to builtin runtime v${BuildConfig.RUNTIME_VERSION} (#${BuildConfig.RUNTIME_CODE})")
        return status(appCtx)
    }

    fun status(ctx: Context): JSONObject {
        val rel = if (LocalOnlyGuard.enabled) null else latestRelease
        return JSONObject()
            .put("version", activeVersion())
            .put("code", activeCode())
            .put("source", activeSource)
            .put("builtinVersion", BuildConfig.RUNTIME_VERSION)
            .put("builtinCode", BuildConfig.RUNTIME_CODE)
            .put("hostApi", HostContract.HOST_API_VERSION)
            .put("hasUpdate", rel != null)
            .put("latestVersion", rel?.version.orEmpty())
            .put("latestCode", rel?.code ?: 0)
            .put("notes", rel?.notes.orEmpty())
            .put("stagedVersion", stagedVersion)
            .put("stagedCode", stagedCode)
            .put("checking", checkingFlag.get())
            .put("updating", updatingFlag.get())
            .put("checkedAt", lastCheckedAt)
            .put("lastSource", lastSource)
            .put("lastError", lastError)
            .put("canRollback", activeSource == "hot" || stagedCode > 0 || activePointer(ctx).exists())
            .put("hotUpdateEnabled", FORK_HOT_UPDATE_ENABLED)
            .put("log", lastLog)
    }

    private fun downloadRuntimeApk(release: RuntimeVerify.RuntimeRelease, dest: File): String? {
        for ((label, candidateUrl) in release.downloadUrls) {
            try {
                RuntimeVerify.downloadApk(candidateUrl, dest)
                if (release.sha256.isNotEmpty() && !RuntimeVerify.sha256File(dest).equals(release.sha256, ignoreCase = true)) {
                    lastError = "$label 校验和不一致"
                    dest.delete()
                    continue
                }
                return label
            } catch (e: Exception) {
                lastError = "$label 下载失败：${(e.message ?: e.javaClass.simpleName).take(80)}"
                dest.delete()
            }
        }
        return null
    }
}
