package com.studyontv.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebView

open class MainActivity : Activity() {
    protected var web: WebView? = null
    private var webReleased = false
    private var page = "quiz"
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val remote = RemoteKeys { startActivity(Intent(this, ParentActivity::class.java)) }

    private fun handleWatchdogRevive(intent: Intent?): Boolean {
        if (this is GateActivity) return false
        if (intent?.getBooleanExtra(EXTRA_WATCHDOG_REVIVE, false) != true) return false
        // 看门狗拉活只负责恢复守护服务，绝不把全屏答题页硬拽到已解锁的视频前面（#207）；
        // 若确实到了锁屏/答题时间，GateService.refreshNow() 会自行弹锁屏。
        DeviceRuntime.ensure(this)
        GateService.ensureRunning(this, "watchdog")
        GateService.refreshNow()
        moveTaskToBack(true)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        return true
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 答题页与全屏学习页固定用媒体流响应音量键，避免朗读切备用流时系统转调无障碍/闹钟音量（#209）
        volumeControlStream = AudioManager.STREAM_MUSIC
        // 进程被杀 / 升级后先恢复上次遗留的媒体流静音，避免电视一直无声（issue #116）。
        // 放在配置检查之前：即使还没完成设置，也不该让整机保持静音。
        MediaPause.recover(this)
        if (!AdminAuth.configured(this)) {
            startActivity(Intent(this, ParentActivity::class.java)); finish(); return
        }
        if (!Prefs.onboarded(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return
        }
        if (handleWatchdogRevive(intent)) return
        DeviceRuntime.ensure(this)
        syncHideOverlayWindows()
        checkCrashReport()   // 检测上次崩溃标记，有则弹窗
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 透明主题的拦截页在安卓 8.0 上不允许设置方向（会直接崩溃），电视本来就是横屏，跳过
        if (DeviceBridge.isTv(this) && this !is GateActivity) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val reason = intent.getStringExtra("reason")
        page = if (this is GateActivity && reason != null) gateLearningPage(reason) else "quiz"
        createWeb()
        GateService.ensureRunning(this, "app")
        // #166：2GB 电视进程重建时若首次拉起前台服务被系统延迟/拒绝，3 秒后补试一次
        mainHandler.postDelayed({ if (!isFinishing && !isDestroyed && Prefs.onboarded(this)) GateService.ensureRunning(this, "app-retry") }, 3000)
    }

    /**
     * 检测上次崩溃标记，弹窗征求用户同意后自动上传。
     * 已同意且配置了 endpoint 的用户不再弹窗——DeviceRuntime.ensure() 里已自动触发上传。
     */
    private var crashDialog: AlertDialog? = null

    private fun checkCrashReport() {
        if (!BuglyInit.configured) { CrashDetector.clear(this); return }   // 没配置自己的 Bugly，不弹窗、不上传
        if (!CrashDetector.hasPending(this)) return

        // EU 仅本地隐私版：不弹外部上传征求框，直接清理遗留崩溃标记
        if (LocalOnlyGuard.enabled) {
            CrashDetector.readAndClear(this)
            return
        }

        // 全屏锁屏学习页面向孩子，不弹家长级隐私授权对话框
        if (this is GateActivity) return

        // 已同意：DeviceRuntime.ensure() 已自动触发上传，无需再操作
        if (Prefs.crashUploadConsent(this)) return

        // 已明确拒绝过：清理遗留崩溃标记，不再重复打扰
        if (Prefs.crashUploadConsentAsked(this)) {
            CrashDetector.readAndClear(this)
            return
        }

        // 未同意：弹窗征求同意
        val summary = CrashDetector.readAndClear(this)
        crashDialog?.dismiss()
        crashDialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.crash_dialog_title))
            .setMessage(getString(R.string.crash_dialog_message))
            .setPositiveButton(getString(R.string.crash_dialog_agree)) { _, _ ->
                Prefs.setCrashUploadConsent(this, true)
                Prefs.setCrashUploadConsentAsked(this, true)
                val endpoint = Prefs.crashEndpoint(this)
                val token = Prefs.crashToken(this)
                // 写回标记：endpoint 已配置时由上传线程读取，未配置时留到下次启动补传
                CrashDetector.writePending(this, summary)
                if (endpoint.isNotBlank()) {
                    Diag.uploadPendingCrash(this, endpoint, token)
                    android.widget.Toast.makeText(this, getString(R.string.crash_toast_uploading), android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this, getString(R.string.crash_toast_recorded), android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(getString(R.string.common_no_thanks)) { _, _ ->
                Prefs.setCrashUploadConsentAsked(this, true)
            }
            .setCancelable(false)
            .show()
    }

    private val onApkReady: (Updater.Info) -> Unit = { info ->
        if (this !is GateActivity) {
            val newer = Updater.newerThanCurrent(this, info)
            if (newer != null) pushUpdatePrompt(newer)
        }
    }

    private fun pushUpdatePrompt(newer: Updater.Info) {
        val autoDownload = Updater.resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(this), LocalOnlyGuard.enabled)
        val ready = Updater.isApkReady(this, newer)
        if (!Updater.shouldPromptOnDevice(autoDownload, ready, newer.force)) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val raw = DeviceBridge(this).updateInfo()
            if (raw.isEmpty()) return@runOnUiThread
            if (newer.force) {
                val intent = Intent(this, UpdateActivity::class.java).putExtra("payload", raw)
                if (ready) intent.putExtra("apkPath", ApkInstaller.apkFile(this).absolutePath)
                startActivity(intent)
            } else {
                val view = if (!webReleased) web else null
                view?.evaluateJavascript("window.SOTV_UPDATE&&SOTV_UPDATE($raw)", null)
            }
        }
    }

    private fun checkUpdate() {
        if (this is GateActivity) return
        Updater.check(this) { info ->
            val newer = Updater.newerThanCurrent(this, info) ?: return@check
            pushUpdatePrompt(newer)
        }
    }

    private fun createWeb() {
        val created = WebShell(this).createOrNull(Prefs.localBase(this) + "#/$page")
        if (created == null) {
            web = null
            webReleased = true
            setContentView(WebShell.buildUnavailableView(
                context = this,
                title = getString(R.string.webview_missing_title),
                onRetry = { createWeb() },
                onExit = { finish() }
            ))
            return
        }
        web = created
        created.addJavascriptInterface(DeviceBridge(this, false, created), "SOTVNative")
        setContentView(created)
        created.requestFocus()
        webReleased = false
    }

    override fun onStop() {
        super.onStop()
        MediaPause.release(this)
        SpeechReader.stop()
        // 正在等原生输入页（填空题）回传答案时不能销毁 WebView：
        // TvTextInputActivity / InputSupport 会把结果写回当前 WebView，destroy() 后 JS 上下文消失，
        // 重投全部落在死实例上，表现为「点确定回到题目还是空的」（#64 / #77 / #80 / #84）。
        val awaitingInput = InputSupport.active || AnswerInput.active
        val current = web
        if (DeviceBridge.isTv(this) && current != null && !webReleased && !awaitingInput) {
            (current.parent as? android.view.ViewGroup)?.removeView(current)
            current.destroy()
            web = null
            webReleased = true
        }
        // (二改) 电视上手动打开程序再去看视频时，已停止的界面窗口还占着约 64MB 图形内存（WebView 销毁了也不还），
        // 极米只有 1.7G，打开 bilibili 时先被内存清理杀掉的就是它。直接把主界面关掉，后台只剩 15MB 左右的服务。
        // 拦截页（GateActivity）不关：它要保持在视频软件上面；等原生输入页回传答案时也不关。
        if (DeviceBridge.isTv(this) && this !is GateActivity && !awaitingInput && !isChangingConfigurations) finish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleWatchdogRevive(intent)) return
        val reason = intent?.getStringExtra("reason")
        page = if (this is GateActivity && reason != null) gateLearningPage(reason) else "quiz"
        val current = if (!webReleased) web else null
        if (current != null) {
            current.loadUrl(Prefs.localBase(this) + "#/$page")
            current.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
        }
    }

    override fun onPause() {
        super.onPause()
        InlineVoiceInput.cancel()
        Updater.removeApkReadyListener(onApkReady)
        if (!webReleased) {
            web?.evaluateJavascript("window.SOTV_PAUSE&&SOTV_PAUSE()", null)
            web?.onPause()
        }
    }

    /** Android 12+ 在受控答题期间自动隐藏抖音等第三方 TYPE_APPLICATION_OVERLAY 小窗（不影响无障碍覆盖层） */
    private fun syncHideOverlayWindows() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return
        val shouldHide = try {
            val cfg = DeviceRuntime.store.config()
            cfg.optBoolean("supervisionEnabled", true) && !DeviceRuntime.learning.status().optBoolean("free")
        } catch (_: Exception) {
            this is GateActivity
        }
        try { window.setHideOverlayWindows(shouldHide) } catch (_: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        syncHideOverlayWindows()
        if (!webReleased) web?.onResume()
        // 前台重试一次遗留静音恢复（非前台时系统可能拦截音量写入）。
        MediaPause.recover(this)
        if (Prefs.onboarded(this)) GateService.ensureRunning(this, "app")
        if (this is GateActivity && !DeviceRuntime.learning.status().optBoolean("free")) MediaPause.pause(this)
        if (webReleased) createWeb()
        if (this !is GateActivity) Updater.addApkReadyListener(onApkReady)
        checkUpdate()
        if (!webReleased) web?.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
    }

    fun showNavigationBlocked(): Boolean {
        val current = if (!webReleased) web else null
        return if (current != null) LearningNavigation.showBlockedNotice(current) else false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // #143：创维 A5D Pro / 酷开开启「强制使用全屏学习页」后，遥控器关机键被全屏页吞掉。
        // 电源 / 休眠键任何页面都不处理，原样交还系统；全屏学习页自己先退出，给固件让出正常关机路径。
        if (isPowerKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && this is GateActivity) {
                Diag.info("Gate", "遥控器电源键：退出全屏学习页，交给系统处理")
                GateService.onPowerKeyExit()
                finish()
            }
            return super.dispatchKeyEvent(event)
        }
        if (DebugCaptureOverlay.handleRemoteKey(this, event)) return true
        // 手机 / 平板把方向键和回车交给网页输入框，仅拦截返回键给 window.TV.back()
        if (!DeviceBridge.isTv(this) && event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        val view = if (!webReleased) web else null
        return remote.handle(view, event) || super.dispatchKeyEvent(event)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (InlineVoiceInput.onPermissionResult(this, requestCode, grantResults)) return
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onDestroy() {
        InlineVoiceInput.cancel()
        crashDialog?.dismiss()
        crashDialog = null
        val current = web
        if (current != null && !webReleased) {
            (current.parent as? android.view.ViewGroup)?.removeView(current)
            current.destroy()
            web = null
            webReleased = true
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_WATCHDOG_REVIVE = "watchdog_revive"

        /** 电源 / 休眠 / 待机键：任何页面都不能拦截，否则电视关不了机（#143） */
        fun isPowerKey(code: Int): Boolean = code == KeyEvent.KEYCODE_POWER || code == KeyEvent.KEYCODE_SLEEP ||
            code == KeyEvent.KEYCODE_SOFT_SLEEP
    }
}
