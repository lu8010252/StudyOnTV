package com.studyontv.parent.runtime

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.studyontv.parent.host.ParentHostBridge
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端热更首页视图（通过 `replaceHomeContentView` 接管 `ParentHomeActivity`，兼容 HOST_API_VERSION = 1）：
 * - 隐藏「上报日志 / 自动上报日志」开发项，仅保留应用语言与检查更新；
 * - 全面替换灰色原生 AlertDialog 为适配浅/深色主题的底部圆角菜单；
 * - 修正深色模式主/次按钮对比度、顶栏对齐、未连 Wi-Fi 提示与设备行状态圆点层级；
 * - 将旧版设备「局域网优先 -> 自动切无线 ADB」一键升级直接融进设备列表行内，零重复卡片、零弹窗。
 */
object ParentHomeRuntimeView {
    private const val PREF_DEVICES = "sotv_parent_devices"
    private const val KEY_DEVICES = "devices_v1"
    private const val PREF_LOCALE = "sotv_parent_prefs"
    private const val KEY_LANGUAGE = "language"
    private const val PREF_UPDATE = "sotv_parent_update"
    private const val KEY_LATEST_DEVICE_VER = "latest_device_version"
    private const val KEY_DISMISSED_VER = "dismissed_version"
    private const val KEY_PGYER_KEY = "pgyer_key"
    private const val KEY_PGYER_URL = "pgyer_url"
    private const val DISCOVERY_PORT = 18099
    private const val DEFAULT_HTTP_PORT = 8099
    private const val MAGIC_DISCOVER = "SOTV_DISCOVER_V1"
    private const val MAGIC_PEER = "SOTV_PEER_V1"
    private const val RELEASES_FALLBACK_URL = "https://github.com/lu8010252/StudyOnTV/releases/latest"
    private const val PGYER_CHECK_URL = "https://www.pgyer.com/apiv1/update/check"
    private const val PGYER_SDK_API_KEY = "305092bc73c180b55c26012a94809131"
    private const val DEFAULT_PGYER_KEY = "cf1fecd88600b38eeea69bea4cc8d1e1"
    private const val DEFAULT_PGYER_URL = "https://www.pgyer.com/tilegetijiazhangduan"

    private val recreatedActivities = Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())
    private val deviceStoreLock = Any()

    /** 稳定合并设备列表：置顶在前，已有设备原地更新，不按 lastSeenAt 重排避免扫描时乱跳。 */
    fun mergeDevicesStable(existing: List<SavedDev>, discovered: List<SavedDev>): List<SavedDev> {
        val list = existing.toMutableList()
        for (d in discovered) {
            val idxById = list.indexOfFirst { it.id == d.id }
            val idxByHost = list.indexOfFirst {
                it.ip == d.ip && it.port == d.port && it.scheme == d.scheme && it.id != d.id
            }
            val prevById = if (idxById >= 0) list[idxById] else null
            val prevByHost = if (idxByHost >= 0) list[idxByHost] else null
            val updated = d.copy(
                name = d.name.ifBlank { prevById?.name ?: d.ip },
                version = d.version.ifBlank { prevById?.version.orEmpty() },
                pinned = prevById?.pinned ?: prevByHost?.pinned ?: false,
                lastSeenAt = maxOf(d.lastSeenAt, prevById?.lastSeenAt ?: 0L)
            )
            when {
                idxById >= 0 -> {
                    list[idxById] = updated
                    if (idxByHost >= 0) list.removeAt(idxByHost)
                }
                idxByHost >= 0 -> list[idxByHost] = updated
                else -> list.add(updated)
            }
        }
        return list.sortedByDescending { it.pinned }
    }

    private val LOCALE_OPTIONS = listOf(
        "zh-CN" to "简体中文",
        "zh-TW" to "繁體中文",
        "en" to "English",
        "vi" to "Tiếng Việt",
        "ja" to "日本語",
        "ko" to "한국어",
        "es" to "Español",
        "fr" to "Français",
        "de" to "Deutsch",
        "ru" to "Русский",
        "th" to "ไทย",
        "id" to "Bahasa Indonesia"
    )

    data class SavedDev(
        val id: String,
        val name: String,
        val ip: String,
        val port: Int,
        val scheme: String,
        val version: String,
        val isTv: Boolean,
        val questions: Int,
        val pinned: Boolean,
        val lastSeenAt: Long
    ) {
        val baseUrl: String get() = LanDeviceUpgrader.buildDeviceBaseUrl(scheme, ip, port)
        val host: String
            get() = if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) ip else "$ip:$port"

        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("ip", ip)
            .put("port", port)
            .put("scheme", scheme)
            .put("version", version)
            .put("isTv", isTv)
            .put("questions", questions)
            .put("pinned", pinned)
            .put("lastSeenAt", lastSeenAt)

        fun toUpgradeRecord(): LanDeviceUpgrader.DeviceRecord = LanDeviceUpgrader.DeviceRecord(
            id = id,
            name = name,
            ip = ip,
            port = port,
            scheme = scheme,
            version = version,
            isTv = isTv,
            lastSeenAt = lastSeenAt,
            rawJson = toJson().toString()
        )
    }

    data class ParentApkUpdate(
        val version: String,
        val notes: String,
        val url: String,
        val apkUrl: String = "",
        val sha256: String = ""
    )

    internal data class Palette(
        val isDark: Boolean,
        val bg: Int,
        val surface: Int,
        val surfaceAlt: Int,
        val sheetBg: Int,
        val border: Int,
        val borderStrong: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textMuted: Int,
        val accent: Int,
        val primaryFg: Int,
        val accentSoft: Int,
        val accentText: Int,
        val green: Int,
        val greenSoft: Int,
        val amber: Int,
        val amberSoft: Int,
        val offlineDot: Int
    )

    fun requestUpgradeToCustomHomeOnce(activity: Activity) {
        val key = System.identityHashCode(activity)
        if (!recreatedActivities.add(key)) return
        activity.window?.decorView?.post {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.recreate()
            }
        }
    }

    fun resetState() {
        recreatedActivities.clear()
    }

    fun build(
        activity: Activity,
        bridge: ParentHostBridge,
        runtimeVersion: String,
        manifestUrls: List<String>
    ): View = HomeScreenController(activity, bridge, runtimeVersion, manifestUrls).rootView

    internal fun readPalette(context: Context): Palette {
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return if (dark) {
            Palette(
                isDark = true,
                bg = Color.parseColor("#0D1017"),
                surface = Color.parseColor("#161B26"),
                surfaceAlt = Color.parseColor("#212838"),
                sheetBg = Color.parseColor("#1A202E"),
                border = Color.argb(26, 255, 255, 255),
                borderStrong = Color.argb(42, 255, 255, 255),
                textPrimary = Color.parseColor("#F5F7FA"),
                textSecondary = Color.parseColor("#CBD5E1"),
                textMuted = Color.parseColor("#8B96A9"),
                accent = Color.parseColor("#2563EB"),
                primaryFg = Color.WHITE,
                accentSoft = Color.parseColor("#1B2D52"),
                accentText = Color.parseColor("#93C5FD"),
                green = Color.parseColor("#34D399"),
                greenSoft = Color.parseColor("#0D3329"),
                amber = Color.parseColor("#FBBF24"),
                amberSoft = Color.parseColor("#36260A"),
                offlineDot = Color.parseColor("#525E73")
            )
        } else {
            Palette(
                isDark = false,
                bg = Color.parseColor("#F5F7FA"),
                surface = Color.parseColor("#FFFFFF"),
                surfaceAlt = Color.parseColor("#EEF2F7"),
                sheetBg = Color.parseColor("#FFFFFF"),
                border = Color.parseColor("#E5E9F0"),
                borderStrong = Color.parseColor("#D5DCE6"),
                textPrimary = Color.parseColor("#141821"),
                textSecondary = Color.parseColor("#475467"),
                textMuted = Color.parseColor("#6B778C"),
                accent = Color.parseColor("#2563EB"),
                primaryFg = Color.WHITE,
                accentSoft = Color.parseColor("#EFF6FF"),
                accentText = Color.parseColor("#1D4ED8"),
                green = Color.parseColor("#10B981"),
                greenSoft = Color.parseColor("#ECFDF5"),
                amber = Color.parseColor("#D97706"),
                amberSoft = Color.parseColor("#FFFBEB"),
                offlineDot = Color.parseColor("#CBD5E1")
            )
        }
    }

    internal fun isPrivateLanIp(ip: String): Boolean {
        if (ip.isEmpty() || ip.length > 15) return false
        val parts = ip.split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0..3) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || (p.length > 1 && p[0] == '0') || p.any { it !in '0'..'9' }) return false
            val v = p.toIntOrNull() ?: return false
            if (v !in 0..255) return false
            octets[i] = v
        }
        val a = octets[0]
        val b = octets[1]
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }

    fun parseManualHost(rawInput: String, localOnly: Boolean): Triple<String, Int, String>? {
        var s = rawInput.trim()
        if (s.isEmpty() || s.length > 300 || s.any { it.isWhitespace() || it.code < 0x20 }) return null
        if (localOnly) {
            val trimmed = s.removePrefix("http://").removePrefix("https://").substringBefore('/').trim()
            if (trimmed.isEmpty() || trimmed.length > 21 || trimmed.any { it !in '0'..'9' && it != '.' && it != ':' }) return null
            val colon = trimmed.indexOf(':')
            if (colon < 0) return if (isPrivateLanIp(trimmed)) Triple(trimmed, DEFAULT_HTTP_PORT, "http") else null
            if (trimmed.indexOf(':', colon + 1) >= 0) return null
            val ip = trimmed.substring(0, colon)
            val portStr = trimmed.substring(colon + 1)
            val port = portStr.toIntOrNull() ?: return null
            if (!isPrivateLanIp(ip) || portStr.startsWith("0") || port !in 1024..65535) return null
            return Triple(ip, port, "http")
        }
        var scheme = "http"
        var explicitHttps = false
        val idx = s.indexOf("://")
        if (idx >= 0) {
            val rawScheme = s.substring(0, idx).lowercase(Locale.US)
            if (rawScheme != "http" && rawScheme != "https") return null
            scheme = rawScheme
            explicitHttps = rawScheme == "https"
            s = s.substring(idx + 3)
        }
        val auth = s.substringBefore('/')
        if (auth.isEmpty() || auth.contains('@') || auth.contains('?') || auth.contains('#')) return null
        val hostPart: String
        val portPart: String?
        if (auth.startsWith("[")) {
            val close = auth.indexOf(']')
            if (close <= 1) return null
            hostPart = auth.substring(0, close + 1).lowercase(Locale.US)
            val rest = auth.substring(close + 1)
            portPart = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1)
                else -> return null
            }
            val inner = hostPart.substring(1, hostPart.length - 1)
            if (inner.isEmpty() || inner == "::" || inner == "::1" || inner.startsWith("fe8") || inner.startsWith("ff")) return null
        } else {
            val colon = auth.indexOf(':')
            if (colon < 0) {
                hostPart = auth.lowercase(Locale.US)
                portPart = null
            } else {
                if (auth.indexOf(':', colon + 1) >= 0) return null
                hostPart = auth.substring(0, colon).lowercase(Locale.US)
                portPart = auth.substring(colon + 1)
            }
            if (hostPart.all { it in '0'..'9' || it == '.' }) {
                val parts = hostPart.split('.')
                if (parts.size != 4) return null
                val octets = IntArray(4)
                for (i in 0..3) {
                    val p = parts[i]
                    if (p.isEmpty() || p.length > 3 || (p.length > 1 && p[0] == '0')) return null
                    val v = p.toIntOrNull() ?: return null
                    if (v !in 0..255) return null
                    octets[i] = v
                }
                if (octets[0] == 0 || octets[0] == 127 || (octets[0] == 169 && octets[1] == 254) || octets[0] >= 224) return null
            } else {
                if (hostPart == "localhost" || hostPart.endsWith(".localhost")) return null
                val labels = hostPart.split('.')
                if (labels.any { it.isEmpty() || it.length > 63 || it.startsWith('-') || it.endsWith('-') }) return null
                if (labels.any { l -> l.any { it !in 'a'..'z' && it !in '0'..'9' && it != '-' } }) return null
                if (labels.all { l -> l.all { it in '0'..'9' } }) return null
            }
        }
        val port = if (portPart == null) {
            if (explicitHttps) 443 else DEFAULT_HTTP_PORT
        } else {
            if (portPart.isEmpty() || portPart.length > 5 || portPart[0] == '0' || portPart.any { it !in '0'..'9' }) return null
            val p = portPart.toIntOrNull() ?: return null
            if (p !in 1..65535) return null
            p
        }
        return Triple(hostPart, port, scheme)
    }

    fun parseManifestForHome(
        jsonText: String,
        currentParentVersion: String,
        currentParentCode: Int
    ): Pair<String, ParentApkUpdate?> {
        val root = JSONObject(jsonText)
        val latestDevice = LanDeviceUpgrader.cleanVersion(root.optString("version"))
        val parent = root.optJSONObject("assets")?.optJSONObject("parent")
        val parentVer = LanDeviceUpgrader.cleanVersion(parent?.optString("version").orEmpty().ifBlank { latestDevice })
        val parentCode = parent?.optInt("versionCode", 0)?.takeIf { it > 0 } ?: root.optInt("versionCode", 0)
        val hasNewParent = parentVer.isNotEmpty() && (
            LanDeviceUpgrader.isNewerVersion(parentVer, currentParentVersion) ||
                (parentVer == LanDeviceUpgrader.cleanVersion(currentParentVersion) && parentCode > currentParentCode)
            )
        val update = if (hasNewParent) {
            val pgyerUrl = parent?.optString("pgyerUrl").orEmpty().trim()
            val assetUrl = parent?.optString("url").orEmpty().trim()
            val targetUrl = when {
                pgyerUrl.startsWith("https://") -> pgyerUrl
                assetUrl.startsWith("https://") -> assetUrl
                else -> RELEASES_FALLBACK_URL
            }
            val notes = parent?.optString("notes").orEmpty().trim().ifEmpty { root.optString("notes").trim() }
            val sha256 = parent?.optString("sha256").orEmpty().trim().lowercase(Locale.US)
            val apkUrl = if (assetUrl.startsWith("https://")) assetUrl else ""
            ParentApkUpdate(parentVer, notes, targetUrl, apkUrl, sha256)
        } else null
        return latestDevice to update
    }

    fun parsePgyerUpdate(
        jsonText: String,
        currentParentVersion: String,
        currentParentCode: Int,
        savedPageUrl: String = DEFAULT_PGYER_URL
    ): Pair<Boolean, ParentApkUpdate?> {
        val root = try { JSONObject(jsonText) } catch (_: Exception) { return false to null }
        if (root.optInt("code", -1) != 0) return false to null
        val data = root.optJSONObject("data") ?: return true to null
        if (!data.optBoolean("haveNewVersion", false)) return true to null
        val ver = LanDeviceUpgrader.cleanVersion(data.optString("version"))
        val buildCode = data.optString("build").toIntOrNull() ?: 0
        val hasNew = ver.isNotEmpty() && (
            LanDeviceUpgrader.isNewerVersion(ver, currentParentVersion) ||
                (ver == LanDeviceUpgrader.cleanVersion(currentParentVersion) && buildCode > currentParentCode)
            )
        if (!hasNew) return true to null
        val dl = data.optString("downloadURL").trim().replaceFirst("http://", "https://")
        val appUrl = data.optString("appUrl").trim().replaceFirst("http://", "https://")
        val pageUrl = savedPageUrl.trim().takeIf { it.startsWith("https://www.pgyer.com/") }
            ?: appUrl.takeIf { it.startsWith("https://www.pgyer.com/") }
            ?: dl.takeIf { it.startsWith("https://") }
            ?: DEFAULT_PGYER_URL
        val apkUrl = dl.takeIf { it.startsWith("https://") }.orEmpty()
        val notes = data.optString("releaseNote").trim()
        val sha256 = data.optString("sha256").trim().lowercase(Locale.US)
        return true to ParentApkUpdate(ver, notes, pageUrl, apkUrl, sha256)
    }

    fun pickNewerParentUpdate(a: ParentApkUpdate?, b: ParentApkUpdate?): ParentApkUpdate? {
        if (a == null) return b
        if (b == null) return a
        if (LanDeviceUpgrader.isNewerVersion(b.version, a.version)) return b
        if (LanDeviceUpgrader.isNewerVersion(a.version, b.version)) return a
        return ParentApkUpdate(
            version = a.version,
            notes = a.notes.ifBlank { b.notes },
            url = a.url.ifBlank { b.url },
            apkUrl = a.apkUrl.ifBlank { b.apkUrl },
            sha256 = a.sha256.ifBlank { b.sha256 }
        )
    }

    private val EXCLUDED_IFACE_PREFIXES = listOf("tun", "tap", "wg", "ppp", "rmnet", "ccmni", "pdp", "wwan", "clat", "v4-")

    fun buildDiscoverPacketBytes(): ByteArray =
        JSONObject().put("magic", MAGIC_DISCOVER).toString().toByteArray(Charsets.UTF_8)

    fun parseHelloJson(body: String, ip: String, port: Int, scheme: String): SavedDev? {
        val obj = try { JSONObject(body) } catch (_: Exception) { return null }
        val app = obj.optString("app").trim()
        val idRaw = obj.optString("id").trim().ifEmpty { obj.optString("deviceId").trim() }
        val ver = LanDeviceUpgrader.cleanVersion(obj.optString("version"))
        if (app != "StudyOnTV" && idRaw.isEmpty() && ver.isEmpty()) return null
        val host = if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) ip else "$ip:$port"
        val name = obj.optString("name").trim().ifEmpty { obj.optString("deviceName").trim() }.ifEmpty { ip }
        return SavedDev(
            id = idRaw.take(32).ifEmpty { host },
            name = name.take(32),
            ip = ip,
            port = port,
            scheme = scheme,
            version = ver,
            isTv = obj.optBoolean("isTv", true),
            questions = obj.optInt("questions", 0).coerceAtLeast(0),
            pinned = false,
            lastSeenAt = System.currentTimeMillis()
        )
    }

    private fun isLanInterface(iface: NetworkInterface): Boolean {
        if (!iface.isUp || iface.isLoopback || iface.isPointToPoint) return false
        val lower = iface.name.orEmpty().lowercase(Locale.US)
        return lower.isNotEmpty() && EXCLUDED_IFACE_PREFIXES.none { lower.startsWith(it) }
    }

    private fun localPrivateLanIps(): List<String> {
        val out = ArrayList<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return out
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!isLanInterface(iface)) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (isPrivateLanIp(ip)) out.add(ip)
                    }
                }
            }
        } catch (_: Exception) { }
        return out.distinct()
    }

    private class HomeScreenController(
        private val activity: Activity,
        private val bridge: ParentHostBridge,
        private val runtimeVersion: String,
        private val manifestUrls: List<String>
    ) {
        private val p = readPalette(activity)
        private val io = Executors.newSingleThreadExecutor()
        private val scanning = AtomicBoolean(false)
        private val upgradeInFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        private val upgradeStates = ConcurrentHashMap<String, LanDeviceUpgrader.UpgradeUiState>()

        private var devices: List<SavedDev> = emptyList()
        private var onlineIds: Set<String> = emptySet()
        private var remoteDevices: List<ParentRemoteTunnel.RemoteDevice> = emptyList()
        private var remoteOnlineIds: Set<String> = emptySet()
        private var remoteOnlineRooms: Set<String> = emptySet()
        private var remoteMaintenanceIds: Set<String> = emptySet()
        private var remoteMaintenanceRooms: Set<String> = emptySet()
        private var latestDeviceVersion: String = ""
        private var parentUpdate: ParentApkUpdate? = null
        private var firstFocusSeen = false
        private var refreshSpinAnimator: ObjectAnimator? = null
        private val hostPreloaderClass: Class<*>? by lazy {
            runCatching { Class.forName("com.studyontv.parent.ParentApkPreloader", false, activity.classLoader) }.getOrNull()
        }
        private val onHostSelfApkReady: (String) -> Unit = {
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) renderUpdateBanner()
            }
        }

        private lateinit var pullRefresh: SimplePullRefresh
        private lateinit var refreshBtn: TextView
        private lateinit var wifiBanner: LinearLayout
        private lateinit var updateBannerSlot: LinearLayout
        private lateinit var scanStatusView: TextView
        private lateinit var deviceListContainer: LinearLayout
        private lateinit var bottomBar: LinearLayout
        private lateinit var bottomActionRow: LinearLayout
        private lateinit var manualAddForm: LinearLayout
        private lateinit var manualIpInput: EditText

        val rootView: View

        init {
            applySystemBars()
            latestDeviceVersion = readSavedLatestDeviceVersion()
            devices = loadSavedDevices()
            remoteDevices = ParentRemoteTunnel.loadSaved(bridge)
            rootView = buildRoot()
            updateWifiBanner()
            renderDeviceList()
        }

        private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

        private fun str(name: String, fallback: String, vararg args: Any): String {
            val id = activity.resources.getIdentifier(name, "string", activity.packageName)
            if (id == 0) return fallback
            return try {
                if (args.isEmpty()) activity.getString(id) else activity.getString(id, *args)
            } catch (_: Exception) {
                fallback
            }
        }

        @Suppress("DEPRECATION")
        private fun applySystemBars() {
            try {
                activity.window.statusBarColor = p.bg
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    activity.window.navigationBarColor = p.bg
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val decor = activity.window.decorView
                    var flags = decor.systemUiVisibility
                    flags = if (p.isDark) flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                    else flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags = if (p.isDark) flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                        else flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    }
                    decor.systemUiVisibility = flags
                }
            } catch (_: Exception) { }
        }

        private fun buildRoot(): View {
            val scroll = ScrollView(activity).apply {
                setBackgroundColor(p.bg)
                isFillViewport = true
                isVerticalScrollBarEnabled = false
            }
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(24))
            }
            content.addView(buildHeader())

            wifiBanner = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = roundedBg(p.amberSoft, radiusDp = 10, strokeColor = Color.argb(60, 217, 119, 6))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = dp(10)
                }
                addView(View(activity).apply {
                    background = circleDrawable(p.amber)
                    layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) }
                })
                addView(TextView(activity).apply {
                    text = str("home_no_wifi", "未连接 Wi-Fi")
                    textSize = 12.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(p.amber)
                })
            }
            content.addView(wifiBanner)

            updateBannerSlot = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, dp(12), 0, 0)
            }
            content.addView(updateBannerSlot)

            content.addView(buildListHeader())

            deviceListContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            content.addView(deviceListContainer)
            scroll.addView(content)

            val outer = object : LinearLayout(activity) {
                override fun onAttachedToWindow() {
                    super.onAttachedToWindow()
                    registerHostSelfReadyListener(true)
                    triggerLanScan()
                    checkUpdatesQuietly(forceUserFeedback = false)
                }

                override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                    super.onWindowFocusChanged(hasWindowFocus)
                    if (hasWindowFocus) {
                        if (firstFocusSeen) {
                            devices = loadSavedDevices()
                            remoteDevices = ParentRemoteTunnel.loadSaved(bridge)
                            updateWifiBanner()
                            for (dev in devices) {
                                if (upgradeStates[dev.id]?.stage == LanDeviceUpgrader.Stage.NEEDS_LOGIN &&
                                    bridge.getSessionToken(dev.id).isNotBlank()
                                ) {
                                    upgradeStates.remove(dev.id)
                                }
                            }
                            renderUpdateBanner()
                            renderDeviceList()
                            triggerLanScan()
                        } else {
                            firstFocusSeen = true
                        }
                    }
                }

                override fun onDetachedFromWindow() {
                    super.onDetachedFromWindow()
                    setRefreshSpinning(false)
                    registerHostSelfReadyListener(false)
                    io.shutdownNow()
                }
            }.apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(p.bg)
                tag = "sotv_rt_home_root"
            }

            pullRefresh = SimplePullRefresh(activity, p, scroll) { triggerLanScan(fromPull = true) }.apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            }
            outer.addView(pullRefresh)
            outer.addView(hairline())
            bottomBar = buildBottomBar()
            outer.addView(bottomBar)
            return outer
        }

        private fun buildHeader(): LinearLayout {
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(TextView(activity).apply {
                text = str("brand_short", "题了个题")
                textSize = 23f
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })

            refreshBtn = TextView(activity).apply {
                text = "↻"
                textSize = 17f
                isSingleLine = true
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textSecondary)
                gravity = Gravity.CENTER
                contentDescription = str("common_refresh", "刷新")
                background = roundedBg(p.surfaceAlt, radiusDp = 99, strokeColor = p.border, clickable = true)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener { triggerLanScan(fromPull = false) }
            }
            header.addView(refreshBtn)

            val menuPill = TextView(activity).apply {
                text = "v${bridge.env.versionName}  ···"
                textSize = 12.5f
                isSingleLine = true
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(34)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = roundedBg(p.surfaceAlt, radiusDp = 99, strokeColor = p.border, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { showMenuSheet() }
            }
            header.addView(menuPill)
            return header
        }

        private fun buildListHeader(): LinearLayout {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(18), dp(2), dp(10))
            }
            row.addView(TextView(activity).apply {
                text = str("home_section_devices", "设备")
                textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textMuted)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            scanStatusView = TextView(activity).apply {
                textSize = 12.5f
                setTextColor(p.textMuted)
            }
            row.addView(scanStatusView)
            return row
        }

        private fun buildBottomBar(): LinearLayout {
            val bar = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(p.bg)
                setPadding(dp(18), dp(12), dp(18), dp(18))
            }
            bottomActionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            bottomActionRow.addView(secondaryButton(str("home_manual_ip_btn", "手动输入 IP")) {
                setManualExpanded(true)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            bottomActionRow.addView(spacer(1, 10))
            bottomActionRow.addView(primaryButton(str("home_add_device", "添加设备")) {
                bridge.openAdbWizard(activity, "", fixOnly = false, flavor = "tv")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.15f)
            })
            bar.addView(bottomActionRow)

            manualAddForm = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            manualIpInput = EditText(activity).apply {
                hint = str(
                    if (bridge.env.localOnly) "home_manual_hint_local" else "home_manual_hint_any",
                    if (bridge.env.localOnly) "192.168.1.88" else "IP 或域名，如 192.168.1.88"
                )
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                textSize = 15f
                setTextColor(p.textPrimary)
                setHintTextColor(p.textMuted)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = roundedBg(p.surfaceAlt, radiusDp = 12, strokeColor = p.borderStrong)
                imeOptions = EditorInfo.IME_ACTION_GO
                setOnEditorActionListener { _, actionId, event ->
                    val submit = actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                        (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                    if (submit) submitManualHost(text?.toString().orEmpty())
                    submit
                }
            }
            manualAddForm.addView(manualIpInput)
            manualAddForm.addView(spacer(10))
            val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(secondaryButton(str("common_cancel", "取消")) {
                setManualExpanded(false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            actions.addView(spacer(1, 10))
            actions.addView(primaryButton(str("home_manual_connect", "连接")) {
                submitManualHost(manualIpInput.text?.toString().orEmpty())
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.35f)
            })
            manualAddForm.addView(actions)
            bar.addView(manualAddForm)
            return bar
        }

        private fun setManualExpanded(expanded: Boolean) {
            bottomActionRow.visibility = if (expanded) View.GONE else View.VISIBLE
            manualAddForm.visibility = if (expanded) View.VISIBLE else View.GONE
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (expanded) {
                manualIpInput.requestFocus()
                manualIpInput.post { imm?.showSoftInput(manualIpInput, InputMethodManager.SHOW_IMPLICIT) }
            } else {
                manualIpInput.setText("")
                imm?.hideSoftInputFromWindow(manualIpInput.windowToken, 0)
            }
        }

        private fun updateWifiBanner() {
            val hasLan = localPrivateLanIps().isNotEmpty()
            wifiBanner.visibility = if (hasLan || remoteDevices.isNotEmpty()) View.GONE else View.VISIBLE
        }

        private fun renderUpdateBanner() {
            updateBannerSlot.removeAllViews()
            val info = parentUpdate
            if (info == null || isDismissed(info.version)) {
                updateBannerSlot.visibility = View.GONE
                return
            }
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = roundedBg(p.surface, radiusDp = 16, strokeColor = p.border)
            }
            card.addView(TextView(activity).apply {
                text = str("updater_new_version", "新版本 v${info.version}", info.version)
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            val summary = info.notes.lineSequence()
                .map { it.trim().removePrefix("-").removePrefix("•").trim() }
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                .orEmpty()
                .ifBlank { str("updater_default_notes", "体验优化与问题修复") }
            card.addView(TextView(activity).apply {
                text = summary
                textSize = 13f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(p.textMuted)
                setPadding(0, dp(4), 0, dp(12))
            })
            val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val selfReady = isHostSelfApkReady(info)
            lateinit var actionBtn: TextView
            actionBtn = primaryButton(
                if (selfReady) "立即安装" else str("updater_btn_download", "去下载"),
                minHeightDp = 40
            ) {
                if (hostPreloaderClass != null) {
                    actionBtn.isEnabled = false
                    val handled = triggerHostSelfInstall(
                        info = info,
                        onProgress = { msg -> actionBtn.text = msg },
                        onFinished = {
                            actionBtn.isEnabled = true
                            actionBtn.text = if (isHostSelfApkReady(info)) "立即安装"
                            else str("updater_btn_download", "去下载")
                        }
                    )
                    if (!handled) {
                        actionBtn.isEnabled = true
                        bridge.openUrl(activity, info.url)
                    }
                } else {
                    bridge.openUrl(activity, info.url)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.3f)
            }
            btnRow.addView(actionBtn)
            btnRow.addView(spacer(1, 8))
            btnRow.addView(secondaryButton(str("updater_btn_dismiss", "忽略"), minHeightDp = 40) {
                saveDismissedVersion(info.version)
                parentUpdate = null
                renderUpdateBanner()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.8f)
            })
            card.addView(btnRow)
            updateBannerSlot.addView(card)
            updateBannerSlot.visibility = View.VISIBLE
        }

        private fun renderDeviceList() {
            deviceListContainer.removeAllViews()
            val remoteById = remoteDevices.associateBy { it.id }
            val lanIds = devices.map { it.id }.toSet()
            val remoteOnly = remoteDevices.filter { it.id !in lanIds }
            if (devices.isEmpty() && remoteOnly.isEmpty()) {
                val empty = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(24), dp(32), dp(24), dp(32))
                    background = roundedBg(p.surface, radiusDp = 16, strokeColor = p.border)
                }
                empty.addView(TextView(activity).apply {
                    text = str(
                        if (scanning.get()) "home_scanning" else "home_empty_title",
                        if (scanning.get()) "寻找设备中…" else "暂未找到设备"
                    )
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (scanning.get()) p.textSecondary else p.textPrimary)
                })
                deviceListContainer.addView(empty)
                return
            }

            val group = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(p.surface, radiusDp = 16, strokeColor = p.border)
            }
            var rowCount = 0
            for (dev in devices) {
                if (rowCount > 0) group.addView(hairline(insetStartDp = 16))
                val remotePair = remoteById[dev.id]
                val isRemOnline = dev.id in remoteOnlineIds || (remotePair != null && remotePair.roomId in remoteOnlineRooms)
                val isRemMaint = dev.id in remoteMaintenanceIds || (remotePair != null && remotePair.roomId in remoteMaintenanceRooms)
                group.addView(buildDeviceRow(dev, dev.id in onlineIds, remotePair, isRemOnline, isRemMaint))
                rowCount++
            }
            for (rem in remoteOnly) {
                if (rowCount > 0) group.addView(hairline(insetStartDp = 16))
                val isRemOnline = rem.id in remoteOnlineIds || rem.roomId in remoteOnlineRooms
                val isRemMaint = rem.id in remoteMaintenanceIds || rem.roomId in remoteMaintenanceRooms
                group.addView(buildRemoteOnlyRow(rem, isRemOnline, isRemMaint))
                rowCount++
            }
            deviceListContainer.addView(group)
        }

        private fun openRemoteDevice(rem: ParentRemoteTunnel.RemoteDevice) {
            ParentRemoteConsoleDialog.open(activity, bridge, rem) {
                remoteDevices = ParentRemoteTunnel.loadSaved(bridge)
                remoteOnlineIds = remoteOnlineIds - rem.id
                remoteOnlineRooms = remoteOnlineRooms - rem.roomId
                updateWifiBanner()
                renderDeviceList()
            }
        }

        private fun showRemoteManageSheet(rem: ParentRemoteTunnel.RemoteDevice) {
            val sheet = createSheetDialog()
            val card = buildSheetContainer()
            card.addView(TextView(activity).apply {
                text = rem.name
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(dp(20), dp(6), dp(20), dp(12))
            })
            card.addView(hairline())
            card.addView(buildSheetRow("远程连接", "") {
                sheet.dismiss()
                openRemoteDevice(rem)
            })
            card.addView(hairline(insetStartDp = 20))
            card.addView(buildSheetRow("移除远程配对", "") {
                sheet.dismiss()
                remoteDevices = ParentRemoteTunnel.removeByRoomOrId(bridge, rem.roomId)
                remoteOnlineIds = remoteOnlineIds - rem.id
                remoteOnlineRooms = remoteOnlineRooms - rem.roomId
                updateWifiBanner()
                renderDeviceList()
                Toast.makeText(activity, "已移除远程配对", Toast.LENGTH_SHORT).show()
            })
            card.addView(hairline())
            card.addView(TextView(activity).apply {
                text = str("common_cancel", "取消")
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(50)
                setPadding(dp(20), dp(12), dp(20), dp(16))
                background = roundedBg(Color.TRANSPARENT, radiusDp = 0, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { sheet.dismiss() }
            })
            sheet.setContentView(card)
            sheet.show()
        }

        private fun buildRemoteOnlyRow(
            rem: ParentRemoteTunnel.RemoteDevice,
            isOnline: Boolean,
            isMaintenance: Boolean = false
        ): View {
            val rowRoot = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(14), dp(14))
                background = roundedBg(Color.TRANSPARENT, radiusDp = 12, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { openRemoteDevice(rem) }
                setOnLongClickListener {
                    showRemoteManageSheet(rem)
                    true
                }
            }
            rowRoot.addView(View(activity).apply {
                background = circleDrawable(
                    when {
                        isOnline -> p.green
                        isMaintenance -> p.amber
                        else -> p.offlineDot
                    }
                )
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) }
            })
            val infoCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            }
            val titleRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(activity).apply {
                text = rem.name
                textSize = 15.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            titleRow.addView(TextView(activity).apply {
                text = "远程"
                textSize = 10.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.accentText)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = roundedBg(p.accentSoft, radiusDp = 6)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
            })
            infoCol.addView(titleRow)
            val meta = ArrayList<String>()
            meta.add(
                when {
                    isOnline -> "远程在线"
                    isMaintenance -> ParentRemoteTunnel.MAINTENANCE_MESSAGE
                    else -> "离线"
                }
            )
            if (!isMaintenance) {
                meta.add(str(if (rem.isTv) "home_type_tv" else "home_type_mobile", if (rem.isTv) "电视" else "平板/手机"))
                if (rem.version.isNotBlank()) meta.add("v${rem.version}")
                if (rem.questions > 0) meta.add(str("home_questions_count", "${rem.questions} 题", rem.questions))
            }
            infoCol.addView(TextView(activity).apply {
                text = meta.joinToString(" · ")
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(
                    when {
                        isOnline -> p.textSecondary
                        isMaintenance -> p.amber
                        else -> p.textMuted
                    }
                )
                setPadding(0, dp(3), 0, 0)
            })
            rowRoot.addView(infoCol)
            rowRoot.addView(TextView(activity).apply {
                text = "›"
                textSize = 19f
                setTextColor(p.textMuted)
                setPadding(dp(8), 0, dp(2), 0)
            })
            return rowRoot
        }

        private fun buildDeviceRow(
            dev: SavedDev,
            isLanOnline: Boolean,
            remotePair: ParentRemoteTunnel.RemoteDevice?,
            isRemoteOnline: Boolean,
            isRemoteMaintenance: Boolean = false
        ): View {
            val useRemote = !isLanOnline && remotePair != null
            val isOnline = isLanOnline || isRemoteOnline
            val showRemoteMaint = useRemote && !isRemoteOnline && isRemoteMaintenance
            val rowRoot = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(14), dp(14))
                background = roundedBg(Color.TRANSPARENT, radiusDp = 12, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (useRemote && remotePair != null) openRemoteDevice(remotePair)
                    else bridge.openDeviceConsole(activity, dev.toJson().toString())
                }
                if (remotePair != null) {
                    setOnLongClickListener {
                        showRemoteManageSheet(remotePair)
                        true
                    }
                }
            }

            val mainLine = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }

            mainLine.addView(View(activity).apply {
                background = circleDrawable(
                    when {
                        isOnline -> p.green
                        showRemoteMaint -> p.amber
                        else -> p.offlineDot
                    }
                )
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) }
            })

            val infoCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            }
            val titleRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(activity).apply {
                text = dev.name
                textSize = 15.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            })
            if (dev.pinned) {
                titleRow.addView(TextView(activity).apply {
                    text = str("home_badge_pinned", "置顶")
                    textSize = 10.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(p.amber)
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                    background = roundedBg(p.amberSoft, radiusDp = 6)
                    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
                })
            }
            if (remotePair != null && !isLanOnline) {
                titleRow.addView(TextView(activity).apply {
                    text = "远程"
                    textSize = 10.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(p.accentText)
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                    background = roundedBg(p.accentSoft, radiusDp = 6)
                    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
                })
            }
            infoCol.addView(titleRow)

            val metaParts = ArrayList<String>()
            metaParts.add(
                when {
                    isLanOnline -> str("home_badge_online", "在线")
                    isRemoteOnline -> "远程在线"
                    showRemoteMaint -> ParentRemoteTunnel.MAINTENANCE_MESSAGE
                    else -> str("home_badge_offline", "离线")
                }
            )
            if (!showRemoteMaint) {
                metaParts.add(str(if (dev.isTv) "home_type_tv" else "home_type_mobile", if (dev.isTv) "电视" else "平板/手机"))
                if (dev.version.isNotBlank()) metaParts.add("v${dev.version}")
                if (dev.questions > 0) metaParts.add(str("home_questions_count", "${dev.questions} 题", dev.questions))
            }
            infoCol.addView(TextView(activity).apply {
                text = metaParts.joinToString(" · ")
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(
                    when {
                        isOnline -> p.textSecondary
                        showRemoteMaint -> p.amber
                        else -> p.textMuted
                    }
                )
                setPadding(0, dp(3), 0, 0)
            })
            mainLine.addView(infoCol)

            val canUpgrade = !bridge.env.localOnly &&
                isLanOnline &&
                dev.version.isNotBlank() &&
                latestDeviceVersion.isNotBlank() &&
                LanDeviceUpgrader.isNewerVersion(latestDeviceVersion, dev.version)

            val state = upgradeStates[dev.id]
            if (canUpgrade) {
                val busy = state?.stage == LanDeviceUpgrader.Stage.CHECKING || state?.stage == LanDeviceUpgrader.Stage.INSTALLING
                val upgradeBtn = TextView(activity).apply {
                    text = when {
                        busy -> "升级中…"
                        state?.stage == LanDeviceUpgrader.Stage.DONE_SILENT || state?.stage == LanDeviceUpgrader.Stage.DONE_CONFIRM -> str("common_retry", "重试")
                        else -> str("home_upgrade_btn", "升级")
                    }
                    textSize = 12.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (busy) p.textMuted else p.accentText)
                    gravity = Gravity.CENTER
                    minHeight = dp(32)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    background = roundedBg(if (busy) p.surfaceAlt else p.accentSoft, radiusDp = 8, clickable = !busy)
                    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) }
                    isEnabled = !busy
                    isClickable = !busy
                    isFocusable = !busy
                    setOnClickListener { startInlineUpgrade(dev) }
                }
                mainLine.addView(upgradeBtn)
            }

            mainLine.addView(TextView(activity).apply {
                text = "›"
                textSize = 19f
                setTextColor(p.textMuted)
                setPadding(dp(8), 0, dp(2), 0)
            })
            rowRoot.addView(mainLine)

            if (canUpgrade && state != null && state.message.isNotEmpty()) {
                val statusRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), 0, 0)
                }
                statusRow.addView(TextView(activity).apply {
                    text = state.message
                    textSize = 12.5f
                    setTextColor(
                        when (state.stage) {
                            LanDeviceUpgrader.Stage.DONE_SILENT, LanDeviceUpgrader.Stage.DONE_CONFIRM -> p.green
                            LanDeviceUpgrader.Stage.NEEDS_LOGIN, LanDeviceUpgrader.Stage.FALLBACK_ADB -> p.amber
                            else -> p.textMuted
                        }
                    )
                })
                val inlineBtns = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                }
                when (state.stage) {
                    LanDeviceUpgrader.Stage.NEEDS_LOGIN -> {
                        inlineBtns.addView(inlinePill("去登录后台", primary = true) {
                            bridge.openDeviceConsole(activity, dev.toJson().toString())
                        })
                        inlineBtns.addView(inlinePill("无线 ADB 升级", primary = false, startMarginDp = 8) {
                            bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = if (dev.isTv) "tv" else "mobile")
                        })
                        statusRow.addView(inlineBtns)
                    }
                    LanDeviceUpgrader.Stage.DONE_CONFIRM -> {
                        inlineBtns.addView(inlinePill("屏幕没弹窗？改用无线 ADB", primary = false) {
                            bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = if (dev.isTv) "tv" else "mobile")
                        })
                        statusRow.addView(inlineBtns)
                    }
                    LanDeviceUpgrader.Stage.FALLBACK_ADB -> {
                        inlineBtns.addView(inlinePill("打开无线 ADB 向导", primary = false) {
                            bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = if (dev.isTv) "tv" else "mobile")
                        })
                        statusRow.addView(inlineBtns)
                    }
                    else -> { }
                }
                rowRoot.addView(statusRow)
            }
            return rowRoot
        }

        private fun startInlineUpgrade(dev: SavedDev) {
            if (!upgradeInFlight.add(dev.id)) return
            val record = dev.toUpgradeRecord()
            upgradeStates[dev.id] = LanDeviceUpgrader.UpgradeUiState(LanDeviceUpgrader.Stage.CHECKING, "正在连接 ${dev.name}…")
            renderDeviceList()
            Thread({
                try {
                    val finalState = LanDeviceUpgrader.executeLanFirstUpgrade(
                        dev = record,
                        latestVersion = latestDeviceVersion,
                        bridge = bridge,
                        onState = { st ->
                            upgradeStates[dev.id] = st
                            activity.runOnUiThread {
                                if (!activity.isFinishing && !activity.isDestroyed) renderDeviceList()
                            }
                        }
                    )
                    if (finalState.stage == LanDeviceUpgrader.Stage.FALLBACK_ADB) {
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                Toast.makeText(activity, finalState.message, Toast.LENGTH_SHORT).show()
                                bridge.openAdbWizard(activity, dev.ip, fixOnly = false, flavor = record.flavor)
                            }
                        }
                    }
                } finally {
                    upgradeInFlight.remove(dev.id)
                }
            }, "sotv-parent-upgrade-${dev.id.take(8)}").apply { isDaemon = true }.start()
        }

        private fun showMenuSheet() {
            val currentLang = readSavedLanguageLabel()
            val sheet = createSheetDialog()
            val card = buildSheetContainer()
            card.addView(TextView(activity).apply {
                text = str("app_name", "题了个题·家长端")
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(dp(20), dp(6), dp(20), dp(2))
            })
            card.addView(TextView(activity).apply {
                val suffix = if (bridge.env.localOnly) " · 仅本地版" else " · 内核 v$runtimeVersion"
                text = "v${bridge.env.versionName}$suffix"
                textSize = 12.5f
                setTextColor(p.textMuted)
                setPadding(dp(20), 0, dp(20), dp(14))
            })
            card.addView(hairline())

            card.addView(buildSheetRow(str("lang_dialog_title", "应用语言"), currentLang) {
                sheet.dismiss()
                showLanguageSheet()
            })

            if (!bridge.env.localOnly) {
                card.addView(hairline(insetStartDp = 20))
                card.addView(buildSheetRow("检查更新", "") {
                    sheet.dismiss()
                    Toast.makeText(activity, "检查中…", Toast.LENGTH_SHORT).show()
                    triggerHostRuntimeForceCheck()
                    checkUpdatesQuietly(forceUserFeedback = true)
                })
            }

            card.addView(hairline())
            card.addView(TextView(activity).apply {
                text = str("common_cancel", "取消")
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(50)
                setPadding(dp(20), dp(12), dp(20), dp(16))
                background = roundedBg(Color.TRANSPARENT, radiusDp = 0, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { sheet.dismiss() }
            })
            sheet.setContentView(card)
            sheet.show()
        }

        private fun showLanguageSheet() {
            val prefs = activity.getSharedPreferences(PREF_LOCALE, Context.MODE_PRIVATE)
            val current = prefs.getString(KEY_LANGUAGE, "system").orEmpty().ifBlank { "system" }
            val sheet = createSheetDialog()
            val card = buildSheetContainer()
            card.addView(TextView(activity).apply {
                text = str("lang_dialog_title", "应用语言")
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(dp(20), dp(6), dp(20), dp(12))
            })
            card.addView(hairline())

            val scroll = ScrollView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(360))
            }
            val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val allOptions = listOf("system" to str("lang_follow_system", "跟随系统")) + LOCALE_OPTIONS
            for ((idx, item) in allOptions.withIndex()) {
                if (idx > 0) list.addView(hairline(insetStartDp = 20))
                val selected = item.first.equals(current, ignoreCase = true)
                list.addView(buildSheetRow(item.second, if (selected) "✓" else "", rightAccent = selected) {
                    sheet.dismiss()
                    if (!selected) {
                        prefs.edit().putString(KEY_LANGUAGE, item.first).apply()
                        activity.recreate()
                    }
                })
            }
            scroll.addView(list)
            card.addView(scroll)
            card.addView(hairline())
            card.addView(TextView(activity).apply {
                text = str("common_cancel", "取消")
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(50)
                setPadding(dp(20), dp(12), dp(20), dp(16))
                background = roundedBg(Color.TRANSPARENT, radiusDp = 0, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { sheet.dismiss() }
            })
            sheet.setContentView(card)
            sheet.show()
        }

        private fun createSheetDialog(): Dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(true)
            window?.let { w ->
                w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                w.setGravity(Gravity.BOTTOM)
                w.setLayout(MATCH_PARENT, WRAP_CONTENT)
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.setDimAmount(0.55f)
            }
        }

        private fun buildSheetContainer(): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(p.sheetBg)
                val r = dp(20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                if (p.isDark) setStroke(1, p.border)
            }
            background = bg
            setPadding(0, dp(10), 0, dp(6))
            addView(View(activity).apply {
                background = roundedBg(p.borderStrong, radiusDp = 99)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(10)
                }
            })
        }

        private fun buildSheetRow(
            title: String,
            rightText: String,
            rightAccent: Boolean = false,
            onClick: () -> Unit
        ): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = roundedBg(Color.TRANSPARENT, radiusDp = 0, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(TextView(activity).apply {
                text = title
                textSize = 15f
                setTextColor(if (rightAccent) p.accentText else p.textPrimary)
                if (rightAccent) setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            if (rightText.isNotEmpty()) {
                addView(TextView(activity).apply {
                    text = rightText
                    textSize = if (rightAccent) 16f else 13f
                    if (rightAccent) setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (rightAccent) p.accentText else p.textMuted)
                })
            }
        }

        private fun readSavedLanguageLabel(): String {
            val code = activity.getSharedPreferences(PREF_LOCALE, Context.MODE_PRIVATE)
                .getString(KEY_LANGUAGE, "system").orEmpty().ifBlank { "system" }
            if (code.equals("system", ignoreCase = true)) return str("lang_follow_system", "跟随系统")
            return LOCALE_OPTIONS.firstOrNull { it.first.equals(code, ignoreCase = true) }?.second ?: code
        }

        private fun setRefreshSpinning(spinning: Boolean) {
            if (!::refreshBtn.isInitialized) return
            if (spinning) {
                refreshBtn.setTextColor(p.accentText)
                if (refreshSpinAnimator?.isRunning != true) {
                    refreshSpinAnimator = ObjectAnimator.ofFloat(refreshBtn, View.ROTATION, 0f, 360f).apply {
                        duration = 900L
                        interpolator = LinearInterpolator()
                        repeatCount = ValueAnimator.INFINITE
                        start()
                    }
                }
            } else {
                refreshSpinAnimator?.cancel()
                refreshSpinAnimator = null
                refreshBtn.rotation = 0f
                refreshBtn.setTextColor(p.textSecondary)
            }
        }

        private fun triggerLanScan(fromPull: Boolean = false) {
            if (!scanning.compareAndSet(false, true)) {
                if (fromPull) activity.runOnUiThread { pullRefresh.setRefreshing(false) }
                return
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                setRefreshSpinning(true)
                scanStatusView.text = str("home_scanning", "寻找设备中…")
                if (devices.isEmpty() && remoteDevices.isEmpty()) renderDeviceList()
            }
            io.execute {
                try {
                    val savedSnapshot = loadSavedDevices()
                    val remoteSnapshot = ParentRemoteTunnel.loadSaved(bridge)
                    val hasLan = localPrivateLanIps().isNotEmpty()
                    val lanSavedTargets = savedSnapshot.take(10).filter { hasLan || !isPrivateLanIp(it.ip) }
                    val remoteProbeTargets = if (bridge.env.localOnly) emptyList() else remoteSnapshot
                    val foundMap = ConcurrentHashMap<String, SavedDev>()
                    val remoteLiveMap = ConcurrentHashMap<String, ParentRemoteTunnel.RemoteDevice>()
                    val remoteLiveRoomSet = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
                    val remoteMaintIdSet = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
                    val remoteMaintRoomSet = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
                    val taskCount = (if (hasLan) 1 else 0) + lanSavedTargets.size + remoteProbeTargets.size
                    val probePool = Executors.newFixedThreadPool((taskCount + 2).coerceIn(4, 16))
                    val latch = CountDownLatch(taskCount)

                    fun recordHit(hit: SavedDev) {
                        val prev = foundMap.put(hit.id, hit)
                        if (prev != null &&
                            prev.ip == hit.ip &&
                            prev.port == hit.port &&
                            prev.scheme == hit.scheme &&
                            prev.name == hit.name &&
                            prev.version == hit.version &&
                            prev.questions == hit.questions &&
                            prev.isTv == hit.isTv
                        ) return
                        val merged = mergeAndSaveDevices(foundMap.values.toList())
                        val live = foundMap.keys.toSet()
                        val totalOnline = (live + remoteLiveMap.keys).size
                        activity.runOnUiThread {
                            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                            devices = merged
                            onlineIds = live
                            scanStatusView.text = str("home_online_count", "在线 $totalOnline 台", totalOnline)
                            renderDeviceList()
                        }
                    }

                    if (hasLan) {
                        probePool.execute {
                            try {
                                discoverViaUdp(1200L) { hit -> recordHit(hit) }
                            } finally {
                                latch.countDown()
                            }
                        }
                    }
                    for (saved in lanSavedTargets) {
                        probePool.execute {
                            try {
                                probeHello(saved.ip, saved.port, saved.scheme, 1200)?.let { hit -> recordHit(hit) }
                            } finally {
                                latch.countDown()
                            }
                        }
                    }
                    for (rem in remoteProbeTargets) {
                        probePool.execute {
                            try {
                                val res = ParentRemoteTunnel.probeRemote(
                                    bridge = bridge,
                                    rawPairCode = rem.pairCode,
                                    timeoutMs = 5_000L,
                                    existing = rem,
                                    context = activity
                                )
                                if (res.ok && res.online && res.device != null) {
                                    remoteLiveMap[res.device.id] = res.device
                                    remoteLiveRoomSet.add(res.device.roomId)
                                    remoteMaintIdSet.remove(res.device.id)
                                    remoteMaintRoomSet.remove(res.device.roomId)
                                    val updatedRemotes = ParentRemoteTunnel.saveOrUpdate(bridge, res.device)
                                    val totalOnline = (foundMap.keys + remoteLiveMap.keys).size
                                    activity.runOnUiThread {
                                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                                        remoteDevices = updatedRemotes
                                        remoteOnlineIds = remoteLiveMap.keys.toSet()
                                        remoteOnlineRooms = remoteLiveRoomSet.toSet()
                                        remoteMaintenanceIds = remoteMaintIdSet.toSet()
                                        remoteMaintenanceRooms = remoteMaintRoomSet.toSet()
                                        scanStatusView.text = str("home_online_count", "在线 $totalOnline 台", totalOnline)
                                        renderDeviceList()
                                    }
                                } else if (res.relayUnreachable) {
                                    remoteMaintIdSet.add(rem.id)
                                    remoteMaintRoomSet.add(rem.roomId)
                                    activity.runOnUiThread {
                                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                                        remoteMaintenanceIds = remoteMaintIdSet.toSet()
                                        remoteMaintenanceRooms = remoteMaintRoomSet.toSet()
                                        renderDeviceList()
                                    }
                                }
                            } finally {
                                latch.countDown()
                            }
                        }
                    }
                    if (taskCount > 0) {
                        val waitMs = if (remoteProbeTargets.isNotEmpty()) 5_500L else 2_600L
                        try { latch.await(waitMs, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { }
                    }
                    probePool.shutdownNow()

                    // 仅在有局域网连接且 UDP/直连未全命中时，才走 /24 私有子网兜底发现（纯 4G/5G 下不空等）
                    val needSubnetFallback = hasLan && (
                        foundMap.isEmpty() ||
                            savedSnapshot.any { !foundMap.containsKey(it.id) && isPrivateLanIp(it.ip) }
                        )
                    if (needSubnetFallback) {
                        val skipIps = foundMap.values.map { it.ip }.toSet()
                        scanSubnetHello(skipIps = skipIps) { hit -> recordHit(hit) }
                    }

                    val finalLive = foundMap.keys.toSet()
                    val finalRemoteLive = remoteLiveMap.keys.toSet()
                    val finalRemoteRooms = remoteLiveRoomSet.toSet()
                    val finalRemoteMaintIds = remoteMaintIdSet.toSet()
                    val finalRemoteMaintRooms = remoteMaintRoomSet.toSet()
                    val finalList = if (foundMap.isNotEmpty()) mergeAndSaveDevices(foundMap.values.toList()) else savedSnapshot
                    val finalRemotes = ParentRemoteTunnel.loadSaved(bridge)
                    val uniqueIds = (finalList.map { it.id } + finalRemotes.map { it.id }).toSet()
                    val uniqueOnline = finalLive + finalRemoteLive
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        devices = finalList
                        onlineIds = finalLive
                        remoteDevices = finalRemotes
                        remoteOnlineIds = finalRemoteLive
                        remoteOnlineRooms = finalRemoteRooms
                        remoteMaintenanceIds = finalRemoteMaintIds
                        remoteMaintenanceRooms = finalRemoteMaintRooms
                        scanStatusView.text = when {
                            uniqueOnline.isNotEmpty() -> str("home_online_count", "在线 ${uniqueOnline.size} 台", uniqueOnline.size)
                            uniqueIds.isNotEmpty() -> str("home_total_count", "共 ${uniqueIds.size} 台", uniqueIds.size)
                            else -> ""
                        }
                        updateWifiBanner()
                        renderDeviceList()
                        setRefreshSpinning(false)
                        pullRefresh.setRefreshing(false)
                    }
                } catch (_: Throwable) {
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        scanStatusView.text = ""
                        renderDeviceList()
                        setRefreshSpinning(false)
                        pullRefresh.setRefreshing(false)
                    }
                } finally {
                    scanning.set(false)
                }
            }
        }

        private fun discoverViaUdp(timeoutMs: Long, onFound: (SavedDev) -> Unit) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 180
                }
                val reqBytes = buildDiscoverPacketBytes()
                val targets = LinkedHashSet<InetAddress>()
                try {
                    val ifaces = NetworkInterface.getNetworkInterfaces()
                    while (ifaces != null && ifaces.hasMoreElements()) {
                        val iface = ifaces.nextElement()
                        if (!isLanInterface(iface)) continue
                        for (ia in iface.interfaceAddresses) {
                            val addr = ia.address
                            if (addr is Inet4Address && isPrivateLanIp(addr.hostAddress.orEmpty())) {
                                ia.broadcast?.let { targets.add(it) }
                            }
                        }
                    }
                } catch (_: Exception) { }
                targets.add(InetAddress.getByName("255.255.255.255"))

                fun sendPulse() {
                    for (target in targets) {
                        try {
                            socket.send(DatagramPacket(reqBytes, reqBytes.size, target, DISCOVERY_PORT))
                        } catch (_: Exception) { }
                    }
                }

                val start = System.currentTimeMillis()
                val deadline = start + timeoutMs
                sendPulse()
                var pulses = 1
                var nextPulseAt = start + 380L
                val buf = ByteArray(512)
                while (true) {
                    val now = System.currentTimeMillis()
                    if (now >= deadline) break
                    if (pulses < 3 && now >= nextPulseAt) {
                        sendPulse()
                        pulses++
                        nextPulseAt = now + 380L
                    }
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                        val senderIp = pkt.address?.hostAddress.orEmpty()
                        if (!isPrivateLanIp(senderIp)) continue
                        val obj = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                        if (obj.optString("magic") != MAGIC_PEER) continue
                        val port = obj.optInt("port", -1)
                        if (port !in 1024..65535) continue
                        onFound(
                            SavedDev(
                                id = obj.optString("id").trim().take(32).ifEmpty { "$senderIp:$port" },
                                name = obj.optString("name").trim().take(32).ifEmpty { senderIp },
                                ip = senderIp,
                                port = port,
                                scheme = "http",
                                version = LanDeviceUpgrader.cleanVersion(obj.optString("version")),
                                isTv = obj.optBoolean("isTv", true),
                                questions = obj.optInt("questions", 0).coerceAtLeast(0),
                                pinned = false,
                                lastSeenAt = System.currentTimeMillis()
                            )
                        )
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) { }
                }
            } catch (_: Exception) {
            } finally {
                try { socket?.close() } catch (_: Exception) { }
            }
        }

        private fun scanSubnetHello(skipIps: Set<String>, onFound: (SavedDev) -> Unit) {
            val localIps = localPrivateLanIps()
            if (localIps.isEmpty()) return
            val selfSet = localIps.toSet()
            val prefixes = LinkedHashSet<String>()
            for (ip in localIps) {
                val dot = ip.lastIndexOf('.')
                if (dot > 0) prefixes.add(ip.substring(0, dot))
            }
            val targets = ArrayList<String>(prefixes.size * 254)
            for (prefix in prefixes) {
                for (octet in 1..254) {
                    val ip = "$prefix.$octet"
                    if (ip !in selfSet && ip !in skipIps) targets.add(ip)
                }
            }
            if (targets.isEmpty()) return
            val deadline = System.currentTimeMillis() + 2_400L
            val pool = Executors.newFixedThreadPool(48)
            try {
                for (ip in targets) {
                    pool.execute {
                        if (System.currentTimeMillis() >= deadline) return@execute
                        probeHelloDirectSocket(ip, DEFAULT_HTTP_PORT, connectTimeoutMs = 240, readTimeoutMs = 450)?.let {
                            onFound(it)
                        }
                    }
                }
                pool.shutdown()
                pool.awaitTermination(2_900L, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
            } finally {
                pool.shutdownNow()
            }
        }

        private fun probeHelloDirectSocket(
            ip: String,
            port: Int,
            connectTimeoutMs: Int,
            readTimeoutMs: Int
        ): SavedDev? {
            if (!isPrivateLanIp(ip)) return null
            val socket = Socket(Proxy.NO_PROXY)
            return try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(ip, port), connectTimeoutMs)
                socket.soTimeout = readTimeoutMs
                val req = "GET /api/hello HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val raw = ByteArray(4096)
                var total = 0
                val inp = socket.getInputStream()
                while (total < raw.size) {
                    val n = inp.read(raw, total, raw.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total <= 0) return null
                val text = String(raw, 0, total, Charsets.UTF_8)
                val sep = text.indexOf("\r\n\r\n")
                if (sep <= 0) return null
                val statusLine = text.substring(0, text.indexOf("\r\n").coerceAtLeast(0))
                if (!statusLine.contains(" 200 ")) return null
                val body = text.substring(sep + 4).trim()
                val jsonBody = if (body.startsWith("{")) body else body.indexOf('{').let { idx ->
                    val end = body.lastIndexOf('}')
                    if (idx >= 0 && end > idx) body.substring(idx, end + 1) else return null
                }
                parseHelloJson(jsonBody, ip, port, "http")
            } catch (_: Exception) {
                null
            } finally {
                try { socket.close() } catch (_: Exception) { }
            }
        }

        private fun probeHello(ip: String, port: Int, scheme: String, timeoutMs: Int): SavedDev? {
            val base = LanDeviceUpgrader.buildDeviceBaseUrl(scheme, ip, port)
            if (base.isEmpty()) return null
            val req = JSONObject()
                .put("method", "GET")
                .put("url", "$base/api/hello")
                .put("timeoutMs", timeoutMs)
                .toString()
            val raw = bridge.httpRequest(req)
            val resp = try { JSONObject(raw) } catch (_: Exception) { return null }
            if (!resp.optBoolean("ok", false)) return null
            return parseHelloJson(resp.optString("body"), ip, port, scheme)
        }

        private fun submitManualHost(raw: String) {
            if (ParentRemoteCrypto.isPairCodeCandidate(raw)) {
                if (bridge.env.localOnly) {
                    Toast.makeText(activity, "仅本地隐私版不支持远程连接", Toast.LENGTH_SHORT).show()
                    return
                }
                val parsedPair = ParentRemoteCrypto.parsePairCode(raw)
                if (parsedPair == null) {
                    Toast.makeText(activity, "配对码格式无效", Toast.LENGTH_SHORT).show()
                    return
                }
                setManualExpanded(false)
                Toast.makeText(activity, "正在连接远程设备…", Toast.LENGTH_SHORT).show()
                io.execute {
                    val res = ParentRemoteTunnel.probeRemote(bridge, parsedPair.normalizedCode, 6_000L, context = activity)
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        if (res.ok && res.device != null) {
                            remoteDevices = ParentRemoteTunnel.saveOrUpdate(bridge, res.device)
                            if (res.online) {
                                remoteOnlineIds = remoteOnlineIds + res.device.id
                                remoteOnlineRooms = remoteOnlineRooms + res.device.roomId
                            }
                            updateWifiBanner()
                            renderDeviceList()
                            if (res.online) {
                                Toast.makeText(activity, str("home_connected", "已连上「${res.device.name}」", res.device.name), Toast.LENGTH_SHORT).show()
                                openRemoteDevice(res.device)
                            } else {
                                Toast.makeText(activity, "已保存远程配对，设备当前离线", Toast.LENGTH_LONG).show()
                            }
                        } else {
                            Toast.makeText(activity, "远程连接失败：${res.error.ifBlank { "请检查配对码或网络" }}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                return
            }
            val parsed = parseManualHost(raw, bridge.env.localOnly)
            if (parsed == null) {
                val msg = str(
                    if (bridge.env.localOnly) "home_manual_err_local" else "home_manual_err_any",
                    if (bridge.env.localOnly) "仅支持局域网 IP" else "请输入有效 IP、域名或远程配对码"
                )
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                return
            }
            val (ip, port, scheme) = parsed
            val hostLabel = if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) ip else "$ip:$port"
            setManualExpanded(false)
            Toast.makeText(activity, str("home_connecting", "正在连接 $hostLabel…", hostLabel), Toast.LENGTH_SHORT).show()
            io.execute {
                val hit = probeHello(ip, port, scheme, 4_000)
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (hit != null) {
                        devices = mergeAndSaveDevices(listOf(hit))
                        onlineIds = onlineIds + hit.id
                        renderDeviceList()
                        Toast.makeText(activity, str("home_connected", "已连上「${hit.name}」", hit.name), Toast.LENGTH_SHORT).show()
                        devices.firstOrNull { it.id == hit.id }?.let {
                            bridge.openDeviceConsole(activity, it.toJson().toString())
                        }
                    } else {
                        Toast.makeText(
                            activity,
                            str("home_connect_failed", "连不上 $hostLabel，请确认设备已打开「题了个题」", hostLabel),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        private fun triggerHostRuntimeForceCheck() {
            runCatching {
                val cls = Class.forName("com.studyontv.parent.ParentRuntimeManager", false, activity.classLoader)
                val inst = cls.getField("INSTANCE").get(null)
                val m = cls.getMethod("startCheck", Context::class.java, Boolean::class.javaPrimitiveType, Function1::class.java)
                val cb: (String?) -> Unit = { hotVer ->
                    if (!hotVer.isNullOrBlank()) {
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                Toast.makeText(activity, "已更新至内核 v$hotVer", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                m.invoke(inst, activity, true, cb)
            }
        }

        private fun registerHostSelfReadyListener(register: Boolean) {
            val cls = hostPreloaderClass ?: return
            runCatching {
                val name = if (register) "addSelfReadyListener" else "removeSelfReadyListener"
                cls.getMethod(name, Function1::class.java).invoke(null, onHostSelfApkReady)
            }
        }

        private fun isHostSelfApkReady(info: ParentApkUpdate): Boolean {
            if (bridge.env.localOnly) return false
            val cls = hostPreloaderClass ?: return false
            return runCatching {
                cls.getMethod("isSelfApkReadyForVersion", Context::class.java, String::class.java, String::class.java)
                    .invoke(null, activity, info.version, info.sha256) as? Boolean == true
            }.getOrDefault(false)
        }

        private fun triggerHostSelfPreDownload(info: ParentApkUpdate) {
            if (bridge.env.localOnly) return
            val cls = hostPreloaderClass ?: return
            runCatching {
                cls.getMethod(
                    "preDownloadSelfFromRuntime",
                    Context::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java
                ).invoke(null, activity, info.version, info.apkUrl, info.url, info.sha256)
            }
        }

        private fun triggerHostSelfInstall(
            info: ParentApkUpdate,
            onProgress: (String) -> Unit,
            onFinished: () -> Unit
        ): Boolean {
            val cls = hostPreloaderClass ?: return false
            return runCatching {
                cls.getMethod(
                    "installFromRuntime",
                    Activity::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    Function1::class.java,
                    Function0::class.java
                ).invoke(null, activity, info.version, info.apkUrl, info.url, info.sha256, info.notes, onProgress, onFinished)
                true
            }.getOrDefault(false)
        }

        private fun triggerTargetPreDownload(assets: Map<String, TargetApkPreloader.TargetApkAsset>, latestDevVer: String) {
            if (bridge.env.localOnly) return
            val cls = hostPreloaderClass
            if (cls != null) {
                runCatching {
                    cls.getMethod("preDownloadTargetsFromRuntime", Context::class.java).invoke(null, activity)
                }
                return
            }
            TargetApkPreloader.preDownloadIfNeeded(
                ctx = activity,
                localOnly = bridge.env.localOnly,
                devices = devices.map { it.isTv to it.version },
                latestVersion = latestDevVer,
                assets = assets,
                log = { level, msg -> bridge.log(level, "TargetPreload", msg) }
            )
        }

        private fun checkPgyerForParent(): Pair<Boolean, ParentApkUpdate?> {
            val prefs = activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
            val appKey = prefs.getString(KEY_PGYER_KEY, "").orEmpty().trim().ifEmpty { DEFAULT_PGYER_KEY }
            val savedPage = prefs.getString(KEY_PGYER_URL, "").orEmpty().trim().ifEmpty { DEFAULT_PGYER_URL }
            val form = listOf(
                "_api_key" to PGYER_SDK_API_KEY,
                "agKey" to appKey,
                "version" to bridge.env.versionName,
                "build" to bridge.env.versionCode.toString(),
                "sdkapi" to Build.VERSION.SDK_INT.toString()
            ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            val req = JSONObject()
                .put("method", "POST")
                .put("url", PGYER_CHECK_URL)
                .put("timeoutMs", 6_000)
                .put(
                    "headers",
                    JSONObject()
                        .put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                        .put("Accept", "application/json")
                )
                .put("body", form)
                .toString()
            val resp = try { JSONObject(bridge.httpRequest(req)) } catch (_: Exception) { return false to null }
            if (!resp.optBoolean("ok", false)) return false to null
            return parsePgyerUpdate(resp.optString("body"), bridge.env.versionName, bridge.env.versionCode, savedPage)
        }

        private fun cacheManifestPgyerMeta(jsonText: String) {
            try {
                val parent = JSONObject(jsonText).optJSONObject("assets")?.optJSONObject("parent") ?: return
                val key = parent.optString("pgyerKey").trim()
                val url = parent.optString("pgyerUrl").trim()
                if (key.isEmpty() && !url.startsWith("https://www.pgyer.com/")) return
                val edit = activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE).edit()
                if (key.isNotEmpty()) edit.putString(KEY_PGYER_KEY, key)
                if (url.startsWith("https://www.pgyer.com/")) edit.putString(KEY_PGYER_URL, url)
                edit.apply()
            } catch (_: Exception) { }
        }

        private fun checkUpdatesQuietly(forceUserFeedback: Boolean) {
            if (bridge.env.localOnly) return
            io.execute {
                var parsedLatestDev = ""
                var foundParent: ParentApkUpdate? = null
                var targetAssets: Map<String, TargetApkPreloader.TargetApkAsset> = emptyMap()
                var okAny = false
                // 优先直查蒲公英，避免 jsDelivr CDN 缓存滞后导致误报「已是最新版」
                val (pgyerOk, pgyerUpd) = checkPgyerForParent()
                if (pgyerOk) okAny = true
                foundParent = pickNewerParentUpdate(foundParent, pgyerUpd)

                for (url in manifestUrls) {
                    val req = JSONObject().put("method", "GET").put("url", url).put("timeoutMs", 7_000).toString()
                    val resp = try { JSONObject(bridge.httpRequest(req)) } catch (_: Exception) { continue }
                    if (!resp.optBoolean("ok", false)) continue
                    val body = resp.optString("body")
                    try {
                        val (devVer, upd) = parseManifestForHome(body, bridge.env.versionName, bridge.env.versionCode)
                        val manifestParentVer = try {
                            val root = JSONObject(body)
                            val pVer = LanDeviceUpgrader.cleanVersion(
                                root.optJSONObject("assets")?.optJSONObject("parent")?.optString("version").orEmpty()
                            )
                            pVer.ifEmpty { devVer }
                        } catch (_: Exception) { devVer }
                        if (devVer.isNotEmpty() && (parsedLatestDev.isEmpty() || LanDeviceUpgrader.isNewerVersion(devVer, parsedLatestDev))) {
                            parsedLatestDev = devVer
                            targetAssets = TargetApkPreloader.parseTargetAssets(body)
                            saveLatestDeviceVersion(devVer)
                        } else if (targetAssets.isEmpty()) {
                            targetAssets = TargetApkPreloader.parseTargetAssets(body)
                        }
                        cacheManifestPgyerMeta(body)
                        foundParent = pickNewerParentUpdate(foundParent, upd)
                        okAny = true
                        val manifestStaleAgainstFound = foundParent != null &&
                            manifestParentVer.isNotEmpty() &&
                            LanDeviceUpgrader.isNewerVersion(foundParent.version, manifestParentVer)
                        val shouldCheckFallbackSource = manifestStaleAgainstFound || (foundParent == null && !pgyerOk)
                        if (!shouldCheckFallbackSource) break
                    } catch (_: Exception) { }
                }
                foundParent?.let { triggerHostSelfPreDownload(it) }
                triggerTargetPreDownload(targetAssets, parsedLatestDev.ifBlank { latestDeviceVersion })
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (parsedLatestDev.isNotEmpty()) latestDeviceVersion = parsedLatestDev
                    parentUpdate = foundParent
                    renderUpdateBanner()
                    renderDeviceList()
                    if (forceUserFeedback) {
                        when {
                            foundParent != null -> Toast.makeText(
                                activity,
                                str("updater_new_version", "新版本 v${foundParent.version}", foundParent.version),
                                Toast.LENGTH_SHORT
                            ).show()
                            okAny -> Toast.makeText(activity, "已是最新版", Toast.LENGTH_SHORT).show()
                            else -> Toast.makeText(activity, "检查失败，请检查网络", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

        private fun loadSavedDevices(): List<SavedDev> {
            val raw = bridge.devicesJson()
            val arr = try { JSONArray(raw.ifBlank { "[]" }) } catch (_: Exception) { return emptyList() }
            val out = ArrayList<SavedDev>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val ip = obj.optString("ip").trim()
                if (ip.isEmpty()) continue
                val scheme = obj.optString("scheme", "http").trim().lowercase(Locale.US).let { if (it == "https") "https" else "http" }
                val port = obj.optInt("port", if (scheme == "https") 443 else DEFAULT_HTTP_PORT)
                val host = if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) ip else "$ip:$port"
                out.add(
                    SavedDev(
                        id = obj.optString("id").trim().ifEmpty { host },
                        name = obj.optString("name").trim().ifEmpty { ip },
                        ip = ip,
                        port = port,
                        scheme = scheme,
                        version = LanDeviceUpgrader.cleanVersion(obj.optString("version")),
                        isTv = obj.optBoolean("isTv", true),
                        questions = obj.optInt("questions", 0).coerceAtLeast(0),
                        pinned = obj.optBoolean("pinned", false),
                        lastSeenAt = obj.optLong("lastSeenAt", 0L)
                    )
                )
            }
            return sortDevices(out)
        }

        private fun mergeAndSaveDevices(discovered: List<SavedDev>): List<SavedDev> = synchronized(deviceStoreLock) {
            val sorted = mergeDevicesStable(loadSavedDevices(), discovered)
            val arr = JSONArray()
            for (item in sorted) arr.put(item.toJson())
            activity.getSharedPreferences(PREF_DEVICES, Context.MODE_PRIVATE)
                .edit().putString(KEY_DEVICES, arr.toString()).apply()
            sorted
        }

        private fun sortDevices(list: List<SavedDev>): List<SavedDev> =
            list.sortedByDescending { it.pinned }

        private fun readSavedLatestDeviceVersion(): String =
            LanDeviceUpgrader.cleanVersion(
                activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
                    .getString(KEY_LATEST_DEVICE_VER, "").orEmpty()
            )

        private fun saveLatestDeviceVersion(ver: String) {
            val clean = LanDeviceUpgrader.cleanVersion(ver)
            if (clean.isEmpty()) return
            activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
                .edit().putString(KEY_LATEST_DEVICE_VER, clean).apply()
        }

        private fun isDismissed(ver: String): Boolean =
            ver.isNotBlank() && activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
                .getString(KEY_DISMISSED_VER, "") == ver.trim()

        private fun saveDismissedVersion(ver: String) {
            activity.getSharedPreferences(PREF_UPDATE, Context.MODE_PRIVATE)
                .edit().putString(KEY_DISMISSED_VER, ver.trim()).apply()
        }

        private fun primaryButton(text: String, minHeightDp: Int = 48, onClick: () -> Unit): TextView =
            TextView(activity).apply {
                this.text = text
                textSize = 14.5f
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.primaryFg)
                gravity = Gravity.CENTER
                minHeight = dp(minHeightDp)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = roundedBg(p.accent, radiusDp = 12, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }

        private fun secondaryButton(text: String, minHeightDp: Int = 48, onClick: () -> Unit): TextView =
            TextView(activity).apply {
                this.text = text
                textSize = 14.5f
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
                gravity = Gravity.CENTER
                minHeight = dp(minHeightDp)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = roundedBg(
                    if (p.isDark) p.surfaceAlt else p.surface,
                    radiusDp = 12,
                    strokeColor = p.borderStrong,
                    clickable = true
                )
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }

        private fun inlinePill(label: String, primary: Boolean, startMarginDp: Int = 0, onClick: () -> Unit): TextView =
            TextView(activity).apply {
                text = label
                textSize = 12.5f
                setTypeface(typeface, if (primary) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (primary) p.accentText else p.textSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(32)
                setPadding(dp(11), dp(5), dp(11), dp(5))
                background = roundedBg(if (primary) p.accentSoft else p.surfaceAlt, radiusDp = 8, clickable = true)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    if (startMarginDp > 0) marginStart = dp(startMarginDp)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }

        private fun hairline(insetStartDp: Int = 0): View = View(activity).apply {
            setBackgroundColor(p.border)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply {
                if (insetStartDp > 0) marginStart = dp(insetStartDp)
            }
        }

        private fun spacer(heightDp: Int = 10, widthDp: Int = 0): View = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                if (widthDp > 0) dp(widthDp) else MATCH_PARENT,
                if (heightDp > 0) dp(heightDp) else 1
            )
        }

        private fun circleDrawable(color: Int): Drawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }

        private fun roundedBg(fill: Int, radiusDp: Int, strokeColor: Int? = null, clickable: Boolean = false): Drawable {
            val base = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(radiusDp).toFloat()
                setColor(fill)
                if (strokeColor != null) setStroke(1, strokeColor)
            }
            return if (clickable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                RippleDrawable(ColorStateList.valueOf(Color.argb(30, 128, 138, 156)), base, null)
            } else {
                base
            }
        }
    }

    private class SimplePullRefresh(
        context: Context,
        p: Palette,
        private val scrollView: ScrollView,
        private val onRefresh: () -> Unit
    ) : LinearLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val maxPullPx = (72 * context.resources.displayMetrics.density + 0.5f).toInt()
        private val triggerPx = (48 * context.resources.displayMetrics.density + 0.5f).toInt()
        private val headerView: TextView
        private var downY = 0f
        private var refreshing = false

        init {
            orientation = VERTICAL
            setBackgroundColor(p.bg)
            headerView = TextView(context).apply {
                text = "下拉刷新"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(p.textMuted)
                layoutParams = LayoutParams(MATCH_PARENT, 0)
            }
            addView(headerView)
            addView(scrollView, LayoutParams(MATCH_PARENT, 0, 1f))
        }

        fun setRefreshing(active: Boolean) {
            refreshing = active
            if (active) {
                headerView.text = "正在扫描设备…"
                setHeaderHeight((40 * context.resources.displayMetrics.density + 0.5f).toInt())
            } else {
                headerView.text = "下拉刷新"
                setHeaderHeight(0)
            }
        }

        private fun setHeaderHeight(px: Int) {
            val lp = headerView.layoutParams as LayoutParams
            if (lp.height != px) {
                lp.height = px
                headerView.layoutParams = lp
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (refreshing || scrollView.scrollY > 0) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = ev.y
                MotionEvent.ACTION_MOVE -> if (ev.y - downY > touchSlop && scrollView.scrollY == 0) return true
            }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (refreshing) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = ((ev.y - downY) * 0.5f).toInt().coerceIn(0, maxPullPx)
                    setHeaderHeight(dy)
                    headerView.text = if (dy >= triggerPx) "松开扫描设备" else "下拉刷新"
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val h = headerView.layoutParams.height
                    if (ev.actionMasked == MotionEvent.ACTION_UP && h >= triggerPx) {
                        setRefreshing(true)
                        onRefresh()
                    } else {
                        setHeaderHeight(0)
                    }
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }
    }
}
