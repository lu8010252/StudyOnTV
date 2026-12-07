package com.studyontv.tv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.WebView
import org.json.JSONObject
import java.lang.ref.WeakReference

/**
 * 手机/平板答题页内直接语音作答：不跳转新页面，结果通过 window.SOTV_VOICE_STATE 回传到输入框。
 * 优先走家长配置的 DeepSeek 录音识别（受 LocalOnlyGuard 约束）；未配置时走系统进程内 SpeechRecognizer。
 */
object InlineVoiceInput {
    const val REQ_RECORD_AUDIO = 9412

    private val main = Handler(Looper.getMainLooper())
    private var targetWeb = WeakReference<WebView>(null)
    private var capture: VoiceCapture.Session? = null
    private var recognizer: SpeechRecognizer? = null
    private var pendingLang: String? = null

    fun toggle(context: Context, web: WebView, language: String) {
        main.post {
            val activeCapture = capture
            if (activeCapture != null && activeCapture.active) {
                activeCapture.stop()
                push(web, "checking", "")
                return@post
            }
            val activeRecognizer = recognizer
            if (activeRecognizer != null) {
                try { activeRecognizer.stopListening() } catch (_: Exception) { }
                push(web, "checking", "")
                return@post
            }
            targetWeb = WeakReference(web)
            val lang = SpeechReader.recognitionLanguage(language)
            if (Build.VERSION.SDK_INT >= 23 &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) {
                if (context is Activity) {
                    pendingLang = lang
                    context.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
                } else {
                    push(web, "error", "请先在系统设置中授予麦克风权限")
                }
                return@post
            }
            startCapture(context, web, lang)
        }
    }

    fun onPermissionResult(activity: Activity, requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_RECORD_AUDIO) return false
        val web = targetWeb.get()
        val lang = pendingLang ?: "zh-CN"
        pendingLang = null
        if (web == null) return true
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startCapture(activity, web, lang)
        } else {
            push(web, "error", "未授予麦克风权限，可使用键盘语音按钮")
        }
        return true
    }

    fun cancel() {
        main.post {
            pendingLang = null
            capture?.cancel()
            capture = null
            releaseRecognizer()
            targetWeb.get()?.let { push(it, "idle", "") }
        }
    }

    private fun startCapture(context: Context, web: WebView, language: String) {
        val key = try { SpeechReader.recognizeKey(DeviceRuntime.store) } catch (_: Exception) { "" }
        if (key.isNotEmpty()) {
            val session = VoiceCapture.Session(
                key,
                onState = { st -> push(web, st, "") },
                onResult = { value ->
                    capture = null
                    push(web, "result", value)
                },
                onError = { msg ->
                    capture = null
                    push(web, "error", msg)
                }
            )
            if (session.start()) {
                capture = session
                return
            }
        }
        startSystemRecognizer(context.applicationContext, web, language)
    }

    private fun startSystemRecognizer(appContext: Context, web: WebView, language: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            push(web, "error", "当前设备无内置语音识别，可使用输入法语音按钮")
            return
        }
        releaseRecognizer()
        val sr = try { SpeechRecognizer.createSpeechRecognizer(appContext) } catch (_: Exception) { null }
        if (sr == null) {
            push(web, "error", "语音识别初始化失败，可使用输入法语音按钮")
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = push(web, "recording", "")
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = push(web, "checking", "")
            override fun onError(error: Int) {
                releaseRecognizer()
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有听清，请再说一次"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "请先授予麦克风权限"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络异常，请重试"
                    else -> "语音识别暂不可用，可使用输入法语音按钮"
                }
                push(web, "error", msg)
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                releaseRecognizer()
                if (text.isBlank()) push(web, "error", "没有听清，请再说一次")
                else push(web, "result", text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) push(web, "partial", text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try {
            push(web, "recording", "")
            sr.startListening(intent)
        } catch (_: Exception) {
            releaseRecognizer()
            push(web, "error", "无法启动语音识别，可使用输入法语音按钮")
        }
    }

    private fun releaseRecognizer() {
        val sr = recognizer ?: return
        recognizer = null
        try { sr.cancel() } catch (_: Exception) { }
        try { sr.destroy() } catch (_: Exception) { }
    }

    private fun push(web: WebView, status: String, text: String) {
        val s = JSONObject.quote(status)
        val t = JSONObject.quote(text)
        main.post {
            try { web.evaluateJavascript("window.SOTV_VOICE_STATE&&SOTV_VOICE_STATE($s,$t)", null) } catch (_: Throwable) { }
        }
    }
}
