package com.studyontv.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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
    @Volatile private var installHandedOff = false
    /** 交接后探测的代次号，onDestroy / 新一轮安装时自增，用来作废旧的探测线程 */
    private var probeToken = 0
    private var probeDeadline = 0L
    private var autoRetried = false
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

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
        content.addView(TvUi.text(this, getString(if (tv) R.string.app_name_tv else R.string.app_name), 14f, palette.text3))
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
            startUpdate(url, go, progress)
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

    override fun onResume() {
        super.onResume()
        if (!::status.isInitialized) return
        val error = Prefs.updateInstallError(this)
        if (error.isNotEmpty()) {
            installHandedOff = false
            Prefs.setUpdateInProgress(this, false)
            Updater.updateInstallState("error", 100, error, targetVersion)
            status.text = getString(R.string.update_status_install_err, error)
            goButton?.isEnabled = true
            goButton?.text = getString(R.string.update_btn_retry_install)
        } else if (!ApkInstaller.canInstall(this)) {
            goButton?.text = getString(R.string.update_btn_allow_install)
            status.text = getString(R.string.update_status_need_perm)
        } else if (installHandedOff) {
            // 交接后回到前台：安装成功时系统会先替换并停掉本进程，能执行到这里基本等于
            // 「用户取消了确认页」或「系统丢了这次安装」。这里不再立刻把按钮点回来
            // （会和探测线程的自动重试打架），只把判定截止时间提前几秒，
            // 统一交给 onHandoffTimeout 决定是重试还是提示手动安装。
            val target = System.currentTimeMillis() + HANDOFF_RESUME_GRACE_MS
            if (probeDeadline <= 0L || target < probeDeadline) probeDeadline = target
            status.text = getString(R.string.update_status_waiting_system)
        } else if (goButton?.text?.toString() == getString(R.string.update_btn_allow_install)) {
            goButton?.let { refreshPrimaryButtonLabel(it) }
            status.text = getString(R.string.update_status_default)
        }
    }

    override fun onDestroy() {
        probeToken++   // 作废仍在排队的探测任务
        if (!installHandedOff) {
            Prefs.setUpdateInProgress(this, false)
            if (Updater.currentInstallSnapshot().state == "installing") {
                Updater.resetInstallState()
            }
        }
        super.onDestroy()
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

    private fun label(text: String, size: Float, color: Int, bottomMarginDp: Int,
                      gravity: Int = Gravity.CENTER_HORIZONTAL): TextView {
        val v = TextView(this)
        v.text = text
        v.setTextColor(color)
        v.textSize = size
        v.gravity = gravity
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(bottomMarginDp)
        v.layoutParams = lp
        return v
    }

    
    /**
     * 交接给系统安装器之后开始探测（#206）。
     *
     * 覆盖安装成功时系统会先替换本应用、停掉当前进程，所以「进程还活着 + versionCode 没变」
     * 就是这次安装没有生效的信号。走 `ACTION_VIEW` 时系统不会给任何结果回调，
     * 以前界面会一直停在「正在安装…」，家长只能猜要不要再点一次。
     */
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
        // 两次都没成：可能是用户连着取消了确认页，也可能是这个 ROM 不认 media URI。
        // 包已经落在公共「下载」目录，给出能立刻执行的手动路径，别让人对着「正在安装…」干等。
        val hint = if (ApkInstaller.lastPublicUri != null)
            "安装包已保存到「下载」，可以用文件管理找到它手动安装。"
        else
            "可以点「重试安装」再试一次。"
        Updater.updateInstallState("error", 100, "安装未完成：系统没有返回安装结果", targetVersion)
        status.text = "安装没有完成。$hint"
        button.isEnabled = true
        button.text = "重试安装"
        button.requestFocus()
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

        installHandedOff = false
        Prefs.setUpdateInProgress(this, true)
        button.isEnabled = false
        button.text = "准备安装…"
        Thread {
            try {
                val ready = resolvePreDownloadedApk() ?: if (hasValidCachedApk()) ApkInstaller.apkFile(this) else null
                if (ready != null) {
                    val installed = ApkInstaller.install(this, ready)
                    if (installed) {
                        installHandedOff = true
                    } else {
                        Prefs.setUpdateInProgress(this, false)
                        Updater.updateInstallState("error", 100, ApkInstaller.lastError.ifEmpty { "系统没有接受这次安装" }, targetVersion)
                    }
                    runOnUiThread {
                        if (installed) {
                            button.text = "正在安装…"
                            // 会话安装有系统结果回调；再开 versionCode 轮询会在慢安装时误判失败并重复提交
                            if (!ApkInstaller.lastInstallUsedSession) armInstallProbe(button)
                        } else {
                            button.isEnabled = true
                            button.text = "安装失败，重试"
                            status.text = ApkInstaller.lastError.ifEmpty { "系统没有接受这次安装" }
                            button.requestFocus()
                        }
                    }
                    return@Thread
                }

                runOnUiThread {
                    button.text = "下载中 0%"
                    progress?.visibility = View.VISIBLE
                }
                val file = ApkInstaller.download(this, url, sha256, { source -> runOnUiThread { status.text = "下载线路：$source" } }) { percent ->
                    runOnUiThread {
                        button.text = if (percent < 0) "下载中…" else if (percent < 100) "下载中 $percent%" else "正在准备安装…"
                        if (percent >= 0) progress?.progress = percent.coerceIn(0, 100)
                    }
                }
                val installed = if (file != null) ApkInstaller.install(this, file) else false
                if (installed) {
                    installHandedOff = true
                } else {
                    Prefs.setUpdateInProgress(this, false)
                }
                runOnUiThread {
                    if (installed) {
                        button.text = "正在安装…"
                        // 会话安装有系统结果回调，不再用 versionCode 轮询兜底
                        if (!ApkInstaller.lastInstallUsedSession) armInstallProbe(button)
                    } else {
                        button.isEnabled = true
                        button.text = if (file == null) "下载失败，重试" else "安装失败，重试"
                        status.text = (ApkInstaller.lastError.ifEmpty { if (file == null) "下载失败，请检查网络" else "系统没有接受这次安装" }) +
                            "。也可以点「手动下载」到 GitHub Release 页面安装。"
                        progress?.visibility = View.GONE
                    }
                    button.requestFocus()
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

    private fun gradient(from: Int, to: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(from, to)
        ).apply { cornerRadius = dp(radiusDp).toFloat() }

    companion object {
        /** 交接后第一次探测的延迟：给系统安装器留出真正开始装的时间 */
        private const val HANDOFF_FIRST_DELAY_MS = 6_000L
        /** 探测间隔 */
        private const val HANDOFF_POLL_MS = 2_000L
        /** 交接后多久还没装完就判定失败（覆盖安装正常在 5~15 秒内完成） */
        private const val HANDOFF_TIMEOUT_MS = 25_000L
        /** 从安装器界面返回时提前判定的宽限，避免用户只是切出去又切回来就被判失败 */
        private const val HANDOFF_RESUME_GRACE_MS = 4_000L

        /**
         * 校验缓存 APK 文件是否与目标版本 SHA-256 摘要一致。
         * - expectedSha256 为空时不强制比对；
         * - 非空时计算文件 SHA-256 忽略大小写比对，不匹配或不可读时清理过期缓存并返回 false。
         */
        fun isCachedApkMatching(file: java.io.File, expectedSha256: String, deleteOnMismatch: Boolean = true): Boolean {
            if (!file.exists() || !file.isFile) return false
            val expected = expectedSha256.trim()
            if (expected.isEmpty()) return true
            val actual = try {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                ""
            }
            val matched = actual.isNotEmpty() && actual.equals(expected, ignoreCase = true)
            if (!matched && deleteOnMismatch) {
                try { file.delete() } catch (_: Exception) { }
            }
            return matched
        }
    }
}
