package com.studyontv.parent

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.studyontv.parent.host.ParentHostContract
import com.studyontv.parent.host.ParentRuntimeModule
import com.studyontv.parent.runtime.ParentRuntimeEntryImpl
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端独立热更内核生命周期管理器：
 * 负责启动验签加载、2 次快崩自动拉黑回退、双源静默检查与自动原地热切换。
 */
internal object ParentRuntimeManager {
    // (二改) 家长端热更关闭：只用内置 runtime，不拉上游内核。见 docs/sync-v0.7.7.md。
    const val FORK_HOT_UPDATE_ENABLED = false

    private const val PREFS = "sotv_parent_runtime"
    private const val KEY_BOOT_PENDING = "boot_pending_code"
    private const val KEY_BOOT_FAILS = "boot_fail_count"
    private const val KEY_VERIFIED_CODE = "verified_code"
    private const val KEY_BLACKLIST = "blacklist"
    private const val KEY_PGYER_KEY = "pgyer_app_key"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val CHECK_CACHE_MS = 30L * 60L * 1000L
    private const val MAX_BOOT_FAILS = 3

    private const val MANIFEST_RAW = "https://raw.githubusercontent.com/lu8010252/StudyOnTV/main/parent-runtime.json"
    private const val MANIFEST_JSDELIVR = "https://cdn.jsdelivr.net/gh/lu8010252/StudyOnTV@main/parent-runtime.json"

    private val builtinModule: ParentRuntimeModule = ParentRuntimeEntryImpl()
    @Volatile private var activeModule: ParentRuntimeModule = builtinModule
    @Volatile private var activeSource: String = "builtin"
    @Volatile private var activeAssetsRoot: File? = null
    @Volatile private var bootPendingCode: Int = 0
    @Volatile private var initialized = false

    private val checkingFlag = AtomicBoolean(false)
    private val updatingFlag = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addChangedListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeChangedListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        for (l in listeners) try { l() } catch (_: Throwable) { }
    }

    fun active(): ParentRuntimeModule = activeModule
    fun activeVersion(): String = activeModule.runtimeVersion
    fun activeCode(): Int = activeModule.runtimeCode
    fun activeSourceLabel(): String = activeSource
    fun activeAssetsDir(): File? = activeAssetsRoot?.takeIf { it.isDirectory }

    internal inline fun <T> withFallback(block: (ParentRuntimeModule) -> T): T = try {
        block(activeModule)
    } catch (t: Throwable) {
        if (activeModule !== builtinModule) {
            ParentDiag.error("ParentRuntime", "hot runtime threw, falling back to builtin", t)
            block(builtinModule)
        } else throw t
    }

    internal fun overrideForTest(module: ParentRuntimeModule?) {
        activeModule = module ?: builtinModule
        activeSource = if (module != null) "hot" else "builtin"
    }

    fun notifyEvent(type: String, payloadJson: String = "{}") {
        try { activeModule.onEvent(type, payloadJson) } catch (t: Throwable) {
            ParentDiag.warn("ParentRuntime", "onEvent($type) failed: ${t.javaClass.simpleName}")
        }
    }

    /** 家长端打开旧版设备控制台或登录成功后，静默替该设备触发一次 `/api/update/check`，刷出原本为空的新版本状态。 */
    fun maybeTriggerDeviceUpdateCheck(
        ctx: Context,
        executor: java.util.concurrent.Executor,
        deviceId: String,
        baseUrl: String,
        explicitToken: String = ""
    ) {
        if (BuildConfig.LOCAL_ONLY) return
        val appCtx = ctx.applicationContext ?: ctx
        executor.execute {
            try {
                val dev = DeviceStore.load(appCtx).firstOrNull { it.id == deviceId }
                val devVer = dev?.version.orEmpty()
                val latest = ParentUpdater.knownLatestDeviceVersion(appCtx)
                val shouldCheck = withFallback {
                    it.shouldTriggerSilentDeviceUpdateCheck(devVer, latest, BuildConfig.LOCAL_ONLY)
                }
                if (!shouldCheck) return@execute
                val token = explicitToken.trim().ifEmpty { DeviceStore.loadSessionToken(appCtx, deviceId) }
                if (token.isEmpty()) return@execute
                val ok = ParentRuntimeNet.triggerDeviceUpdateCheck(baseUrl, token)
                if (ok) ParentDiag.info("ParentRuntime", "triggered silent /api/update/check for old device v$devVer")
            } catch (_: Throwable) { }
        }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun rootDir(ctx: Context): File = File(ctx.filesDir, "parent-runtime").apply { mkdirs() }
    private fun optDir(ctx: Context): File = File(ctx.codeCacheDir, "parent-runtime-opt").apply { mkdirs() }
    private fun pointerFile(ctx: Context): File = File(rootDir(ctx), "active.json")

    private fun blacklist(ctx: Context): Set<Int> =
        sp(ctx).getString(KEY_BLACKLIST, "").orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    private fun addBlacklist(ctx: Context, code: Int) {
        val next = (blacklist(ctx) + code).joinToString(",")
        sp(ctx).edit().putString(KEY_BLACKLIST, next).commit()
    }

    private fun allowedCerts(ctx: Context): Set<String> {
        val out = LinkedHashSet<String>()
        out.add(ParentRuntimeVerify.RELEASE_CERT_SHA256)
        try {
            val pm = ctx.packageManager
            val sigs = if (Build.VERSION.SDK_INT >= 28) {
                val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
            }
            sigs?.forEach { out.add(ParentRuntimeVerify.sha256Hex(it.toByteArray())) }
        } catch (_: Exception) { }
        return out
    }

    private fun instantiateHotModule(appCtx: Context, apkFile: File, expectedCode: Int): ParentRuntimeModule {
        val opt = File(optDir(appCtx), "r$expectedCode").apply { mkdirs() }
        val loader = ParentRuntimeVerify.ParentRuntimeClassLoader(
            apkFile.absolutePath,
            opt.absolutePath,
            ParentRuntimeManager::class.java.classLoader!!
        )
        val clazz = loader.loadClass(ParentHostContract.ENTRY_CLASS)
        val loaded = clazz.getDeclaredConstructor().newInstance() as ParentRuntimeModule
        require(loaded.hostApiVersion() == ParentHostContract.HOST_API_VERSION && loaded.runtimeCode == expectedCode) {
            "parent runtime mismatch hostApi=${loaded.hostApiVersion()} code=${loaded.runtimeCode}"
        }
        return loaded
    }

    private fun activateModule(appCtx: Context, next: ParentRuntimeModule): Boolean {
        val prev = activeModule
        if (prev !== next) try { prev.onStop() } catch (_: Throwable) { }
        activeModule = next
        return try {
            next.onStart(ParentHostBridgeImpl(appCtx))
            true
        } catch (t: Throwable) {
            ParentDiag.error("ParentRuntime", "onStart failed code=${next.runtimeCode}, reverting", t)
            if (next !== builtinModule) {
                try { next.onStop() } catch (_: Throwable) { }
                activeModule = builtinModule
                activeSource = "builtin"
                try { builtinModule.onStart(ParentHostBridgeImpl(appCtx)) } catch (_: Throwable) { }
            }
            false
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        initialized = true
        val appCtx = ctx.applicationContext ?: ctx
        activeSource = "builtin"
        activeAssetsRoot = null
        bootPendingCode = 0
        activateModule(appCtx, builtinModule)
        if (!FORK_HOT_UPDATE_ENABLED) return // (二改) 不加载已下载的热更内核
        if (BuildConfig.LOCAL_ONLY) return

        val ptr = try {
            val f = pointerFile(appCtx)
            if (f.isFile) JSONObject(f.readText(Charsets.UTF_8)) else null
        } catch (_: Exception) { null } ?: return

        val code = ptr.optInt("code", 0)
        val apkFile = File(rootDir(appCtx), "r$code/runtime.apk")
        val assetsDir = File(rootDir(appCtx), "r$code/assets")
        if (code <= BuildConfig.PARENT_RUNTIME_CODE || !apkFile.isFile || code in blacklist(appCtx)) {
            clearPointer(appCtx, keepCode = -1)
            return
        }
        val prefs = sp(appCtx)
        val prevPending = prefs.getInt(KEY_BOOT_PENDING, 0)
        val failCount = if (prevPending == code) prefs.getInt(KEY_BOOT_FAILS, 0) else 0
        if (failCount >= MAX_BOOT_FAILS) {
            ParentDiag.error("ParentRuntime", "code=$code crashed $failCount times during boot, blacklisting")
            addBlacklist(appCtx, code)
            prefs.edit().remove(KEY_BOOT_PENDING).remove(KEY_BOOT_FAILS).remove(KEY_VERIFIED_CODE).commit()
            clearPointer(appCtx, keepCode = -1)
            return
        }
        try {
            apkFile.setReadOnly()
            val verified = ParentRuntimeVerify.verifySignedRuntimeApk(apkFile, allowedCerts(appCtx), ParentHostContract.HOST_API_VERSION)
                ?: throw SecurityException("parent runtime signature verification failed")
            if (verified.runtimeCode != code) throw IllegalStateException("code mismatch")
            val armProbation = prefs.getInt(KEY_VERIFIED_CODE, 0) != code || failCount > 0
            if (armProbation) {
                prefs.edit().putInt(KEY_BOOT_PENDING, code).putInt(KEY_BOOT_FAILS, failCount + 1).commit()
                bootPendingCode = code
            }
            val loaded = instantiateHotModule(appCtx, apkFile, code)
            activeSource = "hot"
            activeAssetsRoot = if (assetsDir.isDirectory) assetsDir else null
            if (!activateModule(appCtx, loaded)) throw IllegalStateException("hot onStart failed")
            if (armProbation) markBootHealthy(appCtx)
            notifyChanged()
        } catch (t: Throwable) {
            ParentDiag.error("ParentRuntime", "boot hot runtime code=$code failed, reverting", t)
            bootPendingCode = 0
            addBlacklist(appCtx, code)
            prefs.edit().remove(KEY_BOOT_PENDING).remove(KEY_BOOT_FAILS).remove(KEY_VERIFIED_CODE).commit()
            activeSource = "builtin"
            activeAssetsRoot = null
            activateModule(appCtx, builtinModule)
            clearPointer(appCtx, keepCode = -1)
        }
    }

    /** 家长端热更启动或首屏挂载成功后清零启动防崩计数并记录已验证版本，避免系统回收误拉黑。 */
    fun markBootHealthy(ctx: Context) {
        val code = bootPendingCode
        if (code <= 0 || activeSource != "hot" || activeCode() != code) return
        bootPendingCode = 0
        val appCtx = ctx.applicationContext ?: ctx
        sp(appCtx).edit().remove(KEY_BOOT_PENDING).remove(KEY_BOOT_FAILS).putInt(KEY_VERIFIED_CODE, code).commit()
        Thread {
            try {
                cleanupOldDirs(appCtx, setOf(code))
            } catch (_: Throwable) { }
        }.apply { isDaemon = true; name = "sotv-parent-rt-clean" }.start()
    }

    fun startCheck(ctx: Context, forceRefresh: Boolean = false, onDone: ((updatedVersion: String?) -> Unit)? = null) {
        if (!FORK_HOT_UPDATE_ENABLED) { onDone?.invoke(null); return } // (二改) 热更关闭
        if (BuildConfig.LOCAL_ONLY) {
            onDone?.invoke(null)
            return
        }
        val appCtx = ctx.applicationContext ?: ctx
        val now = System.currentTimeMillis()
        if (!forceRefresh && now - sp(appCtx).getLong(KEY_CHECKED_AT, 0L) < CHECK_CACHE_MS) {
            onDone?.invoke(null)
            return
        }
        if (!checkingFlag.compareAndSet(false, true)) {
            onDone?.invoke(null)
            return
        }
        Thread {
            var appliedVersion: String? = null
            try {
                appliedVersion = checkAndAutoApply(appCtx)
            } finally {
                checkingFlag.set(false)
                onDone?.invoke(appliedVersion)
            }
        }.apply { isDaemon = true; name = "sotv-parent-rt-check" }.start()
    }

    @Synchronized
    private fun checkAndAutoApply(appCtx: Context): String? {
        if (BuildConfig.LOCAL_ONLY) return null
        val currentCode = activeCode()
        val currentVer = activeVersion()
        val hostApi = ParentHostContract.HOST_API_VERSION
        sp(appCtx).edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis()).apply()

        var pgyerRel: ParentRuntimeVerify.RuntimeRelease? = null
        val savedKey = sp(appCtx).getString(KEY_PGYER_KEY, "").orEmpty().trim()
            .ifEmpty { ParentRuntimeVerify.DEFAULT_PGYER_APP_KEY }
        val pgyerThread = if (savedKey.isNotEmpty()) {
            Thread { pgyerRel = probePgyer(savedKey, currentVer, currentCode) }.apply { isDaemon = true; start() }
        } else null

        var ghRel: ParentRuntimeVerify.RuntimeRelease? = null
        for ((label, url) in listOf("jsDelivr 清单" to MANIFEST_JSDELIVR, "GitHub 清单" to MANIFEST_RAW)) {
            try {
                val parsed = ParentRuntimeVerify.parseManifestJson(ParentRuntimeVerify.httpGet(url), label)
                if (parsed != null) {
                    ghRel = parsed
                    if (parsed.pgyerAppKey.isNotEmpty()) {
                        sp(appCtx).edit().putString(KEY_PGYER_KEY, parsed.pgyerAppKey).apply()
                    }
                    break
                }
            } catch (_: Exception) { }
        }
        try { pgyerThread?.join(7_000) } catch (_: InterruptedException) { }
        if (pgyerRel == null && savedKey.isEmpty() && !ghRel?.pgyerAppKey.isNullOrEmpty()) {
            pgyerRel = probePgyer(ghRel!!.pgyerAppKey, currentVer, currentCode)
        }

        val merged = ParentRuntimeVerify.mergeDualSourceReleases(pgyerRel, ghRel, hostApi, currentCode)
        if (!ParentRuntimeVerify.shouldAutoApplyRuntime(BuildConfig.LOCAL_ONLY, merged, blacklist(appCtx), currentCode)) {
            return null
        }
        return if (applyRelease(appCtx, merged!!)) merged.version else null
    }

    private fun probePgyer(key: String, currentVer: String, currentCode: Int): ParentRuntimeVerify.RuntimeRelease? {
        for (host in listOf(ParentRuntimeVerify.PGYER_PRIMARY_HOST, ParentRuntimeVerify.PGYER_FALLBACK_HOST)) {
            try {
                return ParentRuntimeVerify.fetchPgyerRuntime(key, currentVer, currentCode, host)
            } catch (_: Exception) { }
        }
        return null
    }

    private fun applyRelease(appCtx: Context, release: ParentRuntimeVerify.RuntimeRelease): Boolean {
        if (!updatingFlag.compareAndSet(false, true)) return false
        val tmpApk = File(appCtx.cacheDir, "parent-runtime-${release.code}.apk.part")
        try {
            var downloaded = false
            for ((label, url) in release.downloadUrls) {
                try {
                    if (tmpApk.exists()) tmpApk.delete()
                    ParentRuntimeVerify.downloadApk(url, tmpApk)
                    if (release.sha256.length == 64 &&
                        !ParentRuntimeVerify.sha256File(tmpApk).equals(release.sha256, ignoreCase = true)
                    ) {
                        throw SecurityException("SHA-256 mismatch")
                    }
                    ParentDiag.info("ParentRuntime", "downloaded v${release.version} (#${release.code}) via $label")
                    downloaded = true
                    break
                } catch (e: Exception) {
                    ParentDiag.warn("ParentRuntime", "download failed via $label: ${e.message}")
                }
            }
            if (!downloaded) return false
            val verified = ParentRuntimeVerify.verifySignedRuntimeApk(
                tmpApk, allowedCerts(appCtx), ParentHostContract.HOST_API_VERSION
            ) ?: return false
            if (verified.runtimeCode != release.code) return false

            val targetDir = File(rootDir(appCtx), "r${release.code}").apply { mkdirs() }
            val targetApk = File(targetDir, "runtime.apk")
            if (targetApk.exists()) { targetApk.setWritable(true); targetApk.delete() }
            tmpApk.copyTo(targetApk, overwrite = true)
            targetApk.setReadOnly()

            val loaded = instantiateHotModule(appCtx, targetApk, release.code)
            if (!activateModule(appCtx, loaded)) {
                targetApk.setWritable(true)
                targetApk.delete()
                return false
            }
            pointerFile(appCtx).writeText(
                JSONObject().put("code", release.code).put("version", release.version).toString(),
                Charsets.UTF_8
            )
            sp(appCtx).edit().remove(KEY_BOOT_PENDING).remove(KEY_BOOT_FAILS).putInt(KEY_VERIFIED_CODE, release.code).commit()
            activeSource = "hot"
            cleanupOldDirs(appCtx, setOf(release.code))
            ParentDiag.info("ParentRuntime", "hot-swapped parent runtime to v${release.version} (#${release.code})")
            notifyChanged()
            return true
        } catch (t: Throwable) {
            ParentDiag.error("ParentRuntime", "applyRelease failed", t)
            return false
        } finally {
            if (tmpApk.exists()) tmpApk.delete()
            updatingFlag.set(false)
        }
    }

    private fun clearPointer(ctx: Context, keepCode: Int) {
        try { pointerFile(ctx).delete() } catch (_: Exception) { }
        cleanupOldDirs(ctx, if (keepCode > 0) setOf(keepCode) else emptySet())
    }

    private fun cleanupOldDirs(ctx: Context, keepCodes: Set<Int>) {
        val keepNames = keepCodes.map { "r$it" }.toSet()
        for (parent in listOf(rootDir(ctx), optDir(ctx))) {
            parent.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name.startsWith("r") && f.name !in keepNames) {
                    f.walkBottomUp().forEach { it.setWritable(true); it.delete() }
                }
            }
        }
    }
}
