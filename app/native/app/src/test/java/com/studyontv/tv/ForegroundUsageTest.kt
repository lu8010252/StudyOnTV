package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundUsageTest {

    private val selfPkg = "com.studyontv.tv"

    @Test
    fun skipsInputMethodAndTransientPackagesWhenPickingRecentUsage() {
        val now = 10_000_000L
        val enabledImes = setOf("com.custom.ime")
        val candidates = listOf(
            Foreground.UsageCandidate("com.sohu.inputmethod.sogou", now - 1_000L),
            Foreground.UsageCandidate("com.huawei.secime", now - 2_000L),
            Foreground.UsageCandidate("com.custom.ime", now - 3_000L),
            Foreground.UsageCandidate("com.android.systemui", now - 4_000L),
            Foreground.UsageCandidate(selfPkg, now - 5_000L),
            Foreground.UsageCandidate("com.netease.open.course", now - 10_000L),
            Foreground.UsageCandidate("com.old.video.app", now - Foreground.STALE_MS - 1_000L)
        )

        val picked = Foreground.pickRecentUsage(candidates, now, selfPkg) { pkg ->
            Foreground.isInputMethodName(pkg) || pkg in enabledImes
        }

        assertEquals("com.netease.open.course", picked?.packageName)
    }

    @Test
    fun returnsNullWhenOnlyImeSelfTransientOrStaleEntriesExist() {
        val now = 10_000_000L
        val candidates = listOf(
            Foreground.UsageCandidate("com.baidu.input_huawei", now - 500L),
            Foreground.UsageCandidate("com.android.packageinstaller", now - 1_000L),
            Foreground.UsageCandidate(selfPkg, now - 2_000L),
            Foreground.UsageCandidate("com.example.stale", now - Foreground.STALE_MS - 1L),
            Foreground.UsageCandidate("com.example.zero", 0L)
        )

        val picked = Foreground.pickRecentUsage(candidates, now, selfPkg) { pkg ->
            Foreground.isInputMethodName(pkg)
        }

        assertNull(picked)
    }

    @Test
    fun treatsVendorVolumeAndBrightnessDialogsAsTransientWithoutHidingRealSettings() {
        // TCL #208 与海信 VIDAA 音量弹窗必须当成临时浮窗忽略，防止污染前台或触发设置豁免停计时
        assertTrue(Foreground.isTransientWindow("com.tcl.settings", "com.tcl.settings.module_volume.VolumeDialogNew"))
        assertTrue(Foreground.isTransientWindow("com.jamdeo.tv.service", "com.jamdeo.tv.volume.VolumePanel\$1"))
        assertTrue(Foreground.isTransientWindow("com.vendor.osd", "com.vendor.osd.BrightnessDialog"))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tcl.settings", "com.tcl.settings.module_volume.VolumeDialogNew", false))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.jamdeo.tv.service", "com.jamdeo.tv.volume.VolumePanel\$1", false))

        // 真正的系统设置页与视频应用绝不能被误判为临时浮窗
        assertFalse(Foreground.isTransientWindow("com.tcl.settings", "com.tcl.settings.MainActivity"))
        assertFalse(Foreground.isTransientWindow("com.tcl.settings", "com.tcl.settings.module_sound.SoundSettingsActivity"))
        assertFalse(Foreground.isTransientWindow("com.android.settings", "com.android.settings.Settings\$SoundSettingsActivity"))
        assertFalse(Foreground.isTransientWindow("rocks.aston.hongguotv.android5test", "rocks.aston.hongguotv.MainActivity"))
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tcl.settings", "com.tcl.settings.MainActivity", false))
    }

    @Test
    fun stickyUsageNeverExtendsSystemSettingsViaBackgroundPlayback() {
        // 30 分钟内正常采信
        assertTrue(Foreground.shouldKeepStickyUsage(isFresh = true, paused = false, playbackActive = false, whitelisted = false, isSettingsPkg = true))
        // 超过 30 分钟后：白名单应用继续续期，普通播放应用继续续期（#173）
        assertTrue(Foreground.shouldKeepStickyUsage(isFresh = false, paused = false, playbackActive = false, whitelisted = true, isSettingsPkg = false))
        assertTrue(Foreground.shouldKeepStickyUsage(isFresh = false, paused = false, playbackActive = true, whitelisted = false, isSettingsPkg = false))
        // 超过 30 分钟后：系统设置包绝不能借底层视频播放态无限续期（#208）
        assertFalse(Foreground.shouldKeepStickyUsage(isFresh = false, paused = false, playbackActive = true, whitelisted = false, isSettingsPkg = true))
        // 已退后台的应用不再续期
        assertFalse(Foreground.shouldKeepStickyUsage(isFresh = false, paused = true, playbackActive = true, whitelisted = true, isSettingsPkg = false))
    }
}
