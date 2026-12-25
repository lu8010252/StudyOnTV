package com.studyontv.parent

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.studyontv.parent.host.ParentHostBridge
import com.studyontv.parent.host.ParentHostEnv
import com.studyontv.parent.host.ParentHostWebSocket
import com.studyontv.parent.host.ParentHostWebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * 家长端宿主暴露给 `:parent-runtime` 的底层能力桥接实现。
 * KV 写入严格隔离在 `rt_` 命名空间内，网络原语统一受 `BuildConfig.LOCAL_ONLY` 约束。
 */
internal class ParentHostBridgeImpl(context: Context) : ParentHostBridge {
    private val appCtx = context.applicationContext ?: context
    private val kvPrefs get() = appCtx.getSharedPreferences(RT_KV_PREFS, Context.MODE_PRIVATE)

    override val env: ParentHostEnv = ParentHostEnv(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        localOnly = BuildConfig.LOCAL_ONLY,
        debug = BuildConfig.DEBUG
    )

    override fun log(level: String, tag: String, message: String) {
        when (level.lowercase()) {
            "error" -> ParentDiag.error(tag, message)
            "warn" -> ParentDiag.warn(tag, message)
            else -> ParentDiag.info(tag, message)
        }
    }

    override fun kvGet(key: String): String =
        if (isValidRuntimeKvKey(key)) kvPrefs.getString(key, "").orEmpty() else ""

    override fun kvSet(key: String, value: String): Boolean {
        if (!isValidRuntimeKvKey(key) || value.length > MAX_RT_VALUE_LEN) return false
        return kvPrefs.edit().putString(key, value).commit()
    }

    override fun kvRemove(key: String): Boolean {
        if (!isValidRuntimeKvKey(key)) return false
        return kvPrefs.edit().remove(key).commit()
    }

    override fun devicesJson(): String {
        val arr = JSONArray()
        for (d in DeviceStore.load(appCtx)) arr.put(d.toJson())
        return arr.toString()
    }

    override fun getSessionToken(deviceId: String): String = DeviceStore.loadSessionToken(appCtx, deviceId)

    override fun saveSessionToken(deviceId: String, token: String) = DeviceStore.saveSessionToken(appCtx, deviceId, token)

    override fun httpRequest(reqJson: String): String = ParentRuntimeNet.httpRequest(reqJson)

    override fun openWebSocket(
        url: String,
        headersJson: String,
        listener: ParentHostWebSocketListener
    ): ParentHostWebSocket? = ParentRuntimeNet.openWebSocket(url, headersJson, listener)

    override fun triggerDeviceUpdateCheck(baseUrl: String, token: String): Boolean =
        ParentRuntimeNet.triggerDeviceUpdateCheck(baseUrl, token)

    override fun adbShell(ip: String, port: Int, command: String, timeoutMs: Int): String = try {
        val cleanIp = ip.trim()
        if (!isAllowedAdbTarget(cleanIp, port)) {
            ParentDiag.warn("ParentRuntime", "adbShell rejected non-LAN target $cleanIp:$port")
            ""
        } else {
            val crypto = AdbCrypto.loadOrCreate(appCtx)
            AdbClient.connect(host = cleanIp, port = port, crypto = crypto, connectTimeoutMs = timeoutMs.coerceIn(2_000, 20_000)).use {
                it.shell(command, timeoutMs = timeoutMs.coerceIn(2_000, 30_000))
            }
        }
    } catch (e: Exception) {
        ParentDiag.warn("ParentRuntime", "adbShell failed: ${e.message}")
        ""
    }

    override fun openUrl(activity: Activity, url: String) {
        val clean = url.trim()
        if (!clean.startsWith("https://") && !clean.startsWith("http://")) return
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)))
        } catch (_: Exception) { }
    }

    override fun copyToClipboard(activity: Activity, label: String, text: String, toast: String) {
        ParentUi.copyToClipboard(activity, label, text, toast)
    }

    override fun openDeviceConsole(activity: Activity, deviceJson: String) {
        val dev = try { DeviceStore.SavedDevice.fromJson(JSONObject(deviceJson)) } catch (_: Exception) { null } ?: return
        activity.startActivity(
            Intent(activity, DeviceConsoleActivity::class.java)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_ID, dev.id)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_NAME, dev.name)
                .putExtra(DeviceConsoleActivity.EXTRA_IP, dev.ip)
                .putExtra(DeviceConsoleActivity.EXTRA_PORT, dev.port)
                .putExtra(DeviceConsoleActivity.EXTRA_SCHEME, dev.scheme)
        )
    }

    override fun openAdbWizard(activity: Activity, prefillIp: String, fixOnly: Boolean, flavor: String) {
        activity.startActivity(
            Intent(activity, AdbWizardActivity::class.java)
                .putExtra(AdbWizardActivity.EXTRA_PREFILL_IP, prefillIp)
                .putExtra(AdbWizardActivity.EXTRA_FIX_ONLY, fixOnly)
                .putExtra(AdbWizardActivity.EXTRA_TARGET_FLAVOR, flavor)
        )
    }

    companion object {
        private const val RT_KV_PREFS = "sotv_parent_rt_kv"
        private const val MAX_RT_VALUE_LEN = 131_072
        private val RT_KEY_RE = Regex("^rt_[a-zA-Z0-9._:-]{1,92}$")

        internal fun isValidRuntimeKvKey(key: String): Boolean = RT_KEY_RE.matches(key)

        /** 无线 ADB 仅限连接 RFC1918 私有局域网 IP 与合法非特权端口，防止 SSRF 或公网直连。 */
        internal fun isAllowedAdbTarget(ip: String, port: Int): Boolean =
            LanNet.isPrivateLanIp(ip.trim()) && port in 1024..65535
    }
}
