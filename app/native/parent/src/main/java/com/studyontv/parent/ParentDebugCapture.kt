package com.studyontv.parent

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.PixelCopy
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/**
 * 本地开发调试截图与标注发送器：
 * 仅在本地 `local.properties` 配置 `DEBUG_RECEIVER_URL`（且非 EU Local-Only 构建）时启用，
 * 公开正式版默认关闭不露出。零额外权限，支持 PixelCopy 捕获原生与 WebView 画面。
 */
object ParentDebugCapture {
    private val QUICK_TAGS = listOf("布局/间距", "配色/对比度", "文字/文案", "按钮/热区", "功能异常", "卡顿/闪屏")
    private val COLOR_OPTIONS = listOf(
        Color.parseColor("#EF4444"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#2563EB")
    )

    fun isEnabled(): Boolean =
        !BuildConfig.LOCAL_ONLY && BuildConfig.DEBUG_RECEIVER_URL.isNotBlank()

    fun captureAndAnnotate(
        activity: Activity,
        pageLabel: String,
        targetHost: String = "",
        onCaptured: (() -> Unit)? = null
    ) {
        if (!isEnabled() || activity.isFinishing || activity.isDestroyed) {
            onCaptured?.invoke()
            return
        }
        val root = activity.window?.decorView ?: run {
            onCaptured?.invoke()
            return
        }
        val w = root.width
        val h = root.height
        if (w <= 0 || h <= 0) {
            onCaptured?.invoke()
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
                            onCaptured?.invoke()
                            openAnnotateDialog(activity, bitmap, pageLabel, targetHost)
                        } else {
                            fallbackDrawCapture(activity, bitmap, pageLabel, targetHost, onCaptured)
                        }
                    },
                    Handler(Looper.getMainLooper())
                )
            } catch (_: Exception) {
                fallbackDrawCapture(activity, bitmap, pageLabel, targetHost, onCaptured)
            }
        } else {
            fallbackDrawCapture(activity, bitmap, pageLabel, targetHost, onCaptured)
        }
    }

    private fun fallbackDrawCapture(
        activity: Activity,
        bitmap: Bitmap,
        pageLabel: String,
        targetHost: String,
        onCaptured: (() -> Unit)? = null
    ) {
        try {
            activity.window.decorView.draw(Canvas(bitmap))
            onCaptured?.invoke()
            openAnnotateDialog(activity, bitmap, pageLabel, targetHost)
        } catch (e: Exception) {
            onCaptured?.invoke()
            Toast.makeText(activity, "截图失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAnnotateDialog(activity: Activity, bitmap: Bitmap, pageLabel: String, targetHost: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val p = ParentUi.palette(activity)
        val dp = { v: Int -> ParentUi.dp(activity, v) }
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val annotateView = ParentDebugAnnotateView(activity, bitmap).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val selectedTags = LinkedHashSet<String>()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F1218"))
        }

        // 顶部工具栏：取消 / 框选 / 画笔 / 撤销 / 清空 / 颜色点
        val topBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#171B24"))
        }
        fun toolBtn(label: String, onClick: () -> Unit): TextView = TextView(activity).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F3F4F6"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = ParentUi.roundedBg(activity, Color.parseColor("#242B38"), radiusDp = 8, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val cancelBtn = toolBtn("取消") { dialog.dismiss() }
        lateinit var boxBtn: TextView
        lateinit var penBtn: TextView
        fun refreshToolButtons() {
            val activeBg = Color.parseColor("#2563EB")
            val idleBg = Color.parseColor("#242B38")
            boxBtn.background = ParentUi.roundedBg(
                activity,
                if (annotateView.tool == ParentDebugAnnotateView.Tool.BOX) activeBg else idleBg,
                radiusDp = 8,
                clickable = true
            )
            penBtn.background = ParentUi.roundedBg(
                activity,
                if (annotateView.tool == ParentDebugAnnotateView.Tool.PEN) activeBg else idleBg,
                radiusDp = 8,
                clickable = true
            )
        }
        boxBtn = toolBtn("框选") { annotateView.tool = ParentDebugAnnotateView.Tool.BOX; refreshToolButtons() }
        penBtn = toolBtn("画笔") { annotateView.tool = ParentDebugAnnotateView.Tool.PEN; refreshToolButtons() }
        val undoBtn = toolBtn("撤销") { annotateView.undo() }
        val clearBtn = toolBtn("清空") { annotateView.clear() }
        refreshToolButtons()

        topBar.addView(cancelBtn)
        topBar.addView(ParentUi.spacer(activity, 1, 8))
        topBar.addView(boxBtn)
        topBar.addView(ParentUi.spacer(activity, 1, 6))
        topBar.addView(penBtn)
        topBar.addView(ParentUi.spacer(activity, 1, 6))
        topBar.addView(undoBtn)
        topBar.addView(ParentUi.spacer(activity, 1, 6))
        topBar.addView(clearBtn)
        topBar.addView(LinearLayout(activity).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        val colorViews = ArrayList<TextView>()
        fun refreshColors() {
            for ((idx, cv) in colorViews.withIndex()) {
                val c = COLOR_OPTIONS[idx]
                val picked = annotateView.strokeColor == c
                cv.background = ParentUi.roundedBg(
                    activity,
                    c,
                    radiusDp = 99,
                    strokeColor = if (picked) Color.WHITE else null,
                    strokeWidthDp = 2
                )
            }
        }
        for ((idx, c) in COLOR_OPTIONS.withIndex()) {
            val dot = TextView(activity).apply {
                val sz = dp(22)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { if (idx > 0) marginStart = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener { annotateView.strokeColor = c; refreshColors() }
            }
            colorViews.add(dot)
            topBar.addView(dot)
        }
        refreshColors()
        root.addView(topBar)
        root.addView(annotateView)

        // 底部面板：快捷问题勾选标签 + 备注输入框 + 发送按钮
        val bottomPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#171B24"))
            setPadding(dp(12), dp(10), dp(12), dp(14))
        }
        val tagRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, tag) in QUICK_TAGS.withIndex()) {
            val chip = TextView(activity).apply {
                text = tag
                textSize = 12f
                setTextColor(Color.parseColor("#CBD5E1"))
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = ParentUi.roundedBg(activity, Color.parseColor("#242B38"), radiusDp = 99, clickable = true)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (idx > 0) marginStart = dp(6) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (selectedTags.contains(tag)) {
                        selectedTags.remove(tag)
                        setTextColor(Color.parseColor("#CBD5E1"))
                        background = ParentUi.roundedBg(activity, Color.parseColor("#242B38"), radiusDp = 99, clickable = true)
                    } else {
                        selectedTags.add(tag)
                        setTextColor(Color.WHITE)
                        background = ParentUi.roundedBg(activity, Color.parseColor("#2563EB"), radiusDp = 99, clickable = true)
                    }
                }
            }
            tagRow.addView(chip)
        }
        bottomPanel.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagRow)
        })
        bottomPanel.addView(ParentUi.spacer(activity, 8))

        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val noteInput = EditText(activity).apply {
            hint = "写下需要修改的地方…"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            maxLines = 3
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = ParentUi.roundedBg(activity, Color.parseColor("#0F1218"), radiusDp = 10, strokeColor = Color.parseColor("#2A3242"))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        lateinit var sendBtn: TextView
        sendBtn = TextView(activity).apply {
            text = "发送"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = ParentUi.roundedBg(activity, Color.parseColor("#2563EB"), radiusDp = 10, clickable = true)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                sendBtn.isEnabled = false
                sendBtn.text = "发送中…"
                val note = noteInput.text?.toString().orEmpty().trim()
                val checks = selectedTags.toList()
                val marksCount = annotateView.annotationCount()
                val rendered = annotateView.exportAnnotatedBitmap()
                Thread {
                    val err = uploadCapture(rendered, note, checks, pageLabel, targetHost, marksCount)
                    rendered.recycle()
                    activity.runOnUiThread {
                        if (err == null) {
                            Toast.makeText(activity, "已发送到本地 Debug 接收端", Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        } else {
                            sendBtn.isEnabled = true
                            sendBtn.text = "发送"
                            Toast.makeText(activity, "发送失败：$err", Toast.LENGTH_LONG).show()
                        }
                    }
                }.apply { isDaemon = true; name = "parent-debug-upload" }.start()
            }
        }
        inputRow.addView(noteInput)
        inputRow.addView(sendBtn)
        bottomPanel.addView(inputRow)
        root.addView(bottomPanel)

        dialog.setOnDismissListener { bitmap.recycle() }
        dialog.setContentView(root)
        dialog.show()
    }

    private fun uploadCapture(
        bitmap: Bitmap,
        note: String,
        checks: List<String>,
        page: String,
        host: String,
        annotationsCount: Int
    ): String? {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val payload = JSONObject()
            .put("imageBase64", b64)
            .put("note", note)
            .put("checks", JSONArray(checks))
            .put("page", page)
            .put("host", host)
            .put("device", Build.MODEL.orEmpty())
            .put("annotationsCount", annotationsCount)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val configured = BuildConfig.DEBUG_RECEIVER_URL.trim().trimEnd('/')
        val candidates = LinkedHashSet<String>().apply {
            if (configured.isNotEmpty()) add("$configured/api/feedback")
            add("http://127.0.0.1:18765/api/feedback")
        }
        var lastError = "未配置接收端"
        for (target in candidates) {
            try {
                val conn = (URL(target).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 2500
                    readTimeout = 8000
                    doOutput = true
                    instanceFollowRedirects = false
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                try {
                    conn.outputStream.use { it.write(payload) }
                    if (conn.responseCode in 200..299) return null
                    lastError = "HTTP ${conn.responseCode}"
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        return lastError
    }
}
