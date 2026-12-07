package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchAccessibilityUninstallTest {

    @Test
    fun detectsChineseAndEnglishUninstallPromptsIncludingAlertDialog() {
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("题了个题", "要卸载此应用吗？")
            )
        )
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("Do you want to uninstall StudyOnTV?")
            )
        )
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "com.android.packageinstaller.UninstallAlertDialogFragment",
                texts = listOf("StudyOnTV EU"),
                selfLabels = setOf("StudyOnTV EU")
            )
        )
    }

    @Test
    fun ignoresThirdPartyAppUninstallOrNonUninstallDialogs() {
        assertFalse(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "com.android.packageinstaller.UninstallAlertDialogFragment",
                texts = listOf("哔哩哔哩", "要卸载此应用吗？")
            )
        )
        assertFalse(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("题了个题", "安装完成")
            )
        )
    }

    @Test
    fun ignoresMiuiSecurityCenterOverlayWindowsButKeepsRealActivities() {
        val miui = "com.miui.securitycenter"
        assertTrue(SystemSettingsGuard.isVendorSecurityCenter(miui))
        // 微信上方弹出的小米隐私/安全提示浮层（非 Activity/Dialog）必须忽略，不污染前台
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "android.widget.FrameLayout", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "android.widget.LinearLayout", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.privacy.PrivacyBannerView", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, null, true))
        // 真正进入小米手机管家应用管理 / 权限设置 Activity 或弹窗仍必须保留并触发拦截
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.appmanager.ApplicationsDetailsActivity", true))
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.securityscan.MainActivity", true))
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "miuix.appcompat.app.AlertDialog", true))
        // 正常第三方应用（如微信）不受影响；但 Toast/PopupWindow 忽略
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tencent.mm", "com.tencent.mm.ui.LauncherUI", false))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tencent.mm", "android.widget.Toast", false))
    }

    @Test
    fun activeWindowFilterBlocksVendorOverlaysAndSystemWindowsWithoutBreakingNormalApps() {
        val self = "com.studyontv.tv"
        val appType = WatchAccessibilityService.WINDOW_TYPE_APPLICATION
        val systemType = 3 // AccessibilityWindowInfo.TYPE_SYSTEM
        // 普通正常应用（TYPE_APPLICATION 或无法获取窗口类型时）正常识别
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, appType))
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, null))
        // 系统浮层窗口（非 TYPE_APPLICATION）一律过滤
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, systemType))
        // 国产安全中心：系统浮层或未知窗口类型必须过滤，真实 TYPE_APPLICATION 保留
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, systemType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, null))
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, appType))
        // 自身、临时窗口、输入法均过滤
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow(self, self, false, false, false, appType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.android.systemui", self, true, false, false, appType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.sohu.inputmethod.sogou", self, false, true, false, appType))
    }

    @Test
    fun disablesKeyFilterOnHisenseVidaaDevicesToPreserveVendorVolumeUi() {
        // 海信 / VIDAA（含固件拼写 VIDDA_TV 与 Jamdeo）在答题页也保持关闭按键过滤，防止音量条退回 AOSP 白卡片
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Hisense", "Hisense", "VIDAA_TV"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "hisense", "hisense", "32X8N-PRO"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Unknown", "Unknown", "VIDDA_TV"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Jamdeo", "Jamdeo", "TV"))
        // 其它电视品牌在需要拦 Home 时正常开启，平时关闭
        assertTrue(WatchAccessibilityService.shouldRequestKeyFilter(true, "Xiaomi", "Xiaomi", "MiTV-MOOQ0"))
        assertTrue(WatchAccessibilityService.shouldRequestKeyFilter(true, "TCL", "TCL", "75Q10G"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(false, "Xiaomi", "Xiaomi", "MiTV-MOOQ0"))
    }

    @Test
    fun detectsPipAndVendorFreeformFloatingVideoOverLearningOrHome() {
        val self = "com.studyontv.mobile"
        val douyin = "com.ss.android.ugc.aweme"
        val course = "com.example.course"
        val app = WatchAccessibilityService.WINDOW_TYPE_APPLICATION
        val sys = 3

        // 1. 抖音以画中画（PiP）浮在全屏学习页上 -> 必须识别
        val pipWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(douyin, app, layer = 10, inPictureInPicture = true, width = 360, height = 640)
        )
        assertEquals(
            douyin,
            WatchAccessibilityService.findFloatingExternalPackage(pipWindows, self, self) { it == course }
        )

        // 2. 抖音以厂商自由小窗（layer 高于学习页）浮在上方 -> 必须识别
        val freeformWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(douyin, app, layer = 25, inPictureInPicture = false, width = 420, height = 720)
        )
        assertEquals(
            douyin,
            WatchAccessibilityService.findFloatingExternalPackage(freeformWindows, self, self) { it == course }
        )

        // 3. 切页过渡期间位于底层的普通应用（layer 低于学习页且非 PiP）、0 尺寸窗口、系统窗口、白名单网课 -> 一律不误报
        val safeWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(douyin, app, layer = 5, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(course, app, layer = 25, inPictureInPicture = false, width = 420, height = 720),
            WatchAccessibilityService.WindowSnapshot("com.android.systemui", sys, layer = 99, inPictureInPicture = false, width = 1080, height = 100),
            WatchAccessibilityService.WindowSnapshot(douyin, app, layer = 30, inPictureInPicture = false, width = 0, height = 0)
        )
        assertNull(
            WatchAccessibilityService.findFloatingExternalPackage(safeWindows, self, self) { it == course }
        )

        // 4. 抖音小窗浮在手机桌面上方 -> 同样识别，避免回桌面偷看
        val home = "com.miui.home"
        val homeFloating = listOf(
            WatchAccessibilityService.WindowSnapshot(home, app, layer = 2, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(douyin, app, layer = 20, inPictureInPicture = false, width = 400, height = 700)
        )
        assertEquals(
            douyin,
            WatchAccessibilityService.findFloatingExternalPackage(homeFloating, home, self) { it == home }
        )
    }
}
