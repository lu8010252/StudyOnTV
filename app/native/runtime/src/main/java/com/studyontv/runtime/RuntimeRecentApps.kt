package com.studyontv.runtime

import com.studyontv.host.AccessControlPolicy
import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import org.json.JSONArray
import org.json.JSONObject

/**
 * 最近前台应用记录与 `/api/apps` 合并补全（随 runtime-v* 热更生效）：
 * - Android 11+ `<queries>` 未声明 LEANBACK_LAUNCHER，或运营商 IPTV / 电视信号源播放器无桌面入口时，
 *   宿主 `/api/apps` 枚举不到这些应用；
 * - 门卫运行期间直接拿到真实前台包名，记录最近打开过的外部应用并置顶合并进 `/api/apps`，
 *   让家长在「不计时的应用」「应用访问限制」「单应用限时」里直接点选。
 */
internal object RuntimeRecentApps {
    internal const val KV_KEY = "recent_foreground_apps"
    internal const val MAX_RECENT = 30
    private val PACKAGE_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    private val lock = Any()
    private var loaded = false
    private val recent = ArrayDeque<String>()

    fun resetInMemoryState() {
        synchronized(lock) {
            loaded = false
            recent.clear()
        }
    }

    fun onTick(bridge: HostBridge?, input: GateTickInput) {
        if (bridge == null || !input.awake || !input.monitoring || input.ownForeground) return
        val pkg = input.pkg?.trim().orEmpty()
        if (!isRecordable(pkg, input.ownPackage, input.isLauncher, input.isTransient, input.isExempt)) return
        record(bridge, pkg)
    }

    internal fun isRecordable(
        pkg: String,
        ownPackage: String,
        isLauncher: Boolean,
        isTransient: Boolean,
        isExempt: Boolean
    ): Boolean = pkg.isNotEmpty() &&
        pkg.length <= 200 &&
        pkg != ownPackage &&
        !isLauncher &&
        !isTransient &&
        !isExempt &&
        PACKAGE_RE.matches(pkg)

    internal fun record(bridge: HostBridge, pkg: String) {
        val snapshot: String? = synchronized(lock) {
            ensureLoadedLocked(bridge)
            if (recent.firstOrNull() == pkg) return
            recent.remove(pkg)
            recent.addFirst(pkg)
            while (recent.size > MAX_RECENT) recent.removeLast()
            JSONArray(recent.toList()).toString()
        }
        if (snapshot != null) bridge.kvSet(KV_KEY, snapshot, childScoped = false)
    }

    fun recentPackages(bridge: HostBridge): List<String> = synchronized(lock) {
        ensureLoadedLocked(bridge)
        recent.toList()
    }

    private fun ensureLoadedLocked(bridge: HostBridge) {
        if (loaded) return
        loaded = true
        val raw = bridge.kvGet(KV_KEY, childScoped = false)
        if (raw.isEmpty()) return
        val arr = try { JSONArray(raw) } catch (_: Exception) { return }
        for (i in 0 until arr.length()) {
            val pkg = arr.optString(i).trim()
            if (pkg.isNotEmpty() && pkg.length <= 200 && PACKAGE_RE.matches(pkg) && pkg !in recent) {
                recent.addLast(pkg)
                if (recent.size >= MAX_RECENT) break
            }
        }
    }

    fun interceptApps(
        request: RuntimeApiRequest,
        bridge: HostBridge?,
        accessControl: AccessControlPolicy? = null
    ): RuntimeApiResponse? {
        if (bridge == null || request.method != "GET" || request.path != "/api/apps") return null
        val rawEnv = bridge.localApi("GET", "/api/apps", "", asParent = request.isParent, bypassIntercept = true)
        val env = try { JSONObject(rawEnv) } catch (_: Exception) { return null }
        val status = env.optInt("status", 0)
        val body = env.optString("body")
        if (status !in 200..299) return RuntimeApiResponse(status.takeIf { it > 0 } ?: 500, body)
        val resp = try { JSONObject(body) } catch (_: Exception) { return RuntimeApiResponse(status, body) }
        val hostItems = resp.optJSONArray("items") ?: JSONArray()

        val currentFg = try {
            JSONObject(bridge.deviceSnapshotJson()).optString("foreground").trim()
        } catch (_: Exception) { "" }
        val extras = LinkedHashSet<String>()
        if (isLiveForegroundCandidate(currentFg, accessControl)) extras.add(currentFg)
        extras.addAll(recentPackages(bridge))
        if (extras.isEmpty()) return RuntimeApiResponse(status, resp.toString())

        resp.put("items", mergeAppItems(hostItems, extras))
        return RuntimeApiResponse(status, resp.toString())
    }

    private fun isLiveForegroundCandidate(pkg: String, accessControl: AccessControlPolicy?): Boolean {
        if (pkg.isEmpty() || pkg.length > 200 || !PACKAGE_RE.matches(pkg)) return false
        if (pkg.startsWith("com.studyontv.")) return false
        if (accessControl != null && (accessControl.isTransientPackage(pkg) || accessControl.isKnownSettingsPackage(pkg))) {
            return false
        }
        val lower = pkg.lowercase(java.util.Locale.US)
        return !lower.contains("launcher") && !lower.endsWith(".tvhome") && !lower.endsWith(".home")
    }

    /** 把当前前台与最近使用过的应用置顶并补齐宿主未枚举到的无图标 / 纯 TV 应用（如 IPTV）。 */
    internal fun mergeAppItems(hostItems: JSONArray, recentOrder: Collection<String>, maxItems: Int = 500): JSONArray {
        val byPkg = LinkedHashMap<String, JSONObject>()
        for (i in 0 until hostItems.length()) {
            val item = hostItems.optJSONObject(i) ?: continue
            val pkg = item.optString("package").trim()
            if (pkg.isEmpty() || byPkg.containsKey(pkg)) continue
            byPkg[pkg] = item
        }
        val out = JSONArray()
        val emitted = HashSet<String>()
        for (pkg in recentOrder) {
            if (out.length() >= maxItems) break
            if (pkg.isEmpty() || !PACKAGE_RE.matches(pkg) || !emitted.add(pkg)) continue
            val existing = byPkg[pkg]
            if (existing != null) {
                out.put(JSONObject(existing.toString()).put("recent", true))
            } else {
                out.put(JSONObject().put("package", pkg).put("name", pkg).put("recent", true))
            }
        }
        for ((pkg, item) in byPkg) {
            if (out.length() >= maxItems) break
            if (emitted.add(pkg)) out.put(item)
        }
        return out
    }
}
