package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.WebView
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.UUID

object AnswerInput {
    internal enum class ReturnHandoff {
        WAIT_HOST_RESUME,
        WAIT_INPUT_PAUSE,
        REFRESH_NOW
    }

    internal const val ACTIVITY_RETURN_GRACE_MS = 1_500L
    internal const val OVERLAY_RETURN_GRACE_MS = 450L
    private const val PENDING_DELIVERY_MS = 15_000L

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var target = WeakReference<WebView>(null)
    private var requestId = ""
    private var screen: Class<out Activity>? = null
    private var openedFromActivity = false
    private var closingScreen: Class<out Activity>? = null
    private var closingRequestId = ""
    @Volatile private var settlingUntil = 0L
    private var settlingFallback: Runnable? = null
    private var pendingToken = ""
    private var pendingPayload: String? = null
    private var pendingExpiresAt = 0L
    private var lastDeliveryTarget = WeakReference<WebView>(null)

    var active = false
        private set

    fun owns(activity: Activity): Boolean = active && activity.javaClass == screen &&
        activity.intent?.getStringExtra("requestId") == requestId

    /** 输入页刚点确定正在退场：在宿主学习页恢复或输入页真正 onPause 前，阻止门卫误销毁悬浮 WebView 或误拉新 GateActivity。 */
    fun isSettling(now: Long = SystemClock.elapsedRealtime()): Boolean = settlingUntil > now

    internal fun resolveReturnHandoff(
        openedFromActivity: Boolean,
        hostLearningResumed: Boolean,
        inputStillResumed: Boolean
    ): ReturnHandoff = when {
        openedFromActivity -> if (hostLearningResumed) ReturnHandoff.REFRESH_NOW else ReturnHandoff.WAIT_HOST_RESUME
        inputStillResumed -> ReturnHandoff.WAIT_INPUT_PAUSE
        else -> ReturnHandoff.REFRESH_NOW
    }

    /** 当前题的朗读 / 识别语言；空串表示题目没标注，由系统语言决定（#126 粤语系统） */
    fun language(): String = try {
        JSONObject(DeviceRuntime.store.get("active_round", "{}")).optJSONObject("question")?.optString("language", "") ?: ""
    } catch (_: Exception) { "" }

    private fun clearSettling() {
        settlingFallback?.let { mainHandler.removeCallbacks(it) }
        settlingFallback = null
        settlingUntil = 0L
        closingScreen = null
        closingRequestId = ""
    }

    private fun clearPendingPayload() {
        pendingToken = ""
        pendingPayload = null
        pendingExpiresAt = 0L
        lastDeliveryTarget.clear()
    }

    /** 宿主学习页（MainActivity / GateActivity）已恢复前台，立即结束输入退场宽限。 */
    fun onHostActivityResumed() {
        if (closingScreen != null) return
        if (settlingUntil == 0L && settlingFallback == null) return
        clearSettling()
    }

    /** 悬浮窗拉起的输入页真正完成 onPause 后，立刻唤醒门卫重挂原悬浮层。 */
    fun onActivityPaused(activity: Activity) {
        val expectedScreen = closingScreen ?: return
        if (activity.javaClass != expectedScreen) return
        val actReq = activity.intent?.getStringExtra("requestId").orEmpty()
        if (closingRequestId.isNotEmpty() && actReq != closingRequestId) return
        clearSettling()
        GateService.refreshNow()
    }

    /** 打开一个原生输入页（手机：手写 / 语音；电视：遥控器 + 系统输入法），结果经 SOTV_INPUT 回传给网页 */
    fun open(context: Context, web: WebView, screen: Class<out Activity>, extras: Intent.() -> Unit = {}) {
        if (active) return
        clearSettling()
        clearPendingPayload()
        active = true
        requestId = UUID.randomUUID().toString()
        this.screen = screen
        openedFromActivity = context is Activity
        target = WeakReference(web)
        if (context !is Activity) web.visibility = View.GONE
        try {
            context.startActivity(Intent(context, screen)
                .putExtra("requestId", requestId)
                .apply(extras)
                .apply {
                    // 不再加 MULTIPLE_TASK：它每次都会新建一个独立任务，输入页 finish 后任务被移除，
                    // 前台瞬间掉回桌面，小米等固件会据此强停整个应用（#160）。
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                })
        } catch (_: RuntimeException) {
            active = false
            requestId = ""
            this.screen = null
            openedFromActivity = false
            target.clear()
            web.visibility = View.VISIBLE
            android.widget.Toast.makeText(context, "暂时无法打开输入页面，请稍后重试", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun deliverTo(view: WebView, payload: String, token: String) {
        lastDeliveryTarget = WeakReference(view)
        view.postDelayed({ sendAttempt(view, payload, token, 1) }, 120)
    }

    private fun sendAttempt(view: WebView, payload: String, token: String, attempt: Int) {
        if (pendingToken != token) return
        try {
            view.evaluateJavascript("window.SOTV_INPUT&&SOTV_INPUT($payload,'$token')", null)
        } catch (_: Throwable) { return }
        if (attempt >= 8) return
        view.postDelayed({
            if (pendingToken != token) return@postDelayed
            try {
                view.evaluateJavascript("window.__sotvAck==='$token'") { ack ->
                    if (ack != null && ack.contains("true")) {
                        if (pendingToken == token) clearPendingPayload()
                    } else {
                        sendAttempt(view, payload, token, attempt + 1)
                    }
                }
            } catch (_: Throwable) { }
        }, (180L * attempt).coerceAtMost(1200L))
    }

    /** 低内存或配置变更导致学习页重建 WebView 时，把尚未确认送达的答案补投到新实例。 */
    fun deliverPending(view: WebView) {
        mainHandler.post {
            val payload = pendingPayload ?: return@post
            val token = pendingToken
            if (token.isEmpty() || SystemClock.elapsedRealtime() > pendingExpiresAt) {
                clearPendingPayload()
                return@post
            }
            if (lastDeliveryTarget.get() === view) return@post
            deliverTo(view, payload, token)
        }
    }

    /**
     * 把结果回传给网页。
     *
     * 部分电视（如 TCL mt5879 系列）的 WebView 在从原生页切回来时，JS 上下文还没准备好，
     * 单次 evaluateJavascript 会静默丢失，表现为「点了确定回到题目还是空的」（issue #64）。
     * 这里带上一次性 token 重复注入，直到 JS 回写 window.__sotvAck 确认为止。
     */
    fun complete(id: String, result: JSONObject?) {
        if (id != requestId) return
        mainHandler.post {
            if (id != requestId) return@post
            val view = target.get()
            val closedScreen = screen
            val fromActivity = openedFromActivity
            view?.visibility = View.VISIBLE
            active = false
            requestId = ""
            screen = null
            openedFromActivity = false
            target.clear()

            val resumed = Foreground.resumedActivity()
            val inputStillResumed = closedScreen != null && resumed != null &&
                resumed.javaClass == closedScreen &&
                resumed.intent?.getStringExtra("requestId") == id
            val handoff = resolveReturnHandoff(
                openedFromActivity = fromActivity,
                hostLearningResumed = Foreground.learningActivity() != null,
                inputStillResumed = inputStillResumed
            )
            clearSettling()
            when (handoff) {
                ReturnHandoff.REFRESH_NOW -> GateService.refreshNow()
                ReturnHandoff.WAIT_HOST_RESUME -> {
                    settlingUntil = SystemClock.elapsedRealtime() + ACTIVITY_RETURN_GRACE_MS
                    val task = Runnable { clearSettling(); GateService.refreshNow() }
                    settlingFallback = task
                    mainHandler.postDelayed(task, ACTIVITY_RETURN_GRACE_MS)
                }
                ReturnHandoff.WAIT_INPUT_PAUSE -> {
                    closingScreen = closedScreen
                    closingRequestId = id
                    settlingUntil = SystemClock.elapsedRealtime() + OVERLAY_RETURN_GRACE_MS
                    val task = Runnable { clearSettling(); GateService.refreshNow() }
                    settlingFallback = task
                    mainHandler.postDelayed(task, OVERLAY_RETURN_GRACE_MS)
                }
            }
            if (result == null) {
                clearPendingPayload()
                if (view == null) return@post
                // 取消密码或作答输入时主动通知网页复位（否则锁定页的 unlockPending 会一直卡在等待态）
                view.postDelayed({
                    try { view.evaluateJavascript("window.SOTV_INPUT_CANCEL&&window.SOTV_INPUT_CANCEL()", null) } catch (_: Throwable) { }
                }, 120)
                return@post
            }
            val token = UUID.randomUUID().toString()
            val payload = result.toString()
            pendingToken = token
            pendingPayload = payload
            pendingExpiresAt = SystemClock.elapsedRealtime() + PENDING_DELIVERY_MS
            if (view != null) deliverTo(view, payload, token)
        }
    }
}
