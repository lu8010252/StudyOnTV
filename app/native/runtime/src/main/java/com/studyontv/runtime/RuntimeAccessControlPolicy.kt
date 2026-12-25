package com.studyontv.runtime

import com.studyontv.host.AccessControlPolicy
import com.studyontv.host.HostBridge
import java.util.Locale

/**
 * 厂商安全中心列表、系统临时浮窗识别、防卸载清理与黑白名单规则，随 runtime-v* 热更生效。
 */
internal class RuntimeAccessControlPolicy(
    private val bridgeProvider: () -> HostBridge? = { null }
) : AccessControlPolicy {

    companion object {
        private const val MODE_BLACKLIST = "blacklist"
        private const val MODE_ALLOWLIST = "allowlist"
        private const val TAMPER_CLEAR_GUARD_MS = 1_500L
        private const val TAMPER_MAX_DURATION_MS = 60_000L

        private val CORE_SETTINGS = setOf(
            "com.android.settings",
            "com.android.tv.settings",
            "com.google.android.tv.settings",
            "com.samsung.accessibility"
        )

        private val VENDOR_SECURITY_CENTERS = setOf(
            "com.miui.securitycenter",
            "com.miui.guardprovider",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.oplus.appdetail",
            "com.vivo.permissionmanager",
            "com.iqoo.secure",
            "com.huawei.systemmanager",
            "com.hihonor.systemmanager",
            "com.zui.safecenter"
        )

        private val KNOWN_SETTINGS = CORE_SETTINGS + VENDOR_SECURITY_CENTERS

        private val TRANSIENT_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller"
        )
    }

    override fun isVendorSecurityCenter(pkg: String?): Boolean =
        pkg != null && pkg in VENDOR_SECURITY_CENTERS

    override fun isKnownSettingsPackage(pkg: String?): Boolean =
        pkg != null && pkg in KNOWN_SETTINGS

    override fun isTransientPackage(pkg: String?): Boolean =
        pkg != null && pkg in TRANSIENT_PACKAGES

    override fun isTransientClassName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val simple = className.substringAfterLast('.').substringBefore('$').lowercase(Locale.US)
        return simple.contains("volumedialog") ||
            simple.contains("volumepanel") ||
            simple.contains("volumepopup") ||
            simple.contains("volumebar") ||
            simple.contains("volumeoverlay") ||
            simple.contains("volumetoast") ||
            simple.contains("volumeui") ||
            simple.contains("brightnessdialog") ||
            simple.contains("brightnesspanel") ||
            simple.contains("brightnessbar") ||
            simple.contains("brightnesspopup")
    }

    override fun shouldKeepStickyUsage(
        isFresh: Boolean,
        paused: Boolean,
        playbackActive: Boolean,
        whitelisted: Boolean,
        isSettingsPkg: Boolean
    ): Boolean {
        if (isFresh) return true
        if (paused) return false
        if (whitelisted) return true
        return playbackActive && !isSettingsPkg
    }

    override fun shouldClearTamper(
        flaggedAt: Long,
        pkg: String?,
        selfPackage: String?,
        isTransient: Boolean,
        isSettingsPkg: Boolean,
        now: Long
    ): Boolean {
        if (flaggedAt <= 0L) return false
        val elapsed = now - flaggedAt
        if (pkg.isNullOrEmpty()) return elapsed >= TAMPER_MAX_DURATION_MS
        if (elapsed < TAMPER_CLEAR_GUARD_MS) return false
        if (pkg == selfPackage || isTransient) return false
        if (pkg.contains("packageinstaller", ignoreCase = true) || isSettingsPkg) return false
        return true
    }

    override fun isAppBlocked(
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
    ): Boolean {
        val bypassed = !supervisionEnabled || unlimited || inExemptWindow || recentlyVerified ||
            pkg.isNullOrEmpty() || pkg == ownPackage || isSystemExempt || pkg in watchWhitelist
        RuntimeAppDailyLimits.noteAccessDecision(pkg, bypassed)
        if (bypassed) return false
        val blockedByList = when (mode.trim()) {
            MODE_BLACKLIST -> pkg in restrictedApps
            MODE_ALLOWLIST -> restrictedApps.isNotEmpty() && hasLauncherActivity && pkg !in restrictedApps
            else -> false
        }
        if (blockedByList) return true
        return RuntimeAppDailyLimits.isLimitReached(bridgeProvider(), pkg)
    }
}
