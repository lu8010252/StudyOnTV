package com.studyontv.tv

import org.json.JSONObject

/**
 * 手机 / 平板锁屏播放音频（音乐、听书、故事）时的计时与到点停播策略。
 * 电视端与未开启开关的设备一律返回 [LockedAudioAction.NONE]，不影响原有息屏即暂停行为。
 */
internal enum class LockedAudioAction {
    NONE,
    COUNT,
    PAUSE_AUDIO
}

internal object LockScreenAudioPolicy {
    /** 判定锁屏或息屏期间检测到后台音频播放时的处置动作。 */
    internal fun decide(
        enabled: Boolean,
        isTv: Boolean,
        awake: Boolean,
        shuttingDown: Boolean,
        monitoring: Boolean,
        audioPlaying: Boolean,
        free: Boolean,
        whitelisted: Boolean,
        statusReason: String,
        appRestricted: Boolean,
        pendingFeedback: Boolean,
        practiceMode: Boolean
    ): LockedAudioAction {
        if (!enabled || isTv || awake || shuttingDown || !monitoring || !audioPlaying) {
            return LockedAudioAction.NONE
        }
        if (free || whitelisted) return LockedAudioAction.NONE
        val blocked = statusReason.isNotEmpty() || appRestricted || pendingFeedback || practiceMode
        return if (blocked) LockedAudioAction.PAUSE_AUDIO else LockedAudioAction.COUNT
    }

    /** 解析锁屏音频归属包名：当前包名为空或桌面/系统临时窗口时，回退到锁屏前最近一个非桌面应用。 */
    internal fun resolveAudioPackage(
        pkg: String?,
        isLauncher: Boolean,
        isTransient: Boolean,
        lastNonLauncherPkg: String?
    ): String? {
        val current = pkg?.takeIf { it.isNotEmpty() && !isLauncher && !isTransient }
        return current ?: lastNonLauncherPkg?.takeIf { it.isNotEmpty() }
    }

    /** 判断服务在锁屏态重启后是否允许补算上次心跳期间的音频播放时长。 */
    internal fun allowWatchGapRecovery(
        interactive: Boolean,
        isTv: Boolean,
        lockScreenAudioEnabled: Boolean,
        audioPlaying: Boolean
    ): Boolean = interactive || (!isTv && lockScreenAudioEnabled && audioPlaying)
}

internal fun GateService.evaluateLockedAudioImpl(
    config: JSONObject,
    awake: Boolean,
    monitoring: Boolean,
    free: Boolean,
    unlimited: Boolean,
    inExemptWindow: Boolean,
    statusReason: String,
    pendingFeedback: Boolean,
    practiceMode: Boolean,
    pkg: String?,
    isLauncherPkg: Boolean,
    isTransientPkg: Boolean
): LockedAudioAction {
    val enabled = config.optBoolean("lockScreenAudioEnabled", false)
    if (!enabled || DeviceBridge.isTv(this) || awake || shuttingDown || !monitoring) {
        return LockedAudioAction.NONE
    }
    val audioPlaying = Playback.hasActive(this) && !SpeechReader.speakingRecently()
    if (!audioPlaying) return LockedAudioAction.NONE
    val audioPkg = LockScreenAudioPolicy.resolveAudioPackage(pkg, isLauncherPkg, isTransientPkg, lastNonLauncherPkg)
    val audioWhitelisted = audioPkg != null && whitelistNow.contains(audioPkg)
    val audioAppBlocked = !free && !audioWhitelisted && audioPkg != null && AppAccessPolicy.isBlocked(
        mode = config.optString("appAccessMode", AppAccessPolicy.MODE_NONE),
        restrictedApps = AppAccessPolicy.restrictedAppsOf(config),
        watchWhitelist = whitelistNow,
        pkg = audioPkg,
        ownPackage = packageName,
        supervisionEnabled = true,
        unlimited = unlimited,
        inExemptWindow = inExemptWindow,
        recentlyVerified = AdminAuth.recentlyVerified(),
        isSystemExempt = exempt(audioPkg, includeLauncher = true),
        hasLauncherActivity = AppAccessPolicy.hasLauncherActivity(this, audioPkg)
    )
    return LockScreenAudioPolicy.decide(
        enabled = true,
        isTv = false,
        awake = false,
        shuttingDown = false,
        monitoring = true,
        audioPlaying = true,
        free = free,
        whitelisted = audioWhitelisted,
        statusReason = statusReason,
        appRestricted = audioAppBlocked,
        pendingFeedback = pendingFeedback,
        practiceMode = practiceMode
    )
}
