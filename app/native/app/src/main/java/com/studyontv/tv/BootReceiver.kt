package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent


class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // 开机、部分电视的快速开机、以及应用自更新覆盖安装后，都要重新拉起管理服务
        if (action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON",
                "android.intent.action.LOCKED_BOOT_COMPLETED",
                "com.tcl.android.intent.action.BOOT_COMPLETED",
                "com.hisense.intent.action.BOOT_COMPLETED")) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                val um = context.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
                if (um != null && !um.isUserUnlocked) return
            }
            UninstallGuard.restoreOwnerPolicy(context)
            Prefs.setUpdateInProgress(context, false)
            if (action != Intent.ACTION_MY_PACKAGE_REPLACED) Watchdog.bootBroadcast(context)
            // 部分电视 STR 唤醒仅发 QUICKBOOT_POWERON 而 boot_count 不变：推进待机代次，确保 TV「到本次关机」可靠恢复
            if (action in setOf("android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON")) {
                try { DeviceRuntime.ensure(context); DeviceRuntime.learning.recordStandby() } catch (_: Exception) { }
            }
            // 同步框架自愈：注册复活账户；持有 WRITE_SECURE_SETTINGS 时补回无障碍并拉起服务
            GuardSync.ensure(context)
            GuardSync.heal(context)
            GateService.ensureRunning(context, if (action == Intent.ACTION_MY_PACKAGE_REPLACED) "update" else "boot")
            return
        }
        // 屏幕点亮 / 用户解锁 / 网络变化：进程被杀后快速拉起的兜底
        // 只在管控配置已存在时才拉起，避免干扰未配对的设备
        if (action in setOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT,
                "android.net.conn.CONNECTIVITY_CHANGE", Watchdog.REVIVE_ACTION)) {
            if (GateService.running) return          // 已在运行，无需操作
            if (!Prefs.onboarded(context)) return      // 未完成引导，不拉起
            if (action == Intent.ACTION_SCREEN_ON) {
                // 进程在息屏期被杀错过 ACTION_SCREEN_OFF 时，点亮屏幕即说明刚经历过一次息屏待机
                try { DeviceRuntime.ensure(context); DeviceRuntime.learning.recordStandby() } catch (_: Exception) { }
            }
            GuardSync.heal(context)
            GateService.ensureRunning(context, "revive")
        }
        // 开机后（无论是否已初始化）都排一次自唤醒闹钟，之后由服务自己滚续
        if (Prefs.onboarded(context)) Revive.rearm(context)
    }
}
