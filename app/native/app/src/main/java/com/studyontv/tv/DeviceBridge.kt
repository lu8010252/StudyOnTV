package com.studyontv.tv

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.util.Locale

class DeviceBridge(private val activity: Activity, private val connectionAllowed: Boolean = false, private val web: android.webkit.WebView? = null) {
    @JavascriptInterface
    fun answerInput(voice: Boolean) {
        activity.runOnUiThread { web?.let { InputSupport.open(activity, it, voice) } }
    }

    @JavascriptInterface
    fun answerText(draft: String, prompt: String) {
        activity.runOnUiThread { web?.let { InputSupport.openText(activity, it, draft, prompt) } }
    }

    @JavascriptInterface
    fun apiToken(): String = AdminAuth.deviceToken

    /** 连接页（家长已验证）里的按钮：权限设置 / 修改密码 */
    @JavascriptInterface
    fun openPermissions() {
        if (!connectionAllowed) return
        activity.runOnUiThread { activity.startActivity(Intent(activity, OnboardingActivity::class.java)) }
    }

    /** 网页在 HTTP 局域网环境下拿不到 Clipboard API，交给原生写剪贴板最稳 */
    @JavascriptInterface
    fun copyText(value: String): Boolean {
        if (!connectionAllowed) return false
        return try {
            val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return false
            manager.setPrimaryClip(android.content.ClipData.newPlainText("题了个题", value))
            true
        } catch (e: Exception) {
            Diag.warn("UI", "copyText failed: ${e.message}")
            false
        }
    }

    @JavascriptInterface
    fun changePassword() {
        if (!connectionAllowed) return
        activity.runOnUiThread { (activity as? ParentActivity)?.changePassword() }
    }

    @JavascriptInterface
    fun deviceInfo(): String = JSONObject().put("platform", if (isTv(activity)) "android-tv" else "android")
        .put("model", Build.MODEL).put("version", BuildConfig.VERSION_NAME).put("night", TvUi.systemNight(activity))
        .put("language", Prefs.language(activity)).put("locale", AppLocale.effectiveCode(activity)).toString()

    @JavascriptInterface
    fun lanInfo(): String = if (connectionAllowed) DeviceRuntime.connection(activity).toString() else ""

    @JavascriptInterface
    fun openParent() {
        activity.runOnUiThread {
            activity.startActivity(Intent(activity, ParentActivity::class.java))
        }
    }

    /**
     * 锁定 / 答题页的家长解锁入口（#201）：家长直接用遥控器输入密码，临时解锁 30 分钟。
     * 默认关闭（allowQuizUnlock），避免把密码入口摆在孩子面前；密码只在本机校验，不上报。
     */
    @JavascriptInterface
    fun askParentPassword() {
        activity.runOnUiThread {
            if (!quizUnlockAllowed()) return@runOnUiThread
            web?.let { InputSupport.openPassword(activity, it, activity.getString(R.string.bridge_prompt_quiz_unlock, QUIZ_UNLOCK_MINUTES)) }
        }
    }

    /** 校验家长密码并临时解锁；返回 {ok, status} 或 {ok:false, error:disabled|wrong|failed} */
    @JavascriptInterface
    fun quizUnlock(value: String): String {
        if (!quizUnlockAllowed()) return JSONObject().put("ok", false).put("error", "disabled").toString()
        if (!AdminAuth.verify(activity, value)) return JSONObject().put("ok", false).put("error", "wrong").toString()
        return try {
            AdminAuth.markVerified()
            val status = DeviceRuntime.learning.remote("unlock", QUIZ_UNLOCK_MINUTES, "quiz")
            Diag.info("Auth", "家长在锁定页临时解锁 $QUIZ_UNLOCK_MINUTES 分钟")
            GateService.hideGates()
            GateService.refreshNow()
            JSONObject().put("ok", true).put("status", status).toString()
        } catch (e: Exception) {
            Diag.warn("Auth", "quiz unlock failed: ${e.message}")
            JSONObject().put("ok", false).put("error", "failed").toString()
        }
    }

    private fun quizUnlockAllowed(): Boolean = try {
        DeviceRuntime.store.config().optBoolean("allowQuizUnlock", false)
    } catch (_: Throwable) { false }

    /**
     * 系统设置 / 应用管理拦截页的家长验证入口：只临时放行系统设置 2 分钟（不增加娱乐观看时长），
     * 方便家长连接 WiFi / 蓝牙或正常管理设备，切回本应用或满 2 分钟后立即恢复拦截。
     */
    @JavascriptInterface
    fun askSettingsPassword() {
        activity.runOnUiThread {
            web?.let { InputSupport.openPassword(activity, it, activity.getString(R.string.bridge_prompt_settings_unlock)) }
        }
    }

    @JavascriptInterface
    fun settingsUnlock(value: String): String {
        if (!AdminAuth.verify(activity, value)) return JSONObject().put("ok", false).put("error", "wrong").toString()
        SystemSettingsGuard.grant()
        Diag.info("Auth", "家长在设置拦截页验证密码，临时放行系统设置 2 分钟")
        GateService.hideGates()
        activity.runOnUiThread {
            leaveLearningPage()
        }
        GateService.refreshNow()
        return JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun navigationBlocked(): Boolean {
        LearningNavigation.notifyBlocked(activity)
        return true
    }

    /**
     * 离开学习页并回到上一个任务：
     * 创维部分 Android 10 固件（如 7T875_A23S）在 system_server 执行 moveActivityTaskToBack
     * 回退桌面时会远端抛出 NullPointerException（ActivityInfo 为空），捕获后降级 finish 避免闪退。
     */
    private fun leaveLearningPage() {
        if (activity is GateActivity) {
            activity.finish()
            return
        }
        try {
            activity.moveTaskToBack(true)
        } catch (e: RuntimeException) {
            Diag.warn("UI", "moveTaskToBack failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
            try { activity.finish() } catch (_: Exception) { }
        }
    }

    @JavascriptInterface
    fun goHome() {
        activity.runOnUiThread {
            GateService.hideGates()
            try {
                val home = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(home)
            } catch (e: Exception) {
                Diag.warn("UI", "goHome failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
            }
            if (activity is GateActivity) activity.finish()
        }
    }

    @JavascriptInterface
    fun exitToLauncher() {
        val status = DeviceRuntime.learning.status()
        if (!status.optBoolean("canExit")) return
        activity.runOnUiThread {
            GateService.hideGates()
            // 答题结束回到「上一个任务」，绝不能主动跳桌面，否则正在播放的视频会被顶掉（#54 / #63）。
            // GateActivity 是独立任务（singleInstance + 独立 taskAffinity），finish 之后系统会自动
            // 把下面的任务（云视听 / 腾讯视频）带回前台；主界面则直接把整个任务压到后台。
            leaveLearningPage()
        }
    }

    /**
     * 答题解锁后回到解题前的画面。
     *
     * 先收起管控页并把自己的任务退到后台，正常情况下之前那个应用就会回到前台；
     * 如果几百毫秒后前台仍是我们自己或桌面（部分机型会把答题页当成独立任务，
     * finish 之后露出的是桌面），再显式把记下的应用拉起来。
     */
    @JavascriptInterface
    fun resumePrevious() {
        val status = DeviceRuntime.learning.status()
        if (!status.optBoolean("canExit")) return
        // 不检查 connectionAllowed：和学习页 / GateActivity 共用同一个桥，
        // 管控页里 connectionAllowed 是 false，检查了会导致解锁后无法还原画面。
        // 这个调用只会收起管控页并恢复自己记下的受控应用，不暴露任何设备信息。
        activity.runOnUiThread {
            GateService.hideGates()
            val target = GateService.rememberedActive()
            leaveLearningPage()
            if (target == null || target == activity.packageName || Foreground.isLauncher(target)) return@runOnUiThread
            val appContext = activity.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val now = try { Foreground.current(appContext) } catch (_: Exception) { null }
                if (now == null || now == appContext.packageName || Foreground.isLauncher(now)) launchPackage(appContext, target)
            }, 700)
        }
    }

    private fun launchPackage(pkg: String): Boolean = launchPackage(activity, pkg)

    @JavascriptInterface
    fun backToQuiz() {
        activity.runOnUiThread {
            activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            if (activity is ParentActivity) activity.finish()
        }
    }

    @JavascriptInterface
    fun updateInfo(): String {
        val info = Updater.newerThanCurrent(activity, Updater.cachedInfo(activity)) ?: return ""
        val autoDownload = Updater.resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(activity), LocalOnlyGuard.enabled)
        val ready = Updater.isApkReady(activity, info)
        val devicePrompt = Prefs.deviceUpdatePrompt(activity) && activity !is GateActivity
        if (!Updater.shouldPromptOnDevice(autoDownload, ready, info.force, devicePrompt)) return ""
        return Updater.toJson(info)
            .put("current", Updater.currentVersion(activity))
            .put("apkReady", ready)
            .toString()
    }

    @JavascriptInterface
    fun installUpdate(url: String, latest: String, notes: String) {
        val cached = Updater.newerThanCurrent(activity, Updater.cachedInfo(activity))
        val matched = cached != null && (cached.url == url || cached.latest == latest)
        val payload = if (matched) Updater.toJson(cached!!) else JSONObject()
            .put("latest", latest).put("notes", notes).put("url", url)
        payload.put("current", BuildConfig.VERSION_NAME)
        val ready = matched && Updater.isApkReady(activity, cached)
        activity.runOnUiThread {
            val intent = Intent(activity, UpdateActivity::class.java).putExtra("payload", payload.toString())
            if (ready) {
                intent.putExtra("apkPath", ApkInstaller.apkFile(activity).absolutePath)
                intent.putExtra("auto", true)
            }
            activity.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun readAloud(text: String) = SpeechReader.read(activity, text, "", ::speechNotice)

    @JavascriptInterface
    fun readInLanguage(text: String, language: String) = SpeechReader.read(activity, text, language, ::speechNotice)

    /** 听力题：按题指定语速朗读（listenRate），rate 传 -1 表示跟随朗读设置里的全局语速 */
    @JavascriptInterface
    fun readWithRate(text: String, language: String, rate: Double) = SpeechReader.read(activity, text, language, ::speechNotice, rate)

    @JavascriptInterface
    fun stopReading() = SpeechReader.stop()

    @JavascriptInterface
    fun playAudio(url: String) = SpeechReader.playAudio(activity, url, ::speechNotice)

    /** 最近一次朗读 / 音频播放的结果；失败时 reason/message/degraded 有值（#87 不再静默） */
    @JavascriptInterface
    fun speechStatus(): String = SpeechReader.status().toString()

    /** 失败信息推给网页：页面里装了 window.SOTV_SPEECH_NOTICE 就能显示提示（与 SOTV_INPUT/SOTV_UPDATE 同一约定） */
    private fun speechNotice(payload: JSONObject) {
        val view = web ?: return
        view.post { try { view.evaluateJavascript("window.SOTV_SPEECH_NOTICE&&SOTV_SPEECH_NOTICE($payload)", null) } catch (_: Throwable) { } }
    }

    @JavascriptInterface
    fun watchLesson() { activity.runOnUiThread { VideoLessons.open(activity) } }

    @JavascriptInterface
    fun answerVoice(draft: String, prompt: String, language: String) {
        activity.runOnUiThread { web?.let { InputSupport.openVoice(activity, it, draft, prompt, SpeechReader.recognitionLanguage(language)) } }
    }

    @JavascriptInterface
    fun toggleInlineVoice(language: String) {
        activity.runOnUiThread { web?.let { InlineVoiceInput.toggle(activity, it, language) } }
    }

    @JavascriptInterface
    fun stopInlineVoice() { InlineVoiceInput.cancel() }

    /** 通用热更 JS 桥接转发口：网页端新增与热更内核的原生联动无需改主包。 */
    @JavascriptInterface
    fun runtimeCall(action: String, payloadJson: String): String =
        RuntimeManager.withFallback { it.handleBridge(action, payloadJson) }.orEmpty()

    /** 本机家长管理页的文件导出与系统分享入口，严格限定仅在家长已验证页面开放。 */
    @JavascriptInterface
    fun exportCall(action: String, payloadJson: String): String {
        if (!connectionAllowed) return """{"ok":false,"handled":false,"error":"forbidden"}"""
        return DeviceFileExporter.handleAction(activity, action, payloadJson)
    }

    companion object {
        /** 锁定页家长验证后临时解锁的分钟数 */
        const val QUIZ_UNLOCK_MINUTES = 30

        /**
         * 打开系统设置（#130）。很多电视 / 投影 / 平板把原生设置菜单精简掉了，
         * 家长找不到「应用管理 → 权限」这类入口，应用里需要一个能把完整设置调起来的按钮。
         * 逐级回退：系统设置 → 本应用详情页；都打不开时返回 false，由调用方提示。
         */
        fun openSystemSettings(context: Context, target: String = ""): Boolean {
            try { GateService.openingSystemPage(parentAuthorized = true) } catch (_: Exception) { }
            val pkgUri = android.net.Uri.parse("package:${context.packageName}")
            val options = if (target == "battery") {
                buildList {
                    // #233：MIUI 等系统在电池优化列表中隐藏第三方应用，优先直接弹出白名单授权窗或打开本应用详情页（内含「省电策略」）
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && !KeepAlive.ignoringBattery(context)) {
                        add(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri))
                    }
                    add(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        add(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                    add(Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            } else {
                listOf(
                    Intent(android.provider.Settings.ACTION_SETTINGS),
                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                )
            }
            for (intent in options) try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Diag.info("UI", "opened system settings ${intent.action}")
                return true
            } catch (_: Exception) { }
            Diag.warn("UI", "no system settings activity on this device")
            return false
        }
        /** 把记下的受控应用拉回前台；失败只记日志，不影响管控 */
        fun launchPackage(context: android.content.Context, pkg: String): Boolean = try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (intent == null) false else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(intent)
                Diag.info("UI", "resumed previous app $pkg")
                true
            }
        } catch (e: Exception) {
            Diag.warn("UI", "resume $pkg failed: ${e.message}")
            false
        }

        fun isTv(context: Context): Boolean = BuildConfig.FLAVOR == "tv"
    }
}
