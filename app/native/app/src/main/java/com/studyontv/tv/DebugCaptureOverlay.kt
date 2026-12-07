package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import kotlin.math.hypot

/**
 * 孩子端（电视 & 平板）顶层悬浮 Debug 图标与截图调度器：
 * 1. 自动挂载到每个 Activity 的 decorView 最顶层及 GateOverlay 锁屏容器最顶层，弹窗出现时依然可点击；
 * 2. 支持拖拽定位并记住位置，截图前短暂隐藏图标避免挡住画面；
 * 3. 电视端保持不可聚焦（不干扰遥控器方向键），同时支持遥控器「菜单键」一键触发截图标注；
 * 4. 仅在本地 local.properties 配置 DEBUG_RECEIVER_URL 且非 EU Local-Only 构建时启用。
 */
internal object DebugCaptureOverlay {
    private const val FAB_TAG = "sotv_app_debug_fab"
    private const val HIDE_DURATION_MS = 10_000L
    private var savedXRatio: Float? = null
    private var savedYRatio: Float? = null
    private var hiddenUntilMs: Long = 0L

    fun isEnabled(): Boolean =
        !LocalOnlyGuard.enabled && !BuildConfig.LOCAL_ONLY && BuildConfig.DEBUG_RECEIVER_URL.isNotBlank()

    fun attachToActivity(activity: Activity) {
        if (!isEnabled() || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? FrameLayout ?: return
        mountFab(
            context = activity,
            container = decor,
            tvMode = DeviceBridge.isTv(activity),
            onTrigger = { fab ->
                if (activity.isFinishing || activity.isDestroyed) return@mountFab
                fab.visibility = View.INVISIBLE
                fab.postDelayed({
                    captureActivity(activity, resolveActivityPage(activity)) { fab.visibility = View.VISIBLE }
                }, 45L)
            }
        )
    }

    fun attachToOverlay(context: Context, container: FrameLayout, reasonProvider: () -> String) {
        if (!isEnabled()) return
        mountFab(
            context = context,
            container = container,
            tvMode = DeviceBridge.isTv(context),
            onTrigger = { fab ->
                fab.visibility = View.INVISIBLE
                fab.postDelayed({
                    captureOverlayContainer(context, container, "${BuildConfig.FLAVOR}:gate-${reasonProvider()}") {
                        fab.visibility = View.VISIBLE
                    }
                }, 45L)
            }
        )
    }

    fun bringToFront(container: FrameLayout) {
        if (!isEnabled()) return
        container.findViewWithTag<View>(FAB_TAG)?.bringToFront()
    }

    fun handleRemoteKey(activity: Activity, event: KeyEvent): Boolean {
        if (!isEnabled() || !DeviceBridge.isTv(activity)) return false
        if (event.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val fab = (activity.window?.decorView as? ViewGroup)?.findViewWithTag<View>(FAB_TAG)
            fab?.visibility = View.INVISIBLE
            Handler(Looper.getMainLooper()).postDelayed({
                captureActivity(activity, resolveActivityPage(activity)) { fab?.visibility = View.VISIBLE }
            }, 45L)
        }
        return true
    }

    fun handleOverlayKey(
        context: Context,
        container: FrameLayout,
        reasonProvider: () -> String,
        event: KeyEvent
    ): Boolean {
        if (!isEnabled() || !DeviceBridge.isTv(context)) return false
        if (event.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val fab = container.findViewWithTag<View>(FAB_TAG)
            fab?.visibility = View.INVISIBLE
            Handler(Looper.getMainLooper()).postDelayed({
                captureOverlayContainer(context, container, "${BuildConfig.FLAVOR}:gate-${reasonProvider()}") {
                    fab?.visibility = View.VISIBLE
                }
            }, 45L)
        }
        return true
    }

    private fun mountFab(
        context: Context,
        container: FrameLayout,
        tvMode: Boolean,
        onTrigger: (View) -> Unit
    ) {
        val existing = container.findViewWithTag<FabView>(FAB_TAG)
        if (existing != null) {
            existing.onTrigger = onTrigger
            existing.syncHiddenState()
            existing.bringToFront()
            existing.post { existing.applySavedPosition(container) }
            return
        }
        val size = (44 * context.resources.displayMetrics.density).toInt()
        val fab = FabView(context, onTrigger).apply {
            tag = FAB_TAG
            contentDescription = "调试截图标注"
            if (tvMode) {
                isFocusable = false
                isFocusableInTouchMode = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = 24f * context.resources.displayMetrics.density
                translationZ = 24f * context.resources.displayMetrics.density
            }
            layoutParams = FrameLayout.LayoutParams(size, size)
        }
        container.addView(fab)
        fab.syncHiddenState()
        fab.bringToFront()
        fab.post { fab.applySavedPosition(container) }
    }

    private fun resolveActivityPage(activity: Activity): String {
        val web = findFirstWebView(activity.window?.decorView)
        val url = web?.url.orEmpty()
        val hashIdx = url.indexOf('#')
        if (hashIdx >= 0) {
            val route = url.substring(hashIdx).trim()
            if (route.isNotEmpty()) return "${BuildConfig.FLAVOR}:$route"
        }
        return "${BuildConfig.FLAVOR}:${activity.javaClass.simpleName}"
    }

    private fun findFirstWebView(view: View?): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findFirstWebView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun captureActivity(activity: Activity, pageLabel: String, onCaptured: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) {
            onCaptured()
            return
        }
        val root = activity.window?.decorView ?: run { onCaptured(); return }
        val w = root.width
        val h = root.height
        if (w <= 0 || h <= 0) {
            onCaptured()
            Toast.makeText(activity, "当前页面尚未渲染完成", Toast.LENGTH_SHORT).show()
            return
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PixelCopy.request(
                    activity.window,
                    bitmap,
                    { res ->
                        if (res == PixelCopy.SUCCESS) {
                            onCaptured()
                            DebugCaptureSheet.showInActivity(activity, bitmap, pageLabel)
                        } else {
                            fallbackActivityCapture(activity, bitmap, pageLabel, onCaptured)
                        }
                    },
                    Handler(Looper.getMainLooper())
                )
            } catch (_: Exception) {
                fallbackActivityCapture(activity, bitmap, pageLabel, onCaptured)
            }
        } else {
            fallbackActivityCapture(activity, bitmap, pageLabel, onCaptured)
        }
    }

    private fun fallbackActivityCapture(activity: Activity, bitmap: Bitmap, pageLabel: String, onCaptured: () -> Unit) {
        try {
            activity.window.decorView.draw(Canvas(bitmap))
            onCaptured()
            DebugCaptureSheet.showInActivity(activity, bitmap, pageLabel)
        } catch (e: Exception) {
            bitmap.recycle()
            onCaptured()
            Toast.makeText(activity, "截图失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun captureOverlayContainer(
        context: Context,
        container: FrameLayout,
        pageLabel: String,
        onCaptured: () -> Unit
    ) {
        val w = container.width
        val h = container.height
        if (w <= 0 || h <= 0) {
            onCaptured()
            return
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            container.draw(Canvas(bitmap))
            onCaptured()
            DebugCaptureSheet.showInContainer(context, container, bitmap, pageLabel)
        } catch (e: Exception) {
            bitmap.recycle()
            onCaptured()
            Toast.makeText(context.applicationContext, "截图失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private class FabView(
        context: Context,
        var onTrigger: (View) -> Unit
    ) : View(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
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
            Toast.makeText(context.applicationContext, "已隐藏调试按钮 10 秒", Toast.LENGTH_SHORT).show()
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

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
                            onTrigger(this)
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
    }
}
