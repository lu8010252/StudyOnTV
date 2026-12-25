package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.util.concurrent.atomic.AtomicReference

/**
 * 接收系统 PackageInstaller 的安装结果。
 *
 * 安装成功时本应用会被系统替换，进程随即结束，所以成功分支只需要清掉「安装中 / 上次失败原因」；
 * 失败分支把系统的原始原因记进 [Prefs] 和诊断日志，并主动通知前台更新页，
 * 避免系统未弹出确认页时更新页永久停在「正在安装…」。
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        // 安装回调可能单独冷启动进程，仍须落盘结果并清理会话，不能依赖主界面先初始化。
        UpdateDownload.attach(context)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val trackedSessionId = Prefs.installSessionId(context)
        if (shouldIgnoreSessionCallback(status, sessionId, trackedSessionId, InstallStateStore.lastAbandonedSessionId)) {
            Diag.info("Install", "ignored stale session callback id=$sessionId tracked=$trackedSessionId status=$status")
            return
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val host = foregroundHostRef.get()
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // 优先借前台 UpdateActivity 拉起确认页，绕过 Android 10+ 广播接收器后台启动界面限制。
            val confirm = if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            GateService.allowInstallPage()
            val targetVer = Updater.cachedInfo(context)?.latest.orEmpty()
            val dispatched = dispatchConfirmAction(
                confirm = confirm,
                host = host,
                startBackgroundConfirm = { target ->
                    try {
                        context.startActivity(Intent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    } catch (e: Exception) {
                        Diag.warn("Install", "cannot start confirm page: ${e.javaClass.simpleName}")
                        false
                    }
                },
                startBackgroundFallback = {
                    InstallStateStore.abandonTrackedSession(context)
                    ApkInstaller.fallbackToView(context)
                }
            )
            if (dispatched != ConfirmDispatchResult.FAILED) {
                Updater.onInstallPendingUserAction(version = targetVer)
                val targetComp = confirm?.component?.flattenToShortString() ?: confirm?.action.orEmpty()
                Diag.info("Install", "user confirm dispatched via=$dispatched target=$targetComp")
            } else {
                val err = ApkInstaller.lastError.ifEmpty { "无法打开安装确认页" }
                Prefs.setUpdateInstallError(context, err)
                Prefs.setUpdateInProgress(context, false)
                Updater.onInstallResult(success = false, message = err)
                host?.onSessionInstallError(err)
            }
            return
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Diag.info("Install", "install succeeded")
            Prefs.setUpdateInstallError(context, "")
            Prefs.setUpdateInProgress(context, false)
            Updater.onInstallResult(success = true, message = "安装成功")
            return
        }
        val detail = formatInstallFailure(status, message)
        Diag.error("Install", "install failed status=$status message=$message")
        val trimmed = detail.take(300)
        Prefs.setUpdateInstallError(context, trimmed)
        Prefs.setUpdateInProgress(context, false)
        Updater.onInstallResult(success = false, message = trimmed)
        host?.onSessionInstallError(trimmed)
    }

    internal interface ForegroundHost {
        fun launchInstallConfirm(confirm: Intent): Boolean
        fun fallbackToViewInstaller(): Boolean
        fun onSessionInstallError(message: String)
    }

    internal enum class ConfirmDispatchResult {
        FOREGROUND_CONFIRM,
        BACKGROUND_CONFIRM,
        FOREGROUND_FALLBACK_VIEW,
        BACKGROUND_FALLBACK_VIEW,
        FAILED
    }

    internal enum class SessionForegroundAction {
        SHOW_ERROR,
        HANDED_OFF_TO_RESUME,
        WAIT,
        FALLBACK_ACTION_VIEW,
        FAIL_NO_POPUP
    }

    companion object {
        private val foregroundHostRef = AtomicReference<ForegroundHost?>(null)

        internal fun attachForegroundHost(host: ForegroundHost) {
            foregroundHostRef.set(host)
        }

        internal fun detachForegroundHost(host: ForegroundHost) {
            foregroundHostRef.compareAndSet(host, null)
        }

        /** 从前台 UpdateActivity 拉起系统安装确认页：优先不加 NEW_TASK 留在当前任务栈，失败再补 NEW_TASK 兜底。 */
        internal fun startConfirmFromActivity(activity: android.app.Activity, confirm: Intent): Boolean {
            if (activity.isFinishing || activity.isDestroyed) return false
            GateService.allowInstallPage()
            return try {
                activity.startActivity(Intent(confirm))
                true
            } catch (first: Exception) {
                try {
                    activity.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                } catch (second: Exception) {
                    Diag.warn("Install", "foreground confirm start failed: ${first.javaClass.simpleName} / ${second.javaClass.simpleName}")
                    false
                }
            }
        }

        internal fun noPopupErrorMessage(hasPublicUri: Boolean): String = if (hasPublicUri) {
            "系统未弹出安装确认页。安装包已保存到「下载」，可用文件管理找到手动安装，或用家长端无线安装。"
        } else {
            "系统未弹出安装确认页。请点「重试安装」再试一次，或改用「手动下载」/ 家长端无线安装。"
        }

        /** 会话提交后仍停留在更新页时的看门狗：避免系统静默失败或拦截确认页后按钮永久锁死在「正在安装…」。 */
        internal fun scheduleSessionForegroundProbe(
            activity: android.app.Activity,
            ui: android.os.Handler,
            file: java.io.File,
            isActive: () -> Boolean,
            leftForeground: () -> Boolean,
            pendingUserAction: () -> Boolean,
            fallbackTried: () -> Boolean,
            onFallbackViewStarted: () -> Unit,
            onError: (message: String, wrapWithHint: Boolean, persistPrefs: Boolean) -> Unit
        ) {
            val baseline = Updater.currentVersionCode(activity)
            val startedAt = System.currentTimeMillis()
            val silentCapable = Updater.silentCapability(activity) != Updater.SILENT_CONFIRM
            val check = object : Runnable {
                override fun run() {
                    if (!isActive() || activity.isFinishing || activity.isDestroyed) return
                    if (Updater.currentVersionCode(activity) > baseline) return
                    val err = Prefs.updateInstallError(activity)
                    val elapsed = System.currentTimeMillis() - startedAt
                    when (evaluateSessionForegroundProbe(
                        elapsedMs = elapsed, installError = err, leftForeground = leftForeground(),
                        hasWindowFocus = activity.hasWindowFocus(), silentExpected = silentCapable && !pendingUserAction(),
                        fallbackTried = fallbackTried(), noPopupMs = SESSION_NO_POPUP_MS, timeoutMs = SESSION_TIMEOUT_MS
                    )) {
                        SessionForegroundAction.SHOW_ERROR -> onError(err, true, false)
                        SessionForegroundAction.HANDED_OFF_TO_RESUME -> Unit
                        SessionForegroundAction.WAIT -> ui.postDelayed(this, SESSION_POLL_MS)
                        SessionForegroundAction.FALLBACK_ACTION_VIEW -> {
                            InstallStateStore.abandonTrackedSession(activity)
                            Diag.warn("Install", "session confirm did not appear after ${elapsed}ms, falling back to ACTION_VIEW")
                            if (ApkInstaller.fallbackToView(activity, file)) {
                                onFallbackViewStarted()
                            } else {
                                val fallbackErr = ApkInstaller.lastError.ifEmpty { noPopupErrorMessage(ApkInstaller.lastPublicUri != null) }
                                onError(fallbackErr, false, true)
                            }
                        }
                        SessionForegroundAction.FAIL_NO_POPUP -> {
                            InstallStateStore.abandonTrackedSession(activity)
                            Diag.warn("Install", "session install stayed in foreground without dialog after ${elapsed}ms")
                            onError(noPopupErrorMessage(ApkInstaller.lastPublicUri != null), false, true)
                        }
                    }
                }
            }
            ui.postDelayed(check, SESSION_POLL_MS)
        }

        /** 会话路径返回更新页后的轻探测（#227）：仅在系统已无活跃会话且未收到回调时显式报错并恢复重试。 */
        internal fun scheduleSessionReturnProbe(
            activity: android.app.Activity,
            ui: android.os.Handler,
            isActive: () -> Boolean,
            onError: (message: String, wrapWithHint: Boolean, persistPrefs: Boolean) -> Unit
        ) {
            val baseline = Updater.currentVersionCode(activity)
            val deadline = System.currentTimeMillis() + SESSION_TIMEOUT_MS
            val check = object : Runnable {
                override fun run() {
                    if (!isActive() || activity.isFinishing || activity.isDestroyed) return
                    if (Updater.currentVersionCode(activity) > baseline) return
                    val err = Prefs.updateInstallError(activity)
                    if (err.isNotEmpty()) { onError(err, true, false); return }
                    val sessionActive = InstallStateStore.hasActiveSession(activity)
                    if (sessionActive && System.currentTimeMillis() < deadline) {
                        ui.postDelayed(this, SESSION_POLL_MS)
                        return
                    }
                    if (sessionActive) InstallStateStore.abandonTrackedSession(activity)
                    val msg = "系统安装器未完成安装（可能被安全审核拦截或已取消）。如弹出安全提示请按右键选「继续更新」；仍失败请用家长端或电脑 ADB 远程更新。"
                    Diag.warn("Install", "session install returned without callback (activeSession=$sessionActive)")
                    onError(msg, false, true)
                }
            }
            ui.postDelayed(check, SESSION_RESUME_GRACE_MS)
        }

        internal const val SESSION_NO_POPUP_MS = 8_000L
        private const val SESSION_POLL_MS = 2_000L
        private const val SESSION_TIMEOUT_MS = 25_000L
        private const val SESSION_RESUME_GRACE_MS = 4_000L

        /** 主动放弃旧会话或已切换新会话时，忽略旧会话滞后到达的失败/中止回调，避免误打断回退安装。 */
        internal fun shouldIgnoreSessionCallback(
            status: Int,
            callbackSessionId: Int,
            trackedSessionId: Int,
            lastAbandonedSessionId: Int
        ): Boolean {
            if (status == PackageInstaller.STATUS_SUCCESS) return false
            if (callbackSessionId <= 0) return false
            if (callbackSessionId == lastAbandonedSessionId) return true
            return trackedSessionId > 0 && callbackSessionId != trackedSessionId
        }

        internal fun dispatchConfirmAction(
            confirm: Intent?,
            host: ForegroundHost?,
            startBackgroundConfirm: (Intent) -> Boolean,
            startBackgroundFallback: () -> Boolean
        ): ConfirmDispatchResult {
            if (confirm != null) {
                if (host != null && host.launchInstallConfirm(confirm)) {
                    return ConfirmDispatchResult.FOREGROUND_CONFIRM
                }
                if (startBackgroundConfirm(confirm)) {
                    return ConfirmDispatchResult.BACKGROUND_CONFIRM
                }
            }
            if (host != null && host.fallbackToViewInstaller()) {
                return ConfirmDispatchResult.FOREGROUND_FALLBACK_VIEW
            }
            if (startBackgroundFallback()) {
                return ConfirmDispatchResult.BACKGROUND_FALLBACK_VIEW
            }
            return ConfirmDispatchResult.FAILED
        }

        internal fun evaluateSessionForegroundProbe(
            elapsedMs: Long,
            installError: String,
            leftForeground: Boolean,
            hasWindowFocus: Boolean,
            silentExpected: Boolean,
            fallbackTried: Boolean,
            noPopupMs: Long,
            timeoutMs: Long
        ): SessionForegroundAction = when {
            installError.isNotEmpty() -> SessionForegroundAction.SHOW_ERROR
            leftForeground -> SessionForegroundAction.HANDED_OFF_TO_RESUME
            !hasWindowFocus && elapsedMs < timeoutMs -> SessionForegroundAction.WAIT
            !silentExpected && elapsedMs >= noPopupMs ->
                if (!fallbackTried) SessionForegroundAction.FALLBACK_ACTION_VIEW
                else SessionForegroundAction.FAIL_NO_POPUP
            silentExpected && elapsedMs >= timeoutMs -> SessionForegroundAction.FAIL_NO_POPUP
            else -> SessionForegroundAction.WAIT
        }

        /**
         * 将 PackageInstaller 状态码与底层 message 映射为家长可读的中文提示。
         * 国产电视/手机 ROM 在用户取消或未授权安装时常误报 STATUS_FAILURE_INCOMPATIBLE，
         * 但 message 里带 INSTALL_FAILED_USER_RESTRICTED / INSTALL_CANCELED_BY_USER，
         * 必须优先按 message 根因归类，避免误导成「系统不兼容」。
         */
        internal fun formatInstallFailure(status: Int, message: String): String {
            val clean = message.trim()
            val upper = clean.uppercase(java.util.Locale.US)
            val text = when {
                upper.contains("INSTALL_CANCELED_BY_USER") || upper.contains("USER REJECTED") ->
                    "安装已取消或未授予安装权限"
                upper.contains("INSTALL_FAILED_USER_RESTRICTED") ->
                    "系统限制了应用安装，请在系统设置中允许安装未知来源应用"
                upper.contains("PERMISSION DENIED") ->
                    "没有安装权限，请先在系统设置中允许安装未知来源应用"
                else -> when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> "等待用户确认安装"
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "安装被取消"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "系统禁止安装这个应用"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "安装包与已安装版本冲突"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "安装包与当前设备系统不兼容"
                    PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效或已损坏"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "设备存储空间不足"
                    else -> "安装失败（状态 $status）"
                }
            }
            return if (clean.isEmpty()) text else "$text：$clean"
        }
    }
}
