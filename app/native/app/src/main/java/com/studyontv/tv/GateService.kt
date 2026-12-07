package com.studyontv.tv

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.min

class GateService : Service() {
    internal val handler = Handler(Looper.getMainLooper())
    private var lastTick = SystemClock.elapsedRealtime()
    // 上游 v0.5.8+ 的监控循环（GateMonitorLoop/GateScreenState）按名字读这两个字段
    internal var lastTickElapsed = lastTick
    internal var lastTickUptime = SystemClock.uptimeMillis()
    @Volatile internal var wasUsing = false
    internal var lastStateText = ""
    internal var lastGate = 0L
    private var lastLaunch = 0L
    internal var lastFallbackNotify = 0L
    internal var lastFallbackActivityAt = 0L
    /** 上一次主动改用全屏学习页的时间（#122），避免 1.8 秒防抖内重复 startActivity */
    @Volatile internal var lastFullscreenAt = 0L
    @Volatile internal var gateFailures = 0
    @Volatile internal var lastGateError = ""
    @Volatile internal var lastGateErrorAt = -1L
    /** 上一轮 tick 的状态：mediaTick / diagnostics 用它做「静音是否同源」的纯函数判定 */
    @Volatile internal var freeNow = false
    @Volatile internal var gateExpectedNow = false
    @Volatile internal var settingsBlockedNow = false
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
    internal var screenReceiverRegistered = false
    internal var accessibilityObserver: ContentObserver? = null
    internal var foregroundChannelCreated = false
    internal var launcherPkgCache: String? = null
    internal var launcherClassCache: String? = null
    internal var launcherPkgAt = -1L
    internal var anchor: View? = null
    // 字段名供 HomeNavigationUiRegression 反射读取，禁止改名
    internal lateinit var overlay: GateOverlay
    internal val countdown by lazy { CountdownOverlay(this) }

    internal fun currentOverlay(): GateOverlay = overlay
    internal fun overlayOrNull(): GateOverlay? = if (::overlay.isInitialized) overlay else null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleScreenBroadcast(intent)
        }
    }
    private val systemSettingsPackage by lazy {
        packageManager.resolveActivity(Intent(android.provider.Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
    }
    private var ticks = 0
    private var cpuLock: PowerManager.WakeLock? = null
    private val tick = object : Runnable {
        override fun run() {
            try { checkForeground() } catch (e: Exception) { android.util.Log.e("StudyOnTV", "Screen time check failed", e) }
            // 每 5 秒落一次计时心跳：电视内存小，进程随时会被系统杀掉，重启后靠它算漏掉的时长
            if (++ticks >= 5) {
                ticks = 0
                Prefs.setHeartbeat(this@GateService, System.currentTimeMillis(), wasUsing)
                // 顺带自检无障碍：断了就写回去（内部有 20 秒节流，没授权时直接跳过）
                try { AccessibilityHeal.ensure(this@GateService) } catch (_: Exception) { }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun checkForeground() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastTick
        lastTick = now
        lastTickElapsed = now
        lastTickUptime = SystemClock.uptimeMillis()
        val config = DeviceRuntime.store.config()
        if (!config.optBoolean("supervisionEnabled", true)) {
            // 纯刷题背诵模式下不拦截其他应用、不锁系统设置、不静音，也不提醒缺少悬浮窗权限
            wasUsing = false
            freeNow = true
            gateExpectedNow = false
            settingsBlockedNow = false
            beatWatch(false)
            hideAll()
            countdown.hide()
            if (MediaPause.active) MediaPause.releaseAll(this)
            AudioController.syncLearningActivity(true, false)
            try { WatchAccessibilityService.setHomeFilter(false) } catch (_: Exception) { }
            trackCapability(true, now)
            return
        }
        if (wasUsing) DeviceRuntime.learning.consume(elapsed)
        val canOverlay = OverlayAccess.canDraw(this)
        if (!canOverlay) overlay.hide()
        val status = DeviceRuntime.learning.status()
        val free = status.optBoolean("free")
        val unlimited = status.optJSONObject("override")?.optString("mode") == "indefinite"
        if (InputSupport.active) {
            wasUsing = false
            beatWatch(false)
            overlay.suspend(); WatchAccessibilityService.suspendGate()
            countdown.hide()
            return
        }
        if (SystemSettingsGuard.active(now)) { settingsBlockedNow = false; freeNow = free; wasUsing = false; beatWatch(false); hideAll(); countdown.hide(); if (MediaPause.active) releaseMuteWithoutGate("settings"); return }
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val locked = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        val awake = power.isInteractive && !locked && screenOn && displayOn() && !shuttingDown
        if (lastAwake != awake) { DeviceRuntime.learning.awake(awake); lastAwake = awake }
        val monitoring = canOverlay || WatchAccessibilityService.connected || Foreground.hasUsageAccess(this)
        monitorMode = when {
            WatchAccessibilityService.connected -> "无障碍"
            Foreground.hasUsageAccess(this) -> "使用情况"
            canOverlay -> "仅悬浮窗"
            else -> "未监控"
        }
        // #17 次要项：新装机一个监控权限都没有时，不能一声不响（连续 5 分钟才提示一次）
        trackCapability(monitoring, now)
        // 自家 Activity（学习页 / 家长设置 / 引导页）在前台时不计时也不拦截。
        // Foreground.current() 保证不会返回本应用包名，所以这里单独判定。
        val ownForeground = Foreground.hasResumedActivity()
        val pkg = Foreground.current(this)
        foregroundPackage = pkg
        ownActivityForeground = ownForeground
        monitoringNow = monitoring
        // 不计时白名单：系统屏保、网课 App 在前台时既不扣时长，也不弹题 / 静音。
        whitelistNow = WatchWhitelist.of(DeviceRuntime.store.config())
        val whitelistedNow = pkg != null && whitelistNow.contains(pkg)
        // 记住孩子正在用的应用，解锁后用它「回到原画面」（issue #68 / #74）
        if (pkg != null && pkg != packageName && !exempt(pkg, false)) rememberActive(pkg)
        // With only overlay permission, use awake time outside our own activities.
        // 桌面包名 == 首页包名的机型（海信 VIDAA 聚好看）：看片时前台仍是“桌面”包，
        // 此时用系统播放状态兜底，否则永远不扣时间、到点也不弹题（issue #66）。
        // #93 / #17：识别不到前台应用（pkg == null）时一律按亮屏时间计时。以前只有
        // 「仅有悬浮窗权限」才这样兜底，有使用情况 / 无障碍权限却拿到 null 时会静默停止计时，
        // 表现就是「显示还有 10 分钟却永远不减少、到点也不弹」。孩子在学习页时走 ownForeground。
        val active = awake && monitoring && !ownForeground && !whitelistedNow && when {
            pkg == null -> true
            !exempt(pkg) -> true
            else -> launcherPlaying(pkg) || (pkg != packageName && (pkg == launcherPackage() || Foreground.isTransient(pkg)) &&
                DeviceRuntime.store.config().optBoolean("trafficAssistEnabled") && PlaybackTraffic.playing(this))
        }
        if (SystemSettingsGuard.tamperActive()) SystemSettingsGuard.syncForeground(this, pkg, now)
        val settingsBlocked = SystemSettingsGuard.blocked(
            context = this,
            awake = awake,
            monitoring = monitoring,
            unlimited = unlimited,
            pkg = pkg,
            blockSettings = config.optBoolean("blockSettingsDuringControl", true),
            recentlyVerified = AdminAuth.recentlyVerified(),
            now = now
        )
        settingsBlockedNow = settingsBlocked
        val effectiveFree = free && !settingsBlocked
        freeNow = effectiveFree
        if (effectiveFree && MediaPause.active) MediaPause.releaseAll(this)
        // 手机 / 平板的桌面本身不是内容页：到点后仍然允许孩子回到桌面挑应用，
        // 否则桌面先被拦住，「不计时白名单」里的应用根本点不进去（用户反馈）。
        // 注意：只能匹配真正的桌面包名，绝不能用 exempt(pkg) 把系统设置 / 应用管理也当成桌面而每秒 hideAll()。
        val mobileHome = !settingsBlocked && pkg != null && !DeviceBridge.isTv(this) &&
            (pkg == launcherPackage() || Foreground.isLauncher(pkg)) && !launcherPlaying(pkg)
        val exemptNonSettings = !settingsBlocked && pkg != null && exempt(pkg, false)
        val protecting = awake && monitoring && !ownForeground && !whitelistedNow && !mobileHome && !exemptNonSettings
        val reason = status.getString("reason")
        val gateReason = if (settingsBlocked) "settings" else reason
        val pendingFeedback = DeviceRuntime.store.get("review_feedback").isNotEmpty()
        val practice = config.optString("playMode") == "practice"
        // 一次 tick 内统一口径：什么情况下应该有 Gate（静音与弹窗共用这个判断）
        gateExpectedNow = settingsBlocked || (!free && !whitelistedNow && !mobileHome && !exemptNonSettings && (gateReason.isNotEmpty() || pendingFeedback || practice))
        val feedbackVisible = !free && hasGate() && pendingFeedback
        AudioController.syncLearningActivity(effectiveFree, gateExpectedNow)
        wasUsing = active && !free && reason.isEmpty() && !feedbackVisible
        // (二改) 状态诊断:显示在电视页右上角,并记进家长后台“计时诊断”
        val why = when {
            !awake -> "息屏或锁屏"
            !monitoring -> "无监控权限"
            ownForeground -> "在本应用内"
            pkg == null -> if (canOverlay) "" else "无前台信息"
            free -> "家长遥控解锁中"
            exempt(pkg) -> if (exempt(pkg, false)) "系统应用" else "在桌面"
            reason.isNotEmpty() -> "需要先答题"
            feedbackVisible -> "答题反馈页"
            else -> ""
        }
        diag = (pkg ?: "未知") + if (wasUsing) " · 计时中" else " · 暂停（" + why + "）"
        val stateText = monitorMode + " · " + diag
        if (stateText != lastStateText) { lastStateText = stateText; note(stateText) }
        beatWatch(wasUsing)
        if (!awake || !monitoring || mobileHome || (!settingsBlocked && (ownForeground || (reason.isEmpty() && !feedbackVisible) || exemptNonSettings))) hideAll()
        // 冷启动校时后新一天的免费额度到账，收起先前为旧额度弹出的全屏页。
        if (awake && !gateExpectedNow && status.optBoolean("canExit") && status.optLong("freeQuotaSeconds") > 0) {
            val gateActivity = Foreground.learningActivity() as? GateActivity
            val launchReason = gateActivity?.intent?.getStringExtra("reason")
            if (!launchReason.isNullOrEmpty() && launchReason != "settings") gateActivity?.finish()
        }
        // #162：无障碍按键过滤只在学习页真的要拦 Home / 任务键时打开，平时关掉，
        // 否则海信 VIDAA 这类固件的系统音量条会从厂商面板退回 AOSP 白卡片。
        try { WatchAccessibilityService.setHomeFilter(LearningNavigation.shouldBlockHome()) } catch (_: Exception) { }
        val snapshot = "reason=$gateReason free=$free awake=$awake screen=$screenOn monitoring=$monitoring own=$ownForeground pkg=$pkg cls=${pkg?.let { Foreground.currentClass(it) }} active=$active gate=${hasGate()} overlay=$canOverlay mute=${MediaPause.active} failures=$gateFailures"
        if (snapshot != lastDiag) { lastDiag = snapshot; Diag.info("Gate", snapshot) }
        if (now - lastTelemetryCheckAt >= 1_800_000L) {
            lastTelemetryCheckAt = now
            Diag.uploadRuntimeLogsIfDue(this)
        }
        val state = GateTickState(now, free, awake, screenOn, monitoring, canOverlay, ownForeground, pkg,
            gateExpectedNow, gateReason, settingsBlocked, active, protecting)
        ensureGateVisible(state)
        // #110：静音必须由「真的弹出来了」背书——弹窗失败或被收起后立刻解除静音，
        // 否则出现「视频被静音了，却没人来答题」。
        if (MediaPause.active && !muteBackedByVisibleGate()) releaseMuteWithoutGate("foreground")
        updateCountdown(status, state)
    }

    /**
     * 观看计时心跳（#148）。进程被固件强杀时 onDestroy 不会执行，只能靠最后一次心跳估算漏掉的时长，
     * 所以计时中每 5 秒同步落盘一次；停止计时时立刻写一次 inactive，避免关机待机被补扣。
     */
    private fun beatWatch(counting: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!WatchGap.beatDue(lastBeatAt, now, counting, alreadyInactive = !beatCounting && lastBeatAt > 0)) return
        lastBeatAt = now
        beatCounting = counting
        Prefs.setWatchBeat(this, Prefs.WatchBeat(counting, System.currentTimeMillis(), now, SystemClock.uptimeMillis()))
    }

    /**
     * 上次进程没走正常退出时，把被杀期间醒着的时间补扣回来（#148）。
     * 只在屏幕亮着、且空档在 [WatchGap] 的保守范围内才补；补完立即清掉心跳，防止重复补算。
     */
    private fun recoverWatchGap() {
        val beat = Prefs.watchBeat(this) ?: return
        Prefs.clearWatchBeat(this)
        lastBeatAt = 0L
        beatCounting = false
        if (!beat.active) return
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (!power.isInteractive) return
        val gap = WatchGap.recoverMs(beat.elapsed, beat.uptime, SystemClock.elapsedRealtime(), SystemClock.uptimeMillis())
        if (gap <= 0L) return
        DeviceRuntime.learning.consumeRecovered(gap)
        Diag.warn("Gate", "进程被杀期间补算观看时长 ${gap / 1000} 秒（上次心跳 ${(System.currentTimeMillis() - beat.at) / 1000} 秒前）")
    }

    /**
     * 确保 Gate 真的被弹出来（issue #110）。
     *
     * 与旧实现的三点区别：
     * 1. `addView` 成功但窗口 0 尺寸 / 不可见也算失败（部分电视会接受窗口却不显示）；
     * 2. 失败后按 2s → 3s → 5s → 10s（上限）退避重试，不会因为成功路径的 1.8s 防抖
     *    或 10s 兜底通知节流把重试吞掉；
     * 3. 失败时全屏 Activity 每次都试一把（SINGLE_TOP 去重），通知单独节流 10s。
     */
    private fun ensureGateVisible(state: GateTickState) {
        val now = state.at
        val gateReason = state.gateReason
        val canOverlay = state.canOverlay
        val protecting = state.protecting
        val settingsBlocked = state.settingsBlocked
        // attach 了却一直不可见：不能算「已弹出」，当作失败并重试（hide 会解除静音）；连续失败达到阈值直接降级全屏 Activity
        if (overlay.isShowing && !overlay.presenting(now)) {
            lastGateError = overlay.lastError.ifEmpty { "overlay attached but not visible kind=${overlay.lastErrorKind}" }
            lastGateErrorAt = now
            gateFailures++
            Diag.warn("Gate", "overlay attached but never visible (attempt=$gateFailures) $lastGateError → hide and retry")
            // 用 hide 而不是 destroy：保留 WebView 供 60 秒内下次弹出复用，避免每几秒重建一次
            overlay.hide()
            if (gateFailures >= 2 && (protecting || settingsBlocked) && gateReason.isNotEmpty()) {
                fallbackToActivity(now, gateReason)
                return
            }
        }
        if (WatchAccessibilityService.hasGate() && !WatchAccessibilityService.presentedGate(now)) {
            lastGateError = WatchAccessibilityService.lastGateError()
            lastGateErrorAt = now
            gateFailures++
            Diag.warn("Gate", "accessibility gate attached but never visible (attempt=$gateFailures) $lastGateError → hide and retry")
            WatchAccessibilityService.hideGate()
            if (gateFailures >= 2 && (protecting || settingsBlocked) && gateReason.isNotEmpty()) {
                fallbackToActivity(now, gateReason)
                return
            }
        }
        // 只有真正校验可见后才清零失败计数（不能在 overlay.show() 刚 addView 返回 true 时就清零）
        val gateVerifiedVisible = (overlay.isShowing && overlay.verifiedVisible) ||
            (WatchAccessibilityService.hasGate() && WatchAccessibilityService.presentedGate(now) &&
                now - lastGate >= GatePresentation.VISIBILITY_GRACE_MS)
        if (gateVerifiedVisible && gateFailures > 0) {
            Diag.info("Gate", "gate verified visible after $gateFailures failed attempts reason=$gateReason")
            gateFailures = 0
            lastGateError = ""
            lastGateErrorAt = -1L
        }
        // 全屏学习页已经在前台 = 已经弹出来了（SDK<26 的老盒子走的就是这条路），
        // 不要再每 2 秒重复拉起 / 重复写日志。
        if (Foreground.learningActivity() != null) {
            if (gateFailures > 0) Diag.info("Gate", "gate 已由全屏学习页展示，重置 $gateFailures 次失败记录")
            gateFailures = 0
            lastGateError = ""
            lastGateErrorAt = -1L
            return
        }
        // #122 海信 VIDAA：普通悬浮窗能 addView、能分配 buffer，却被硬件视频层压住，
        // WindowManager / SurfaceFlinger / View.isShown 全都看不出来，自检永远是「可见」。
        // 这种情况不再相信探针，改走全屏学习页。两种触发：
        //   1. 家长勾选「强制使用全屏学习页」；
        //   2. 悬浮窗权限只靠 addView 探针成立（固件 AppOps 不忠实），且暂停时确实有音频在播
        //      —— 也就是「画面上正放着视频」，正是会被压住的那个场景。
        // 关机态或遥控器电源键退让宽限期内禁止拉起全屏页或覆盖层，避免打断关机/唤醒屏幕（ST-002 / #143）
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (!GatePresentation.fullscreenLaunchAllowed(power.isInteractive, screenOn, shuttingDown, now, powerExitUntil)) {
            return
        }
        val shouldShow = (protecting || settingsBlocked) && gateReason.isNotEmpty()
        val forcedFullscreen = DeviceRuntime.store.config().optBoolean("forceFullscreenGate", false)
        val preferFullscreen = GatePresentation.preferFullscreen(
            forcedFullscreen, OverlayAccess.probeOnly(this), MediaPause.lastPauseHadAudio)
        when (GatePresentation.fullscreenDecision(preferFullscreen, shouldShow, now, lastGate, lastFullscreenAt)) {
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN -> return
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN -> {
                if (openFullscreenGate(gateReason, forcedFullscreen)) {
                    lastFullscreenAt = now
                    lastGate = now
                    hideAll()
                    return
                }
            }
            GatePresentation.FullscreenDecision.USE_OVERLAY -> Unit
        }
        if (!shouldShow || hasGate()) return
        val delay = if (gateFailures > 0) GatePresentation.failureRetryDelayMs(gateFailures) else GatePresentation.VISIBLE_RETRY_MS
        if (now - lastGate <= delay) return
        lastGate = now
        // 斐讯 T1 等 SDK < 26 的超老盒子悬浮 WebView 易黑屏，优先走全屏 Activity。
        // 悬浮窗有权限时：无障碍覆盖层 → 悬浮 WebView；无权限时直接兜底 GateActivity（#49）。
        val shown = try {
            if (Build.VERSION.SDK_INT < 26) false
            else if (canOverlay) WatchAccessibilityService.showGate(gateReason) || overlay.show(gateReason)
            else WatchAccessibilityService.showGate(gateReason)  // 无悬浮窗时无障碍仍可用
        } catch (e: Exception) {
            lastGateError = "showGate ${e.javaClass.simpleName}: ${e.message ?: ""}"
            Diag.error("Gate", "gate show crashed", e)
            false
        }
        if (shown) {
            // addView 成功不代表窗口真正可见；等 overlay.presenting(now) / verifiedVisible 通过后再清零 gateFailures
            // (二改) 极米等投影看视频时画面常走硬件图层,悬浮窗会被盖在下面看不见,
            // 所以悬浮窗挂上后 1.5 秒,再把拦截页作为 Activity 拉到前台(有可见窗口时系统才允许从后台启动 Activity)
            if (Foreground.learningActivity() == null && now - lastLaunch > 5000) {
                lastLaunch = now
                handler.postDelayed({
                    try {
                        if (DeviceRuntime.learning.status().optString("reason").isNotEmpty() || gateReason == "settings") {
                            startActivity(Intent(this@GateService, GateActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                .putExtra("reason", gateReason))
                        }
                    } catch (_: Exception) { }
                }, 1500)
            }
            return
        }
        gateFailures++
        lastGateErrorAt = now
        // 注意：失败原因必须在本次尝试之后取，旧实现先打日志再取 overlay.lastError，
        // 日志里永远是上一次（或空）的原因。
        lastGateError = GatePresentation.describeShowFailure(
            canDraw = canOverlay,
            accessibility = WatchAccessibilityService.connected,
            windowType = GateOverlay.applicationWindowType(),
            overlayError = overlay.lastError.ifEmpty { "kind=${overlay.lastErrorKind}" },
            api = Build.VERSION.SDK_INT)
        Diag.warn("Gate", "cannot show gate attempt=$gateFailures reason=$gateReason retry=${GatePresentation.failureRetryDelayMs(gateFailures)}ms $lastGateError")
        // 静音与弹窗同源：弹窗没弹出来就不许继续静音
        if (MediaPause.active) {
            Diag.warn("Audio", "gate not shown → release mute (owners=${MediaPause.ownerCount})")
            MediaPause.releaseAll(this)
        }
        fallbackToActivity(now, gateReason)
    }

    /**
     * #17 次要项：悬浮窗 / 无障碍 / 使用情况访问全部缺失时，计时和拦截都不会生效。
     * 旧实现只在「曾经授权过悬浮窗又被系统撤回」时发通知，新装机完全没权限时一声不响，
     * 家长以为管控在工作。这里连续 [CAPABILITY_GRACE_MS] 没有任何监控能力才提示一次（可点击去授权），
     * 权限恢复后清除通知并重新允许下一次提示。
     */
    private fun trackCapability(monitoring: Boolean, now: Long) {
        if (monitoring) {
            capabilityMissingSince = -1L
            if (capabilityMissingNotified) {
                capabilityMissingNotified = false
                try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(1006) } catch (_: Exception) { }
                Diag.info("Gate", "监控权限已恢复，清除「缺少权限」提示")
            }
            return
        }
        if (capabilityMissingSince < 0) { capabilityMissingSince = now; return }
        if (capabilityMissingNotified || now - capabilityMissingSince < CAPABILITY_GRACE_MS) return
        if (!Prefs.onboarded(this)) return
        capabilityMissingNotified = true
        Diag.warn("Gate", "no capability: 悬浮窗/无障碍/使用情况访问全部缺失 → 计时与拦截都不会生效，已提示家长")
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "sotv_gate_alert"
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(channelId, "学习提醒", NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(this, 6, Intent(this, OnboardingActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
            manager.notify(1006, builder.setContentTitle("使用时间管理还没生效")
                .setContentText("缺少悬浮窗权限，计时和答题拦截都不会生效，请点此开启")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
                .setAutoCancel(true).setOnlyAlertOnce(true).build())
        } catch (e: Exception) { Diag.error("Gate", "cannot notify missing capability", e) }
    }

    /**
     * 主动改用全屏学习页展示 Gate（#122 海信 VIDAA）。
     *
     * 与 [fallbackToActivity] 的区别：这是「悬浮窗存在但看不见」的场景，不是失败兜底，
     * 所以不增加失败计数、不解除静音、也不发「没能弹出」的通知——学习页起来后
     * [gateShown] 会通过 [Foreground.learningActivity] 认定已展示。
     *
     * @return false 表示连 Activity 都拉不起来，调用方应继续走原来的悬浮窗路径。
     */
    private fun openFullscreenGate(gateReason: String, forced: Boolean): Boolean = try {
        val now = SystemClock.elapsedRealtime()
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (!GatePresentation.fullscreenLaunchAllowed(power.isInteractive, screenOn, shuttingDown, now, powerExitUntil)) {
            Diag.info("Gate", "跳过全屏学习页拉起（关机或电源键退让期 interactive=${power.isInteractive} screenOn=$screenOn shuttingDown=$shuttingDown）")
            false
        } else {
            lastFallbackActivityAt = now
            startActivity(Intent(this, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("reason", gateReason))
            Diag.info("Gate", if (forced) "家长已开启强制全屏学习页，跳过悬浮窗 reason=$gateReason"
            else "悬浮窗可能被视频层压住（探针权限+正在播放视频），改用全屏学习页 reason=$gateReason")
            true
        }
    } catch (e: Exception) {
        lastGateError = "fullscreen startActivity=${e.javaClass.simpleName}: ${e.message ?: ""}"
        Diag.warn("Gate", "cannot open fullscreen gate: $lastGateError")
        false
    }

    /** 悬浮层 / 无障碍覆盖层都失败时的最后手段：全屏学习页 + 可点击通知 */
    private fun fallbackToActivity(now: Long, gateReason: String) {
        // 自己已经在全屏学习页上时不再重复拉起（否则会每 10 秒重置一次答题）。
        // 但只有在学习页真的在前台时才算，不能因为 hasGate() 之类的残留标记把兜底挡掉。
        if (Foreground.learningActivity() == null) {
            lastFallbackActivityAt = now
            try {
                startActivity(Intent(this, GateActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("reason", gateReason))
                Diag.info("Gate", "gate fallback activity started reason=$gateReason")
            } catch (e: Exception) {
                lastGateError += " startActivity=${e.javaClass.simpleName}: ${e.message ?: ""}"
                Diag.error("Gate", "cannot open gate activity", e)
            }
        }
        if (now - lastFallbackNotify > 10_000) {
            lastFallbackNotify = now
            notifyGateFallback(gateReason)
        }
    }

    /** Gate 是不是真的在屏幕上（悬浮层与无障碍覆盖层均须通过可见性校验，或全屏学习页在前台） */
    private fun gateShown(): Boolean = GatePresentation.gateVisible(
        accessibilityGate = WatchAccessibilityService.presentedGate(),
        overlayPresenting = overlay.presenting(),
        learningActivity = Foreground.learningActivity() != null,
        gateExpected = gateExpectedNow,
        fallbackPending = lastFallbackActivityAt > 0 && SystemClock.elapsedRealtime() - lastFallbackActivityAt < GatePresentation.FALLBACK_GRACE_MS)

    /** 静音是否允许：只有 Gate 真的可见（或答题输入页在前台）才允许持续静音/暂停 */
    private fun muteBackedByVisibleGate(): Boolean = AudioController.allowed(gateShown(), freeNow)

    /** 静音与弹窗不同源：立即解除静音，并在诊断里留下可读的一笔（issue #110） */
    private fun releaseMuteWithoutGate(source: String) =
        AudioController.releaseWithoutGate(this, source, gate = hasGate(), visible = overlay.verifiedVisible,
            gateFailures = gateFailures, lastGateError = lastGateError)

    /** 看电视期间在画面右上角显示剩余分钟数；不在看电视 / 拦截中 / 自由时段 / 家长解锁时隐藏 */
    private fun updateCountdown(status: org.json.JSONObject, state: GateTickState) {
        val active = state.active
        val free = state.free
        val canOverlay = state.canOverlay
        val awake = state.awake
        val monitoring = state.monitoring
        val ownForeground = state.ownForeground
        val settingsBlocked = state.settingsBlocked
        val pkg = state.foregroundPackage
        val now = SystemClock.elapsedRealtime()
        if (active) { countdownActiveAt = now; countdownPackage = pkg }
        // 同一播放器短暂缓冲时保留角标，切换应用、关屏或进入管控页仍立即隐藏。
        val recentlyActive = countdownActiveAt >= 0 && now - countdownActiveAt < 12_000 && pkg == countdownPackage
        val seconds = status.optLong("remainingSeconds") + status.optLong("freeQuotaSeconds")
        val show = DeviceRuntime.store.config().optBoolean("showCountdown", true) && canOverlay && awake &&
            monitoring && !ownForeground && !settingsBlocked && (pkg == null || !exempt(pkg, false)) &&
            (active || recentlyActive) && !free && status.optString("reason").isEmpty() &&
            status.optJSONObject("override") == null && seconds > 0 && !hasGate()
        if (show) countdown.update(seconds) else {
            countdown.hide()
            countdownActiveAt = -1L
            countdownPackage = null
        }
    }

    // Only dismisses the gate (overlay window / accessibility layer). The countdown badge is
    // driven separately by updateCountdown() every tick; hiding it here as well would remove
    // and re-add its window on every tick, which is what caused the per-second flicker.
    private fun hideAll() { overlay.hide(); WatchAccessibilityService.hideGate() }

    private val mediaTick = object : Runnable {
        override fun run() {
            runMediaTickImpl()
            handler.postDelayed(this, 1000)
        }
    }

    private fun checkOverlayPermission() {
        val now = SystemClock.elapsedRealtime()
        if (lastOverlayCheckAt >= 0 && now - lastOverlayCheckAt < 60_000L) return
        lastOverlayCheckAt = now
        val supervisionEnabled = try { DeviceRuntime.store.config().optBoolean("supervisionEnabled", true) } catch (_: Exception) { true }
        val p = getSharedPreferences("sotv", MODE_PRIVATE)
        val wasGranted = p.getBoolean("overlay_was_granted", false)
        val granted = GateOverlay.canDraw(this)
        if (granted && !wasGranted) {
            p.edit().putBoolean("overlay_was_granted", true).apply()
        }
        when (GatePresentation.overlayPermissionAlertAction(supervisionEnabled, wasGranted, granted)) {
            GatePresentation.OverlayAlertAction.CANCEL_ALERT -> {
                try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(1003) } catch (_: Exception) { }
                return
            }
            GatePresentation.OverlayAlertAction.NONE -> return
            GatePresentation.OverlayAlertAction.NOTIFY_REVOKED -> {
                p.edit().putBoolean("overlay_was_granted", false).apply()
                Diag.warn("Gate", "overlay permission was revoked by system")
                BuglyInit.reportPermissionLost("SYSTEM_ALERT_WINDOW", "revoked by system firmware")
                try {
                    val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                    val channelId = "sotv_gate_alert"
                    if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                        NotificationChannel(channelId, "学习提醒", NotificationManager.IMPORTANCE_HIGH))
                    val pi = PendingIntent.getActivity(this, 2, Intent(this, OnboardingActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
                    manager.notify(1003, builder.setContentTitle("悬浮窗权限缺失，答题拦截可能已停止")
                        .setContentText("孩子可能已绕过时间限制，请点此重新授权悬浮窗")
                        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
                        .setAutoCancel(true).setOnlyAlertOnce(true).build())
                } catch (e: Exception) { Diag.error("Gate", "cannot notify overlay revoked", e) }
            }
        }
    }

    private fun checkAccessibilityLost() {
        val now = SystemClock.elapsedRealtime()
        if (lastAccessibilityCheckAt >= 0 && now - lastAccessibilityCheckAt < 60_000L) return
        lastAccessibilityCheckAt = now
        val p = getSharedPreferences("sotv", MODE_PRIVATE)
        val wasEnabled = p.getBoolean("accessibility_was_enabled", false)
        val nowEnabled = WatchAccessibilityService.enabled(this)
        val lost = !nowEnabled && (wasEnabled || p.getBoolean("accessibility_lost", false))
        p.edit().putBoolean("accessibility_was_enabled", nowEnabled).putBoolean("accessibility_lost", lost).apply()
        if (nowEnabled) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(1005)
        if (!wasEnabled || nowEnabled) return
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "sotv_gate_alert"
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(channelId, "学习提醒", NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(this, 5, Intent(this, OnboardingActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
            manager.notify(1005, builder
                .setContentTitle("无障碍权限缺失，答题拦截可能已停止")
                .setContentText("孩子可能已绕过时间限制，请点此重新开启无障碍服务")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(pi).setAutoCancel(true).setOnlyAlertOnce(false).build())
            val lostCount = Prefs.accessibilityLostCount(this) + 1
            Prefs.setAccessibilityLostCount(this, lostCount)
            Prefs.setAccessibilityLostAt(this, System.currentTimeMillis())
            Diag.warn("Gate", "accessibility permission lost, notified parent count=$lostCount")
            BuglyInit.reportPermissionLost("ACCESSIBILITY_SERVICE", "permission removed during monitoring or restart")
        } catch (e: Exception) { Diag.error("Gate", "cannot notify accessibility lost", e) }
    }

    private fun notifyGateFallback(reason: String) {
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "sotv_gate_alert"
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(channelId, "学习提醒", NotificationManager.IMPORTANCE_HIGH))
            val intent = Intent(this, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("reason", reason)
            val pi = PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
            // 失败原因的人话版进通知正文：家长能看到“为什么没弹”而不用去导诊断日志
            val why = GatePresentation.failureSummary(OverlayAccess.canDraw(this), WatchAccessibilityService.connected, Build.VERSION.SDK_INT)
            manager.notify(1002, builder.setContentTitle("到学习时间了")
                .setContentText("没自动弹出学习页（$why），点这里开始答题")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
                .setAutoCancel(true).setOnlyAlertOnce(gateFailures < 3).build())
            Diag.warn("Gate", "fallback notification posted reason=$reason why=$why failures=$gateFailures")
        } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot post fallback notification", e) }
    }

    /**
     * 系统解析出来的 HOME 包。
     *
     * 不能长期缓存：用户可能先装应用再换默认桌面，部分固件也会在升级后改 HOME 包名，
     * 一旦缓存了旧值，「桌面包在播放」的判定就永远不会命中（issue #66）。
     * 这里只做 10 秒短缓存，和 exempt() 里每秒 resolveActivity 的开销相当。
     */
    private fun launcherPackage(): String? {
        val now = SystemClock.elapsedRealtime()
        if (launcherPkgAt >= 0 && now - launcherPkgAt < 10_000) return launcherPkgCache
        val home = try {
            packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo
        } catch (_: Exception) { null }
        launcherPkgCache = home?.packageName
        launcherClassCache = home?.name
        launcherPkgAt = now
        return launcherPkgCache
    }

    /**
     * 「厂商把播放器塞进了 HOME 包」的情况：桌面本身不算在用，但桌面里在放影音时算。
     *
     * - JUUI / 聚好看的 HOME 与影视页共用包名，Activity 类名能区分时不依赖媒体状态（#99）。
     * - TCL 反馈：开启使用情况访问后前台一直判成桌面，看片也不计时。这类固件连影视页的
     *   Activity 类名都拿不到，只能退到媒体播放状态兜底；已知桌面也一样处理，
     *   否则「看片不扣时间、到点也不弹题」。桌面上没有音视频在播时仍然不计时。
     */
    private fun launcherPlaying(pkg: String): Boolean {
        if (pkg != launcherPackage() && !Foreground.isLauncher(pkg)) return false
        val cls = Foreground.currentClass(pkg)
        if (cls != null && cls != launcherClassCache && !cls.contains("launcher", true) &&
            !cls.startsWith("android.") && !cls.startsWith("androidx.")) return true
        return Playback.hasActive(this)
    }

    /** 显示是否亮着；部分电视「关机」时 PowerManager 仍是 interactive，需要再确认一次 */
    private fun displayOn(): Boolean = try {
        val manager = getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        @Suppress("DEPRECATION")
        val state = manager.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state
        // 拿不到显示状态时按亮着处理，避免误停计时
        state == null || state != android.view.Display.STATE_OFF
    } catch (_: Exception) { true }

    private fun exempt(pkg: String, includeLauncher: Boolean = true): Boolean {
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android" || pkg.contains("packageinstaller")) return true
        if (pkg.contains("permissioncontroller") || pkg.contains("inputmethod") || pkg.contains("keyboard")) return true
        if (pkg in setOf("com.google.android.dialer", "com.android.dialer", "com.android.phone", "com.android.server.telecom", "com.android.emergency")) return true
        // 系统设置：计时时不算使用（includeLauncher=true）；但锁屏判断时（includeLauncher=false）不能当作安全区，
        // 否则孩子按遥控器“设置”键进系统设置，就能关掉无障碍或强行停止本应用。家长要进设置，走家长设置页里的入口（会放行 2 分钟）。
        if (includeLauncher && (pkg == systemSettingsPackage || SystemSettingsGuard.isSettings(this, pkg) || pkg in setOf("com.android.settings", "com.android.tv.settings", "com.google.android.tv.settings"))) return true
        // 家长指定不计时的应用（屏保 / 网课）：不扣时长、不弹题，也不静音（上游）
        if (pkg in whitelistNow) return true
        if (!includeLauncher) return false
        val launcher = launcherPackage()
        return pkg == launcher || Foreground.isLauncher(pkg)
    }

    /** 尽早进入前台服务：Android 8+ 要求 startForegroundService 后 5 秒内必须调用 startForeground，绝不能放在数据库初始化后面（#166） */
    private fun enterForeground() {
        val channelId = "sotv_gate"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "使用时间管理", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        val notification = builder.setContentTitle("题了个题 · 使用时间管理中").setContentText("点击打开学习任务")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1001, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(1001, notification)
        } catch (e: Exception) {
            Diag.warn("Service", "startForeground failed: ${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    override fun onCreate() {
        super.onCreate()
        // #166：2GB 内存电视被强杀后重启时 IO 慢，先抢在任何数据库/磁盘操作前调用 startForeground，避免 5 秒超时崩掉
        enterForeground()
        // 第一件事就把自唤醒闹钟续上：后面任何一步出错也不能断链
        Revive.rearm(this)
        // 保持 CPU 不睡死：投影待机/息屏后系统会让 CPU 休眠，局域网网页和计时都会停；设备是插电的，代价可以忽略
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
        // 被杀期间秒表停了，先按 UsageStats 事件补记漏掉的时长（后台线程，别卡住启动）
        Thread {
            try { UsageBackfill.run(this) } catch (e: Exception) { android.util.Log.e("StudyOnTV", "UsageBackfill failed", e) }
        }.apply { isDaemon = true; name = "usage-backfill" }.start()
        registerAccessibilityObserver()
        MediaPause.recover(this)
        checkOverlayPermissionImpl()
        checkAccessibilityLostImpl()   // 进程被杀后重启，检查无障碍是否被系统清除
        Diag.info("Service", "GateService started via=$startVia")
        // 留证据：距离上次心跳多久。几十秒以内就重新起来 = 进程刚被系统杀过（被内存清理 / 开大应用挤掉）
        Prefs.heartbeat(this).takeIf { it > 0 }?.let {
            val gap = (System.currentTimeMillis() - it) / 1000
            if (gap in 8..3600) Diag.info("Service", "距上次心跳 ${gap} 秒，推测进程被系统杀过后重新拉起 via=$startVia")
        }
        Watchdog.serviceStarted(this, startVia)
        Watchdog.schedule(this)
        Watchdog.scheduleAlarm(this)
        // 被杀期间漏掉的时长由上面的 UsageBackfill（自有心跳补记）负责；上游的 WatchGap 补算不再调用，免得重复扣时长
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

    /** 被“从最近任务里划掉”时：把自唤醒闹钟续上，手机上 2 秒后再拉起服务 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Revive.rearm(this)
        scheduleRestart(this, 2000)
        super.onTaskRemoved(rootIntent)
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
        WatchAccessibilityService.hideGate(); countdown.destroy(); updateAnchorImpl(false)
        if (GatePresentation.shouldReleaseAllMuteOnDestroy(Foreground.learningActivity() != null)) {
            MediaPause.releaseAll(this)
        } else {
            MediaPause.release(this)
        }
        instance = null
        Prefs.setServiceRunning(this, false)
        // 正常停止前把心跳落准，下次启动补记不会多算
        Prefs.setHeartbeat(this, System.currentTimeMillis(), wasUsing)
        Revive.rearm(this)
        Diag.info("Service", "GateService destroyed")
        super.onDestroy()
    }

    companion object {
        /** 一个监控能力都没有时，持续这么久才提示家长（避免刚开机 / 刚装完就弹） */
        internal const val CAPABILITY_GRACE_MS = 300_000L
        // 字段名供 HomeNavigationUiRegression 反射读取，禁止改名
        @Volatile private var instance: GateService? = null
        /** 当前识别前台应用的方式：无障碍 / 使用情况 / 仅悬浮窗（只能按亮屏时间粗略计时）/ 未监控 */
        @Volatile var monitorMode: String = ""
        /** 诊断：当前前台应用和是否在计时，显示在电视页右上角，方便排查计时不动的原因 */
        @Volatile var diag: String = ""
        private val history = java.util.ArrayDeque<Pair<Long, String>>()
        /** 记一条状态变化（前台应用、计时/暂停、无障碍连接/断开），给家长后台“计时诊断”看，最多留 60 条 */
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

        fun start(context: Context) {
            val intent = Intent(context, GateService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
        fun isRunning(): Boolean = instance != null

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

        /** 家长面板里的能力自检；不依赖服务是否在运行 */
        fun diagnostics(context: Context): org.json.JSONObject {
            val service = instance
            val now = SystemClock.elapsedRealtime()
            val overlay = service?.overlay
            val accessibilityGate = WatchAccessibilityService.presentedGate(now)
            val overlayPresenting = overlay?.presenting(now) == true
            val learningActivity = Foreground.learningActivity() != null
            val gateExpected = service?.gateExpectedNow == true
            val free = gateFreeState() && service?.settingsBlockedNow != true
            val mute = MediaPause.active
            val gateVisible = GatePresentation.gateVisible(accessibilityGate, overlayPresenting, learningActivity, gateExpected)
            val mismatch = GatePresentation.inconsistentMute(mute, gateVisible, InputSupport.active, free)
            val mismatchSince = AudioController.mismatchSince
            val lastMismatchAt = AudioController.lastMismatchAt
            val lastErrorAt = service?.lastGateErrorAt ?: -1L
            return org.json.JSONObject()
                .put("service", running)
                .put("homeBlockedPresses", WatchAccessibilityService.blockedHomePresses)
                .put("appSwitchBlockedPresses", WatchAccessibilityService.blockedAppSwitchPresses)
                .put("homePolicyExitAllowed", LearningNavigation.snapshot?.canExit ?: false)
                .put("homePolicyFresh", LearningNavigation.snapshot?.let { now - it.publishedAt <= 2000 } ?: false)
                .put("homeBlocking", LearningNavigation.shouldBlockHome())
                .put("homeFilterRequested", WatchAccessibilityService.keyFilterRequested())
                .put("muteWrites", MediaPause.writeCount)
                .put("overlay", OverlayAccess.canDraw(context))
                .put("usage", Foreground.hasUsageAccess(context))
                .put("accessibility", WatchAccessibilityService.connected)
                .put("notificationListener", RevivalListener.enabled(context))
                .put("notificationListenerConnected", RevivalListener.connected)
                .put("accessibilityEnabled", WatchAccessibilityService.enabled(context))
                .put("accessibilityLost", !WatchAccessibilityService.enabled(context) && context.getSharedPreferences("sotv", Context.MODE_PRIVATE).getBoolean("accessibility_lost", false))
                // === #120 红米电视：无障碍被系统清理连带关掉、进程被反复杀，给出可数的证据 ===
                .put("accessibilityLostCount", Prefs.accessibilityLostCount(context))
                .put("uncleanRestarts", ProcessHealth.uncleanRestarts(context))
                .put("gate", hasGate())
                .put("lastTickSeconds", if (service == null) -1 else ((SystemClock.elapsedRealtime() - service.lastTickElapsed) / 1000))
                .put("lastError", service?.lastGateError ?: "")
                // === #110 “静音了但弹不出来”的可读诊断（只新增，不删旧字段） ===
                .put("gateExpected", gateExpected)
                .put("gateVisible", gateVisible)
                .put("gateFailures", service?.gateFailures ?: 0)
                .put("lastGateErrorAt", lastErrorAt)
                .put("lastGateErrorAgeSeconds", if (lastErrorAt > 0) (now - lastErrorAt) / 1000 else -1)
                .put("overlayAttached", overlay?.isShowing ?: false)
                .put("overlayVisible", overlay?.verifiedVisible ?: false)
                .put("overlayPageReady", overlay?.pageReady ?: false)
                .put("overlayErrorKind", overlay?.lastErrorKind ?: "")
                .put("overlayWindowType", GateOverlay.windowTypeName(GateOverlay.applicationWindowType()))
                .put("overlayLastError", overlay?.lastError ?: "")
                .put("overlayProbeOk", OverlayAccess.probeSucceeded)
                .put("overlayProbeError", OverlayAccess.lastProbeError)
                .put("overlayProbeErrorKind", OverlayAccess.lastProbeErrorKind)
                .put("overlayProbeAgeSeconds", if (OverlayAccess.lastProbeAt < 0) -1 else (now - OverlayAccess.lastProbeAt) / 1000)
                // === #122 悬浮窗「存在但被视频层压住」的诊断 ===
                .put("overlayProbeOnly", OverlayAccess.probeOnly(context))
                // 回归测试里 DeviceRuntime 可能还没初始化，这里不能抛
                .put("forceFullscreenGate", try { DeviceRuntime.store.config().optBoolean("forceFullscreenGate", false) } catch (_: Exception) { false })
                .put("lastPauseHadAudio", MediaPause.lastPauseHadAudio)
                .put("fullscreenGateAgeSeconds", if (service == null || service.lastFullscreenAt <= 0) -1 else (now - service.lastFullscreenAt) / 1000)
                .put("foregroundPackage", service?.foregroundPackage ?: "")
                .put("foregroundClass", service?.foregroundPackage?.let { Foreground.currentClass(it) } ?: "")
                .put("foregroundIdentified", service?.foregroundPackage != null)
                .put("screenOn", service?.screenOn ?: true)
                .put("ownActivityForeground", service?.ownActivityForeground ?: false)
                .put("monitoringCapability", service?.monitoringNow ?: false)
                .put("mute", mute)
                .put("muteOwners", MediaPause.ownerCount)
                .put("muteStreamMuted", MediaPause.levelMuted)
                .put("muteForSeconds", if (!mute || MediaPause.lastPauseAt <= 0) 0L else (now - MediaPause.lastPauseAt) / 1000)
                .put("muteWithoutGate", mismatch)
                .put("muteWithoutGateSeconds", if (mismatch && mismatchSince > 0) (now - mismatchSince) / 1000 else -1)
                .put("lastMuteWithoutGateAgeSeconds", if (lastMismatchAt > 0) (now - lastMismatchAt) / 1000 else -1)
        }

        fun hideGates() {
            Handler(Looper.getMainLooper()).post { instance?.overlay?.hide(); WatchAccessibilityService.hideGate() }
        }

        fun onOwnActivityResumed() {
            SystemSettingsGuard.revoke()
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
    }
}
