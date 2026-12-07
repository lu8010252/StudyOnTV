package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardSyncTest {

    @Test
    fun allowsImmediateRebindOnColdStartBeforeCooldown() {
        // 开机第 5 秒，尚未重绑过（lastRebindAt = -1L），必须允许立即重绑
        assertTrue(GuardSync.canRebind(lastRebindAt = -1L, now = 5_000L))
    }

    @Test
    fun enforcesCooldownAfterRebind() {
        val t0 = 30_000L
        assertFalse(GuardSync.canRebind(lastRebindAt = t0, now = t0 + 1_000L))
        assertFalse(GuardSync.canRebind(lastRebindAt = t0, now = t0 + GuardSync.REBIND_COOLDOWN_MS))
        assertTrue(GuardSync.canRebind(lastRebindAt = t0, now = t0 + GuardSync.REBIND_COOLDOWN_MS + 1L))
    }

    @Test
    fun detectsMissingServiceInEnabledList() {
        val me = "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService"
        // 空列表 / 只有别的服务：需要补回
        assertTrue(GuardSync.needsHeal("", me))
        assertTrue(GuardSync.needsHeal("com.other/.Svc", me))
        // 已在列表里（含大小写差异）：不需要重复写
        assertFalse(GuardSync.needsHeal("com.other/.Svc:$me", me))
        assertFalse(GuardSync.needsHeal("com.other/.Svc:${me.uppercase()}", me))
        // 系统回写的短形式（pkg/.Cls）也必须识别，否则会反复追加重复项
        assertFalse(GuardSync.needsHeal("com.studyontv.tv/.WatchAccessibilityService", me))
        assertFalse(GuardSync.needsHeal("com.studyontv.tv/.WatchAccessibilityService:com.other/.Svc", me))
        assertEquals(
            "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService",
            GuardSync.normalizeComponent("com.studyontv.tv/.WatchAccessibilityService")
        )
    }

    @Test
    fun circuitBreakerStopsSecureWritesAfterSystemDenial() {
        assertTrue(GuardSync.canAttemptSecureWrite(hasPermission = true, deniedBySystem = false))
        assertFalse(GuardSync.canAttemptSecureWrite(hasPermission = false, deniedBySystem = false))
        assertFalse(GuardSync.canAttemptSecureWrite(hasPermission = true, deniedBySystem = true))
    }
}
