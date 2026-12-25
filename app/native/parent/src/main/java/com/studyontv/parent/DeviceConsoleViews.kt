package com.studyontv.parent

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 家长管理后台容器页视图构建器，包含顶部工具栏、加载进度条、WebView 与断线提示遮罩。
 */
internal class DeviceConsoleViews(
    private val activity: Activity,
    private val p: ParentUi.Palette,
    private val deviceName: String,
    private val targetHost: LanNet.ParsedHost,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onBack()
        fun onReload()
        fun onCopyUrl()
        fun onReconnect()
        fun onOpenAdbFix()
    }

    val rootView: View
    lateinit var webView: WebView
        private set
    private lateinit var topBar: LinearLayout
    private lateinit var topBarDivider: View
    private lateinit var progressBar: ProgressBar
    private lateinit var offlineOverlay: LinearLayout
    private lateinit var offlineDescView: TextView

    init {
        rootView = buildRoot()
    }

    private fun dp(value: Int): Int = ParentUi.dp(activity, value)

    private fun buildRoot(): View {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        topBar = buildTopBar()
        root.addView(topBar)
        topBarDivider = View(activity).apply {
            setBackgroundColor(p.border)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }
        root.addView(topBarDivider)
        progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
        }
        root.addView(progressBar)

        val frame = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        webView = WebView(activity).apply {
            // 预设与当前浅/深主题一致的底色，避免深色模式下首次加载页面瞬间白闪
            setBackgroundColor(p.bg)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        frame.addView(webView)
        offlineOverlay = buildOfflineOverlay()
        frame.addView(offlineOverlay)
        root.addView(frame)
        return root
    }

    private fun buildTopBar(): LinearLayout {
        val topBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        topBar.addView(ParentUi.circleBackButton(activity, p) { callbacks.onBack() })
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(10), 0, dp(6), 0)
        }
        titleCol.addView(TextView(activity).apply {
            text = deviceName
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(TextView(activity).apply {
            text = targetHost.host
            textSize = 11.5f
            setTextColor(p.textMuted)
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        topBar.addView(titleCol)
        val topBtnPadH = dp(10)
        val topBtnPadV = dp(10)
        topBar.addView(ParentUi.secondaryButton(activity, p, activity.getString(R.string.common_refresh)) { callbacks.onReload() }.apply {
            isSingleLine = true
            maxLines = 1
            minHeight = dp(44)
            setPadding(topBtnPadH, topBtnPadV, topBtnPadH, topBtnPadV)
        })
        topBar.addView(ParentUi.spacer(activity, 1, 6))
        topBar.addView(ParentUi.secondaryButton(activity, p, activity.getString(R.string.console_copy_url)) { callbacks.onCopyUrl() }.apply {
            isSingleLine = true
            maxLines = 1
            minHeight = dp(44)
            setPadding(topBtnPadH, topBtnPadV, topBtnPadH, topBtnPadV)
        })
        return topBar
    }

    private fun buildOfflineOverlay(): LinearLayout {
        val overlay = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(p.bg)
            visibility = View.GONE
            val pad = dp(28)
            setPadding(pad, pad, pad, pad)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        overlay.addView(TextView(activity).apply {
            text = activity.getString(R.string.console_offline_title, deviceName)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
        })
        offlineDescView = TextView(activity).apply {
            text = activity.getString(R.string.console_offline_desc)
            textSize = 13.5f
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(18))
        }
        overlay.addView(offlineDescView)
        val btnWidth = minOf((activity.resources.displayMetrics.widthPixels - dp(56)).coerceAtLeast(dp(180)), dp(320))
        fun applyOfflineBtn(btn: TextView): TextView = btn.apply {
            layoutParams = LinearLayout.LayoutParams(btnWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            minHeight = dp(46)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        overlay.addView(applyOfflineBtn(ParentUi.primaryButton(activity, p, activity.getString(R.string.common_retry)) { callbacks.onReconnect() }))
        overlay.addView(ParentUi.spacer(activity, 10))
        overlay.addView(applyOfflineBtn(ParentUi.tintedButton(activity, p.accentSoft, p.accentText, activity.getString(R.string.console_fix_perms)) {
            callbacks.onOpenAdbFix()
        }))
        overlay.addView(ParentUi.spacer(activity, 10))
        overlay.addView(applyOfflineBtn(ParentUi.secondaryButton(activity, p, activity.getString(R.string.common_back)) { callbacks.onBack() }))
        return overlay
    }

    fun updateProgress(newProgress: Int) {
        if (newProgress in 1..99) {
            progressBar.visibility = View.VISIBLE
            progressBar.progress = newProgress
        } else {
            progressBar.visibility = View.GONE
        }
    }

    fun hideOffline() {
        offlineOverlay.visibility = View.GONE
    }

    fun isOfflineVisible(): Boolean = offlineOverlay.visibility == View.VISIBLE

    fun setTopBarVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        topBar.visibility = v
        topBarDivider.visibility = v
    }

    fun showOffline(reason: String) {
        setTopBarVisible(true)
        val suffix = if (reason.isNotBlank()) "\n$reason" else ""
        offlineDescView.text = activity.getString(R.string.console_offline_desc) + suffix
        offlineOverlay.visibility = View.VISIBLE
    }
}
