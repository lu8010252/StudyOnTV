package com.studyontv.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/**
 * 通过本机回环 ADB 启动一次的常驻输入注入守护进程（UID=shell，自带 INJECT_EVENTS 权限）。
 *
 * 相比每次按键都执行 `/system/bin/input` 冷启动一次 ART 虚拟机（电视上单次 350–900ms），
 * 常驻进程在连接遥控器后只启动一次，后续通过标准输入行协议直接调用 InputManager.injectInputEvent，
 * 单次方向键 / 点击耗时可降到 2–15ms；若个别精简 ROM 反射不可用，由 TvRemoteService 自动无缝回退。
 */
object AdbInputDaemon {
    private const val MODE_ASYNC = 0

    internal sealed class Command {
        abstract val seq: Long
        data class Key(override val seq: Long, val keyCode: Int) : Command()
        data class Tap(override val seq: Long, val x: Float, val y: Float) : Command()
        data class Swipe(
            override val seq: Long,
            val x1: Float,
            val y1: Float,
            val x2: Float,
            val y2: Float,
            val durationMs: Int
        ) : Command()
        data class Ping(override val seq: Long) : Command()
        object Quit : Command() {
            override val seq: Long = 0L
        }
    }

    internal fun parseCommand(rawLine: String): Command? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null
        val parts = line.split(' ').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return when (parts[0]) {
            "q" -> Command.Quit
            "p" -> {
                val seq = parts.getOrNull(1)?.toLongOrNull() ?: return null
                Command.Ping(seq)
            }
            "k" -> {
                val seq = parts.getOrNull(1)?.toLongOrNull() ?: return null
                val code = parts.getOrNull(2)?.toIntOrNull() ?: return null
                Command.Key(seq, code)
            }
            "t" -> {
                val seq = parts.getOrNull(1)?.toLongOrNull() ?: return null
                val x = parts.getOrNull(2)?.toFloatOrNull() ?: return null
                val y = parts.getOrNull(3)?.toFloatOrNull() ?: return null
                Command.Tap(seq, x, y)
            }
            "s" -> {
                val seq = parts.getOrNull(1)?.toLongOrNull() ?: return null
                val x1 = parts.getOrNull(2)?.toFloatOrNull() ?: return null
                val y1 = parts.getOrNull(3)?.toFloatOrNull() ?: return null
                val x2 = parts.getOrNull(4)?.toFloatOrNull() ?: return null
                val y2 = parts.getOrNull(5)?.toFloatOrNull() ?: return null
                val dur = parts.getOrNull(6)?.toIntOrNull()?.coerceIn(40, 2000) ?: 240
                Command.Swipe(seq, x1, y1, x2, y2, dur)
            }
            else -> null
        }
    }

    private class Injector(private val target: Any, private val method: Method) {
        fun inject(event: InputEvent) {
            method.invoke(target, event, MODE_ASYNC)
        }
    }

    @Suppress("PrivateApi")
    private fun resolveInjector(): Injector {
        try {
            Looper.prepare()
        } catch (_: Throwable) { }
        val candidates = listOf(
            // Android 14+ (API 34+)：InputManagerGlobal.getInstance().injectInputEvent(InputEvent, int)
            {
                val cls = Class.forName("android.hardware.input.InputManagerGlobal")
                val inst = cls.getMethod("getInstance").invoke(null)!!
                val m = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                Injector(inst, m)
            },
            // Android 5–13 (API 21–33)：InputManager.getInstance().injectInputEvent(InputEvent, int)
            {
                val cls = Class.forName("android.hardware.input.InputManager")
                val inst = cls.getMethod("getInstance").invoke(null)!!
                val m = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                Injector(inst, m)
            },
            // 兜底直接通过 Binder 调用 IInputManager（全版本签名一致）
            {
                val sm = Class.forName("android.os.ServiceManager")
                val binder = sm.getMethod("getService", String::class.java).invoke(null, "input")!!
                val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
                val iface = stub.getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder)!!
                val m = iface.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                Injector(iface, m)
            }
        )
        var lastError: Throwable? = null
        for (factory in candidates) {
            try {
                return factory()
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("无法获取系统输入服务", lastError)
    }

    private fun injectKey(injector: Injector, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(
            now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
        )
        val up = KeyEvent(
            now, now, KeyEvent.ACTION_UP, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
        )
        injector.inject(down)
        injector.inject(up)
    }

    private fun injectMotion(injector: Injector, downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        try {
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            injector.inject(ev)
        } finally {
            ev.recycle()
        }
    }

    private fun injectTap(injector: Injector, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        injectMotion(injector, now, now, MotionEvent.ACTION_DOWN, x, y)
        injectMotion(injector, now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y)
    }

    private fun injectSwipe(injector: Injector, x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Int) {
        val start = SystemClock.uptimeMillis()
        val steps = (durationMs / 16).coerceIn(3, 60)
        injectMotion(injector, start, start, MotionEvent.ACTION_DOWN, x1, y1)
        for (i in 1 until steps) {
            val targetTime = start + (durationMs.toLong() * i) / steps
            val sleepMs = targetTime - SystemClock.uptimeMillis()
            if (sleepMs > 0) Thread.sleep(sleepMs)
            val ratio = i.toFloat() / steps.toFloat()
            val cx = x1 + (x2 - x1) * ratio
            val cy = y1 + (y2 - y1) * ratio
            injectMotion(injector, start, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, cx, cy)
        }
        val endTime = start + durationMs
        val rem = endTime - SystemClock.uptimeMillis()
        if (rem > 0) Thread.sleep(rem)
        injectMotion(injector, start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x2, y2)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val injector = try {
            resolveInjector()
        } catch (t: Throwable) {
            println("@FAIL ${t.javaClass.simpleName}:${t.message.orEmpty()}")
            System.out.flush()
            return
        }
        println("@READY")
        System.out.flush()
        val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
        while (true) {
            val line = reader.readLine() ?: break
            val cmd = parseCommand(line) ?: continue
            if (cmd is Command.Quit) break
            try {
                when (cmd) {
                    is Command.Ping -> Unit
                    is Command.Key -> injectKey(injector, cmd.keyCode)
                    is Command.Tap -> injectTap(injector, cmd.x, cmd.y)
                    is Command.Swipe -> injectSwipe(injector, cmd.x1, cmd.y1, cmd.x2, cmd.y2, cmd.durationMs)
                    Command.Quit -> break
                }
                println("@${cmd.seq} OK")
            } catch (t: Throwable) {
                println("@${cmd.seq} ERR ${t.javaClass.simpleName}:${t.message.orEmpty().replace('\n', ' ')}")
            }
            System.out.flush()
        }
    }
}

/**
 * 独立于普通 ADB 命令/截屏连接的快速输入通道管理器：
 * 负责异步预热、空闲自动释放、异常退避回退，彻底避免按键与截屏/dumpsys 互相阻塞。
 */
internal object AdbInputChannel {
    private const val DAEMON_IDLE_MS = 5 * 60 * 1000L
    private const val DAEMON_BACKOFF_MS = 60_000L

    private val lock = Any()
    private var shell: LocalAdbClient.InteractiveShell? = null
    private var boundPort: Int = 5555
    private val seqGen = AtomicLong(1L)
    @Volatile private var disabledUntil: Long = 0L
    @Volatile private var lastUsedAt: Long = 0L
    private val idleHandler = Handler(Looper.getMainLooper())
    private val closeIdle = Runnable {
        if (SystemClock.elapsedRealtime() - lastUsedAt >= DAEMON_IDLE_MS) {
            Thread { synchronized(lock) { resetLocked() } }.apply { isDaemon = true }.start()
        }
    }

    fun resetForPort(port: Int) {
        synchronized(lock) {
            if (boundPort != port) resetLocked()
        }
        disabledUntil = 0L
    }

    fun warmUpAsync(appContext: Context, port: Int) {
        if (SystemClock.elapsedRealtime() < disabledUntil) return
        Thread {
            synchronized(lock) {
                if (shell == null || boundPort != port) {
                    runCatching { ensureShellLocked(appContext, port) }
                }
            }
        }.apply { isDaemon = true; name = "sotv-adb-input-warmup" }.start()
    }

    fun trySend(
        context: Context,
        port: Int,
        timeoutMs: Int,
        buildCmd: (Long) -> String
    ): Boolean {
        if (SystemClock.elapsedRealtime() < disabledUntil) return false
        val appContext = context.applicationContext
        synchronized(lock) {
            repeat(2) { attempt ->
                val active = try {
                    ensureShellLocked(appContext, port)
                } catch (_: Exception) {
                    return false
                }
                val seq = seqGen.getAndIncrement()
                try {
                    active.exchange(buildCmd(seq), seq, timeoutMs)
                    scheduleIdleClose()
                    return true
                } catch (e: Exception) {
                    Diag.warn("Remote", "fast input failed (attempt=${attempt + 1}): ${e.message.orEmpty().take(120)}")
                    resetLocked()
                }
            }
        }
        return false
    }

    private fun scheduleIdleClose() {
        lastUsedAt = SystemClock.elapsedRealtime()
        idleHandler.removeCallbacks(closeIdle)
        idleHandler.postDelayed(closeIdle, DAEMON_IDLE_MS + 1_000L)
    }

    private fun resetLocked() {
        try { shell?.close() } catch (_: Exception) { }
        shell = null
    }

    private fun ensureShellLocked(appContext: Context, port: Int): LocalAdbClient.InteractiveShell {
        val current = shell
        if (current != null && boundPort == port) return current
        resetLocked()
        val apkPath = appContext.applicationInfo?.sourceDir.orEmpty()
        if (apkPath.isBlank()) {
            disabledUntil = SystemClock.elapsedRealtime() + DAEMON_BACKOFF_MS
            throw IllegalStateException("无法获取本应用 APK 路径")
        }
        val escapedApk = apkPath.replace("'", "'\\''")
        val launchCmd = "stty -echo 2>/dev/null; CLASSPATH='$escapedApk' exec app_process / com.studyontv.tv.AdbInputDaemon"
        var adb: LocalAdbClient? = null
        var opened: LocalAdbClient.InteractiveShell? = null
        return try {
            adb = LocalAdbClient.connectLoopback(appContext, port, connectTimeoutMs = 2_000, authWaitMs = 2_000)
            opened = adb.openInteractiveShell(launchCmd, timeoutMs = 6_000)
            opened.awaitReady(timeoutMs = 6_000)
            shell = opened
            boundPort = port
            scheduleIdleClose()
            Diag.info("Remote", "AdbInputDaemon ready on port=$port")
            opened
        } catch (e: Exception) {
            try { opened?.close() } catch (_: Exception) { }
            try { adb?.close() } catch (_: Exception) { }
            disabledUntil = SystemClock.elapsedRealtime() + DAEMON_BACKOFF_MS
            Diag.warn("Remote", "AdbInputDaemon unavailable, fallback to input command: ${e.message.orEmpty().take(120)}")
            throw e
        }
    }
}
