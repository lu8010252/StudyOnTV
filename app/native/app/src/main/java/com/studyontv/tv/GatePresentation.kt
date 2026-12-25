package com.studyontv.tv

import com.studyontv.host.FullscreenAction
import com.studyontv.host.OverlayAlertKind

/**
 * 锁屏呈现、防切出冷却与静音一致性判定门面：
 * 实际策略交由 `RuntimeManager` 当前激活的 `:runtime` 内核执行，支持通过 `runtime-v*` 原地热更新。
 */
object GatePresentation {
    const val VISIBLE_RETRY_MS = 1800L
    const val VISIBILITY_GRACE_MS = 3200L
    const val FALLBACK_GRACE_MS = 5000L
    const val FULLSCREEN_COOLDOWN_MS = 5_000L
    const val MOBILE_FULLSCREEN_COOLDOWN_MS = 2_000L
    const val FULLSCREEN_RELAUNCH_MIN_MS = 400L
    const val POWER_EXIT_GRACE_MS = 8_000L
    const val MAX_FAILURE_RETRY_MS = 10_000L

    fun fullscreenCooldownMs(isTv: Boolean): Long =
        RuntimeManager.withFallback { it.gate.fullscreenCooldownMs(isTv) }

    fun shouldResetGateRetryOnHide(wasShowing: Boolean, gateFailures: Int): Boolean =
        RuntimeManager.withFallback { it.gate.shouldResetGateRetryOnHide(wasShowing, gateFailures) }

    fun fullscreenLaunchAllowed(
        interactive: Boolean,
        screenOn: Boolean,
        shuttingDown: Boolean,
        now: Long,
        powerExitUntil: Long
    ): Boolean = RuntimeManager.withFallback {
        it.gate.fullscreenLaunchAllowed(interactive, screenOn, shuttingDown, now, powerExitUntil)
    }

    enum class FullscreenDecision {
        USE_OVERLAY,
        WAIT_COOLDOWN,
        LAUNCH_FULLSCREEN
    }

    fun fullscreenDecision(
        preferFullscreen: Boolean,
        shouldShow: Boolean,
        now: Long,
        lastGateAt: Long,
        lastFullscreenAt: Long,
        fullscreenConfirmed: Boolean = false,
        cooldownMs: Long = FULLSCREEN_COOLDOWN_MS
    ): FullscreenDecision = when (
        RuntimeManager.withFallback {
            it.gate.fullscreenDecision(
                preferFullscreen, shouldShow, now, lastGateAt, lastFullscreenAt, fullscreenConfirmed, cooldownMs
            )
        }
    ) {
        FullscreenAction.USE_OVERLAY -> FullscreenDecision.USE_OVERLAY
        FullscreenAction.WAIT_COOLDOWN -> FullscreenDecision.WAIT_COOLDOWN
        FullscreenAction.LAUNCH_FULLSCREEN -> FullscreenDecision.LAUNCH_FULLSCREEN
    }

    fun shouldReleaseAllMuteOnDestroy(hasLearningActivity: Boolean): Boolean =
        RuntimeManager.withFallback { it.gate.shouldReleaseAllMuteOnDestroy(hasLearningActivity) }

    enum class OverlayAlertAction {
        NONE,
        CANCEL_ALERT,
        NOTIFY_REVOKED
    }

    fun overlayPermissionAlertAction(
        supervisionEnabled: Boolean,
        wasGranted: Boolean,
        nowGranted: Boolean
    ): OverlayAlertAction = when (
        RuntimeManager.withFallback {
            it.gate.overlayPermissionAlertAction(supervisionEnabled, wasGranted, nowGranted)
        }
    ) {
        OverlayAlertKind.NONE -> OverlayAlertAction.NONE
        OverlayAlertKind.CANCEL_ALERT -> OverlayAlertAction.CANCEL_ALERT
        OverlayAlertKind.NOTIFY_REVOKED -> OverlayAlertAction.NOTIFY_REVOKED
    }

    fun failureRetryDelayMs(failures: Int): Long =
        RuntimeManager.withFallback { it.gate.failureRetryDelayMs(failures) }

    fun preferFullscreen(forced: Boolean, overlayProbeOnly: Boolean, hadAudioAtPause: Boolean): Boolean =
        RuntimeManager.withFallback { it.gate.preferFullscreen(forced, overlayProbeOnly, hadAudioAtPause) }

    fun presenting(attached: Boolean, verifiedVisible: Boolean, attachedForMs: Long): Boolean =
        RuntimeManager.withFallback { it.gate.presenting(attached, verifiedVisible, attachedForMs) }

    fun shouldAutoDismissGateActivity(
        awake: Boolean,
        gateExpected: Boolean,
        underlyingWhitelisted: Boolean,
        free: Boolean,
        canExit: Boolean,
        freeQuotaSeconds: Long,
        dailyGoalDone: Boolean,
        launchReason: String?
    ): Boolean = RuntimeManager.withFallback {
        it.gate.shouldAutoDismissGateActivity(
            awake, gateExpected, underlyingWhitelisted, free, canExit, freeQuotaSeconds, dailyGoalDone, launchReason
        )
    }

    fun gateVisible(
        accessibilityGate: Boolean,
        overlayPresenting: Boolean,
        learningActivity: Boolean,
        gateExpected: Boolean,
        fallbackPending: Boolean = false
    ): Boolean = RuntimeManager.withFallback {
        it.gate.gateVisible(accessibilityGate, overlayPresenting, learningActivity, gateExpected, fallbackPending)
    }

    fun muteAllowed(gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean =
        RuntimeManager.withFallback { it.gate.muteAllowed(gateVisible, inputActive, free) }

    fun inconsistentMute(muteActive: Boolean, gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean =
        muteActive && !muteAllowed(gateVisible, inputActive, free)

    fun describeShowFailure(canDraw: Boolean, accessibility: Boolean, windowType: Int, overlayError: String, api: Int): String {
        val window = try { GateOverlay.windowTypeName(windowType) } catch (_: Throwable) { "TYPE_$windowType" }
        val detail = overlayError.ifEmpty { "no-error-recorded" }
        return "window=$window api=$api canDraw=$canDraw accessibility=$accessibility overlayError=$detail"
    }

    fun failureSummary(canDraw: Boolean, accessibility: Boolean, api: Int): String =
        RuntimeManager.withFallback { it.gate.failureSummary(canDraw, accessibility, api) }
}
