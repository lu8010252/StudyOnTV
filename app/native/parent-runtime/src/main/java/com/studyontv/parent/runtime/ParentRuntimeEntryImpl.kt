package com.studyontv.parent.runtime

import android.app.Activity
import android.content.Context
import android.view.View
import com.studyontv.parent.host.ParentBrandGuideData
import com.studyontv.parent.host.ParentDeviceUpgradeHint
import com.studyontv.parent.host.ParentHostBridge
import com.studyontv.parent.host.ParentHostEnv
import com.studyontv.parent.host.ParentInstallParseData
import com.studyontv.parent.host.ParentPermissionSpecData
import com.studyontv.parent.host.ParentRuntimeModule
import org.json.JSONObject

/**
 * 家长端独立热更内核入口：同时打进 `:parent` 主包作为离线兜底，以及独立热更包 `com.studyontv.parent.runtime`。
 */
class ParentRuntimeEntryImpl : ParentRuntimeModule {
    override val runtimeVersion: String = BuildConfig.PARENT_RUNTIME_VERSION
    override val runtimeCode: Int = BuildConfig.PARENT_RUNTIME_CODE
    override fun hostApiVersion(): Int = BuildConfig.PARENT_HOST_API_VERSION

    @Volatile private var bridge: ParentHostBridge? = null
    @Volatile private var appContext: Context? = null

    override fun onStart(bridge: ParentHostBridge) {
        this.bridge = bridge
        bridge.log("info", "ParentRuntime", "parent runtime started: ${describe(bridge.env)}")
    }

    override fun onStop() {
        bridge = null
        LanDeviceUpgrader.resetTransientState()
        ParentHomeRuntimeView.resetState()
    }

    override fun describe(env: ParentHostEnv): String =
        "parentRuntime=$runtimeVersion($runtimeCode) host=${env.versionName}(${env.versionCode}) api=${hostApiVersion()}"

    override fun brandGuides(localeTag: String): List<ParentBrandGuideData> = listOf(
        ParentBrandGuideData(
            id = "xiaomi",
            brand = "小米 / 红米",
            steps = listOf(
                "设置 → 关于 → 连按 7 次版本号",
                "账号与安全 → 开「未知来源」与「ADB 调试」"
            )
        ),
        ParentBrandGuideData(
            id = "tcl",
            brand = "TCL / 雷鸟",
            steps = listOf(
                "设置 → 关于 → 连按版本号开开发者选项",
                "开发者选项 → 开「网络 ADB 调试」"
            )
        ),
        ParentBrandGuideData(
            id = "hisense",
            brand = "海信 / Vidda",
            steps = listOf(
                "设置 → 关于本机 → 连按确认键",
                "开发者选项 → 开「ADB 调试」"
            )
        ),
        ParentBrandGuideData(
            id = "skyworth",
            brand = "创维 / 酷开",
            steps = listOf(
                "设置 → 系统信息 → 连按 7 次确认键",
                "开启「ADB 调试」"
            )
        ),
        ParentBrandGuideData(
            id = "sony",
            brand = "索尼",
            steps = listOf(
                "设置 → 关于 → 连按 7 次系统版本",
                "开发者选项 → 开「USB 调试」"
            )
        ),
        ParentBrandGuideData(
            id = "box",
            brand = "盒子 / 投影",
            steps = listOf(
                "设置 → 关于 → 连按版本号",
                "开发者选项 → 开「ADB / 网络调试」"
            )
        ),
        ParentBrandGuideData(
            id = "phone",
            brand = "手机 / 平板",
            steps = listOf(
                "开发者选项 → 开「无线调试」看 IP:端口",
                "下方填 IP:端口（5555 端口直接填 IP）"
            )
        )
    )

    override fun buildPermissionPlan(
        pkg: String,
        sdk: Int,
        mergedA11y: String,
        mergedListeners: String
    ): List<ParentPermissionSpecData> {
        val list = ArrayList<ParentPermissionSpecData>()
        list.add(
            ParentPermissionSpecData(
                "perm_overlay",
                "悬浮窗权限",
                "appops set $pkg SYSTEM_ALERT_WINDOW allow",
                if (sdk >= 24) "cmd appops set $pkg SYSTEM_ALERT_WINDOW allow" else null
            )
        )
        list.add(
            ParentPermissionSpecData(
                "perm_usage",
                "使用情况权限",
                "appops set $pkg GET_USAGE_STATS allow",
                if (sdk >= 24) "cmd appops set $pkg GET_USAGE_STATS allow" else null
            )
        )
        if (sdk >= 26) {
            list.add(
                ParentPermissionSpecData(
                    "perm_install",
                    "在线升级权限",
                    "appops set $pkg REQUEST_INSTALL_PACKAGES allow",
                    "cmd appops set $pkg REQUEST_INSTALL_PACKAGES allow"
                )
            )
        }
        list.add(
            ParentPermissionSpecData(
                "perm_a11y",
                "无障碍服务",
                "settings put secure enabled_accessibility_services '$mergedA11y' && settings put secure accessibility_enabled 1"
            )
        )
        list.add(
            ParentPermissionSpecData(
                "perm_secure",
                "无障碍自愈权限",
                "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS"
            )
        )
        val revivalComponent = "$pkg/com.studyontv.tv.RevivalListener"
        val putListeners = "settings put secure enabled_notification_listeners '$mergedListeners'"
        val allowListener = "cmd notification allow_listener $revivalComponent"
        if (sdk >= 28) {
            list.add(ParentPermissionSpecData("perm_revival", "强停自动拉活", allowListener, putListeners))
        } else {
            list.add(
                ParentPermissionSpecData(
                    "perm_revival",
                    "强停自动拉活",
                    putListeners,
                    if (sdk >= 24) allowListener else null
                )
            )
        }
        if (sdk >= 33) {
            list.add(
                ParentPermissionSpecData(
                    "perm_notify",
                    "通知权限",
                    "pm grant $pkg android.permission.POST_NOTIFICATIONS"
                )
            )
        }
        if (sdk >= 23) {
            list.add(
                ParentPermissionSpecData(
                    "perm_battery",
                    "省电白名单",
                    "dumpsys deviceidle whitelist +$pkg",
                    if (sdk >= 24) "cmd deviceidle whitelist +$pkg" else null
                )
            )
        }
        return list
    }

    override fun parseInstallOutput(rawOutput: String): ParentInstallParseData {
        val trimmed = rawOutput.trim()
        if (trimmed.lines().any { it.trim().equals("Success", ignoreCase = true) }) {
            return ParentInstallParseData(true, "SUCCESS", "安装成功")
        }
        val code = Regex("Failure\\s*\\[([^\\]]+)]").find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val msg = when {
            code.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || code.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES") ->
                "签名不一致：请先卸载设备上的旧版再安装"
            code.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") ->
                "存储空间不足，请清理后重试"
            code.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                "设备已是更新版本，请选「仅修权限」"
            code.contains("INSTALL_FAILED_OLDER_SDK") ->
                "系统版本过低，不支持安装"
            code.contains("INSTALL_FAILED_USER_RESTRICTED") || trimmed.contains("SecurityException", ignoreCase = true) ->
                "系统拦截了安装，请在开发者选项允许「ADB 安装」或改用 U 盘安装"
            code.isNotEmpty() -> "安装失败（$code）"
            trimmed.isNotEmpty() -> "安装失败：${trimmed.lines().last().take(120)}"
            else -> "安装无响应，请查看设备屏幕是否弹出确认框"
        }
        return ParentInstallParseData(false, code, msg)
    }

    override fun evaluateDeviceUpgrade(
        deviceVersion: String,
        latestDeviceVersion: String,
        isOnline: Boolean,
        localOnly: Boolean
    ): ParentDeviceUpgradeHint {
        val cleanDev = LanDeviceUpgrader.cleanVersion(deviceVersion)
        val cleanLatest = LanDeviceUpgrader.cleanVersion(latestDeviceVersion)
        val suggest = !localOnly && isOnline && cleanDev.isNotEmpty() && cleanLatest.isNotEmpty() && isNewer(cleanLatest, cleanDev)
        // 已由首页顶部局域网优先升级卡接管的在线设备，隐藏旧宿主行内纯 ADB 按钮避免重复入口
        val handledByCard = suggest && bridge?.let {
            LanDeviceUpgrader.isHandledByHomeCard(it, cleanDev, cleanLatest, isOnline, localOnly)
        } == true
        return ParentDeviceUpgradeHint(latestVersion = cleanLatest, shouldSuggestUpgrade = suggest && !handledByCard)
    }

    override fun createHomeOverlayView(activity: Activity, bridge: ParentHostBridge, stateJson: String): View? {
        appContext = activity.applicationContext ?: activity
        // 旧宿主运行在内置首页时收到热更，触发一次 recreate 立即切入新版定制首页，无需重启 App
        ParentHomeRuntimeView.requestUpgradeToCustomHomeOnce(activity)
        return null
    }

    override fun replaceHomeContentView(activity: Activity, bridge: ParentHostBridge): View {
        appContext = activity.applicationContext ?: activity
        return ParentHomeRuntimeView.build(activity, bridge, runtimeVersion, apkManifestUrls())
    }

    override fun shouldTriggerSilentDeviceUpdateCheck(
        deviceVersion: String,
        latestDeviceVersion: String,
        localOnly: Boolean
    ): Boolean {
        if (localOnly) return false
        val cleanDev = LanDeviceUpgrader.cleanVersion(deviceVersion)
        if (cleanDev.isEmpty()) return false
        val cleanLatest = LanDeviceUpgrader.cleanVersion(latestDeviceVersion)
        return cleanLatest.isEmpty() || isNewer(cleanLatest, cleanDev)
    }

    override fun apkManifestUrls(): List<String> = listOf(
        "https://cdn.jsdelivr.net/gh/lu8010252/StudyOnTV@main/update.json",
        "https://raw.githubusercontent.com/lu8010252/StudyOnTV/main/update.json"
    )

    override fun devicePgyerKey(isTv: Boolean): String =
        if (isTv) "5c78c116f305ded2cd7f34edb69a70ec" else "9fa3ea546ca7601e842e3ead0be1679c"

    override fun handleConsoleBridge(action: String, payloadJson: String, deviceJson: String): String? {
        if (ParentFileExporter.isExportAction(action)) {
            val ctx = appContext ?: return """{"ok":false,"handled":false,"error":"no_context"}"""
            return ParentFileExporter.handleAction(ctx, action, payloadJson)
        }
        if (action == "ping") {
            return JSONObject()
                .put("ok", true)
                .put("runtimeVersion", runtimeVersion)
                .put("runtimeCode", runtimeCode)
                .put("hostApi", hostApiVersion())
                .toString()
        }
        val b = bridge ?: return null
        if (action == "saveRemotePair") {
            if (b.env.localOnly) return """{"ok":false,"error":"local_only"}"""
            val payload = try { JSONObject(payloadJson.ifBlank { "{}" }) } catch (_: Exception) { return """{"ok":false}""" }
            val devObj = try { JSONObject(deviceJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
            val parsed = ParentRemoteCrypto.parsePairCode(payload.optString("pairCode"))
                ?: return """{"ok":false,"error":"invalid_pair_code"}"""
            val keys = ParentRemoteCrypto.deriveKeys(parsed.rawKey)
            val id = devObj.optString("id").trim().ifEmpty {
                payload.optString("deviceId").trim().ifEmpty { "remote:${keys.roomId.take(12)}" }
            }
            val name = devObj.optString("name").trim().ifEmpty {
                payload.optString("name").trim().ifEmpty { "远程设备" }
            }
            val version = LanDeviceUpgrader.cleanVersion(
                devObj.optString("version").ifBlank { payload.optString("version") }
            )
            val isTv = if (devObj.has("isTv")) devObj.optBoolean("isTv", true) else payload.optBoolean("isTv", true)
            val questions = devObj.optInt("questions", payload.optInt("questions", 0)).coerceAtLeast(0)
            ParentRemoteTunnel.saveOrUpdate(
                b,
                ParentRemoteTunnel.RemoteDevice(
                    id = id,
                    name = name,
                    pairCode = parsed.normalizedCode,
                    relayUrl = parsed.relayUrl,
                    roomId = keys.roomId,
                    version = version,
                    isTv = isTv,
                    questions = questions,
                    lastSeenAt = System.currentTimeMillis()
                )
            )
            return """{"ok":true}"""
        }
        if (action == "removeRemotePair") {
            val payload = try { JSONObject(payloadJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
            val devObj = try { JSONObject(deviceJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
            val id = devObj.optString("id").trim().ifEmpty { payload.optString("deviceId").trim() }
            if (id.isNotEmpty()) ParentRemoteTunnel.removeByRoomOrId(b, id)
            return """{"ok":true}"""
        }
        return null
    }

    internal fun isNewer(latest: String, current: String): Boolean =
        LanDeviceUpgrader.isNewerVersion(latest, current)
}
