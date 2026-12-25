package com.studyontv.host

/** 单个可见窗口快照，供热更内核判定画中画与厂商小窗覆盖。 */
data class WindowInfo(
    val pkg: String?,
    val windowType: Int,
    val layer: Int,
    val inPictureInPicture: Boolean,
    val width: Int,
    val height: Int
)

/** 无障碍窗口事件快照，由宿主薄壳抽取后交由热更内核做决策。 */
data class A11yWindowEvent(
    val isWindowsChanged: Boolean,
    val isWindowStateChanged: Boolean,
    val pkg: String?,
    val className: String?,
    val texts: List<String>,
    val isTv: Boolean,
    val isInputMethod: Boolean,
    val hasLearningActivity: Boolean,
    val hasResumedActivity: Boolean,
    val hasGate: Boolean,
    val selfPackage: String,
    val selfLabels: Set<String>,
    val nowElapsedMs: Long,
    val lastWindowsCheckAt: Long
)

enum class A11yAction {
    IGNORE,
    CHECK_FLOATING,
    TRIGGER_TAMPER_BACK,
    UPDATE_FOREGROUND
}

enum class FullscreenAction {
    USE_OVERLAY,
    WAIT_COOLDOWN,
    LAUNCH_FULLSCREEN
}

enum class OverlayAlertKind {
    NONE,
    CANCEL_ALERT,
    NOTIFY_REVOKED
}

/** 门卫单次 tick 的事实输入快照（宿主采集系统读数，热更内核做组合判定）。 */
data class GateTickInput(
    val awake: Boolean,
    val monitoring: Boolean,
    val ownForeground: Boolean,
    val isTv: Boolean,
    val pkg: String?,
    val ownPackage: String,
    val whitelistedNow: Boolean,
    val isExempt: Boolean,
    val isExemptNonSettings: Boolean,
    val isLauncher: Boolean,
    val launcherPlaying: Boolean,
    val isTransient: Boolean,
    val trafficAssistPlaying: Boolean,
    val free: Boolean,
    val settingsBlocked: Boolean,
    val appRestricted: Boolean,
    val reason: String,
    val pendingFeedback: Boolean,
    val practiceMode: Boolean,
    val hasGate: Boolean
)

data class GateTickDecision(
    val active: Boolean,
    val effectiveFree: Boolean,
    val mobileHome: Boolean,
    val protecting: Boolean,
    val gateReason: String,
    val gateExpectedNow: Boolean,
    val wasUsing: Boolean,
    val shouldHideGate: Boolean
)

data class CountdownInput(
    val showCountdown: Boolean,
    val canOverlay: Boolean,
    val awake: Boolean,
    val monitoring: Boolean,
    val ownForeground: Boolean,
    val settingsBlocked: Boolean,
    val pkgExempt: Boolean,
    val active: Boolean,
    val recentlyActive: Boolean,
    val free: Boolean,
    val dailyGoalDone: Boolean,
    val reasonEmpty: Boolean,
    val hasOverride: Boolean,
    val secondsLeft: Long,
    val hasGate: Boolean
)

/** 无障碍事件与浮窗/按键过滤策略，可在 runtime-v* 热更中原地替换。 */
interface AccessibilityPolicy {
    fun decideWindowEvent(event: A11yWindowEvent): A11yAction

    fun shouldIgnoreOverlayWindow(
        pkg: String?,
        className: String?,
        isVendorSecurityCenter: Boolean
    ): Boolean

    fun isSelfUninstallPrompt(
        className: String,
        texts: Collection<String>,
        selfLabels: Set<String>
    ): Boolean

    fun isHisenseVendor(manufacturer: String, brand: String, model: String): Boolean

    fun shouldRequestKeyFilter(
        shouldBlockHome: Boolean,
        manufacturer: String,
        brand: String,
        model: String
    ): Boolean

    fun findFloatingExternalPackage(
        windows: List<WindowInfo>,
        anchorPackage: String,
        selfPackage: String,
        isExcluded: (String) -> Boolean
    ): String?

    fun isAcceptableActiveWindow(
        pkg: String?,
        selfPackage: String,
        isTransient: Boolean,
        isInputMethod: Boolean,
        isVendorSecurityCenter: Boolean,
        windowType: Int?
    ): Boolean
}

/** 锁屏展示、防切出冷却与静音一致性策略。 */
interface GatePolicy {
    fun fullscreenCooldownMs(isTv: Boolean): Long
    fun shouldResetGateRetryOnHide(wasShowing: Boolean, gateFailures: Int): Boolean
    fun fullscreenLaunchAllowed(
        interactive: Boolean,
        screenOn: Boolean,
        shuttingDown: Boolean,
        now: Long,
        powerExitUntil: Long
    ): Boolean

    fun fullscreenDecision(
        preferFullscreen: Boolean,
        shouldShow: Boolean,
        now: Long,
        lastGateAt: Long,
        lastFullscreenAt: Long,
        fullscreenConfirmed: Boolean,
        cooldownMs: Long
    ): FullscreenAction

    fun shouldReleaseAllMuteOnDestroy(hasLearningActivity: Boolean): Boolean

    fun overlayPermissionAlertAction(
        supervisionEnabled: Boolean,
        wasGranted: Boolean,
        nowGranted: Boolean
    ): OverlayAlertKind

    fun failureRetryDelayMs(failures: Int): Long
    fun preferFullscreen(forced: Boolean, overlayProbeOnly: Boolean, hadAudioAtPause: Boolean): Boolean
    fun presenting(attached: Boolean, verifiedVisible: Boolean, attachedForMs: Long): Boolean

    fun shouldAutoDismissGateActivity(
        awake: Boolean,
        gateExpected: Boolean,
        underlyingWhitelisted: Boolean,
        free: Boolean,
        canExit: Boolean,
        freeQuotaSeconds: Long,
        dailyGoalDone: Boolean,
        launchReason: String?
    ): Boolean

    fun gateVisible(
        accessibilityGate: Boolean,
        overlayPresenting: Boolean,
        learningActivity: Boolean,
        gateExpected: Boolean,
        fallbackPending: Boolean
    ): Boolean

    fun muteAllowed(gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean
    fun failureSummary(canDraw: Boolean, accessibility: Boolean, api: Int): String
    fun evaluateTick(input: GateTickInput): GateTickDecision
    fun shouldShowCountdown(input: CountdownInput): Boolean
}

/** 系统设置、厂商安全中心、临时浮窗与应用黑白名单判定策略。 */
interface AccessControlPolicy {
    fun isVendorSecurityCenter(pkg: String?): Boolean
    fun isKnownSettingsPackage(pkg: String?): Boolean
    fun isTransientPackage(pkg: String?): Boolean
    fun isTransientClassName(className: String?): Boolean
    fun shouldKeepStickyUsage(
        isFresh: Boolean,
        paused: Boolean,
        playbackActive: Boolean,
        whitelisted: Boolean,
        isSettingsPkg: Boolean
    ): Boolean

    fun shouldClearTamper(
        flaggedAt: Long,
        pkg: String?,
        selfPackage: String?,
        isTransient: Boolean,
        isSettingsPkg: Boolean,
        now: Long
    ): Boolean

    fun isAppBlocked(
        mode: String,
        restrictedApps: Set<String>,
        watchWhitelist: Set<String>,
        pkg: String?,
        ownPackage: String,
        supervisionEnabled: Boolean,
        unlimited: Boolean,
        inExemptWindow: Boolean,
        recentlyVerified: Boolean,
        isSystemExempt: Boolean,
        hasLauncherActivity: Boolean
    ): Boolean
}
