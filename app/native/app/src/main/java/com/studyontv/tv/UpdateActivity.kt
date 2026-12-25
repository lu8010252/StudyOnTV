package com.studyontv.tv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject





class UpdateActivity : Activity() {
    private var force = false
    private var sha256 = ""
    private var targetVersion = ""
    private var preDownloadedApkPath = ""
    private var downloadUrl = ""
    private var progressBar: android.widget.ProgressBar? = null
    private lateinit var status: TextView
    private var goButton: TextView? = null
    @Volatile private var lastInstallFile: java.io.File? = null
    @Volatile private var installLaunching = false
    @Volatile private var installHandedOff = false
    @Volatile private var leftForegroundSinceHandoff = false
    @Volatile private var pendingUserActionReceived = false
    private var sessionFallbackTried = false
    /** 交接后探测的代次号，onDestroy / 新一轮安装时自增，用来作废旧的探测线程 */
    private var probeToken = 0
    private var probeDeadline = 0L
    private var autoRetried = false
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val installHost = object : UpdateInstallReceiver.ForegroundHost {
        override fun launchInstallConfirm(confirm: Intent): Boolean {
            pendingUserActionReceived = true
            return UpdateInstallReceiver.startConfirmFromActivity(this@UpdateActivity, confirm)
        }

        override fun fallbackToViewInstaller(): Boolean {
            if (isFinishing || isDestroyed) return false
            InstallStateStore.abandonTrackedSession(this@UpdateActivity)
            val ok = ApkInstaller.fallbackToView(this@UpdateActivity, lastInstallFile)
            if (ok) runOnUiThread { if (!isFinishing && !isDestroyed) goButton?.let { onFallbackViewStarted(it, updateStatus = false) } }
            return ok
        }

        override fun onSessionInstallError(message: String) {
            runOnUiThread { if (!isFinishing && !isDestroyed && ::status.isInitialized) showInstallError(message) }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UpdateDownload.attach(this)
        UpdateDownload.cancelInstallReadyNotification(this)
        if (LocalOnlyGuard.enabled) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()

        val data = try {
            JSONObject(intent.getStringExtra("payload") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        val latest = data.optString("latest", "")
        targetVersion = latest
        val current = data.optString("current", Updater.currentVersion(this))
        val notes = data.optString("notes", "")
            .lineSequence()
            .filter { !it.contains("[force]", true) && it.isNotBlank() }
            .joinToString("\n")
        val url = data.optString("url", "")
        downloadUrl = url
        force = data.optBoolean("force", false)
        sha256 = data.optString("sha256", "")
        preDownloadedApkPath = intent.getStringExtra("apkPath").orEmpty().trim()

        val palette = TvUi.palette(this)
        val tv = DeviceBridge.isTv(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(if (tv) 32 else 20), dp(if (tv) 44 else 28), dp(if (tv) 32 else 20), dp(30))
        }
        val preReady = preDownloadedApkPath.isNotEmpty()
        content.addView(TvUi.text(this, getString(R.string.app_name), 14f, palette.text3))
        content.addView(TvUi.text(this, getString(if (preReady) R.string.update_ready_title else R.string.update_found_title), 15f, palette.text2).apply {
            setPadding(0, dp(18), 0, 0)
        })
        content.addView(TvUi.text(this, "v$latest", if (tv) 46f else 38f, palette.text, true).apply {
            setPadding(0, dp(2), 0, 0)
        })
        content.addView(TvUi.text(this, getString(R.string.update_current_version, current) + if (force) getString(R.string.update_force_suffix) else "", 14f, palette.text3).apply {
            setPadding(0, dp(6), 0, dp(22))
        })

        if (notes.isNotEmpty()) {
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(18), dp(22), dp(18))
                background = solid(palette.surface, 20)
                addView(TvUi.text(context, getString(R.string.update_release_notes), 12f, palette.text3))
                val note = TvUi.text(context, notes, if (tv) 17f else 15f, palette.text).apply {
                    setLineSpacing(dp(7).toFloat(), 1.12f)
                    setPadding(0, dp(8), 0, 0)
                }
                val scroll = ScrollView(context).apply { addView(note) }
                addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (tv) 200 else 150)))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10); bottomMargin = dp(24)
            })
        }

        val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(palette.text)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(palette.surface2)
            visibility = View.GONE
        }
        content.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).apply { bottomMargin = dp(14) })
        progressBar = progress

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var go: android.widget.Button
        go = TvUi.button(this, getString(R.string.update_btn_now), true) {
            autoRetried = false   // 用户主动重试时，重新给一次自动补装的机会
            startUpdate(downloadUrl, go, progress)
        }
        go.textSize = if (tv) 21f else 18f
        goButton = go
        refreshPrimaryButtonLabel(go)
        buttons.addView(go, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (tv) 62 else 54)))

        val secondary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (!force) {
            secondary.addView(TvUi.button(this, getString(R.string.update_btn_later)) { finish() },
                LinearLayout.LayoutParams(0, dp(if (tv) 52 else 48), 1f))
        }
        secondary.addView(TvUi.button(this, getString(R.string.update_btn_manual)) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + Updater.OWNER_REPO + "/releases/latest")))
            } catch (e: Exception) {
                status.text = "这台设备没有可用浏览器，请用手机或电脑访问 https://github.com/" + Updater.OWNER_REPO + "/releases/latest"
                Diag.error("Update", "cannot open manual download page", e)
            }
        }, LinearLayout.LayoutParams(0, dp(if (tv) 52 else 48), 1f).apply {
            leftMargin = if (force) 0 else dp(12)
        })
        buttons.addView(secondary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        content.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        status = TvUi.text(
            this,
            getString(if (preReady) R.string.update_status_pre_ready else R.string.update_status_default),
            12f,
            palette.text3
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        content.addView(status)

        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(palette.bg) }
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(
            if (tv) dp(720) else android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER_HORIZONTAL })
        setContentView(scroll)
        if (url.isEmpty() && preDownloadedApkPath.isEmpty()) go.isEnabled = false
        go.requestFocus()
        if (intent.getBooleanExtra("auto", false) && (url.isNotEmpty() || preDownloadedApkPath.isNotEmpty())) {
            go.post { startUpdate(url, go, progress) }
        }
    }

    override fun onStart() { super.onStart(); UpdateInstallReceiver.attachForegroundHost(installHost) }
    override fun onStop() { UpdateInstallReceiver.detachForegroundHost(installHost); super.onStop() }
    override fun onPause() { if (installLaunching || installHandedOff) leftForegroundSinceHandoff = true; super.onPause() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val data = try { JSONObject(intent.getStringExtra("payload") ?: "{}") } catch (_: Exception) { JSONObject() }
        data.optString("latest", "").trim().takeIf { it.isNotEmpty() }?.let { targetVersion = it }
        data.optString("url", "").trim().takeIf { it.isNotEmpty() }?.let { downloadUrl = it }
        data.optString("sha256", "").trim().takeIf { it.isNotEmpty() }?.let { sha256 = it }
        intent.getStringExtra("apkPath").orEmpty().trim().takeIf { it.isNotEmpty() }?.let { preDownloadedApkPath = it }
        if (intent.getBooleanExtra("auto", false) && !installHandedOff) {
            goButton?.let { btn ->
                if (btn.isEnabled) {
                    autoRetried = false
                    btn.post { startUpdate(downloadUrl, btn, progressBar) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::status.isInitialized) return
        val error = Prefs.updateInstallError(this)
        if (error.isNotEmpty()) {
            showInstallError(error)
        } else if (!ApkInstaller.canInstall(this)) {
            goButton?.text = getString(R.string.update_btn_allow_install)
            status.text = getString(R.string.update_status_need_perm)
        } else if (installHandedOff) {
            if (ApkInstaller.lastInstallUsedSession) {
                // 会话路径下回到更新页：部分定制安装器（如小米 GITV Android 6 #227）失败退出时不发回调，
                // 给系统留出宽限后若活跃会话已消失且无错误回调，主动落盘错误并恢复重试按钮，避免一直卡死。
                armSessionReturnProbe()
            } else {
                // ACTION_VIEW 交接后回到前台：提前判定截止时间，统一交给 onHandoffTimeout 处理。
                val target = System.currentTimeMillis() + HANDOFF_RESUME_GRACE_MS
                if (probeDeadline <= 0L || target < probeDeadline) probeDeadline = target
            }
            status.text = getString(R.string.update_status_waiting_system)
        } else if (goButton?.text?.toString() == getString(R.string.update_btn_allow_install)) {
            goButton?.let { refreshPrimaryButtonLabel(it) }
            status.text = getString(R.string.update_status_default)
        }
    }

    override fun onDestroy() {
        UpdateInstallReceiver.detachForegroundHost(installHost)
        probeToken++   // 作废仍在排队的探测任务
        if (!installHandedOff) {
            Prefs.setUpdateInProgress(this, false)
            val snap = Updater.currentInstallSnapshot()
            if (snap.state == "installing" && !snap.waitingUser) {
                Updater.resetInstallState()
            }
        }
        super.onDestroy()
    }

    private fun showInstallError(message: String, wrapWithHint: Boolean = true, persistPrefs: Boolean = false) {
        probeToken++
        installHandedOff = false
        Prefs.setUpdateInProgress(this, false)
        if (persistPrefs) Prefs.setUpdateInstallError(this, message)
        Updater.updateInstallState("error", 100, message, targetVersion)
        status.text = if (wrapWithHint) getString(R.string.update_status_install_err, message) else message
        progressBar?.visibility = View.GONE
        goButton?.let { btn ->
            btn.isEnabled = true
            btn.text = getString(R.string.update_btn_retry_install)
            btn.requestFocus()
        }
    }

    @Synchronized
    private fun resolvePreDownloadedApk(): java.io.File? {
        val path = preDownloadedApkPath
        if (path.isEmpty()) return null
        val file = java.io.File(path)
        return if (file.exists() && file.isFile && isCachedApkMatching(file, sha256, deleteOnMismatch = false)) file else null
    }

    @Synchronized
    private fun hasValidCachedApk(): Boolean {
        if (resolvePreDownloadedApk() != null) return true
        val ready = ApkInstaller.apkFile(this)
        if (!ApkInstaller.alreadyDownloaded(this, 0)) return false
        return isCachedApkMatching(ready, sha256, deleteOnMismatch = true)
    }

    private fun refreshPrimaryButtonLabel(button: TextView) {
        Thread {
            val downloaded = try { hasValidCachedApk() } catch (_: Exception) { false }
            runOnUiThread {
                if (!isFinishing && button.isEnabled && (button.text == getString(R.string.update_btn_now) || button.text == getString(R.string.update_btn_allow_install) || button.text == getString(R.string.update_btn_installing))) {
                    button.text = getString(if (downloaded) R.string.update_btn_install_now else R.string.update_btn_now)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * 交接给系统安装器之后开始探测（#206）。
     *
     * 覆盖安装成功时系统会先替换本应用、停掉当前进程，所以「进程还活着 + versionCode 没变」
     * 就是这次安装没有生效的信号。走 `ACTION_VIEW` 时系统不会给任何结果回调，
     * 以前界面会一直停在「正在安装…」，家长只能猜要不要再点一次。
     */
    private fun onFallbackViewStarted(button: TextView, updateStatus: Boolean) {
        sessionFallbackTried = true
        autoRetried = true
        if (updateStatus) {
            Updater.updateInstallState("installing", 100, "系统安装确认页未弹出，正在改用系统安装器重试…", targetVersion)
            status.text = "系统安装确认页未弹出，正在改用系统安装器重试…"
        }
        armInstallProbe(button)
    }

    /** 会话提交后仍停留在更新页时的看门狗：超时自动切回 ACTION_VIEW 或恢复重试按钮。 */
    private fun armSessionForegroundProbe(button: TextView, file: java.io.File) {
        val token = ++probeToken
        UpdateInstallReceiver.scheduleSessionForegroundProbe(
            activity = this, ui = ui, file = file,
            isActive = { token == probeToken && installHandedOff },
            leftForeground = { leftForegroundSinceHandoff },
            pendingUserAction = { pendingUserActionReceived },
            fallbackTried = { sessionFallbackTried },
            onFallbackViewStarted = { onFallbackViewStarted(button, updateStatus = true) },
            onError = { msg, wrap, persist -> showInstallError(msg, wrapWithHint = wrap, persistPrefs = persist) }
        )
    }

    /** 会话路径返回更新页后的轻探测（#227）：仅在系统已无活跃会话且未收到回调时显式报错并恢复重试。 */
    private fun armSessionReturnProbe() {
        val token = ++probeToken
        UpdateInstallReceiver.scheduleSessionReturnProbe(
            activity = this, ui = ui,
            isActive = { token == probeToken && installHandedOff },
            onError = { msg, wrap, persist -> showInstallError(msg, wrapWithHint = wrap, persistPrefs = persist) }
        )
    }

    private fun armInstallProbe(button: TextView) {
        val token = ++probeToken
        val baseline = Updater.currentVersionCode(this)
        probeDeadline = System.currentTimeMillis() + HANDOFF_TIMEOUT_MS
        val check = object : Runnable {
            override fun run() {
                if (token != probeToken || isFinishing || isDestroyed) return
                if (Updater.currentVersionCode(this@UpdateActivity) > baseline) return
                if (System.currentTimeMillis() >= probeDeadline) { onHandoffTimeout(button); return }
                ui.postDelayed(this, HANDOFF_POLL_MS)
            }
        }
        ui.postDelayed(check, HANDOFF_FIRST_DELAY_MS)
    }

    private fun onHandoffTimeout(button: TextView) {
        if (isFinishing || isDestroyed) return
        installHandedOff = false
        Prefs.setUpdateInProgress(this, false)
        if (!autoRetried) {
            // 实测这台电视上经常是第一次被系统抢杀、第二次就好，自动补一次比让家长自己猜便宜
            autoRetried = true
            Diag.warn("Install", "handoff finished without a new version, retrying once")
            Updater.updateInstallState("installing", 100, "第一次交接未完成，正在自动重试", targetVersion)
            status.text = "系统没有完成安装，正在自动重试一次…"
            progressBar?.visibility = View.GONE
            button.isEnabled = true
            button.text = "正在重试安装…"
            startUpdate(downloadUrl, button, progressBar)
            return
        }
        Diag.warn("Install", "handoff retry also finished without a new version")
        // 两次都没成：包已经落在公共「下载」目录，给出能立刻执行的手动路径，别让人对着「正在安装…」干等。
        val hint = if (ApkInstaller.lastPublicUri != null)
            "安装包已保存到「下载」，可以用文件管理找到它手动安装。"
        else "可以点「重试安装」再试一次。"
        showInstallError("安装没有完成。$hint", wrapWithHint = false)
    }

    private fun onInstallSubmitted(button: TextView, file: java.io.File) {
        if (isFinishing || isDestroyed) return
        val earlyErr = Prefs.updateInstallError(this)
        if (earlyErr.isNotEmpty()) { showInstallError(earlyErr); return }
        button.text = getString(R.string.update_btn_installing)
        if (ApkInstaller.lastInstallUsedSession) {
            if (!leftForegroundSinceHandoff) armSessionForegroundProbe(button, file)
        } else {
            armInstallProbe(button)
        }
    }

    private fun startUpdate(url: String, button: TextView, progress: android.widget.ProgressBar? = null) {
        if (!button.isEnabled) return
        val preDownloaded = resolvePreDownloadedApk()
        if (url.isEmpty() && preDownloaded == null) { button.text = "没有下载地址"; return }

        if (!ApkInstaller.canInstall(this)) {
            // Android 8+ 是按应用授权的：没开之前调起安装器只会失败，先去设置里打开
            Updater.updateInstallState("error", 100, "系统尚未允许「题了个题」安装未知应用，请在设备上授权后重试", targetVersion)
            status.text = "先允许「题了个题」安装应用，允许后返回这里再点一次"
            try {
                GateService.openingSystemPage(parentAuthorized = true)
                startActivity(ApkInstaller.permissionIntent(this))
            } catch (e: Exception) {
                status.text = "这台电视找不到「安装未知应用」设置页，请到 设置 → 应用 里允许「题了个题」安装应用"
                Diag.warn("Install", "cannot open unknown-sources settings: ${e.javaClass.simpleName}")
            }
            return
        }

        probeToken++
        installHandedOff = false
        leftForegroundSinceHandoff = false
        pendingUserActionReceived = false
        sessionFallbackTried = false
        Prefs.setUpdateInstallError(this, "")
        Prefs.setUpdateInProgress(this, true)
        button.isEnabled = false
        button.text = "准备安装…"
        Thread {
            try {
                val cached = resolvePreDownloadedApk() ?: if (hasValidCachedApk()) ApkInstaller.apkFile(this) else null
                val file = cached ?: run {
                    runOnUiThread {
                        button.text = "下载中 0%"
                        progress?.visibility = View.VISIBLE
                    }
                    Updater.updateInstallState("downloading", 0, "正在下载 v$targetVersion…", targetVersion)
                    ApkInstaller.download(this, url, sha256, { source -> runOnUiThread { status.text = "下载线路：$source" } }) { percent ->
                        runOnUiThread {
                            button.text = if (percent < 0) "下载中…" else if (percent < 100) "下载中 $percent%" else "正在准备安装…"
                            if (percent >= 0) progress?.progress = percent.coerceIn(0, 100)
                        }
                    }
                }
                val installed = if (file != null) {
                    lastInstallFile = file
                    Updater.updateInstallState("installing", 100, "正在提交系统安装器…", targetVersion)
                    installLaunching = true
                    try { ApkInstaller.install(this, file) } finally { installLaunching = false }
                } else false
                if (installed) {
                    installHandedOff = true
                    runOnUiThread { onInstallSubmitted(button, file!!) }
                } else {
                    val err = ApkInstaller.lastError.ifEmpty { if (file == null) "下载失败，请检查网络" else "系统没有接受这次安装" }
                    Prefs.setUpdateInProgress(this, false)
                    if (file != null) Prefs.setUpdateInstallError(this, err)
                    Updater.updateInstallState("error", if (file == null) 0 else 100, err, targetVersion)
                    runOnUiThread {
                        button.isEnabled = true
                        button.text = if (file == null) "下载失败，重试" else "安装失败，重试"
                        status.text = (ApkInstaller.lastError.ifEmpty { if (file == null) "下载失败，请检查网络" else "系统没有接受这次安装" }) +
                            "。也可以点「手动下载」到 GitHub Release 页面安装。"
                        progress?.visibility = View.GONE
                        button.requestFocus()
                    }
                }
            } catch (e: Exception) {
                Prefs.setUpdateInProgress(this, false)
                Updater.updateInstallState("error", 0, "更新准备失败：${e.message ?: e.javaClass.simpleName}", targetVersion)
                Diag.error("Update", "update task failed", e)
                runOnUiThread {
                    button.isEnabled = true
                    button.text = "安装失败，重试"
                    status.text = "更新准备失败：${e.message ?: e.javaClass.simpleName}"
                    progress?.visibility = View.GONE
                    button.requestFocus()
                }
            }
        }.apply { isDaemon = true }.start()
    }

    
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!force) finish() }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun solid(color: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    companion object {
        /** 交接后第一次探测的延迟：给系统安装器留出真正开始装的时间 */
        private const val HANDOFF_FIRST_DELAY_MS = 6_000L
        /** 探测间隔 */
        private const val HANDOFF_POLL_MS = 2_000L
        /** 交接后多久还没装完就判定失败（覆盖安装正常在 5~15 秒内完成） */
        private const val HANDOFF_TIMEOUT_MS = 25_000L
        /** 从安装器界面返回时提前判定的宽限，避免用户只是切出去又切回来就被判失败 */
        private const val HANDOFF_RESUME_GRACE_MS = 4_000L

        fun isCachedApkMatching(file: java.io.File, expectedSha256: String, deleteOnMismatch: Boolean = true): Boolean =
            ApkInstaller.isCachedApkMatching(file, expectedSha256, deleteOnMismatch)
    }
}
