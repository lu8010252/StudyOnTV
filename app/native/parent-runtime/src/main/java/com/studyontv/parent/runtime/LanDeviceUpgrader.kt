package com.studyontv.parent.runtime

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.studyontv.parent.host.ParentHostBridge
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 家长端旧版设备升级分流器：
 * 1. 对 v0.5.16+ 在线旧设备优先通过局域网 HTTP 调 `/api/update` -> `/api/update/check` -> `/api/update/install`，
 *    命中官方静默能力时零操作后台更新，否则直接在电视/平板屏幕拉起安装确认页；
 * 2. 遇到 v0.5.1–v0.5.15 无远程安装接口、设备无法连接更新服务器、下载失败或 HTTP 不可达时，自动切到无线 ADB 推送；
 * 3. 遇到 401 未登录时原位提供「去登录 / 无线 ADB」双入口，零弹窗；遇到 403 纯本地设备时直接停止不越权外联。
 */
object LanDeviceUpgrader {
    private const val RECENT_ONLINE_WINDOW_MS = 15L * 60L * 1000L
    private const val CHECK_POLL_MAX = 12
    private const val CHECK_POLL_INTERVAL_MS = 700L
    private const val INSTALL_POLL_MAX = 15
    private const val INSTALL_POLL_INTERVAL_MS = 800L

    enum class Stage {
        IDLE,
        CHECKING,
        INSTALLING,
        DONE_SILENT,
        DONE_CONFIRM,
        NEEDS_LOGIN,
        LOCAL_ONLY_DEVICE,
        FALLBACK_ADB
    }

    data class UpgradeUiState(
        val stage: Stage = Stage.IDLE,
        val message: String = "",
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    data class DeviceRecord(
        val id: String,
        val name: String,
        val ip: String,
        val port: Int,
        val scheme: String,
        val version: String,
        val isTv: Boolean,
        val lastSeenAt: Long,
        val rawJson: String
    ) {
        val baseUrl: String get() = buildDeviceBaseUrl(scheme, ip, port)
        val flavor: String get() = if (isTv) "tv" else "mobile"
    }

    private val taskStates = ConcurrentHashMap<String, UpgradeUiState>()
    private val inFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val activeRenderers = ConcurrentHashMap<String, (UpgradeUiState) -> Unit>()

    fun resetTransientState() {
        taskStates.clear()
        inFlight.clear()
        activeRenderers.clear()
    }

    /** v0.5.16 起设备端提供 `POST /api/update/install`；更早版本直接走无线 ADB 推包。 */
    fun supportsLanRemoteInstall(deviceVersion: String): Boolean {
        val clean = cleanVersion(deviceVersion)
        if (clean.isEmpty()) return false
        val parts = clean.substringBefore('+').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val major = parts.getOrElse(0) { 0 }
        val minor = parts.getOrElse(1) { 0 }
        val patch = parts.getOrElse(2) { 0 }
        return when {
            major != 0 -> major > 0
            minor != 5 -> minor > 5
            else -> patch >= 16
        }
    }

    fun cleanVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(latest: String, current: String): Boolean {
        val cleanLatest = cleanVersion(latest)
        val cleanCurrent = cleanVersion(current)
        if (cleanLatest.isEmpty() || cleanCurrent.isEmpty()) return false
        val remoteCore = cleanLatest.substringBefore('+').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val localCore = cleanCurrent.substringBefore('+').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(remoteCore.size, localCore.size)) {
            val x = remoteCore.getOrElse(i) { 0 }
            val y = localCore.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val remotePre = cleanLatest.substringBefore('+').substringAfter('-', "")
        val localPre = cleanCurrent.substringBefore('+').substringAfter('-', "")
        if (remotePre.isEmpty() && localPre.isNotEmpty()) return true
        if (remotePre.isNotEmpty() && localPre.isEmpty()) return false
        return false
    }

    internal fun buildDeviceBaseUrl(scheme: String, ip: String, port: Int): String {
        val cleanScheme = if (scheme.trim().equals("https", ignoreCase = true)) "https" else "http"
        val cleanIp = ip.trim().trimStart('[').trimEnd(']')
        if (cleanIp.isEmpty() || cleanIp.any { it <= ' ' || it == '/' || it == '@' || it == '\\' }) return ""
        val validPort = if (port in 1..65535) port else if (cleanScheme == "https") 443 else 8099
        val hostPart = if (cleanIp.contains(':')) "[$cleanIp]" else cleanIp
        val omitPort = (cleanScheme == "http" && validPort == 80) || (cleanScheme == "https" && validPort == 443)
        return if (omitPort) "$cleanScheme://$hostPart" else "$cleanScheme://$hostPart:$validPort"
    }

    internal fun parseDevices(devicesJson: String): List<DeviceRecord> {
        val arr = try { JSONArray(devicesJson.ifBlank { "[]" }) } catch (_: Exception) { return emptyList() }
        val out = ArrayList<DeviceRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val ip = obj.optString("ip").trim()
            val scheme = obj.optString("scheme", "http").trim().lowercase(Locale.US)
                .let { if (it == "https") "https" else "http" }
            val port = obj.optInt("port", if (scheme == "https") 443 else 8099)
            val base = buildDeviceBaseUrl(scheme, ip, port)
            if (base.isEmpty()) continue
            val id = obj.optString("id").trim().ifEmpty { ip }
            val name = obj.optString("name").trim().ifEmpty { ip }
            out.add(
                DeviceRecord(
                    id = id,
                    name = name,
                    ip = ip,
                    port = port,
                    scheme = scheme,
                    version = cleanVersion(obj.optString("version")),
                    isTv = obj.optBoolean("isTv", true),
                    lastSeenAt = obj.optLong("lastSeenAt", 0L),
                    rawJson = obj.toString()
                )
            )
        }
        return out
    }

    fun selectUpgradeCandidates(
        devicesJson: String,
        latestVersion: String,
        onlineCount: Int,
        localOnly: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): List<DeviceRecord> {
        val cleanLatest = cleanVersion(latestVersion)
        if (localOnly || onlineCount <= 0 || cleanLatest.isEmpty()) return emptyList()
        return parseDevices(devicesJson).filter { dev ->
            dev.version.isNotEmpty() &&
                isNewerVersion(cleanLatest, dev.version) &&
                dev.lastSeenAt > 0L &&
                nowMs - dev.lastSeenAt <= RECENT_ONLINE_WINDOW_MS
        }
    }

    /** 供 evaluateDeviceUpgrade 判断是否已由首页顶部统一升级卡接管，避免旧宿主行内 ADB 按钮重复展示。 */
    internal fun isHandledByHomeCard(
        bridge: ParentHostBridge,
        deviceVersion: String,
        latestDeviceVersion: String,
        isOnline: Boolean,
        localOnly: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (localOnly || !isOnline || bridge.env.localOnly) return false
        val cleanDev = cleanVersion(deviceVersion)
        val cleanLatest = cleanVersion(latestDeviceVersion)
        if (cleanDev.isEmpty() || cleanLatest.isEmpty() || !isNewerVersion(cleanLatest, cleanDev)) return false
        return selectUpgradeCandidates(
            devicesJson = bridge.devicesJson(),
            latestVersion = cleanLatest,
            onlineCount = 1,
            localOnly = false,
            nowMs = nowMs
        ).any { it.version == cleanDev }
    }

    internal fun classifyPostInstallSnapshot(statusObj: JSONObject, fallbackVersion: String): UpgradeUiState? {
        val state = statusObj.optString("installState").trim().lowercase(Locale.US)
        val silentCap = statusObj.optString("silentCapability").trim().lowercase(Locale.US)
        val targetVer = cleanVersion(statusObj.optString("latest").ifBlank { fallbackVersion })
        val verTag = if (targetVer.isNotEmpty()) " v$targetVer" else ""
        val serverMsg = statusObj.optString("installMessage").trim()
        return when (state) {
            "error" -> UpgradeUiState(
                Stage.FALLBACK_ADB,
                if (serverMsg.isNotEmpty()) "设备更新失败：$serverMsg，已切到无线 ADB" else "设备下载安装包失败，已切到无线 ADB"
            )
            "installing" -> if (silentCap == "device_owner" || silentCap == "self_update") {
                UpgradeUiState(Stage.DONE_SILENT, "已提交后台静默升级$verTag，完成后将自动恢复")
            } else {
                UpgradeUiState(Stage.DONE_CONFIRM, "已推送到设备屏幕，请在设备上确认安装")
            }
            "downloading" -> {
                val pct = statusObj.optInt("installProgress", -1)
                val pctText = if (pct in 0..100) " $pct%" else ""
                UpgradeUiState(Stage.INSTALLING, "设备正在下载$verTag$pctText…")
            }
            else -> null
        }
    }

    private data class HttpResp(val ok: Boolean, val status: Int, val body: String, val error: String)

    private fun callDeviceHttp(
        bridge: ParentHostBridge,
        method: String,
        url: String,
        token: String,
        body: String = "",
        timeoutMs: Int = 8_000
    ): HttpResp {
        val headers = JSONObject()
        if (method != "GET" && method != "HEAD") {
            headers.put("Content-Type", "application/json; charset=utf-8")
        }
        val cleanToken = token.trim()
        if (cleanToken.isNotEmpty() && !cleanToken.contains('\r') && !cleanToken.contains('\n')) {
            headers.put("Authorization", "Bearer $cleanToken")
        }
        val req = JSONObject()
            .put("method", method)
            .put("url", url)
            .put("timeoutMs", timeoutMs)
            .put("headers", headers)
        if (body.isNotEmpty()) req.put("body", body)
        val raw = bridge.httpRequest(req.toString())
        val obj = try { JSONObject(raw) } catch (_: Exception) {
            return HttpResp(false, 0, "", "invalid response")
        }
        return HttpResp(
            ok = obj.optBoolean("ok", false),
            status = obj.optInt("status", 0),
            body = obj.optString("body", ""),
            error = obj.optString("error", "")
        )
    }

    private fun parseJsonOrNull(body: String): JSONObject? = try {
        if (body.isBlank()) null else JSONObject(body)
    } catch (_: Exception) {
        null
    }

    private fun mapNonSuccessHttp(resp: HttpResp, stageHint: String): UpgradeUiState = when {
        resp.status == 401 -> UpgradeUiState(Stage.NEEDS_LOGIN, "需先登录一次设备后台，或直接用无线 ADB 升级")
        resp.status == 403 -> UpgradeUiState(Stage.LOCAL_ONLY_DEVICE, "该设备为纯本地隐私版，不支持在线更新")
        resp.status == 404 || resp.status == 405 -> UpgradeUiState(Stage.FALLBACK_ADB, "设备版本不支持局域网安装，已切到无线 ADB")
        resp.status == 0 -> UpgradeUiState(Stage.FALLBACK_ADB, "无法连接设备接口，已切到无线 ADB")
        else -> UpgradeUiState(Stage.FALLBACK_ADB, "${stageHint}失败，已切到无线 ADB")
    }

    /**
     * 执行「局域网 HTTP 优先 -> 失败自动切无线 ADB」完整分流状态机。
     * 所有网络调用均走 `ParentHostBridge.httpRequest`，自动继承无代理、禁重定向与 LOCAL_ONLY 守卫。
     */
    fun executeLanFirstUpgrade(
        dev: DeviceRecord,
        latestVersion: String,
        bridge: ParentHostBridge,
        onState: (UpgradeUiState) -> Unit,
        sleepMs: (Long) -> Unit = { Thread.sleep(it) }
    ): UpgradeUiState {
        fun emit(state: UpgradeUiState): UpgradeUiState {
            onState(state)
            return state
        }
        if (bridge.env.localOnly) {
            return emit(UpgradeUiState(Stage.LOCAL_ONLY_DEVICE, "纯本地隐私版不支持在线更新"))
        }
        if (!supportsLanRemoteInstall(dev.version)) {
            bridge.log("info", "ParentUpgrade", "${dev.name} v${dev.version} < 0.5.16, direct ADB fallback")
            return emit(UpgradeUiState(Stage.FALLBACK_ADB, "v${dev.version} 不支持局域网安装，已切到无线 ADB"))
        }
        val baseUrl = dev.baseUrl
        if (baseUrl.isEmpty()) {
            return emit(UpgradeUiState(Stage.FALLBACK_ADB, "设备地址无效，已切到无线 ADB"))
        }
        val token = bridge.getSessionToken(dev.id)

        emit(UpgradeUiState(Stage.CHECKING, "正在连接 ${dev.name}…"))
        var statusResp = callDeviceHttp(bridge, "GET", "$baseUrl/api/update", token, timeoutMs = 5_000)
        if (!statusResp.ok) {
            bridge.log("warn", "ParentUpgrade", "GET /api/update failed status=${statusResp.status} dev=${dev.name}")
            return emit(mapNonSuccessHttp(statusResp, "读取更新状态"))
        }
        var statusObj = parseJsonOrNull(statusResp.body)
            ?: return emit(UpgradeUiState(Stage.FALLBACK_ADB, "设备返回异常，已切到无线 ADB"))

        // 若设备已经在安装流程中，直接回报当前状态，不重复提交
        val existingState = statusObj.optString("installState").trim().lowercase(Locale.US)
        if (existingState == "installing") {
            classifyPostInstallSnapshot(statusObj, latestVersion)?.let { return emit(it) }
        }

        var lastSilentCap = statusObj.optString("silentCapability").trim().lowercase(Locale.US)

        // 若旧设备尚未查出新版，先触发异步 /api/update/check 并短轮询等待结果
        if (!statusObj.optBoolean("hasUpdate", false)) {
            emit(UpgradeUiState(Stage.CHECKING, "正在通知设备检查新版本…"))
            val checkResp = callDeviceHttp(bridge, "POST", "$baseUrl/api/update/check", token, body = "{}", timeoutMs = 6_000)
            if (!checkResp.ok) {
                bridge.log("warn", "ParentUpgrade", "POST /api/update/check failed status=${checkResp.status}")
                return emit(mapNonSuccessHttp(checkResp, "触发更新检查"))
            }
            parseJsonOrNull(checkResp.body)?.let { statusObj = it }
            var polls = 0
            while (!statusObj.optBoolean("hasUpdate", false) && polls < CHECK_POLL_MAX) {
                val stillChecking = statusObj.optBoolean("checking", false)
                if (!stillChecking && polls > 0) break
                sleepMs(CHECK_POLL_INTERVAL_MS)
                polls++
                statusResp = callDeviceHttp(bridge, "GET", "$baseUrl/api/update", token, timeoutMs = 5_000)
                if (!statusResp.ok) return emit(mapNonSuccessHttp(statusResp, "查询更新结果"))
                statusObj = parseJsonOrNull(statusResp.body) ?: break
                lastSilentCap = statusObj.optString("silentCapability").trim().lowercase(Locale.US).ifEmpty { lastSilentCap }
            }
            if (!statusObj.optBoolean("hasUpdate", false)) {
                bridge.log("info", "ParentUpgrade", "${dev.name} check found no update (likely DNS/network), fallback ADB")
                return emit(UpgradeUiState(Stage.FALLBACK_ADB, "设备连不上更新服务器，已切到无线 ADB"))
            }
        }

        emit(UpgradeUiState(Stage.INSTALLING, "正在推送更新到设备…"))
        val installResp = callDeviceHttp(bridge, "POST", "$baseUrl/api/update/install", token, body = "{}", timeoutMs = 8_000)
        if (!installResp.ok) {
            bridge.log("warn", "ParentUpgrade", "POST /api/update/install failed status=${installResp.status}")
            return emit(mapNonSuccessHttp(installResp, "触发局域网安装"))
        }
        parseJsonOrNull(installResp.body)?.let { obj ->
            lastSilentCap = obj.optString("silentCapability").trim().lowercase(Locale.US).ifEmpty { lastSilentCap }
            val immediate = classifyPostInstallSnapshot(obj, latestVersion)
            if (immediate != null && immediate.stage != Stage.INSTALLING) {
                return emit(immediate)
            }
            if (immediate != null) emit(immediate)
        }

        var lastRawState = ""
        var retriedAfterPreDownload = false
        for (i in 0 until INSTALL_POLL_MAX) {
            sleepMs(INSTALL_POLL_INTERVAL_MS)
            val pollResp = callDeviceHttp(bridge, "GET", "$baseUrl/api/update", token, timeoutMs = 5_000)
            if (pollResp.status == 0) {
                // 静默升级已重启电视端进程时局域网会短暂断开，视为已触发而非失败
                return if (lastSilentCap == "device_owner" || lastSilentCap == "self_update") {
                    emit(UpgradeUiState(Stage.DONE_SILENT, "设备正在重启完成静默升级"))
                } else {
                    emit(UpgradeUiState(Stage.DONE_CONFIRM, "已触发设备升级，请查看设备屏幕"))
                }
            }
            if (pollResp.status == 401) {
                return emit(mapNonSuccessHttp(pollResp, "查询安装进度"))
            }
            if (!pollResp.ok) continue
            val obj = parseJsonOrNull(pollResp.body) ?: continue
            lastSilentCap = obj.optString("silentCapability").trim().lowercase(Locale.US).ifEmpty { lastSilentCap }
            lastRawState = obj.optString("installState").trim().lowercase(Locale.US)
            // /api/update/check 触发后台预下载占用状态机时，首次 /api/update/install 会返回 200 但未真正入队；
            // 预下载完成回到 idle 且 apkReady=true 后补发一次 install 即可秒装。
            if (lastRawState == "idle" && obj.optBoolean("apkReady", false) && !retriedAfterPreDownload) {
                retriedAfterPreDownload = true
                val retryResp = callDeviceHttp(bridge, "POST", "$baseUrl/api/update/install", token, body = "{}", timeoutMs = 8_000)
                if (!retryResp.ok) return emit(mapNonSuccessHttp(retryResp, "触发局域网安装"))
                parseJsonOrNull(retryResp.body)?.let { retryObj ->
                    lastSilentCap = retryObj.optString("silentCapability").trim().lowercase(Locale.US).ifEmpty { lastSilentCap }
                    val immediate = classifyPostInstallSnapshot(retryObj, latestVersion)
                    if (immediate != null && immediate.stage != Stage.INSTALLING) return emit(immediate)
                    if (immediate != null) emit(immediate)
                }
                continue
            }
            val next = classifyPostInstallSnapshot(obj, latestVersion)
            if (next != null) {
                if (next.stage == Stage.INSTALLING) {
                    emit(next)
                } else {
                    return emit(next)
                }
            }
        }

        return if (lastRawState == "downloading") {
            emit(UpgradeUiState(Stage.DONE_CONFIRM, "设备正在后台下载新版本，完成后会自动提示安装"))
        } else {
            emit(UpgradeUiState(Stage.FALLBACK_ADB, "设备未响应安装请求，已切到无线 ADB"))
        }
    }

    /** 首页顶部克制升级卡：仅在存在最近在线的旧版设备时出现，零弹窗、单手可达。 */
    fun buildHomeUpgradeCard(
        activity: Activity,
        bridge: ParentHostBridge,
        stateJson: String
    ): View? {
        if (bridge.env.localOnly) return null
        val state = try { JSONObject(stateJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
        val onlineCount = state.optInt("onlineCount", 0)
        val latestVersion = cleanVersion(state.optString("latestDeviceVersion"))
        val candidates = selectUpgradeCandidates(
            devicesJson = bridge.devicesJson(),
            latestVersion = latestVersion,
            onlineCount = onlineCount,
            localOnly = bridge.env.localOnly
        )
        // 清理已升级完毕设备的临时状态
        val activeIds = candidates.map { it.id }.toSet()
        for (k in taskStates.keys.toList()) {
            if (k !in activeIds && k !in inFlight) taskStates.remove(k)
        }
        if (candidates.isEmpty()) return null

        val p = readPalette(activity)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(activity, p.surface, radiusDp = 14, strokeColor = p.border)
        }
        for ((idx, dev) in candidates.withIndex()) {
            if (idx > 0) {
                card.addView(View(activity).apply {
                    setBackgroundColor(p.border)
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply {
                        marginStart = dp(activity, 16)
                    }
                })
            }
            // 用户从设备控制台登录返回后，自动清掉 NEEDS_LOGIN 提示，直接恢复一键升级
            val current = taskStates[dev.id]
            if (current?.stage == Stage.NEEDS_LOGIN && bridge.getSessionToken(dev.id).isNotBlank()) {
                taskStates.remove(dev.id)
            }
            card.addView(buildCandidateRow(activity, bridge, p, dev, latestVersion))
        }
        return card
    }

    private fun buildCandidateRow(
        activity: Activity,
        bridge: ParentHostBridge,
        p: CardPalette,
        dev: DeviceRecord,
        latestVersion: String
    ): View {
        val rowRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12))
        }
        val topLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(activity).apply {
            text = dev.name
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        titleCol.addView(TextView(activity).apply {
            text = "v${dev.version} → v$latestVersion"
            textSize = 12.5f
            setTextColor(p.textMuted)
            setPadding(0, dp(activity, 2), 0, 0)
        })
        topLine.addView(titleCol)

        val primaryBtn = TextView(activity).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(activity, 34)
            setPadding(dp(activity, 12), dp(activity, 5), dp(activity, 12), dp(activity, 5))
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                marginStart = dp(activity, 10)
            }
            isClickable = true
            isFocusable = true
        }
        topLine.addView(primaryBtn)
        rowRoot.addView(topLine)

        val statusText = TextView(activity).apply {
            textSize = 12.5f
            setPadding(0, dp(activity, 8), 0, 0)
            visibility = View.GONE
        }
        rowRoot.addView(statusText)

        val inlineActions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(0, dp(activity, 8), 0, 0)
            visibility = View.GONE
        }
        rowRoot.addView(inlineActions)

        fun applyState(state: UpgradeUiState) {
            val busy = state.stage == Stage.CHECKING || state.stage == Stage.INSTALLING
            primaryBtn.isEnabled = !busy
            primaryBtn.text = when {
                busy -> "升级中…"
                state.stage == Stage.DONE_SILENT || state.stage == Stage.DONE_CONFIRM -> "重试"
                else -> "一键升级"
            }
            primaryBtn.setTextColor(if (busy) p.textMuted else p.accentText)
            primaryBtn.background = roundedBg(
                activity,
                if (busy) p.surfaceAlt else p.accentSoft,
                radiusDp = 8,
                clickable = !busy
            )

            if (state.message.isNotEmpty()) {
                statusText.text = state.message
                statusText.setTextColor(
                    when (state.stage) {
                        Stage.DONE_SILENT, Stage.DONE_CONFIRM -> p.green
                        Stage.NEEDS_LOGIN, Stage.FALLBACK_ADB -> p.amber
                        else -> p.textMuted
                    }
                )
                statusText.visibility = View.VISIBLE
            } else {
                statusText.visibility = View.GONE
            }

            inlineActions.removeAllViews()
            when (state.stage) {
                Stage.NEEDS_LOGIN -> {
                    inlineActions.addView(buildInlinePill(activity, p, "去登录后台", primary = true) {
                        bridge.openDeviceConsole(activity, dev.rawJson)
                    })
                    inlineActions.addView(buildInlinePill(activity, p, "无线 ADB 升级", primary = false, startMarginDp = 8) {
                        bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = dev.flavor)
                    })
                    inlineActions.visibility = View.VISIBLE
                }
                Stage.DONE_CONFIRM -> {
                    inlineActions.addView(buildInlinePill(activity, p, "屏幕没弹窗？改用无线 ADB", primary = false) {
                        bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = dev.flavor)
                    })
                    inlineActions.visibility = View.VISIBLE
                }
                Stage.FALLBACK_ADB -> {
                    inlineActions.addView(buildInlinePill(activity, p, "打开无线 ADB 向导", primary = false) {
                        bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = dev.flavor)
                    })
                    inlineActions.visibility = View.VISIBLE
                }
                else -> inlineActions.visibility = View.GONE
            }
        }

        val renderer: (UpgradeUiState) -> Unit = { st ->
            if (!activity.isFinishing && !activity.isDestroyed) applyState(st)
        }
        activeRenderers[dev.id] = renderer
        rowRoot.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                activeRenderers[dev.id] = renderer
                taskStates[dev.id]?.let { applyState(it) }
            }

            override fun onViewDetachedFromWindow(v: View) {
                activeRenderers.remove(dev.id, renderer)
            }
        })
        applyState(taskStates[dev.id] ?: UpgradeUiState())

        primaryBtn.setOnClickListener {
            if (!inFlight.add(dev.id)) return@setOnClickListener
            val startState = UpgradeUiState(Stage.CHECKING, "正在连接 ${dev.name}…")
            taskStates[dev.id] = startState
            applyState(startState)
            Thread({
                try {
                    val finalState = executeLanFirstUpgrade(
                        dev = dev,
                        latestVersion = latestVersion,
                        bridge = bridge,
                        onState = { st ->
                            taskStates[dev.id] = st
                            activity.runOnUiThread {
                                activeRenderers[dev.id]?.invoke(st)
                            }
                        }
                    )
                    if (finalState.stage == Stage.FALLBACK_ADB) {
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                Toast.makeText(activity, finalState.message, Toast.LENGTH_SHORT).show()
                                bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = dev.flavor)
                            }
                        }
                    }
                } finally {
                    inFlight.remove(dev.id)
                }
            }, "sotv-parent-upgrade-${dev.id.take(8)}").apply { isDaemon = true }.start()
        }
        return rowRoot
    }

    private fun buildInlinePill(
        activity: Activity,
        p: CardPalette,
        label: String,
        primary: Boolean,
        startMarginDp: Int = 0,
        onClick: () -> Unit
    ): TextView = TextView(activity).apply {
        text = label
        textSize = 12.5f
        setTypeface(typeface, if (primary) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (primary) p.accentText else p.textSecondary)
        gravity = Gravity.CENTER
        minHeight = dp(activity, 32)
        setPadding(dp(activity, 11), dp(activity, 4), dp(activity, 11), dp(activity, 4))
        background = roundedBg(activity, if (primary) p.accentSoft else p.surfaceAlt, radiusDp = 8, clickable = true)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            if (startMarginDp > 0) marginStart = dp(activity, startMarginDp)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private data class CardPalette(
        val surface: Int,
        val surfaceAlt: Int,
        val border: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textMuted: Int,
        val accentSoft: Int,
        val accentText: Int,
        val green: Int,
        val amber: Int
    )

    private fun readPalette(context: Context): CardPalette {
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return if (dark) {
            CardPalette(
                surface = Color.parseColor("#171B24"),
                surfaceAlt = Color.parseColor("#222836"),
                border = Color.argb(24, 255, 255, 255),
                textPrimary = Color.parseColor("#F3F4F6"),
                textSecondary = Color.parseColor("#CBD5E1"),
                textMuted = Color.parseColor("#94A3B8"),
                accentSoft = Color.parseColor("#172554"),
                accentText = Color.parseColor("#BFDBFE"),
                green = Color.parseColor("#34D399"),
                amber = Color.parseColor("#FBBF24")
            )
        } else {
            CardPalette(
                surface = Color.parseColor("#FFFFFF"),
                surfaceAlt = Color.parseColor("#EEF1F6"),
                border = Color.parseColor("#E5E7EB"),
                textPrimary = Color.parseColor("#161922"),
                textSecondary = Color.parseColor("#475467"),
                textMuted = Color.parseColor("#667085"),
                accentSoft = Color.parseColor("#EFF6FF"),
                accentText = Color.parseColor("#1D4ED8"),
                green = Color.parseColor("#10B981"),
                amber = Color.parseColor("#D97706")
            )
        }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun roundedBg(
        context: Context,
        fill: Int,
        radiusDp: Int,
        strokeColor: Int? = null,
        clickable: Boolean = false
    ): Drawable {
        val base = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            if (strokeColor != null) setStroke(1, strokeColor)
        }
        return if (clickable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            RippleDrawable(ColorStateList.valueOf(Color.argb(28, 37, 99, 235)), base, null)
        } else {
            base
        }
    }
}
