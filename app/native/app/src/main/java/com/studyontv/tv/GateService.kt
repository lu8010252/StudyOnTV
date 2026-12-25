package com.studyontv.tv

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.View

class GateService : Service() {
    internal val handler = Handler(Looper.getMainLooper())
    internal var lastTickElapsed = SystemClock.elapsedRealtime()
    internal var lastTickUptime = SystemClock.uptimeMillis()
    @Volatile internal var wasUsing = false
    internal var lastGate = 0L
    internal var lastFallbackNotify = 0L
    internal var lastFallbackActivityAt = 0L
    /** 上一次主动改用全屏学习页的时间（#122），避免冷却期内重复 startActivity，同时供诊断上报 */
    @Volatile internal var lastFullscreenAt = 0L
    /** 上一次拉起的全屏学习页是否已确认进入前台；确认后若再次切出到受控应用可即时拉回 */
    @Volatile internal var fullscreenConfirmed = false
    @Volatile internal var gateFailures = 0
    @Volatile internal var lastGateError = ""
    @Volatile internal var lastGateErrorAt = -1L
    /** 上一轮 tick 的状态：mediaTick / diagnostics 用它做「静音是否同源」的纯函数判定 */
    @Volatile internal var freeNow = false
    @Volatile internal var gateExpectedNow = false
    @Volatile internal var settingsBlockedNow = false
    @Volatile internal var appRestrictedNow = false
    @Volatile internal var restrictedAppPackage: String? = null
    @Volatile internal var lockedAudioBlockedNow = false
    @Volatile internal var lastNonLauncherPkg: String? = null
    internal var lastDiag = ""
    internal var lastAccessibilityCheckAt = -1L
    internal var lastOverlayCheckAt = -1L
    internal var lastTelemetryCheckAt = 0L
    internal var countdownActiveAt = -1L
    internal var countdownPackage: String? = null
    internal var lastAwake: Boolean? = null
    /** 「一个监控能力都没有」的起始时刻 / 是否已经提示过（#17：不能静默失效） */
    internal var capabilityMissingSince = -1L
    internal var capabilityMissingNotified = false
    @Volatile internal var foregroundPackage: String? = null
    @Volatile internal var ownActivityForeground = false
    @Volatile internal var monitoringNow = false
    /** 本轮 tick 读到的「不计时应用」白名单（屏保 / 网课 App） */
    internal var whitelistNow: Set<String> = emptySet()
    /** 观看计时心跳：上次写盘的开机时刻，以及上次写的是不是「正在计时」（#148） */
    internal var lastBeatAt = 0L
    internal var beatCounting = false
    /** 屏幕是否亮着：TCL 电视「关机未断电」时 PowerManager 仍报 interactive，须结合广播与显示状态 */
    @Volatile internal var screenOn = true
    /** 收到系统关机广播后禁止再拉起全屏学习页或覆盖层唤醒屏幕（ST-002 / GitHub #143） */
    @Volatile internal var shuttingDown = false
    /** 遥控器电源键退出全屏学习页后的退让截止时间（elapsedRealtime），避免下一 tick 立刻重拉 */
    @Volatile internal var powerExitUntil = 0L
    internal var lastStateText = ""
    internal var lastLaunch = 0L
    private var ticks = 0
    private var cpuLock: PowerManager.WakeLock? = null
    internal var screenReceiverRegistered = false
    internal var accessibilityObserver: ContentObserver? = null
    internal var foregroundChannelCreated = false
    internal var launcherPkgCache: String? = null
    internal var launcherClassCache: String? = null
    internal var launcherPkgAt = -1L
    internal var anchor: View? = null
    // 字段名供 HomeNavigationUiRegression 反射读取，禁止改名
    private lateinit var overlay: GateOverlay
    internal val countdown by lazy { CountdownOverlay(this) }
    internal val reminder by lazy { ReminderOverlay(this) }

    internal fun currentOverlay(): GateOverlay = overlay
    internal fun overlayOrNull(): GateOverlay? = if (::overlay.isInitialized) overlay else null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleScreenBroadcast(intent)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try { checkForegroundImpl() } catch (e: Exception) { android.util.Log.e("StudyOnTV", "Screen time check failed", e) }
            // (二改) 每 5 秒落一次计时心跳 + 自检无障碍：断了就写回去（内部有节流，没授权时直接跳过）
            if (++ticks >= 5) {
                ticks = 0
                Prefs.setHeartbeat(this@GateService, System.currentTimeMillis(), wasUsing)
                try { AccessibilityHeal.ensure(this@GateService) } catch (_: Exception) { }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private val mediaTick = object : Runnable {
        override fun run() {
            runMediaTickImpl()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // #166：2GB 内存电视被强杀后重启时 IO 慢，先抢在任何数据库/磁盘操作前调用 startForeground，避免 5 秒超时崩掉
        enterForegroundNotification()
        // (二改) 第一件事就把自唤醒闹钟续上：后面任何一步出错也不能断链
        Revive.rearm(this)
        // (二改) 保持 CPU 不睡死：投影待机/息屏后局域网网页和计时都会停；设备插电，代价可忽略
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StudyOnTV:gate").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { }
        DeviceRuntime.ensure(this)
        PeerDiscovery.start(this, DeviceRuntime.store)
        UninstallGuard.restoreOwnerPolicy(this)
        overlay = GateOverlay(this, GateOverlay.applicationWindowType())
        instance = this
        // 服务重建 = 新的一轮，静音/弹窗不同源的计时从零开始
        AudioController.reset()
        Prefs.setServiceRunning(this, true)
        // 屏幕亮灭与关机广播：用于识别 TCL「关机未断电」及创维等按电源键关机时抑制重拉（ST-002 / ST-112）
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction("android.intent.action.QUICKBOOT_POWEROFF")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenReceiver, filter)
            }
            screenReceiverRegistered = true
        } catch (e: Exception) { Diag.warn("Gate", "cannot register screen receiver: ${e.message}") }
        // (二改) 被杀期间漏掉的时长按 UsageStats 事件补记（后台线程，别卡启动）
        Thread {
            try { UsageBackfill.run(this) } catch (e: Exception) { android.util.Log.e("StudyOnTV", "UsageBackfill failed", e) }
        }.apply { isDaemon = true; name = "usage-backfill" }.start()
        registerAccessibilityObserver()
        MediaPause.recover(this)
        checkOverlayPermissionImpl()
        checkAccessibilityLostImpl()   // 进程被杀后重启，检查无障碍是否被系统清除
        Diag.info("Service", "GateService started via=$startVia")
        // (二改) 留证据：距离上次心跳多久，推测进程被系统杀过后重新拉起
        Prefs.heartbeat(this).takeIf { it > 0 }?.let {
            val gap = (System.currentTimeMillis() - it) / 1000
            if (gap in 8..3600) Diag.info("Service", "距上次心跳 ${gap} 秒，推测进程被系统杀过后重新拉起 via=$startVia")
        }
        Watchdog.serviceStarted(this, startVia)
        Watchdog.schedule(this)
        Watchdog.scheduleAlarm(this)
        // (二改) 被杀期间漏掉的时长由 UsageBackfill（自有心跳补记）负责；上游 WatchGap 补算不再调用，免得重复扣时长
        handler.post(tick)
        handler.postDelayed(mediaTick, 1000)
    }

    /**
     * 监听无障碍开关。小米等固件摘除服务时只写 secure settings、不发广播；
     * 观察这两个 key 可以在系统写入后的毫秒级触发自愈，而不是等 5 秒轮询。
     */
    private fun registerAccessibilityObserver() {
        if (accessibilityObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                GuardSync.onAccessibilitySettingsChanged(this@GateService)
            }
        }
        try {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, observer)
            accessibilityObserver = observer
        } catch (e: Exception) {
            Diag.warn("Gate", "cannot register accessibility observer: ${e.javaClass.simpleName}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        enterForegroundNotification()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 手机上从“最近任务”划掉应用时，部分系统会连带停止服务；2 秒后自动拉起 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Revive.rearm(this)
        scheduleRestart(this, 2000)
        super.onTaskRemoved(rootIntent)
    }

    /** 收到系统低内存回调时立即释放后台缓存的隐藏悬浮窗 WebView，绝不碰当前正在显示或等输入的锁屏。 */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::overlay.isInitialized && overlay.hasCachedWebView &&
            shouldTrimHiddenOverlay(level, overlay.isShowing, InputSupport.active || AnswerInput.isSettling())
        ) {
            runCatching {
                overlay.destroy()
                Diag.info("Gate", "trimmed hidden overlay webview level=$level")
            }
        }
        WatchAccessibilityService.trimHiddenGate(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun onDestroy() {
        try { cpuLock?.release() } catch (_: Exception) { }
        try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
        try { PeerDiscovery.stop() } catch (_: Exception) { }
        if (Prefs.onboarded(this)) scheduleRestart(this, 5000)
        handler.removeCallbacks(tick); handler.removeCallbacks(mediaTick)
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
            screenReceiverRegistered = false
        }
        accessibilityObserver?.let {
            try { contentResolver.unregisterContentObserver(it) } catch (_: Exception) { }
            accessibilityObserver = null
        }
        if (::overlay.isInitialized) overlay.destroy()
        WatchAccessibilityService.hideGate(); countdown.destroy(); reminder.destroy(); updateAnchorImpl(false)
        if (GatePresentation.shouldReleaseAllMuteOnDestroy(Foreground.learningActivity() != null)) {
            MediaPause.releaseAll(this)
        } else {
            MediaPause.release(this)
        }
        instance = null
        Prefs.setServiceRunning(this, false)
        // 仅在非观看态正常退出时清掉心跳；正在观看中被系统清理时保留心跳，供重启后补算
        if (!wasUsing) Prefs.clearWatchBeat(this)
        // (二改) 正常停止前把心跳落准，下次启动补记不会多算；自唤醒闹钟续上
        Prefs.setHeartbeat(this, System.currentTimeMillis(), wasUsing)
        Revive.rearm(this)
        Diag.warn("Service", "GateService destroyed at uptime=${SystemClock.uptimeMillis() / 1000}s")
        super.onDestroy()
    }

    companion object {
        /** 一个监控能力都没有时，持续这么久才提示家长（避免刚开机 / 刚装完就弹） */
        internal const val CAPABILITY_GRACE_MS = 300_000L
        // 字段名供 HomeNavigationUiRegression 反射读取，禁止改名
        @Volatile private var instance: GateService? = null
        /** (二改) 当前识别前台应用的方式：无障碍 / 使用情况 / 仅悬浮窗 / 未监控 */
        @Volatile var monitorMode: String = ""
        /** (二改) 诊断：当前前台应用和是否在计时，显示在电视页右上角 */
        @Volatile var diag: String = ""
        private val history = java.util.ArrayDeque<Pair<Long, String>>()
        /** (二改) 计算计时暂停原因并更新诊断文本，状态变化时记入 history；返回新的 stateText。 */
        fun noteDiag(
            pkg: String?, wasUsing: Boolean, awake: Boolean, monitoring: Boolean,
            ownForeground: Boolean, canOverlay: Boolean, free: Boolean,
            statusReason: String, lastStateText: String,
            exempt: (String, Boolean) -> Boolean
        ): String {
            val why = when {
                !awake -> "息屏或锁屏"
                !monitoring -> "无监控权限"
                ownForeground -> "在本应用内"
                pkg == null -> if (canOverlay) "" else "无前台信息"
                free -> "家长遥控解锁中"
                exempt(pkg.orEmpty(), true) -> if (exempt(pkg.orEmpty(), false)) "系统应用" else "在桌面"
                statusReason.isNotEmpty() -> "需要先答题"
                else -> ""
            }
            diag = (pkg ?: "未知") + if (wasUsing) " · 计时中" else " · 暂停（" + why + "）"
            val stateText = monitorMode + " · " + diag
            if (stateText != lastStateText) note(stateText)
            return stateText
        }
        /** (二改) 记一条状态变化给家长后台“计时诊断”看，最多留 60 条 */
        @Synchronized fun note(text: String) {
            history.addFirst(System.currentTimeMillis() to text)
            while (history.size > 60) history.removeLast()
        }
        @Synchronized fun historyJson(): org.json.JSONArray {
            val a = org.json.JSONArray()
            for ((t, x) in history) a.put(org.json.JSONObject().put("ts", t).put("text", x))
            return a
        }
        @Volatile private var startVia = "app"

        /** 孩子最近真正在用的受控应用：答题解锁后用它还原画面（#68 / #74） */
        @Volatile private var lastActivePackage: String? = null
        fun rememberActive(pkg: String) { lastActivePackage = pkg }
        fun rememberedActive(): String? = lastActivePackage
        val running: Boolean get() = instance != null
        /** (二改) 自唤醒闹钟判断服务是否存活 */
        fun isRunning(): Boolean = instance != null

        fun start(context: Context) {
            val intent = Intent(context, GateService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        /** 不抛异常的启动：后台启动前台服务在 Android 12+ 可能被拒绝（有悬浮窗 / 无障碍权限时通常允许） */
        fun ensureRunning(context: Context, via: String = "") {
            if (instance != null || !Prefs.onboarded(context)) return
            if (via.isNotEmpty()) startVia = via
            try { start(context) } catch (e: Exception) { android.util.Log.w("StudyOnTV", "GateService restart refused", e) }
        }

        fun scheduleRestart(context: Context, delayMs: Long) {
            try {
                val intent = Intent(context, GateService::class.java)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pending = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(context, 7, intent, flags)
                    else PendingIntent.getService(context, 7, intent, flags)
                val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                alarm.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, pending)
            } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot schedule restart", e) }
        }

        fun hasGate(): Boolean = WatchAccessibilityService.hasGate() || instance?.overlay?.isShowing == true
        fun presentedOverlay(): Boolean = instance?.overlay?.presenting() == true
        fun showNavigationBlocked(): Boolean = instance?.overlay?.showNavigationBlocked() == true

        /** 仅在悬浮窗未显示且未挂起等待填空输入时，才允许在系统内存紧张阶段立即销毁缓存 WebView。 */
        internal fun shouldTrimHiddenOverlay(
            trimLevel: Int,
            overlayShowing: Boolean,
            inputActive: Boolean
        ): Boolean = !overlayShowing && !inputActive && trimLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW

        /** 家长面板里的能力自检；不依赖服务是否在运行 */
        fun diagnostics(context: Context): org.json.JSONObject = buildGateDiagnostics(context, instance)

        fun hideGates() {
            Handler(Looper.getMainLooper()).post { instance?.overlay?.hide(); WatchAccessibilityService.hideGate() }
        }

        fun onOwnActivityResumed(isLearningActivity: Boolean = false, isMultiWindow: Boolean = false) {
            if (isMultiWindow) {
                // 分屏或小窗态下自家页面只占半屏，不能把满屏锁屏覆盖层隐藏掉，改为立即重评门卫状态
                if (InputSupport.active) {
                    Handler(Looper.getMainLooper()).post {
                        instance?.overlay?.suspend(); WatchAccessibilityService.suspendGate()
                    }
                } else {
                    refreshNow()
                }
                return
            }
            SystemSettingsGuard.revoke()
            if (isLearningActivity) {
                instance?.let { service ->
                    service.fullscreenConfirmed = true
                    if (service.gateFailures == 0) service.lastGate = 0L
                }
            }
            Handler(Looper.getMainLooper()).post {
                if (InputSupport.active) { instance?.overlay?.suspend(); WatchAccessibilityService.suspendGate() }
                else { instance?.overlay?.hide(); WatchAccessibilityService.hideGate() }
            }
        }

        /** 安装更新时放行系统安装确认页 2 分钟，避免闸门盖住安装按钮 */
        fun allowInstallPage() {
            instance?.let { service ->
                SystemSettingsGuard.grant()
                service.wasUsing = false
            }
            hideGates()
        }

        fun openingSystemPage(parentAuthorized: Boolean = false) {
            if (parentAuthorized) AdminAuth.markVerified()
            instance?.let { service ->
                val canIdentify = WatchAccessibilityService.connected || Foreground.hasUsageAccess(service)
                val status = DeviceRuntime.learning.status()
                val unlimited = status.optJSONObject("override")?.optString("mode") == "indefinite"
                val config = DeviceRuntime.store.config()
                val settingsLocked = config.optBoolean("supervisionEnabled", true) && !unlimited &&
                    config.optBoolean("blockSettingsDuringControl", true)
                if (!parentAuthorized && !AdminAuth.recentlyVerified() && canIdentify && settingsLocked) return
                SystemSettingsGuard.grant()
                service.wasUsing = false
            }
            hideGates()
        }

        /** 遥控器电源/休眠键退出全屏学习页时通知门卫进入短暂退让期（ST-002 / #143） */
        fun onPowerKeyExit(graceMs: Long = GatePresentation.POWER_EXIT_GRACE_MS) {
            instance?.let { service ->
                service.powerExitUntil = SystemClock.elapsedRealtime() + graceMs.coerceAtLeast(0L)
                service.wasUsing = false
            }
            hideGates()
        }

        /** 遥控操作后立即重新检查，不等下一秒；锁定时去掉 1.8 秒的防抖 */
        fun refreshNow() {
            instance?.handler?.post { instance?.lastGate = 0L; instance?.checkForegroundImpl() }
        }

        fun onForegroundChanged(context: Context, pkg: String?) {
            instance?.handler?.post { instance?.checkForegroundImpl() }
        }

        /** 在设备屏幕上弹出家长提醒浮层；无悬浮窗权限或服务未起时降级为 Toast。 */
        fun showReminder(context: Context, message: String, durationSeconds: Int): String {
            var shownVia = "toast"
            val latch = java.util.concurrent.CountDownLatch(1)
            val main = Handler(Looper.getMainLooper())
            main.post {
                try {
                    val service = instance
                    shownVia = if (service != null) {
                        service.reminder.show(message, durationSeconds)
                    } else {
                        ReminderOverlay(context.applicationContext).show(message, durationSeconds)
                    }
                } catch (e: Exception) {
                    Diag.warn("Reminder", "showReminder failed: ${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    latch.countDown()
                }
            }
            try { latch.await(2, java.util.concurrent.TimeUnit.SECONDS) } catch (_: InterruptedException) { }
            return shownVia
        }

        fun restrictedAppInfo(context: Context): org.json.JSONObject? {
            val service = instance ?: return null
            val pkg = if (service.appRestrictedNow) service.restrictedAppPackage else null
            if (pkg.isNullOrEmpty()) return null
            return org.json.JSONObject()
                .put("package", pkg)
                .put("name", AppAccessPolicy.appLabel(context, pkg))
        }
    }
}

/**
 * (二改) 极米等投影看视频时画面常走硬件图层，悬浮窗会被盖在下面看不见，
 * 所以悬浮窗挂上后 1.5 秒，再把拦截页作为 Activity 拉到前台兜底。
 */
internal fun GateService.forkGateFallback(now: Long, gateReason: String) {
    if (Foreground.learningActivity() != null || now - lastLaunch <= 5000) return
    lastLaunch = now
    handler.postDelayed({
        try {
            if (DeviceRuntime.learning.status().optString("reason").isNotEmpty() || gateReason == "settings") {
                startActivity(Intent(this, GateActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("reason", gateReason))
            }
        } catch (_: Exception) { }
    }, 1500)
}
