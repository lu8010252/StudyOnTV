package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAccessPolicyAndReminderTest {
    @Test
    fun blacklistBlocksListedAppAndRespectsSafetyBypasses() {
        val blocked = setOf("com.ss.android.ugc.aweme", "com.tencent.game")
        assertTrue(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_BLACKLIST,
                restrictedApps = blocked,
                watchWhitelist = emptySet(),
                pkg = "com.ss.android.ugc.aweme",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        // 未在黑名单的应用放行
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_BLACKLIST,
                restrictedApps = blocked,
                watchWhitelist = emptySet(),
                pkg = "com.cctv.yangshipin",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        // 无限解锁 / 大人豁免时段 / 免计时白名单 / 刚验完密码均不拦截
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_BLACKLIST,
                restrictedApps = blocked,
                watchWhitelist = emptySet(),
                pkg = "com.ss.android.ugc.aweme",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = true,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_BLACKLIST,
                restrictedApps = blocked,
                watchWhitelist = emptySet(),
                pkg = "com.ss.android.ugc.aweme",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = true,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_BLACKLIST,
                restrictedApps = blocked,
                watchWhitelist = setOf("com.ss.android.ugc.aweme"),
                pkg = "com.ss.android.ugc.aweme",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
    }

    @Test
    fun allowlistOnlyBlocksLaunchableExternalAppsAndNeverBricksEmptyList() {
        val allowed = setOf("com.cctv.yangshipin")
        // 列表为空时绝不拦截，避免家长刚切模式把电视锁死
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_ALLOWLIST,
                restrictedApps = emptySet(),
                watchWhitelist = emptySet(),
                pkg = "com.example.video",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        // 仅允许列表内的应用放行，其它有桌面入口的第三方视频/游戏拦截
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_ALLOWLIST,
                restrictedApps = allowed,
                watchWhitelist = emptySet(),
                pkg = "com.cctv.yangshipin",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        assertTrue(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_ALLOWLIST,
                restrictedApps = allowed,
                watchWhitelist = emptySet(),
                pkg = "com.example.game",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = true
            )
        )
        // 没有桌面入口的隐藏厂商系统服务绝不误拦
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_ALLOWLIST,
                restrictedApps = allowed,
                watchWhitelist = emptySet(),
                pkg = "com.vendor.hidden.media.service",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = false,
                hasLauncherActivity = false
            )
        )
        // 系统桌面与自家包名绝不拦截
        assertFalse(
            AppAccessPolicy.isBlocked(
                mode = AppAccessPolicy.MODE_ALLOWLIST,
                restrictedApps = allowed,
                watchWhitelist = emptySet(),
                pkg = "com.mitv.tvhome",
                ownPackage = "com.studyontv.tv",
                supervisionEnabled = true,
                unlimited = false,
                inExemptWindow = false,
                recentlyVerified = false,
                isSystemExempt = true,
                hasLauncherActivity = true
            )
        )
    }

    @Test
    fun reminderNormalizeClampsDurationAndValidatesMessage() {
        val req = ReminderOverlay.normalizeRequest("  该喝水了\n快去喝  ", 300)
        assertEquals("该喝水了 快去喝", req.message)
        assertEquals(ReminderOverlay.MAX_DURATION_SECONDS, req.durationSeconds)

        val minReq = ReminderOverlay.normalizeRequest("该吃饭了", 1)
        assertEquals(ReminderOverlay.MIN_DURATION_SECONDS, minReq.durationSeconds)

        val defaultReq = ReminderOverlay.normalizeRequest("该写作业了", null)
        assertEquals(ReminderOverlay.DEFAULT_DURATION_SECONDS, defaultReq.durationSeconds)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderNormalizeRejectsBlankMessage() {
        ReminderOverlay.normalizeRequest("   \n ", 15)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderNormalizeRejectsOverlongMessage() {
        ReminderOverlay.normalizeRequest("a".repeat(81), 15)
    }

    @Test
    fun reminderRouteAuthRequiresParentOrControlToken() {
        // 家长会话允许
        assertNull(LanAccessPolicy.checkApiAccess("POST", "/api/reminder", deviceAccess = false, parent = true, integration = null))
        // 第三方控制令牌允许，只读令牌与学习页设备令牌拒绝
        assertNull(LanAccessPolicy.checkApiAccess("POST", "/api/reminder", deviceAccess = false, parent = false, integration = IntegrationAuth.Scope(read = true, control = true)))
        assertNotNull(LanAccessPolicy.checkApiAccess("POST", "/api/reminder", deviceAccess = false, parent = false, integration = IntegrationAuth.Scope(read = true, control = false)))
        assertNotNull(LanAccessPolicy.checkApiAccess("POST", "/api/reminder", deviceAccess = true, parent = false, integration = null))
    }
}
