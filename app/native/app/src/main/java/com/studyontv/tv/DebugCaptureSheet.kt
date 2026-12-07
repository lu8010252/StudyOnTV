package com.studyontv.tv

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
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
 * 孩子端（电视 / 平板）截图标注与回传面板：
 * 支持以全屏 Dialog 展示（普通 Activity），也支持直接挂载到 GateOverlay 容器内
 * （避免 Service 上下文弹 Dialog 引发 BadTokenException）。
 */
internal object DebugCaptureSheet {
    private val QUICK_TAGS = listOf("布局/间距", "配色/对比度", "文字/文案", "按钮/热区", "功能异常", "卡顿/闪屏")
    private val COLOR_OPTIONS = listOf(
        Color.parseColor("#EF4444"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#2563EB")
    )
    private const val EDITOR_TAG = "sotv_debug_annotate_panel"
    private val mainHandler = Handler(Looper.getMainLooper())

    fun showInActivity(activity: Activity, bitmap: Bitmap, pageLabel: String) {
        if (activity.isFinishing || activity.isDestroyed) {
            bitmap.recycle()
            return
        }
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = buildEditorView(activity, bitmap, pageLabel) { dialog.dismiss() }
        dialog.setOnDismissListener { bitmap.recycle() }
        dialog.setContentView(root)
        dialog.show()
    }

    fun showInContainer(context: Context, container: FrameLayout, bitmap: Bitmap, pageLabel: String) {
        container.findViewWithTag<View>(EDITOR_TAG)?.let { container.removeView(it) }
        lateinit var panel: View
        panel = buildEditorView(context, bitmap, pageLabel) {
            container.removeView(panel)
            bitmap.recycle()
        }.apply {
            tag = EDITOR_TAG
            isClickable = true
            isFocusable = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = dp(context, 40).toFloat()
                translationZ = dp(context, 40).toFloat()
            }
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    container.removeView(panel)
                    bitmap.recycle()
                    true
                } else {
                    false
                }
            }
        }
        container.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        panel.bringToFront()
        panel.requestFocus()
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun pillBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 8,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, radiusDp).toFloat()
        setColor(fillColor)
        if (strokeColor != null) setStroke(dp(context, strokeWidthDp), strokeColor)
    }

    private fun spacer(context: Context, heightDp: Int, widthDp: Int = 1): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, widthDp), dp(context, heightDp))
    }

    private fun buildEditorView(
        context: Context,
        bitmap: Bitmap,
        pageLabel: String,
        onClose: () -> Unit
    ): LinearLayout {
        val annotateView = DebugAnnotateView(context, bitmap).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val selectedTags = LinkedHashSet<String>()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F1218"))
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 10))
            setBackgroundColor(Color.parseColor("#171B24"))
        }
        fun toolBtn(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F3F4F6"))
            setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6))
            background = pillBg(context, Color.parseColor("#242B38"))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val cancelBtn = toolBtn("取消") { onClose() }
        lateinit var boxBtn: TextView
        lateinit var penBtn: TextView
        fun refreshToolButtons() {
            val activeBg = Color.parseColor("#2563EB")
            val idleBg = Color.parseColor("#242B38")
            boxBtn.background = pillBg(context, if (annotateView.tool == DebugAnnotateView.Tool.BOX) activeBg else idleBg)
            penBtn.background = pillBg(context, if (annotateView.tool == DebugAnnotateView.Tool.PEN) activeBg else idleBg)
        }
        boxBtn = toolBtn("框选") { annotateView.tool = DebugAnnotateView.Tool.BOX; refreshToolButtons() }
        penBtn = toolBtn("画笔") { annotateView.tool = DebugAnnotateView.Tool.PEN; refreshToolButtons() }
        val undoBtn = toolBtn("撤销") { annotateView.undo() }
        val clearBtn = toolBtn("清空") { annotateView.clear() }
        refreshToolButtons()

        topBar.addView(cancelBtn)
        topBar.addView(spacer(context, 1, 8))
        topBar.addView(boxBtn)
        topBar.addView(spacer(context, 1, 6))
        topBar.addView(penBtn)
        topBar.addView(spacer(context, 1, 6))
        topBar.addView(undoBtn)
        topBar.addView(spacer(context, 1, 6))
        topBar.addView(clearBtn)
        topBar.addView(LinearLayout(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        val colorViews = ArrayList<TextView>()
        fun refreshColors() {
            for ((idx, cv) in colorViews.withIndex()) {
                val c = COLOR_OPTIONS[idx]
                val picked = annotateView.strokeColor == c
                cv.background = pillBg(context, c, radiusDp = 99, strokeColor = if (picked) Color.WHITE else null, strokeWidthDp = 2)
            }
        }
        for ((idx, c) in COLOR_OPTIONS.withIndex()) {
            val dot = TextView(context).apply {
                val sz = dp(context, 22)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { if (idx > 0) marginStart = dp(context, 8) }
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

        val bottomPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#171B24"))
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 14))
        }
        val tagRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((idx, tag) in QUICK_TAGS.withIndex()) {
            val chip = TextView(context).apply {
                text = tag
                textSize = 12f
                setTextColor(Color.parseColor("#CBD5E1"))
                setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
                background = pillBg(context, Color.parseColor("#242B38"), radiusDp = 99)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (idx > 0) marginStart = dp(context, 6) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (selectedTags.contains(tag)) {
                        selectedTags.remove(tag)
                        setTextColor(Color.parseColor("#CBD5E1"))
                        background = pillBg(context, Color.parseColor("#242B38"), radiusDp = 99)
                    } else {
                        selectedTags.add(tag)
                        setTextColor(Color.WHITE)
                        background = pillBg(context, Color.parseColor("#2563EB"), radiusDp = 99)
                    }
                }
            }
            tagRow.addView(chip)
        }
        bottomPanel.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagRow)
        })
        bottomPanel.addView(spacer(context, 8))

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val noteInput = EditText(context).apply {
            hint = "写下需要修改的地方…"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            maxLines = 3
            setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
            background = pillBg(context, Color.parseColor("#0F1218"), radiusDp = 10, strokeColor = Color.parseColor("#2A3242"))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        lateinit var sendBtn: TextView
        sendBtn = TextView(context).apply {
            text = "发送"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
            background = pillBg(context, Color.parseColor("#2563EB"), radiusDp = 10)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(context, 8) }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                sendBtn.isEnabled = false
                sendBtn.text = "发送中…"
                val note = noteInput.text?.toString().orEmpty().trim()
                val checks = selectedTags.toList()
                val marksCount = annotateView.annotationCount()
                val rendered = annotateView.exportAnnotatedBitmap()
                val hostLabel = "${BuildConfig.FLAVOR} v${BuildConfig.VERSION_NAME}"
                Thread {
                    val err = uploadCapture(rendered, note, checks, pageLabel, hostLabel, marksCount)
                    rendered.recycle()
                    mainHandler.post {
                        if (err == null) {
                            Toast.makeText(context.applicationContext, "已发送到本地 Debug 接收端", Toast.LENGTH_SHORT).show()
                            onClose()
                        } else {
                            sendBtn.isEnabled = true
                            sendBtn.text = "发送"
                            Toast.makeText(context.applicationContext, "发送失败：$err", Toast.LENGTH_LONG).show()
                        }
                    }
                }.apply { isDaemon = true; name = "app-debug-upload" }.start()
            }
        }
        inputRow.addView(noteInput)
        inputRow.addView(sendBtn)
        bottomPanel.addView(inputRow)
        root.addView(bottomPanel)
        return root
    }

    private fun uploadCapture(
        bitmap: Bitmap,
        note: String,
        checks: List<String>,
        page: String,
        host: String,
        annotationsCount: Int
    ): String? {
        if (LocalOnlyGuard.enabled || BuildConfig.LOCAL_ONLY) return "仅本地隐私版已禁用外联"
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val payload = JSONObject()
            .put("imageBase64", b64)
            .put("note", note)
            .put("checks", JSONArray(checks))
            .put("page", page)
            .put("host", host)
            .put("device", "${Build.MODEL.orEmpty()} (${BuildConfig.FLAVOR})")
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
