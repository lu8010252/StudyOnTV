package com.studyontv.tv

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 家长远程弹窗提醒浮层（喝水 / 吃饭 / 写作业等温和提示）。
 *
 * 采用纯原生 View + 非抢焦点悬浮窗（FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE），
 * 不打断视频播放、不吞遥控器与电源键；无悬浮窗权限时退回系统 Toast 提示。
 */
class ReminderOverlay(private val context: Context) {
    private val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var container: LinearLayout? = null
    private var messageView: TextView? = null
    private var attached = false
    private val hideTask = Runnable { hide() }

    companion object {
        const val MIN_DURATION_SECONDS = 5
        const val MAX_DURATION_SECONDS = 120
        const val DEFAULT_DURATION_SECONDS = 15
        const val MAX_MESSAGE_LENGTH = 80

        data class Request(val message: String, val durationSeconds: Int)

        internal fun normalizeRequest(rawMessage: String?, rawDuration: Int?): Request {
            val cleaned = rawMessage.orEmpty()
                .replace(Regex("[\\r\\n]+"), " ")
                .trim()
            require(cleaned.isNotEmpty()) { "请输入提醒内容" }
            require(cleaned.length <= MAX_MESSAGE_LENGTH) { "提醒内容最多 $MAX_MESSAGE_LENGTH 个字" }
            val seconds = (rawDuration ?: DEFAULT_DURATION_SECONDS)
                .coerceIn(MIN_DURATION_SECONDS, MAX_DURATION_SECONDS)
            return Request(cleaned, seconds)
        }
    }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun ensureView(): LinearLayout {
        container?.let { return it }
        val tv = DeviceBridge.isTv(context)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(if (tv) 28 else 20), dp(if (tv) 18 else 14), dp(if (tv) 28 else 20), dp(if (tv) 18 else 14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(232, 23, 27, 36))
                setStroke(dp(2), Color.argb(190, 96, 165, 250))
            }
        }
        val title = TextView(context).apply {
            text = "家长提醒"
            setTextColor(Color.rgb(147, 197, 253))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 14f else 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val body = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv) 22f else 17f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            setShadowLayer(4f, 0f, 1f, Color.argb(180, 0, 0, 0))
            maxWidth = dp(if (tv) 560 else 320)
        }
        box.addView(title)
        box.addView(body)
        container = box
        messageView = body
        return box
    }

    /** 在主线程展示提醒，返回实际展示方式："overlay" 或 "toast"。 */
    fun show(message: String, durationSeconds: Int): String {
        handler.removeCallbacks(hideTask)
        if (!OverlayAccess.canDraw(context)) {
            hide()
            Toast.makeText(context, "家长提醒：$message", Toast.LENGTH_LONG).show()
            return "toast"
        }
        val view = ensureView()
        messageView?.text = message
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            GateOverlay.applicationWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(if (DeviceBridge.isTv(context)) 32 else 48)
            title = "StudyOnTV reminder"
        }
        try {
            if (!attached) {
                manager.addView(view, params)
                attached = true
            } else {
                manager.updateViewLayout(view, params)
            }
            handler.postDelayed(hideTask, durationSeconds * 1000L)
            return "overlay"
        } catch (e: Exception) {
            Diag.warn("Reminder", "overlay failed: ${e.javaClass.simpleName}: ${e.message}")
            hide()
            Toast.makeText(context, "家长提醒：$message", Toast.LENGTH_LONG).show()
            return "toast"
        }
    }

    fun hide() {
        handler.removeCallbacks(hideTask)
        if (attached) {
            container?.let { try { manager.removeViewImmediate(it) } catch (_: Exception) { } }
            attached = false
        }
    }

    fun destroy() {
        hide()
        container = null
        messageView = null
    }
}
