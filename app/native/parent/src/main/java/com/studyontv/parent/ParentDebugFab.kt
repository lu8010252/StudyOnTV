package com.studyontv.parent

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.Toast
import kotlin.math.hypot

/**
 * 悬浮在窗口最顶层（decorView）的可拖拽 Debug 图标：
 * 位于所有页面内容与网页弹窗/抽屉之上，避免弹窗弹出后遮挡调试入口；
 * 零额外权限（不依赖 SYSTEM_ALERT_WINDOW），公开正式版与 EU 隐私版自动隐藏。
 */
internal object ParentDebugFab {
    private const val FAB_TAG = "sotv_parent_debug_fab"
    private const val HIDE_DURATION_MS = 10_000L
    private var savedXRatio: Float? = null
    private var savedYRatio: Float? = null
    private var hiddenUntilMs: Long = 0L

    fun attach(
        activity: Activity,
        pageProvider: () -> String,
        hostProvider: () -> String = { "" }
    ) {
        if (!ParentDebugCapture.isEnabled() || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? FrameLayout ?: return
        val existing = decor.findViewWithTag<FabView>(FAB_TAG)
        if (existing != null) {
            existing.pageProvider = pageProvider
            existing.hostProvider = hostProvider
            existing.syncHiddenState()
            existing.bringToFront()
            existing.post { existing.applySavedPosition(decor) }
            return
        }
        val size = ParentUi.dp(activity, 44)
        val fab = FabView(activity, pageProvider, hostProvider).apply {
            tag = FAB_TAG
            contentDescription = "调试截图标注"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = ParentUi.dp(activity, 24).toFloat()
                translationZ = ParentUi.dp(activity, 24).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(size, size)
        }
        decor.addView(fab)
        fab.syncHiddenState()
        fab.bringToFront()
        fab.post { fab.applySavedPosition(decor) }
    }

    private class FabView(
        private val activity: Activity,
        var pageProvider: () -> String,
        var hostProvider: () -> String
    ) : View(activity) {
        private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0f
        private var startY = 0f
        private var dragging = false
        private var pressed = false
        private var longPressed = false
        private val restoreRunnable = Runnable {
            if (System.currentTimeMillis() >= hiddenUntilMs) {
                visibility = VISIBLE
                bringToFront()
            }
        }
        private val longPressHideRunnable = Runnable {
            if (!pressed || dragging) return@Runnable
            longPressed = true
            pressed = false
            invalidate()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            hiddenUntilMs = System.currentTimeMillis() + HIDE_DURATION_MS
            visibility = GONE
            removeCallbacks(restoreRunnable)
            postDelayed(restoreRunnable, HIDE_DURATION_MS)
            Toast.makeText(activity.applicationContext, "已隐藏调试按钮 10 秒", Toast.LENGTH_SHORT).show()
        }

        fun syncHiddenState() {
            removeCallbacks(restoreRunnable)
            val remaining = hiddenUntilMs - System.currentTimeMillis()
            if (remaining > 0L) {
                visibility = GONE
                postDelayed(restoreRunnable, remaining)
            } else {
                visibility = VISIBLE
            }
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(longPressHideRunnable)
            removeCallbacks(restoreRunnable)
            super.onDetachedFromWindow()
        }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E62563EB")
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#E6FFFFFF")
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.WHITE
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }

        private fun dp(v: Float): Float = v * resources.displayMetrics.density

        fun applySavedPosition(container: View) {
            val cw = container.width
            val ch = container.height
            if (cw <= 0 || ch <= 0) return
            val padX = dp(10f)
            val minY = dp(44f)
            val maxX = (cw - width - padX).coerceAtLeast(padX)
            val maxY = (ch - height - dp(28f)).coerceAtLeast(minY)
            val targetX = savedXRatio?.let { it * cw } ?: maxX
            val targetY = savedYRatio?.let { it * ch } ?: (ch * 0.16f).coerceIn(minY, maxY)
            x = targetX.coerceIn(padX, maxX)
            y = targetY.coerceIn(minY, maxY)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - dp(2f)
            fillPaint.color = Color.parseColor(if (pressed) "#FF1D4ED8" else "#E62563EB")
            canvas.drawCircle(cx, cy, r, fillPaint)
            ringPaint.strokeWidth = dp(1.6f)
            canvas.drawCircle(cx, cy, r - dp(0.8f), ringPaint)

            // 简洁取景框 + 快门点图标，直觉传达「截图反馈」
            iconPaint.strokeWidth = dp(1.9f)
            val bw = r * 0.88f
            val bh = r * 0.68f
            val body = RectF(cx - bw / 2f, cy - bh / 2f + dp(1f), cx + bw / 2f, cy + bh / 2f + dp(1f))
            canvas.drawRoundRect(body, dp(3f), dp(3f), iconPaint)
            canvas.drawLine(cx - bw * 0.22f, body.top, cx - bw * 0.12f, body.top - dp(2.6f), iconPaint)
            canvas.drawLine(cx - bw * 0.12f, body.top - dp(2.6f), cx + bw * 0.12f, body.top - dp(2.6f), iconPaint)
            canvas.drawLine(cx + bw * 0.12f, body.top - dp(2.6f), cx + bw * 0.22f, body.top, iconPaint)
            canvas.drawCircle(cx, body.centerY(), r * 0.17f, iconPaint)
            canvas.drawCircle(body.right - dp(3.5f), body.top + dp(3.2f), dp(1.1f), dotPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val container = parent as? View ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = x
                    startY = y
                    dragging = false
                    longPressed = false
                    pressed = true
                    removeCallbacks(longPressHideRunnable)
                    postDelayed(longPressHideRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressed) return true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                        removeCallbacks(longPressHideRunnable)
                    }
                    if (dragging) {
                        val padX = dp(8f)
                        val minY = dp(36f)
                        val maxX = (container.width - width - padX).coerceAtLeast(padX)
                        val maxY = (container.height - height - dp(20f)).coerceAtLeast(minY)
                        x = (startX + dx).coerceIn(padX, maxX)
                        y = (startY + dy).coerceIn(minY, maxY)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPressHideRunnable)
                    pressed = false
                    invalidate()
                    if (!longPressed) {
                        if (dragging) {
                            if (container.width > 0 && container.height > 0) {
                                savedXRatio = x / container.width
                                savedYRatio = y / container.height
                            }
                        } else {
                            triggerCapture()
                        }
                    }
                    dragging = false
                    longPressed = false
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressHideRunnable)
                    pressed = false
                    dragging = false
                    longPressed = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun triggerCapture() {
            if (activity.isFinishing || activity.isDestroyed) return
            visibility = INVISIBLE
            postDelayed({
                if (activity.isFinishing || activity.isDestroyed) return@postDelayed
                ParentDebugCapture.captureAndAnnotate(
                    activity = activity,
                    pageLabel = pageProvider(),
                    targetHost = hostProvider(),
                    onCaptured = { visibility = VISIBLE }
                )
            }, 45L)
        }
    }
}
