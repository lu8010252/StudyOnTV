package com.studyontv.parent.host

import android.app.Activity
import android.view.View

/**
 * 独立家长端宿主底座与热更内核之间的稳定契约。
 *
 * `:parent` 严守零敏感权限红线（仅 INTERNET 与 ACCESS_NETWORK_STATE），负责 Activity 壳、
 * ADB 底层加密握手、设备持久化与受控网络原语；上层品牌指引、ADB 配权策略、旧版设备升级判定、
 * 扩展首页/向导视图以及未来远程控制逻辑均可在 `:parent-runtime` 内独立热更。
 */
object ParentHostContract {
    const val HOST_API_VERSION = 1
    const val ENTRY_CLASS = "com.studyontv.parent.runtime.ParentRuntimeEntryImpl"
}

data class ParentHostEnv(
    val versionName: String,
    val versionCode: Int,
    val localOnly: Boolean,
    val debug: Boolean
)

data class ParentBrandGuideData(
    val id: String,
    val brand: String,
    val steps: List<String>
)

data class ParentPermissionSpecData(
    val id: String,
    val title: String,
    val command: String,
    val fallbackCommand: String? = null
)

data class ParentInstallParseData(
    val success: Boolean,
    val code: String = "",
    val message: String = ""
)

data class ParentDeviceUpgradeHint(
    val latestVersion: String,
    val shouldSuggestUpgrade: Boolean
)

/** 宿主代家长端热更内核建立的受控 WebSocket 句柄（严格遵守 LOCAL_ONLY 隐私守卫）。 */
interface ParentHostWebSocket {
    fun sendText(text: String): Boolean
    fun sendBinary(data: ByteArray): Boolean
    fun close(code: Int = 1000, reason: String = "")
}

interface ParentHostWebSocketListener {
    fun onOpen() {}
    fun onText(text: String) {}
    fun onBinary(data: ByteArray) {}
    fun onClosed(code: Int, reason: String) {}
    fun onFailure(message: String) {}
}

/** 宿主暴露给家长端热更内核的通用底层能力桥接接口。 */
interface ParentHostBridge {
    val env: ParentHostEnv
    fun log(level: String, tag: String, message: String)

    // 1. 受控 rt_ 键值存储与已保存设备/会话读写
    fun kvGet(key: String): String = ""
    fun kvSet(key: String, value: String): Boolean = false
    fun kvRemove(key: String): Boolean = false
    fun devicesJson(): String = "[]"
    fun getSessionToken(deviceId: String): String = ""
    fun saveSessionToken(deviceId: String, token: String) {}

    // 2. 受控联网与长连接原语（EU 仅本地版严禁公网访问）
    fun httpRequest(reqJson: String): String = """{"ok":false,"status":0,"error":"unsupported"}"""
    fun openWebSocket(url: String, headersJson: String = "{}", listener: ParentHostWebSocketListener): ParentHostWebSocket? = null

    // 3. 局域网设备交互与系统跳转原语
    fun triggerDeviceUpdateCheck(baseUrl: String, token: String = ""): Boolean = false
    fun adbShell(ip: String, port: Int, command: String, timeoutMs: Int = 10_000): String = ""
    fun openUrl(activity: Activity, url: String) {}
    fun copyToClipboard(activity: Activity, label: String, text: String, toast: String) {}
    fun openDeviceConsole(activity: Activity, deviceJson: String) {}
    fun openAdbWizard(activity: Activity, prefillIp: String = "", fixOnly: Boolean = false, flavor: String = "tv") {}
}

interface ParentRuntimeModule {
    val runtimeVersion: String
    val runtimeCode: Int
    fun hostApiVersion(): Int
    fun describe(env: ParentHostEnv): String

    // 策略层
    fun brandGuides(localeTag: String = ""): List<ParentBrandGuideData>
    fun buildPermissionPlan(
        pkg: String,
        sdk: Int,
        mergedA11y: String,
        mergedListeners: String
    ): List<ParentPermissionSpecData>
    fun parseInstallOutput(rawOutput: String): ParentInstallParseData
    fun evaluateDeviceUpgrade(
        deviceVersion: String,
        latestDeviceVersion: String,
        isOnline: Boolean,
        localOnly: Boolean
    ): ParentDeviceUpgradeHint
    fun shouldTriggerSilentDeviceUpdateCheck(
        deviceVersion: String,
        latestDeviceVersion: String,
        localOnly: Boolean
    ): Boolean
    fun apkManifestUrls(): List<String>
    fun devicePgyerKey(isTv: Boolean): String

    // 原生 UI 扩展与全量接管挂点（默认返回 null 时使用宿主内置原生视图）
    fun createHomeOverlayView(activity: Activity, bridge: ParentHostBridge, stateJson: String): View? = null
    fun replaceHomeContentView(activity: Activity, bridge: ParentHostBridge): View? = null
    fun replaceAdbWizardView(activity: Activity, bridge: ParentHostBridge, prefillIp: String, fixOnly: Boolean): View? = null

    // WebView 扩展桥与生命周期事件
    fun handleConsoleBridge(action: String, payloadJson: String, deviceJson: String): String? = null
    fun onEvent(type: String, payloadJson: String) {}
    fun onStart(bridge: ParentHostBridge) {}
    fun onStop() {}
}
