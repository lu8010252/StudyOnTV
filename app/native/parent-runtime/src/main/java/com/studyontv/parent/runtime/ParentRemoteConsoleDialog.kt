package com.studyontv.parent.runtime

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.studyontv.parent.host.ParentHostBridge

/**
 * 家长端加密远程控制台容器：
 * 通过本机 127.0.0.1 临时代理 + AES-256-GCM 中继隧道加载目标设备 `/admin/`，
 * 无需更新宿主 APK 即可在 `parent-v0.7.4+` 上 100% 复用 `parent-ui` 全部管理与遥控能力。
 */
internal object ParentRemoteConsoleDialog {

    @SuppressLint("SetJavaScriptEnabled")
    fun open(
        activity: Activity,
        bridge: ParentHostBridge,
        device: ParentRemoteTunnel.RemoteDevice,
        onRemoved: () -> Unit = {}
    ) {
        val p = ParentHomeRuntimeView.readPalette(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()

        lateinit var dialog: Dialog
        lateinit var webView: WebView
        lateinit var topBar: LinearLayout
        lateinit var statusDot: View
        lateinit var statusLabel: TextView
        lateinit var progressBar: ProgressBar
        var proxy: ParentRemoteTunnel.RemoteLoopbackProxy? = null
        var maintenanceToastShown = false
        val filePicker = ParentRemoteFilePickerSession(activity, bridge)

        fun updateStatusUi(st: String) {
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val (color, label) = when (st) {
                    "online" -> {
                        maintenanceToastShown = false
                        p.green to "远程已连"
                    }
                    "offline" -> p.amber to "设备离线"
                    "maintenance" -> {
                        if (!maintenanceToastShown) {
                            maintenanceToastShown = true
                            Toast.makeText(activity, ParentRemoteTunnel.MAINTENANCE_MESSAGE, Toast.LENGTH_LONG).show()
                        }
                        p.amber to "维护中"
                    }
                    "error" -> p.amber to "连接异常"
                    else -> p.accent to "连接中…"
                }
                statusDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                statusLabel.text = label
                statusLabel.setTextColor(color)
            }
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }

        topBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.surface)
            setPadding(dp(8), dp(8), dp(12), dp(8))
            minimumHeight = dp(48)
        }
        topBar.addView(TextView(activity).apply {
            text = "‹"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(p.textPrimary)
            setPadding(dp(12), dp(2), dp(12), dp(4))
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        })
        topBar.addView(TextView(activity).apply {
            text = device.name
            textSize = 15.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        statusDot = View(activity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.accent) }
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(6) }
        }
        statusLabel = TextView(activity).apply {
            text = "连接中…"
            textSize = 12f
            setTextColor(p.accent)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) }
        }
        topBar.addView(statusDot)
        topBar.addView(statusLabel)
        topBar.addView(TextView(activity).apply {
            text = "刷新"
            textSize = 13f
            setTextColor(p.accentText)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            isClickable = true
            isFocusable = true
            setOnClickListener { webView.reload() }
        })
        root.addView(topBar)

        progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(2))
        }
        root.addView(progressBar)

        webView = WebView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            setBackgroundColor(p.bg)
        }
        root.addView(webView)

        dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            window?.let { w ->
                w.setLayout(MATCH_PARENT, MATCH_PARENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    w.statusBarColor = p.surface
                    w.navigationBarColor = p.bg
                }
            }
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        dismiss()
                    }
                    true
                } else false
            }
            setOnDismissListener {
                filePicker.cancel()
                try { proxy?.close() } catch (_: Exception) { }
                proxy = null
                try {
                    webView.stopLoading()
                    webView.destroy()
                } catch (_: Exception) { }
            }
        }

        val startedProxy = try {
            ParentRemoteTunnel.RemoteLoopbackProxy(
                context = activity,
                bridge = bridge,
                pairCode = device.pairCode,
                previouslyConnected = device.lastSeenAt > 0L
            ) { st -> updateStatusUi(st) }.also {
                it.start()
            }
        } catch (e: Exception) {
            Toast.makeText(activity, "无法启动远程连接：${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        proxy = startedProxy
        val expectedPort = startedProxy.port

        CookieManager.getInstance().setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun getSavedToken(): String = "sotv_remote_e2e"

            @JavascriptInterface
            fun saveToken(token: String?) { }

            @JavascriptInterface
            fun runtimeCall(action: String?, payloadJson: String?): String {
                val act = action.orEmpty()
                if (ParentFileExporter.isExportAction(act)) {
                    return ParentFileExporter.handleAction(activity, act, payloadJson.orEmpty())
                }
                if (act == "removeRemotePair") {
                    ParentRemoteTunnel.removeByRoomOrId(bridge, device.roomId)
                    activity.runOnUiThread { onRemoved() }
                    return """{"ok":true}"""
                }
                return """{"ok":true,"remote":true}"""
            }

            @JavascriptInterface
            fun closeConsole() {
                activity.runOnUiThread { dialog.dismiss() }
            }

            @JavascriptInterface
            fun setNativeTopBarVisible(visible: Boolean) {
                activity.runOnUiThread { topBar.visibility = if (visible) View.VISIBLE else View.GONE }
            }

            @JavascriptInterface
            fun openAdbFix() {
                activity.runOnUiThread { Toast.makeText(activity, "远程模式下暂不支持无线 ADB", Toast.LENGTH_SHORT).show() }
            }

            @JavascriptInterface
            fun openAdbInstall() = openAdbFix()

            @JavascriptInterface
            fun isPinned(): Boolean = false

            @JavascriptInterface
            fun togglePin(): Boolean = false

            @JavascriptInterface
            fun removeDevice() {
                activity.runOnUiThread {
                    ParentRemoteTunnel.removeByRoomOrId(bridge, device.roomId)
                    Toast.makeText(activity, "已移除远程设备", Toast.LENGTH_SHORT).show()
                    onRemoved()
                    dialog.dismiss()
                }
            }
        }, "StudyOnTVParent")

        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun copyText(text: String?): Boolean {
                val value = text.orEmpty()
                if (value.isEmpty()) return false
                activity.runOnUiThread {
                    bridge.copyToClipboard(activity, "StudyOnTV", value, "已复制")
                }
                return true
            }
        }, "SOTVNative")

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleNav(request.url)

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                handleNav(Uri.parse(url))

            private fun handleNav(uri: Uri?): Boolean {
                if (uri == null) return true
                if (uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port == expectedPort) return false
                if (uri.scheme == "http" || uri.scheme == "https") {
                    bridge.openUrl(activity, uri.toString())
                }
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean = filePicker.open(filePathCallback, fileChooserParams)

            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(activity)
                    .setMessage(message)
                    .setPositiveButton("知道了") { _, _ -> result.confirm() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(activity)
                    .setMessage(message)
                    .setPositiveButton("确定") { _, _ -> result.confirm() }
                    .setNegativeButton("取消") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.startsWith("http://127.0.0.1:$expectedPort/")) return@setDownloadListener
            val guessed = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
            Thread {
                ParentFileExporter.downloadHttpAndShare(
                    context = activity,
                    downloadUrl = url,
                    token = "sotv_remote_e2e",
                    fallbackFileName = guessed,
                    userAgent = userAgent,
                    isPrivateLan = true
                )
            }.apply { isDaemon = true; name = "sotv-remote-export" }.start()
        }

        dialog.show()
        webView.loadUrl(startedProxy.entryUrl)
    }
}
