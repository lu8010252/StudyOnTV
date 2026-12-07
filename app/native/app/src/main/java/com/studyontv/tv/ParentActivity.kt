package com.studyontv.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

class ParentActivity : Activity() {
    private var verified = false
    private var initialSetup = false
    /** Read by the key filter: no password/preferences lookup may happen in that callback. */
    val requiresParentVerification: Boolean get() = !initialSetup && !verified
    private var web: WebView? = null
    private var showingWeb = false
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var awaitingFileChooser = false
    private val remote = RemoteKeys { }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DeviceRuntime.ensure(this)
        initialSetup = !AdminAuth.configured(this)
        if (!initialSetup && AdminAuth.recentlyVerified()) { verified = true; connection() }
        else form(initialSetup)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    fun changePassword() = form(true, true)

    private fun releaseWeb() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        awaitingFileChooser = false
        showingWeb = false
        val old = web ?: return
        web = null
        (old.parent as? android.view.ViewGroup)?.removeView(old)
        old.destroy()
    }

    private fun form(setup: Boolean, changing: Boolean = false) {
        releaseWeb()
        val tv = DeviceBridge.isTv(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (tv) android.view.Gravity.CENTER_HORIZONTAL else android.view.Gravity.NO_GRAVITY
            setPadding(dp(24), dp(if (tv) 28 else 40), dp(24), dp(32))
            setBackgroundColor(TvUi.background(this@ParentActivity))
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val maxColWidth = (resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(240))
        content.addView(column, LinearLayout.LayoutParams(if (tv) minOf(dp(520), maxColWidth) else -1, -2))
        fun text(value: String, size: Float, color: Int = TvUi.foreground(this)) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color); setPadding(0, dp(8), 0, dp(8))
        }
        column.addView(text(getString(if (changing) R.string.parent_title_change_pwd else if (setup) R.string.parent_title_set_pwd else R.string.parent_title_verify), if (tv) 32f else 28f).apply { paint.isFakeBoldText = true })
        column.addView(text(getString(if (setup) R.string.parent_desc_set_pwd else R.string.parent_desc_verify), 15f, TvUi.muted(this)))
        val secret = EditText(this).apply {
            hint = getString(if (changing) R.string.parent_hint_new_pwd else R.string.parent_hint_pwd)
            // 注意顺序：isSingleLine 内部会重设 inputType，必须放在最前面，
            // 否则密码类型和遮罩都会被清掉，密码就明文显示了（issue #65）
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            imeOptions = passwordImeOptions(setup)
            TvUi.field(this)
        }
        column.addView(secret, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val confirm = EditText(this).apply {
            hint = getString(R.string.parent_hint_confirm_pwd)
            isSingleLine = true
            inputType = secret.inputType
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            TvUi.field(this)
        }
        if (setup) column.addView(confirm, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val error = text("", 14f, TvUi.palette(this).warn)
        column.addView(error)
        lateinit var submit: Button
        fun go() {
            if (!submit.isEnabled) return
            val value = secret.text.toString()
            if (setup) {
                if (value.length !in 6..64 || value != confirm.text.toString()) {
                    error.text = getString(R.string.parent_err_pwd_mismatch); return
                }
                submit.isEnabled = false
                AdminAuth.setPassword(this, value)
                initialSetup = false
                AdminAuth.markVerified()
                if (!Prefs.onboarded(this)) {
                    startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return
                }
                verified = true
                connection()
            } else {
                submit.isEnabled = false
                submit.text = getString(R.string.parent_btn_verifying)
                error.text = ""
                Thread {
                    val ok = AdminAuth.verify(this, value)
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        submit.isEnabled = true
                        submit.text = getString(R.string.parent_btn_verify_open)
                        if (ok) { AdminAuth.markVerified(); verified = true; connection() }
                        else { error.text = getString(R.string.parent_err_wrong_pwd); secret.setText(""); secret.requestFocus() }
                    }
                }.start()
            }
        }
        submit = TvUi.button(this, getString(if (setup) R.string.parent_btn_save_pwd else R.string.parent_btn_verify_open), true) { go() }
        column.addView(submit, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(4) })
        (if (setup) confirm else secret).setOnEditorActionListener { _, actionId, event ->
            if (shouldSubmitOnEditorAction(actionId, event?.keyCode, event?.action)) {
                go()
                true
            } else {
                false
            }
        }
        if (!setup || changing) column.addView(TvUi.button(this, getString(if (changing) R.string.common_cancel else R.string.parent_btn_back_quiz)) {
            if (changing) connection() else { startActivity(Intent(this, MainActivity::class.java)); finish() }
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) })
        if (setup && !changing) column.addView(text(getString(if (tv) R.string.parent_setup_tip_tv else R.string.parent_setup_tip_mobile), 14f, TvUi.muted(this)))
        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(TvUi.background(this@ParentActivity)); addView(content) })
        secret.requestFocus()
    }

    private fun connection() {
        // 权限设置 / 修改密码 / 返回答题都放在网页里，方便遥控器在同一个页面里移动焦点
        currentFocus?.let { (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
        releaseWeb()
        val shell = WebShell(this).apply {
            onShowFileChooser = { cb, params -> openFileChooser(cb, params) }
        }
        val created = shell.createOrNull(Prefs.localBase(this) + "#/pair")
        if (created == null) {
            setContentView(WebShell.buildUnavailableView(
                context = this,
                title = getString(R.string.webview_missing_pair_title),
                onRetry = { connection() },
                onExit = { finish() }
            ))
            return
        }
        created.addJavascriptInterface(DeviceBridge(this, true, created), "SOTVNative")
        web = created
        showingWeb = true
        setContentView(created)
        created.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (MainActivity.isPowerKey(event.keyCode)) return super.dispatchKeyEvent(event)
        val view = web
        if (showingWeb && view != null) {
            val url = view.url.orEmpty()
            if (url.contains("/admin")) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && view.canGoBack()) {
                    view.goBack()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
            if (DeviceBridge.isTv(this)) {
                return remote.handle(view, event) || super.dispatchKeyEvent(event)
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private var stoppedAt = 0L

    override fun onStop() {
        super.onStop()
        stoppedAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun openFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams
    ): Boolean {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = filePathCallback
        awaitingFileChooser = true
        AdminAuth.markVerified()
        try { GateService.openingSystemPage(parentAuthorized = true) } catch (_: Exception) { }
        val acceptRaw = fileChooserParams.acceptTypes.orEmpty().joinToString(",")
        val mimeType = WebShell.resolveFileChooserMimeType(fileChooserParams.acceptTypes)
        val allowMultiple = fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val openDoc = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val fallback = try { fileChooserParams.createIntent() } catch (_: Exception) { null }
        val candidates = listOfNotNull(openDoc, getContent, fallback)
        for (candidate in candidates) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(candidate, REQ_FILE_CHOOSER)
                Diag.info("FileChooser", "launched action=${candidate.action} mime=$mimeType accept=$acceptRaw multi=$allowMultiple")
                return true
            } catch (e: Exception) {
                Diag.warn("FileChooser", "action=${candidate.action} failed: ${e.javaClass.simpleName}")
            }
        }
        pendingFileCallback = null
        awaitingFileChooser = false
        Diag.warn("FileChooser", "no file picker available accept=$acceptRaw mime=$mimeType")
        Toast.makeText(this, getString(R.string.parent_no_file_picker), Toast.LENGTH_LONG).show()
        return false
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE_CHOOSER) return
        awaitingFileChooser = false
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (cb == null) return
        if (resultCode != RESULT_OK || data == null) {
            Diag.info("FileChooser", "canceled resultCode=$resultCode")
            cb.onReceiveValue(null)
            return
        }
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { uris.add(it) }
        } else {
            data.data?.let { uris.add(it) }
        }
        Diag.info("FileChooser", "selected count=${uris.size}")
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    override fun onStart() {
        super.onStart()
        // 去系统权限页转一圈回来不用重新输密码；选文件期间不超时重建，避免丢失已选文件回调
        if (!awaitingFileChooser && verified && stoppedAt > 0 && android.os.SystemClock.elapsedRealtime() - stoppedAt > 60000) {
            verified = false
            releaseWeb()
            form(false)
        }
    }

    override fun onDestroy() {
        releaseWeb()
        super.onDestroy()
    }

    companion object {
        private const val REQ_FILE_CHOOSER = 4201
        internal fun passwordImeOptions(setup: Boolean): Int =
            (if (setup) android.view.inputmethod.EditorInfo.IME_ACTION_NEXT else android.view.inputmethod.EditorInfo.IME_ACTION_DONE) or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI

        internal fun shouldSubmitOnEditorAction(actionId: Int, keyCode: Int?, keyAction: Int?): Boolean {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                return keyAction == null || keyAction == KeyEvent.ACTION_DOWN
            }
            return (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                keyAction == KeyEvent.ACTION_DOWN
        }
    }
}
