package com.studyontv.tv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 本机 ADB 电视遥控服务：
 * 供家长后台（浏览器与独立家长端 App 共用）通过本机回环 ADB（127.0.0.1:5555）遥控电视/平板，
 * 覆盖传统按键、远程中英文输入、实时截屏与点按滑动、快捷应用启动及前台强停。
 */
internal object TvRemoteService {
    private const val KV_PORT = "local_adb_port"
    private const val DEFAULT_PORT = 5555
    private const val SCREENSHOT_MAX_BYTES = 8 * 1024 * 1024
    private const val SCREENSHOT_MAX_DIM = 960

    internal val PACKAGE_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    internal val ALLOWED_KEYCODES = setOf(
        3,   // HOME
        4,   // BACK
        19,  // DPAD_UP
        20,  // DPAD_DOWN
        21,  // DPAD_LEFT
        22,  // DPAD_RIGHT
        23,  // DPAD_CENTER (OK)
        24,  // VOLUME_UP
        25,  // VOLUME_DOWN
        26,  // POWER
        66,  // ENTER
        67,  // DEL
        82,  // MENU
        84,  // SEARCH
        85,  // MEDIA_PLAY_PAUSE
        89,  // MEDIA_REWIND
        90,  // MEDIA_FAST_FORWARD
        123, // MOVE_END
        164, // VOLUME_MUTE
        166, // CHANNEL_UP
        167, // CHANNEL_DOWN
        176, // SETTINGS
        187, // APP_SWITCH
        223, // SLEEP
        224, // WAKEUP
        279  // PASTE
    )

    private val lock = Any()
    private var client: LocalAdbClient? = null
    private var connectedPort: Int = DEFAULT_PORT
    @Volatile private var lastState: String = "disconnected"
    @Volatile private var lastMessage: String = ""
    @Volatile private var cachedSize: Pair<Int, Int>? = null

    fun savedPort(store: LocalStore): Int =
        store.get(KV_PORT, DEFAULT_PORT.toString()).toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_PORT

    fun savePort(store: LocalStore, port: Int) {
        require(port in 1024..65535) { "ADB 端口需在 1024–65535 之间" }
        store.set(KV_PORT, port.toString())
    }

    fun status(context: Context, store: LocalStore, tryConnect: Boolean): JSONObject {
        val port = savedPort(store)
        if (tryConnect) {
            try {
                ensureConnected(context, port)
            } catch (_: Exception) {
                // 状态查询不抛错，把原因回传前端展示
            }
        }
        val audio = readVolume(context)
        val fg = if (client != null) {
            Foreground.current(context)?.takeIf { it.isNotBlank() }
                ?: runCatching { queryForegroundPackage(context, port) }.getOrNull().orEmpty()
        } else ""
        val size = cachedSize ?: readLocalScreenSize(context)
        return JSONObject()
            .put("connected", client != null)
            .put("state", if (client != null) "connected" else lastState)
            .put("port", port)
            .put("message", if (client != null) "" else lastMessage)
            .put("foregroundApp", fg)
            .put("screenWidth", size.first)
            .put("screenHeight", size.second)
            .put("volume", audio.first)
            .put("maxVolume", audio.second)
    }

    fun connect(context: Context, store: LocalStore, requestedPort: Int?): JSONObject {
        val port = requestedPort?.also { savePort(store, it) } ?: savedPort(store)
        synchronized(lock) {
            if (connectedPort != port) resetLocked()
        }
        AdbInputChannel.resetForPort(port)
        return status(context, store, tryConnect = true)
    }

    fun sendKey(context: Context, store: LocalStore, keyCode: Int): JSONObject {
        require(keyCode in ALLOWED_KEYCODES) { "不支持的遥控器按键：$keyCode" }
        val port = savedPort(store)
        // 音量加减/静音优先走常驻快速通道（保留 CEC/硬件按键兼容），未连 ADB 时秒回退系统 AudioManager
        if (keyCode == 24 || keyCode == 25 || keyCode == 164) {
            val ok = AdbInputChannel.trySend(context, port, 2_500) { seq -> "k $seq $keyCode" } ||
                runCatching { execWithPort(context, port, "input keyevent $keyCode", 5_000) }.isSuccess
            if (!ok) {
                adjustLocalVolume(context, keyCode)
                return JSONObject().put("ok", true).put("fallback", "audio")
            }
            return JSONObject().put("ok", true)
        }
        if (!AdbInputChannel.trySend(context, port, 2_500) { seq -> "k $seq $keyCode" }) {
            execWithPort(context, port, "input keyevent $keyCode", 5_000)
        }
        return JSONObject().put("ok", true)
    }

    fun tap(context: Context, store: LocalStore, xRatio: Double, yRatio: Double): JSONObject {
        require(xRatio in 0.0..1.0 && yRatio in 0.0..1.0) { "点击坐标超出屏幕范围" }
        val port = savedPort(store)
        val (w, h) = queryScreenSize(context, port)
        val px = (xRatio * w).toInt().coerceIn(0, w - 1)
        val py = (yRatio * h).toInt().coerceIn(0, h - 1)
        if (!AdbInputChannel.trySend(context, port, 2_500) { seq -> "t $seq $px $py" }) {
            execWithPort(context, port, "input tap $px $py", 5_000)
        }
        return JSONObject().put("ok", true).put("x", px).put("y", py)
    }

    fun swipe(
        context: Context,
        store: LocalStore,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        durationMs: Int
    ): JSONObject {
        require(x1 in 0.0..1.0 && y1 in 0.0..1.0 && x2 in 0.0..1.0 && y2 in 0.0..1.0) { "滑动坐标超出范围" }
        val port = savedPort(store)
        val (w, h) = queryScreenSize(context, port)
        val sx = (x1 * w).toInt().coerceIn(0, w - 1)
        val sy = (y1 * h).toInt().coerceIn(0, h - 1)
        val ex = (x2 * w).toInt().coerceIn(0, w - 1)
        val ey = (y2 * h).toInt().coerceIn(0, h - 1)
        val ms = durationMs.coerceIn(60, 1200)
        if (!AdbInputChannel.trySend(context, port, ms + 2_500) { seq -> "s $seq $sx $sy $ex $ey $ms" }) {
            execWithPort(context, port, "input swipe $sx $sy $ex $ey $ms", 5_000)
        }
        return JSONObject().put("ok", true)
    }

    /** 发送文字到当前电视输入框：纯 ASCII 直接 input text；含中文/表情写入本机剪贴板后发 KEYCODE_PASTE。 */
    fun sendText(context: Context, store: LocalStore, raw: String, submit: Boolean): JSONObject {
        val text = raw.replace("\r", "").replace("\n", " ").trim()
        require(text.isNotEmpty()) { "请输入要发送的文字" }
        require(text.length <= 500) { "单次发送文字不能超过 500 字" }
        val pureAscii = text.all { it.code in 0x20..0x7E }
        if (pureAscii) {
            val escaped = encodeAsciiForInputText(text)
            exec(context, store, "input text $escaped", 6_000)
        } else {
            copyToDeviceClipboard(context, text)
            exec(context, store, "input keyevent 279", 6_000)
        }
        if (submit) exec(context, store, "input keyevent 66", 5_000)
        return JSONObject().put("ok", true).put("method", if (pureAscii) "input" else "paste")
    }

    fun runAction(context: Context, store: LocalStore, action: String, packageName: String): JSONObject {
        when (action) {
            "clear-text" -> {
                // 移到末尾并连续退格，兼容大多数 TV 输入框
                exec(context, store, "input keyevent 123 && input keyevent 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67", 6_000)
            }
            "open-settings" -> exec(context, store, "am start -a android.settings.SETTINGS", 6_000)
            "open-wifi" -> exec(context, store, "am start -a android.settings.WIFI_SETTINGS", 6_000)
            "open-self" -> {
                val pkg = context.packageName
                exec(context, store, "monkey -p $pkg -c android.intent.category.LAUNCHER 1", 6_000)
            }
            "sleep" -> exec(context, store, "input keyevent 223", 5_000)
            "wakeup" -> exec(context, store, "input keyevent 224", 5_000)
            "launch" -> {
                val pkg = validatePackage(packageName)
                exec(context, store, "monkey -p $pkg -c android.intent.category.LAUNCHER 1", 8_000)
            }
            "force-stop" -> {
                val pkg = validatePackage(packageName)
                require(pkg != context.packageName && pkg != "android" && pkg != "com.android.systemui") {
                    "为防止失控，不允许强停系统核心或题了个题本身"
                }
                exec(context, store, "am force-stop $pkg", 6_000)
            }
            else -> throw IllegalArgumentException("不支持的遥控指令：$action")
        }
        return JSONObject().put("ok", true)
    }

    fun captureScreenshot(context: Context, store: LocalStore): JSONObject {
        val b64 = exec(context, store, "screencap -p | base64", 12_000, SCREENSHOT_MAX_BYTES)
        val rawPng = try {
            Base64.decode(b64, Base64.DEFAULT)
        } catch (e: Exception) {
            throw IllegalStateException("截屏解码失败，请重试", e)
        }
        if (rawPng.size < 64) throw IllegalStateException("截屏数据为空，可能处于受保护画面")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawPng, 0, rawPng.size, bounds)
        val origW = bounds.outWidth
        val origH = bounds.outHeight
        if (origW <= 0 || origH <= 0) throw IllegalStateException("无法解析电视画面")
        cachedSize = origW to origH

        var sample = 1
        while (maxOf(origW / sample, origH / sample) > SCREENSHOT_MAX_DIM * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            rawPng, 0, rawPng.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: throw IllegalStateException("无法解码电视画面")

        val scaled = if (maxOf(decoded.width, decoded.height) > SCREENSHOT_MAX_DIM) {
            val scale = SCREENSHOT_MAX_DIM.toFloat() / maxOf(decoded.width, decoded.height)
            val tw = (decoded.width * scale).toInt().coerceAtLeast(1)
            val th = (decoded.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        val jpeg = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, jpeg)
        } finally {
            scaled.recycle()
        }
        val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
        return JSONObject()
            .put("image", dataUrl)
            .put("width", origW)
            .put("height", origH)
    }

    internal fun validatePackage(raw: String): String {
        val pkg = raw.trim()
        require(pkg.length in 3..200 && PACKAGE_RE.matches(pkg)) { "无效的应用包名" }
        return pkg
    }

    internal fun encodeAsciiForInputText(text: String): String {
        val sb = StringBuilder("'")
        for (ch in text) {
            when (ch) {
                ' ' -> sb.append("%s")
                '\'' -> sb.append("'\\''")
                else -> sb.append(ch)
            }
        }
        sb.append('\'')
        return sb.toString()
    }

    private fun copyToDeviceClipboard(context: Context, text: String) {
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("tv-remote", text))
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }
        latch.await(1500, TimeUnit.MILLISECONDS)
    }

    private fun readVolume(context: Context): Pair<Int, Int> = try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val cur = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        cur to max
    } catch (_: Exception) {
        0 to 15
    }

    private fun adjustLocalVolume(context: Context, keyCode: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val dir = when (keyCode) {
            24 -> AudioManager.ADJUST_RAISE
            25 -> AudioManager.ADJUST_LOWER
            else -> AudioManager.ADJUST_TOGGLE_MUTE
        }
        try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI) } catch (_: Exception) { }
    }

    private fun readLocalScreenSize(context: Context): Pair<Int, Int> {
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
            if (wm != null) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val b = wm.currentWindowMetrics.bounds
                    if (b.width() > 0 && b.height() > 0) return b.width() to b.height()
                } else {
                    @Suppress("DEPRECATION")
                    val pt = android.graphics.Point()
                    @Suppress("DEPRECATION")
                    wm.defaultDisplay?.getRealSize(pt)
                    if (pt.x > 0 && pt.y > 0) return pt.x to pt.y
                }
            }
        } catch (_: Exception) { }
        val dm = context.resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
    }

    private fun queryScreenSize(context: Context, port: Int): Pair<Int, Int> {
        cachedSize?.let { return it }
        val local = readLocalScreenSize(context)
        if (local.first > 1 && local.second > 1) {
            cachedSize = local
            return local
        }
        val out = execWithPort(context, port, "wm size", 4_000)
        val match = Regex("(\\d+)x(\\d+)").findAll(out).lastOrNull()
        val pair = if (match != null) {
            match.groupValues[1].toInt().coerceAtLeast(1) to match.groupValues[2].toInt().coerceAtLeast(1)
        } else local
        cachedSize = pair
        return pair
    }

    private fun queryForegroundPackage(context: Context, port: Int): String {
        val out = execWithPort(context, port, "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'", 4_000)
        val match = Regex("([A-Za-z][A-Za-z0-9_]*\\.[A-Za-z0-9_.]+)/").find(out)
        return match?.groupValues?.get(1).orEmpty()
    }

    private fun exec(
        context: Context,
        store: LocalStore,
        cmd: String,
        timeoutMs: Int,
        maxBytes: Int = LocalAdbClient.DEFAULT_MAX_BYTES
    ): String = execWithPort(context, savedPort(store), cmd, timeoutMs, maxBytes)

    private fun execWithPort(
        context: Context,
        port: Int,
        cmd: String,
        timeoutMs: Int,
        maxBytes: Int = LocalAdbClient.DEFAULT_MAX_BYTES
    ): String {
        var attempt = 0
        var lastErr: Exception? = null
        while (attempt < 2) {
            attempt++
            val c = ensureConnected(context, port)
            try {
                return c.shell(cmd, timeoutMs, maxBytes)
            } catch (e: Exception) {
                lastErr = e
                synchronized(lock) {
                    if (client === c) resetLocked()
                }
            }
        }
        throw lastErr ?: IllegalStateException("本机 ADB 执行失败")
    }

    private fun ensureConnected(context: Context, port: Int): LocalAdbClient {
        synchronized(lock) {
            val current = client
            if (current != null && connectedPort == port) return current
            resetLocked()
            return try {
                val created = LocalAdbClient.connectLoopback(
                    context = context.applicationContext,
                    port = port,
                    onWaitingApproval = {
                        lastState = "waiting_approval"
                        lastMessage = "请在电视/平板屏幕上点「一律允许」"
                    }
                )
                client = created
                connectedPort = port
                lastState = "connected"
                lastMessage = ""
                AdbInputChannel.warmUpAsync(context.applicationContext, port)
                created
            } catch (e: LocalAdbClient.Companion.WaitingApprovalException) {
                lastState = "waiting_approval"
                lastMessage = e.message ?: "请在屏幕上点「一律允许」"
                throw e
            } catch (e: Exception) {
                lastState = "disconnected"
                lastMessage = "未检测到本机无线 ADB（端口 $port），请先开启网络调试"
                throw e
            }
        }
    }

    private fun resetLocked() {
        try { client?.close() } catch (_: Exception) { }
        client = null
        cachedSize = null
    }
}
