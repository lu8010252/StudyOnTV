package com.studyontv.tv

import com.studyontv.host.FullscreenAction
import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.runtime.RuntimeEntryImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatePresentationTest {

    @Test
    fun fullscreenDecisionWaitsDuringCooldownWithoutOverlayBreakthrough() {
        val t0 = 10_000L
        // 首次触发（lastFullscreenAt == 0）直接拉起全屏学习页
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0,
                lastGateAt = 0L,
                lastFullscreenAt = 0L
            )
        )
        // T0 + 2s：已超过 VISIBLE_RETRY_MS(1.8s) 但仍在 FULLSCREEN_COOLDOWN_MS(5s) 冷却期内，严禁穿透到悬浮窗
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 2_000L,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
        // 恰好 5s 边界仍在冷却期内
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + GatePresentation.FULLSCREEN_COOLDOWN_MS,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
        // 超过 5s 后允许再次拉起全屏学习页
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + GatePresentation.FULLSCREEN_COOLDOWN_MS + 1L,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
    }

    @Test
    fun fullscreenDecisionRelaunchesPromptlyAfterConfirmedEscapeAndUsesShorterMobileRetry() {
        val t0 = 20_000L
        // 全屏学习页确认上屏后若被手势划走：400ms 防抖下限内等待，满 400ms 立刻拉回，不再白等 5 秒冷却
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 399L,
                lastGateAt = 0L,
                lastFullscreenAt = t0,
                fullscreenConfirmed = true,
                cooldownMs = 5_000L
            )
        )
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 400L,
                lastGateAt = t0,
                lastFullscreenAt = t0,
                fullscreenConfirmed = true,
                cooldownMs = 5_000L
            )
        )

        // 手机端拉起竞争落空（未确认上屏）时使用 2 秒短冷却，电视端维持 5 秒
        assertEquals(5_000L, GatePresentation.fullscreenCooldownMs(isTv = true))
        assertEquals(2_000L, GatePresentation.fullscreenCooldownMs(isTv = false))
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 2_000L,
                lastGateAt = t0,
                lastFullscreenAt = t0,
                fullscreenConfirmed = false,
                cooldownMs = 2_000L
            )
        )
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 2_001L,
                lastGateAt = t0,
                lastFullscreenAt = t0,
                fullscreenConfirmed = false,
                cooldownMs = 2_000L
            )
        )
    }

    @Test
    fun resetGateRetryOnHideAppliesOnlyToHealthyVisibleGate() {
        assertTrue(GatePresentation.shouldResetGateRetryOnHide(wasShowing = true, gateFailures = 0))
        assertFalse(GatePresentation.shouldResetGateRetryOnHide(wasShowing = false, gateFailures = 0))
        assertFalse(GatePresentation.shouldResetGateRetryOnHide(wasShowing = true, gateFailures = 1))
    }

    @Test
    fun fullscreenDecisionUsesOverlayWhenNotPreferredOrNotShowing() {
        assertEquals(
            GatePresentation.FullscreenDecision.USE_OVERLAY,
            GatePresentation.fullscreenDecision(
                preferFullscreen = false,
                shouldShow = true,
                now = 20_000L,
                lastGateAt = 10_000L,
                lastFullscreenAt = 10_000L
            )
        )
        assertEquals(
            GatePresentation.FullscreenDecision.USE_OVERLAY,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = false,
                now = 20_000L,
                lastGateAt = 10_000L,
                lastFullscreenAt = 10_000L
            )
        )
    }

    @Test
    fun destroyMuteReleaseClearsAllOnlyWhenNoLearningActivity() {
        assertTrue(GatePresentation.shouldReleaseAllMuteOnDestroy(hasLearningActivity = false))
        assertFalse(GatePresentation.shouldReleaseAllMuteOnDestroy(hasLearningActivity = true))
    }

    @Test
    fun fullscreenLaunchBlockedDuringPowerExitGraceOrShutdown() {
        val t0 = 50_000L
        val exitUntil = t0 + GatePresentation.POWER_EXIT_GRACE_MS
        // 正常状态允许拉起
        assertTrue(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = t0, powerExitUntil = 0L))
        // 电源键退出宽限期内禁止重拉
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = t0 + 1_000L, powerExitUntil = exitUntil))
        // 宽限期结束后恢复允许
        assertTrue(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = exitUntil, powerExitUntil = exitUntil))
        // 收到关机广播或非交互/熄屏时一律禁止
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = true, now = exitUntil + 1_000L, powerExitUntil = 0L))
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = false, screenOn = true, shuttingDown = false, now = t0, powerExitUntil = 0L))
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = false, shuttingDown = false, now = t0, powerExitUntil = 0L))
    }

    @Test
    fun overlayPermissionAlertActionTracksRevokeAndRecovery() {
        // 首次未授权时不误报
        assertEquals(
            GatePresentation.OverlayAlertAction.NONE,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = false, nowGranted = false)
        )
        // 曾授权后运行期被撤回 -> 触发告警通知 1003
        assertEquals(
            GatePresentation.OverlayAlertAction.NOTIFY_REVOKED,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = true, nowGranted = false)
        )
        // 重新授权 -> 取消旧告警通知 1003
        assertEquals(
            GatePresentation.OverlayAlertAction.CANCEL_ALERT,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = false, nowGranted = true)
        )
        // 总管控关闭 -> 取消告警，不误报
        assertEquals(
            GatePresentation.OverlayAlertAction.CANCEL_ALERT,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = false, wasGranted = true, nowGranted = false)
        )
    }

    @Test
    fun trimHiddenOverlayNeverDestroysVisibleOrInputPendingGate() {
        // 正在显示的锁屏或挂起等待填空输入时，即使收到最高级低内存也绝不可销毁
        assertFalse(GateService.shouldTrimHiddenOverlay(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE, overlayShowing = true, inputActive = false))
        assertFalse(GateService.shouldTrimHiddenOverlay(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE, overlayShowing = false, inputActive = true))
        // 轻度内存提示不销毁
        assertFalse(GateService.shouldTrimHiddenOverlay(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, overlayShowing = false, inputActive = false))
        // 隐藏且空闲时，从 RUNNING_LOW 起立即释放缓存 WebView
        assertTrue(GateService.shouldTrimHiddenOverlay(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, overlayShowing = false, inputActive = false))
        assertTrue(GateService.shouldTrimHiddenOverlay(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE, overlayShowing = false, inputActive = false))
    }

    @Test
    fun fullscreenFallsBackToOverlayAfterTwoUnconfirmedLaunchesAndGuardsNonTvProbe() {
        fun bridgeFor(isTv: Boolean): HostBridge = object : HostBridge {
            override val env = HostEnv(if (isTv) "tv" else "mobile", "0.7.5", 84, localOnly = true, debug = false)
            override fun log(level: String, tag: String, message: String) {}
            override fun configJson(): String = "{}"
            override fun isTv(): Boolean = isTv
            override fun showGate(reason: String): Boolean = false
            override fun hideGates() {}
            override fun refreshGateNow() {}
        }

        // 1. 手机/平板端不因「探针权限 + 有音频」强切全屏；电视端保留该兼容逻辑
        val mobileEntry = RuntimeEntryImpl().apply { onStart(bridgeFor(isTv = false)) }
        assertFalse(mobileEntry.gate.preferFullscreen(forced = false, overlayProbeOnly = true, hadAudioAtPause = true))
        assertTrue(mobileEntry.gate.preferFullscreen(forced = true, overlayProbeOnly = false, hadAudioAtPause = false))

        val tvEntry = RuntimeEntryImpl().apply { onStart(bridgeFor(isTv = true)) }
        assertTrue(tvEntry.gate.preferFullscreen(forced = false, overlayProbeOnly = true, hadAudioAtPause = true))

        // 2. 连续两次拉起全屏都未被系统放行到前台（如小米 HyperOS 静默拦截）-> 自动熔断降级回悬浮层
        val t0 = 100_000L
        assertEquals(
            FullscreenAction.LAUNCH_FULLSCREEN,
            mobileEntry.gate.fullscreenDecision(true, true, t0, 0L, 0L, false, 2_000L)
        )
        assertEquals(
            FullscreenAction.WAIT_COOLDOWN,
            mobileEntry.gate.fullscreenDecision(true, true, t0 + 1_000L, t0, t0, false, 2_000L)
        )
        // 第 2 次尝试（仍允许一次重试）
        val t1 = t0 + 2_100L
        assertEquals(
            FullscreenAction.LAUNCH_FULLSCREEN,
            mobileEntry.gate.fullscreenDecision(true, true, t1, t0, t0, false, 2_000L)
        )
        // 第 2 次拉起后过冷却期仍未确认上屏 -> 降级为 USE_OVERLAY
        val t2 = t1 + 2_100L
        assertEquals(
            FullscreenAction.USE_OVERLAY,
            mobileEntry.gate.fullscreenDecision(true, true, t2, t1, t1, false, 2_000L)
        )
        // 降级后即使超过 5 分钟保持期，只要悬浮层仍在展示（hasGate=true）绝不中途拆窗重拉全屏
        mobileEntry.gate.evaluateTick(
            GateTickInput(
                awake = true, monitoring = true, ownForeground = false, isTv = false,
                pkg = "com.netease.party", ownPackage = "com.studyontv.mobile",
                whitelistedNow = false, isExempt = false, isExemptNonSettings = false,
                isLauncher = false, launcherPlaying = false, isTransient = false,
                trafficAssistPlaying = false, free = false, settingsBlocked = false,
                appRestricted = false, reason = "timeup", pendingFeedback = false,
                practiceMode = false, hasGate = true
            )
        )
        assertEquals(
            FullscreenAction.USE_OVERLAY,
            mobileEntry.gate.fullscreenDecision(true, true, t2 + 400_000L, t2, t1, false, 2_000L)
        )
        // 悬浮层关闭且超过 5 分钟后，允许重新探测一次全屏（用户可能已在系统里打开后台弹出权限）
        mobileEntry.gate.evaluateTick(
            GateTickInput(
                awake = true, monitoring = true, ownForeground = false, isTv = false,
                pkg = "com.netease.party", ownPackage = "com.studyontv.mobile",
                whitelistedNow = false, isExempt = false, isExemptNonSettings = false,
                isLauncher = false, launcherPlaying = false, isTransient = false,
                trafficAssistPlaying = false, free = false, settingsBlocked = false,
                appRestricted = false, reason = "timeup", pendingFeedback = false,
                practiceMode = false, hasGate = false
            )
        )
        assertEquals(
            FullscreenAction.LAUNCH_FULLSCREEN,
            mobileEntry.gate.fullscreenDecision(true, true, t2 + 401_000L, t2, t1, false, 2_000L)
        )
    }

    @Test
    fun `lock screen audio policy counts playback while locked and pauses audio on timeup`() {
        // 开启且非电视、锁屏且正在播音频、仍有额度 -> 继续扣时
        assertEquals(
            LockedAudioAction.COUNT,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = false,
                statusReason = "", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        // 锁屏播放期间额度用完 / 触发限时 -> 直接停播音频，不弹锁屏 UI
        assertEquals(
            LockedAudioAction.PAUSE_AUDIO,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = false,
                statusReason = "timeup", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        assertEquals(
            LockedAudioAction.PAUSE_AUDIO,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = false,
                statusReason = "", appRestricted = true, pendingFeedback = false, practiceMode = false
            )
        )
        // 关闭开关 / 电视端 / 亮屏 / 无音频 / 白名单 / 自由放行 / 关机 -> 不介入
        assertEquals(
            LockedAudioAction.NONE,
            LockScreenAudioPolicy.decide(
                enabled = false, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = false,
                statusReason = "", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        assertEquals(
            LockedAudioAction.NONE,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = true, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = false,
                statusReason = "", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        assertEquals(
            LockedAudioAction.NONE,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = false, free = false, whitelisted = false,
                statusReason = "", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        assertEquals(
            LockedAudioAction.NONE,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = false, whitelisted = true,
                statusReason = "timeup", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        assertEquals(
            LockedAudioAction.NONE,
            LockScreenAudioPolicy.decide(
                enabled = true, isTv = false, awake = false, shuttingDown = false,
                monitoring = true, audioPlaying = true, free = true, whitelisted = false,
                statusReason = "", appRestricted = false, pendingFeedback = false, practiceMode = false
            )
        )
        // 锁屏后前台掉到桌面或 null，仍保留锁屏前最近一个非桌面应用用于白名单判定
        assertEquals(
            "cn.com.langeasy.LangEasyLexis",
            LockScreenAudioPolicy.resolveAudioPackage(null, false, false, "cn.com.langeasy.LangEasyLexis")
        )
        assertEquals(
            "cn.com.langeasy.LangEasyLexis",
            LockScreenAudioPolicy.resolveAudioPackage("com.huawei.android.launcher", true, false, "cn.com.langeasy.LangEasyLexis")
        )
        assertEquals(
            "com.trim.music",
            LockScreenAudioPolicy.resolveAudioPackage("com.trim.music", false, false, "cn.com.langeasy.LangEasyLexis")
        )
        // 锁屏播放期间进程重启补算门限
        assertTrue(LockScreenAudioPolicy.allowWatchGapRecovery(false, isTv = false, lockScreenAudioEnabled = true, audioPlaying = true))
        assertFalse(LockScreenAudioPolicy.allowWatchGapRecovery(false, isTv = false, lockScreenAudioEnabled = false, audioPlaying = true))
        assertFalse(LockScreenAudioPolicy.allowWatchGapRecovery(false, isTv = false, lockScreenAudioEnabled = true, audioPlaying = false))
        assertFalse(LockScreenAudioPolicy.allowWatchGapRecovery(false, isTv = true, lockScreenAudioEnabled = true, audioPlaying = true))
    }

    @Test
    fun multiWindowLearningActivityDoesNotBypassGateAndDetectsSplitPeer() {
        // 分屏或自由小窗里的 MainActivity 只占部分屏幕，不能视为已全屏覆盖
        assertTrue(Foreground.isOwnFullscreenLearning(isMainActivity = true, isMultiWindow = false))
        assertFalse(Foreground.isOwnFullscreenLearning(isMainActivity = true, isMultiWindow = true))
        assertFalse(Foreground.isOwnFullscreenLearning(isMainActivity = false, isMultiWindow = false))
        assertFalse(
            GatePresentation.gateVisible(
                accessibilityGate = false,
                overlayPresenting = false,
                learningActivity = false,
                gateExpected = true
            )
        )

        // 分屏并排窗口（对方图层不高于自家且非画中画）必须被识别出来并计入拦截
        val splitWindows = listOf(
            WatchAccessibilityService.WindowSnapshot("com.studyontv.mobile", 1, layer = 5, inPictureInPicture = false, width = 1280, height = 1600),
            WatchAccessibilityService.WindowSnapshot("com.tencent.mm", 1, layer = 3, inPictureInPicture = false, width = 1280, height = 1600),
            WatchAccessibilityService.WindowSnapshot("com.miui.home", 1, layer = 1, inPictureInPicture = false, width = 2560, height = 1600)
        )
        val excluded = setOf("com.miui.home", "com.android.systemui", "com.whitelisted.course")
        assertEquals(
            "com.tencent.mm",
            WatchAccessibilityService.findCoexistingExternalPackage(splitWindows, "com.studyontv.mobile") { it in excluded }
        )

        // 另一半仅为桌面、系统栏、白名单网课或 0 尺寸窗口时不误报
        val safeWindows = listOf(
            WatchAccessibilityService.WindowSnapshot("com.studyontv.mobile", 1, layer = 5, inPictureInPicture = false, width = 1280, height = 1600),
            WatchAccessibilityService.WindowSnapshot("com.whitelisted.course", 1, layer = 4, inPictureInPicture = false, width = 1280, height = 1600),
            WatchAccessibilityService.WindowSnapshot("com.tencent.mm", 1, layer = 6, inPictureInPicture = false, width = 0, height = 0),
            WatchAccessibilityService.WindowSnapshot("com.android.systemui", 2, layer = 9, inPictureInPicture = false, width = 2560, height = 80)
        )
        assertEquals(
            null,
            WatchAccessibilityService.findCoexistingExternalPackage(safeWindows, "com.studyontv.mobile") { it in excluded }
        )
    }
}
