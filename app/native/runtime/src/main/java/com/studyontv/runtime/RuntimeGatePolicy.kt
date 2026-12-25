package com.studyontv.runtime

import com.studyontv.host.CountdownInput
import com.studyontv.host.FullscreenAction
import com.studyontv.host.GatePolicy
import com.studyontv.host.GateTickDecision
import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import com.studyontv.host.OverlayAlertKind

/**
 * 锁屏展示、手势防切出冷却、重试退避与静音一致性策略，随 runtime-v* 热更生效。
 */
internal class RuntimeGatePolicy(
    private val bridgeProvider: () -> HostBridge? = { null }
) : GatePolicy {

    companion object {
        private const val VISIBLE_RETRY_MS = 1_800L
        private const val VISIBILITY_GRACE_MS = 3_200L
        private const val FULLSCREEN_COOLDOWN_MS = 5_000L
        private const val MOBILE_FULLSCREEN_COOLDOWN_MS = 2_000L
        private const val FULLSCREEN_RELAUNCH_MIN_MS = 400L
        private const val MAX_FAILURE_RETRY_MS = 10_000L
        private const val FULLSCREEN_UNCONFIRMED_FALLBACK_LIMIT = 2
        private const val FULLSCREEN_FALLBACK_HOLD_MS = 300_000L
        private const val FULLSCREEN_STALE_GAP_MS = 30_000L
    }

    @Volatile private var lastTickIsTv: Boolean? = null
    @Volatile private var lastTickHasGate: Boolean = false
    @Volatile private var unconfirmedFullscreenStreak: Int = 0
    @Volatile private var lastIssuedLaunchAt: Long = -1L
    @Volatile private var lastCountedFullscreenAt: Long = -1L
    @Volatile private var fallbackUntilElapsed: Long = 0L

    internal fun resetState() {
        lastTickIsTv = null
        lastTickHasGate = false
        unconfirmedFullscreenStreak = 0
        lastIssuedLaunchAt = -1L
        lastCountedFullscreenAt = -1L
        fallbackUntilElapsed = 0L
    }

    private fun isTvDevice(): Boolean = bridgeProvider()?.isTv() ?: lastTickIsTv ?: true

    override fun fullscreenCooldownMs(isTv: Boolean): Long =
        if (isTv) FULLSCREEN_COOLDOWN_MS else MOBILE_FULLSCREEN_COOLDOWN_MS

    override fun shouldResetGateRetryOnHide(wasShowing: Boolean, gateFailures: Int): Boolean =
        wasShowing && gateFailures == 0

    override fun fullscreenLaunchAllowed(
        interactive: Boolean,
        screenOn: Boolean,
        shuttingDown: Boolean,
        now: Long,
        powerExitUntil: Long
    ): Boolean = interactive && screenOn && !shuttingDown && (powerExitUntil <= 0L || now >= powerExitUntil)

    override fun fullscreenDecision(
        preferFullscreen: Boolean,
        shouldShow: Boolean,
        now: Long,
        lastGateAt: Long,
        lastFullscreenAt: Long,
        fullscreenConfirmed: Boolean,
        cooldownMs: Long
    ): FullscreenAction {
        if (!preferFullscreen || !shouldShow) {
            lastIssuedLaunchAt = -1L
            unconfirmedFullscreenStreak = 0
            return FullscreenAction.USE_OVERLAY
        }
        if (now < lastIssuedLaunchAt || (fallbackUntilElapsed > 0L && now < fallbackUntilElapsed - FULLSCREEN_FALLBACK_HOLD_MS)) {
            unconfirmedFullscreenStreak = 0
            lastIssuedLaunchAt = -1L
            lastCountedFullscreenAt = -1L
            fallbackUntilElapsed = 0L
        }
        if (fullscreenConfirmed) {
            unconfirmedFullscreenStreak = 0
            lastIssuedLaunchAt = -1L
            lastCountedFullscreenAt = -1L
            fallbackUntilElapsed = 0L
            val relaunchReady = lastFullscreenAt <= 0L || now - lastFullscreenAt >= FULLSCREEN_RELAUNCH_MIN_MS
            return if (relaunchReady) FullscreenAction.LAUNCH_FULLSCREEN else FullscreenAction.WAIT_COOLDOWN
        }
        if (fallbackUntilElapsed > 0L) {
            if (now < fallbackUntilElapsed || lastTickHasGate) {
                return FullscreenAction.USE_OVERLAY
            }
            fallbackUntilElapsed = 0L
            unconfirmedFullscreenStreak = 0
            lastIssuedLaunchAt = -1L
            lastCountedFullscreenAt = -1L
        }
        if (lastFullscreenAt <= 0L) {
            unconfirmedFullscreenStreak = 0
            lastCountedFullscreenAt = -1L
        }
        val gateReady = lastGateAt <= 0L || now - lastGateAt > VISIBLE_RETRY_MS
        val fullscreenReady = lastFullscreenAt <= 0L || now - lastFullscreenAt > cooldownMs
        if (!gateReady || !fullscreenReady) return FullscreenAction.WAIT_COOLDOWN

        // 同一轮连续拉起全屏后超过冷却期仍未确认上屏，说明后台弹出被系统静默拦截（如小米 HyperOS），自动降级回悬浮层
        if (lastFullscreenAt > 0L && lastFullscreenAt == lastIssuedLaunchAt && lastFullscreenAt != lastCountedFullscreenAt) {
            lastCountedFullscreenAt = lastFullscreenAt
            val staleGap = maxOf(cooldownMs * 4L, FULLSCREEN_STALE_GAP_MS)
            if (now - lastFullscreenAt <= staleGap) {
                unconfirmedFullscreenStreak++
                if (unconfirmedFullscreenStreak >= FULLSCREEN_UNCONFIRMED_FALLBACK_LIMIT) {
                    fallbackUntilElapsed = now + FULLSCREEN_FALLBACK_HOLD_MS
                    unconfirmedFullscreenStreak = 0
                    lastIssuedLaunchAt = -1L
                    bridgeProvider()?.log("warn", "Gate", "全屏学习页连续 $FULLSCREEN_UNCONFIRMED_FALLBACK_LIMIT 次未上屏，自动降级为悬浮层")
                    return FullscreenAction.USE_OVERLAY
                }
            } else {
                unconfirmedFullscreenStreak = 0
            }
        }
        lastIssuedLaunchAt = now
        return FullscreenAction.LAUNCH_FULLSCREEN
    }

    override fun shouldReleaseAllMuteOnDestroy(hasLearningActivity: Boolean): Boolean = !hasLearningActivity

    override fun overlayPermissionAlertAction(
        supervisionEnabled: Boolean,
        wasGranted: Boolean,
        nowGranted: Boolean
    ): OverlayAlertKind = when {
        !supervisionEnabled || nowGranted -> OverlayAlertKind.CANCEL_ALERT
        wasGranted -> OverlayAlertKind.NOTIFY_REVOKED
        else -> OverlayAlertKind.NONE
    }

    override fun failureRetryDelayMs(failures: Int): Long = when {
        failures <= 1 -> 2_000L
        failures <= 3 -> 3_000L
        failures <= 6 -> 5_000L
        else -> MAX_FAILURE_RETRY_MS
    }

    override fun preferFullscreen(forced: Boolean, overlayProbeOnly: Boolean, hadAudioAtPause: Boolean): Boolean =
        forced || (isTvDevice() && overlayProbeOnly && hadAudioAtPause)

    override fun presenting(attached: Boolean, verifiedVisible: Boolean, attachedForMs: Long): Boolean =
        attached && (verifiedVisible || attachedForMs < VISIBILITY_GRACE_MS)

    override fun shouldAutoDismissGateActivity(
        awake: Boolean,
        gateExpected: Boolean,
        underlyingWhitelisted: Boolean,
        free: Boolean,
        canExit: Boolean,
        freeQuotaSeconds: Long,
        dailyGoalDone: Boolean,
        launchReason: String?
    ): Boolean = awake && !gateExpected &&
        (underlyingWhitelisted || free || (canExit && (freeQuotaSeconds > 0L || dailyGoalDone))) &&
        !launchReason.isNullOrEmpty() && launchReason != "settings" && launchReason != "app_restricted"

    override fun gateVisible(
        accessibilityGate: Boolean,
        overlayPresenting: Boolean,
        learningActivity: Boolean,
        gateExpected: Boolean,
        fallbackPending: Boolean
    ): Boolean = accessibilityGate || overlayPresenting || fallbackPending || (learningActivity && gateExpected)

    override fun muteAllowed(gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean =
        !free && (inputActive || gateVisible)

    override fun failureSummary(canDraw: Boolean, accessibility: Boolean, api: Int): String = when {
        !canDraw && !accessibility -> "缺少悬浮窗与无障碍权限"
        api < 26 -> "系统版本过低，无法悬浮显示"
        canDraw -> "悬浮窗被系统拒绝"
        else -> "无障碍覆盖层不可用"
    }

    override fun evaluateTick(input: GateTickInput): GateTickDecision {
        lastTickIsTv = input.isTv
        lastTickHasGate = input.hasGate
        val bridge = bridgeProvider()
        RuntimeRecentApps.onTick(bridge, input)
        RuntimeAppDailyLimits.onTick(bridge, input)
        val pkg = input.pkg
        val dictationGate = RuntimeDictation.needsGateOverlay() && !input.ownForeground && input.awake && input.monitoring
        val active = input.awake && input.monitoring && !input.ownForeground && !input.whitelistedNow && when {
            pkg == null -> true
            !input.isExempt -> true
            else -> input.launcherPlaying ||
                (pkg != input.ownPackage && (input.isLauncher || input.isTransient) && input.trafficAssistPlaying)
        }
        val effectiveFree = input.free && !input.settingsBlocked && !input.appRestricted && !dictationGate
        val mobileHome = !input.settingsBlocked && !dictationGate && pkg != null && !input.isTv && input.isLauncher && !input.launcherPlaying
        val exemptNonSettings = !input.settingsBlocked && !dictationGate && pkg != null && input.isExemptNonSettings
        val protecting = input.awake && input.monitoring && !input.ownForeground &&
            (dictationGate || input.appRestricted || (!input.whitelistedNow && !mobileHome && !exemptNonSettings))
        val gateReason = when {
            input.settingsBlocked -> "settings"
            input.appRestricted -> "app_restricted"
            dictationGate -> "dictation"
            else -> input.reason
        }
        val gateExpectedNow = input.settingsBlocked || input.appRestricted || dictationGate ||
            (!input.free && !input.whitelistedNow && !mobileHome && !exemptNonSettings &&
                (gateReason.isNotEmpty() || input.pendingFeedback || input.practiceMode))
        val feedbackVisible = !input.free && input.hasGate && input.pendingFeedback
        val wasUsing = active && !input.free && !input.appRestricted && !dictationGate && input.reason.isEmpty() && !feedbackVisible
        val shouldHideGate = !input.awake || !input.monitoring || mobileHome ||
            (!input.settingsBlocked && !input.appRestricted && !dictationGate &&
                (input.ownForeground || input.whitelistedNow || (input.reason.isEmpty() && !feedbackVisible) || exemptNonSettings))
        return GateTickDecision(
            active = active,
            effectiveFree = effectiveFree,
            mobileHome = mobileHome,
            protecting = protecting,
            gateReason = gateReason,
            gateExpectedNow = gateExpectedNow,
            wasUsing = wasUsing,
            shouldHideGate = shouldHideGate
        )
    }

    override fun shouldShowCountdown(input: CountdownInput): Boolean =
        input.showCountdown && input.canOverlay && input.awake && input.monitoring &&
            !input.ownForeground && !input.settingsBlocked && !input.pkgExempt &&
            (input.active || input.recentlyActive) && !input.free && !input.dailyGoalDone &&
            input.reasonEmpty && !input.hasOverride && input.secondsLeft > 0L && !input.hasGate
}
