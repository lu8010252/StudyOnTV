package com.studyontv.runtime

import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 单个应用每日限时追踪与拦截（按孩子隔离、随 runtime-v* 热更生效）：
 * - 统一在 `:runtime` 内按天累计受限应用的前台活跃时长，持久化到孩子作用域 KV；
 * - 兼容新主包（原生读写 `config.appDailyLimits`）与旧主包 `v0.7.3`–`v0.7.5`（经 `RuntimeConfigCompat` 持久化）。
 */
object RuntimeAppDailyLimits {
    const val MAX_APPS = 100
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 480
    internal const val KV_LIMITS_COMPAT = "cfg_app_daily_limits"
    internal const val KV_USAGE = "app_daily_usage"
    private const val MAX_TICK_DELTA_MS = 10_000L

    private val PACKAGE_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    @Volatile private var lastBypassPkg: String? = null
    @Volatile private var lastBypassed: Boolean = false
    @Volatile private var trackingPkg: String? = null
    @Volatile private var lastTrackElapsedMs: Long = 0L

    /** 允许单测注入单调时钟与墙钟；生产环境使用 Android SystemClock / System.currentTimeMillis。 */
    var elapsedMsProvider: () -> Long = {
        try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { System.currentTimeMillis() }
    }
    var wallMsProvider: () -> Long = { System.currentTimeMillis() }

    /** 严格校验来自 PUT /api/config 的原始映射，非法键或越界值直接抛出可读错误。 */
    fun validateAndNormalize(raw: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = raw.keys()
        var count = 0
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val pkg = rawKey.trim()
            require(pkg.isNotEmpty() && pkg.length <= 200 && PACKAGE_RE.matches(pkg)) {
                "应用包名格式不正确：${pkg.take(60)}"
            }
            val rawVal = raw.opt(rawKey)
            val num = when (rawVal) {
                is Number -> rawVal.toDouble()
                is String -> rawVal.trim().toDoubleOrNull() ?: Double.NaN
                else -> Double.NaN
            }
            val minutes = num.toInt()
            require(num.isFinite() && num == minutes.toDouble() && minutes in MIN_MINUTES..MAX_MINUTES) {
                "应用每日时长需要为 $MIN_MINUTES–$MAX_MINUTES 分钟的整数"
            }
            if (!out.has(pkg)) {
                count++
                require(count <= MAX_APPS) { "应用每日限时最多设置 $MAX_APPS 个应用" }
            }
            out.put(pkg, minutes)
        }
        return out
    }

    /** 宽松归一化（用于读取持久化数据，跳过损坏条目而不崩溃）。 */
    fun sanitize(raw: JSONObject?): Map<String, Int> {
        if (raw == null || raw.length() == 0) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        val keys = raw.keys()
        while (keys.hasNext() && out.size < MAX_APPS) {
            val rawKey = keys.next()
            val pkg = rawKey.trim()
            if (pkg.isEmpty() || pkg.length > 200 || !PACKAGE_RE.matches(pkg)) continue
            val minutes = raw.optInt(rawKey, -1)
            if (minutes in MIN_MINUTES..MAX_MINUTES) out[pkg] = minutes
        }
        return out
    }

    fun limitsOf(bridge: HostBridge?): Map<String, Int> {
        if (bridge == null) return emptyMap()
        val cfg = try { JSONObject(bridge.configJson()) } catch (_: Exception) { JSONObject() }
        val nativeObj = cfg.optJSONObject("appDailyLimits")
        if (nativeObj != null && nativeObj.length() > 0) return sanitize(nativeObj)
        val compatRaw = bridge.kvGet(KV_LIMITS_COMPAT, childScoped = true)
        if (compatRaw.isEmpty()) return emptyMap()
        val compatObj = try { JSONObject(compatRaw) } catch (_: Exception) { null }
        return sanitize(compatObj)
    }

    fun noteAccessDecision(pkg: String?, bypassed: Boolean) {
        lastBypassPkg = pkg
        lastBypassed = bypassed
    }

    fun isLimitReached(bridge: HostBridge?, pkg: String?): Boolean {
        if (bridge == null || pkg.isNullOrEmpty()) return false
        val limitMin = limitsOf(bridge)[pkg] ?: return false
        val usedMs = usedMsOf(bridge, pkg)
        return usedMs >= limitMin.toLong() * 60_000L
    }

    /** 由 `RuntimeGatePolicy.evaluateTick` 每秒调用，仅在受限应用真实活跃且未被门卫/豁免覆盖时累计时长。 */
    @Synchronized
    fun onTick(bridge: HostBridge?, input: GateTickInput) {
        val pkg = input.pkg
        val bypassed = lastBypassed && lastBypassPkg == pkg
        val counting = bridge != null &&
            !pkg.isNullOrEmpty() &&
            pkg != input.ownPackage &&
            input.awake &&
            input.monitoring &&
            !input.ownForeground &&
            !input.whitelistedNow &&
            !input.isExempt &&
            !input.settingsBlocked &&
            !input.appRestricted &&
            !input.hasGate &&
            input.reason.isEmpty() &&
            !input.pendingFeedback &&
            !RuntimeDictation.needsGateOverlay() &&
            !bypassed
        if (!counting) {
            resetTracking()
            return
        }
        val limits = limitsOf(bridge)
        val limitMin = limits[pkg]
        if (limitMin == null) {
            resetTracking()
            return
        }
        val nowElapsed = elapsedMsProvider()
        if (trackingPkg != pkg || lastTrackElapsedMs <= 0L || nowElapsed < lastTrackElapsedMs) {
            trackingPkg = pkg
            lastTrackElapsedMs = nowElapsed
            return
        }
        val deltaMs = (nowElapsed - lastTrackElapsedMs).coerceIn(0L, MAX_TICK_DELTA_MS)
        lastTrackElapsedMs = nowElapsed
        if (deltaMs <= 0L) return

        val today = currentDayKey(bridge)
        val ledger = readLedger(bridge, today)
        val nextMs = (ledger.ms[pkg] ?: 0L) + deltaMs
        ledger.ms[pkg] = nextMs
        writeLedger(bridge, ledger)
    }

    @Synchronized
    fun onScreenChanged(awake: Boolean) {
        if (!awake) resetTracking()
    }

    @Synchronized
    fun onDayChanged(bridge: HostBridge?, dayStartMs: Long = 0L) {
        resetTracking()
        if (bridge == null) return
        val today = dayKeyAt(bridge, if (dayStartMs > 0L) dayStartMs else wallMsProvider())
        val existing = parseLedger(bridge.kvGet(KV_USAGE, childScoped = true))
        if (existing != null && existing.day.isNotEmpty() && today < existing.day) return
        writeLedger(bridge, UsageLedger(today, LinkedHashMap()))
    }

    @Synchronized
    fun resetInMemoryState() {
        resetTracking()
        lastBypassPkg = null
        lastBypassed = false
    }

    fun usageSecondsSnapshot(bridge: HostBridge?): JSONObject {
        val out = JSONObject()
        if (bridge == null) return out
        val limits = limitsOf(bridge)
        if (limits.isEmpty()) return out
        val ledger = readLedger(bridge, currentDayKey(bridge))
        for (pkg in limits.keys) {
            val ms = ledger.ms[pkg] ?: 0L
            out.put(pkg, (ms / 1000L).coerceAtLeast(0L))
        }
        return out
    }

    /** 若当前拦截是由「应用每日限时」而非黑白名单触发，为 restrictedApp 补全原因与限额字段。 */
    fun enrichRestrictedApp(bridge: HostBridge?, restrictedApp: JSONObject?, config: JSONObject?) {
        if (bridge == null || restrictedApp == null) return
        val pkg = restrictedApp.optString("package").trim()
        if (pkg.isEmpty()) return
        val limits = limitsOf(bridge)
        val limitMin = limits[pkg] ?: return
        if (isBlockedByAccessList(config, pkg)) return
        val usedMs = usedMsOf(bridge, pkg)
        if (usedMs < limitMin.toLong() * 60_000L) return
        restrictedApp
            .put("reason", "daily_limit")
            .put("limitMinutes", limitMin)
            .put("usedSeconds", (usedMs / 1000L).coerceAtLeast(0L))
    }

    private fun isBlockedByAccessList(config: JSONObject?, pkg: String): Boolean {
        if (config == null) return false
        val mode = config.optString("appAccessMode", "none").trim()
        val arr = config.optJSONArray("restrictedApps") ?: return false
        val set = HashSet<String>(arr.length())
        for (i in 0 until arr.length()) arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { set.add(it) }
        return when (mode) {
            "blacklist" -> pkg in set
            "allowlist" -> set.isNotEmpty() && pkg !in set
            else -> false
        }
    }

    private fun usedMsOf(bridge: HostBridge, pkg: String): Long {
        val today = currentDayKey(bridge)
        val ledger = readLedger(bridge, today)
        return ledger.ms[pkg] ?: 0L
    }

    private fun resetTracking() {
        trackingPkg = null
        lastTrackElapsedMs = 0L
    }

    private data class UsageLedger(val day: String, val ms: LinkedHashMap<String, Long>)

    private fun readLedger(bridge: HostBridge, today: String): UsageLedger {
        val parsed = parseLedger(bridge.kvGet(KV_USAGE, childScoped = true))
        if (parsed == null) return UsageLedger(today, LinkedHashMap())
        // 仅在日期严格向前推进时清零；遇到冷启动时钟回拨（today < parsed.day）时保留已有记录
        if (parsed.day.isNotEmpty() && today > parsed.day) {
            val fresh = UsageLedger(today, LinkedHashMap())
            writeLedger(bridge, fresh)
            return fresh
        }
        return parsed
    }

    private fun parseLedger(raw: String): UsageLedger? {
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            val day = obj.optString("day").trim()
            val msObj = obj.optJSONObject("ms")
            val map = LinkedHashMap<String, Long>()
            if (msObj != null) {
                val keys = msObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = msObj.optLong(k, 0L)
                    if (v > 0L) map[k] = v
                }
            }
            UsageLedger(day, map)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeLedger(bridge: HostBridge, ledger: UsageLedger) {
        val msObj = JSONObject()
        for ((k, v) in ledger.ms) {
            if (v > 0L) msObj.put(k, v)
        }
        val payload = JSONObject().put("day", ledger.day).put("ms", msObj).toString()
        bridge.kvSet(KV_USAGE, payload, childScoped = true)
    }

    private fun currentDayKey(bridge: HostBridge): String = dayKeyAt(bridge, wallMsProvider())

    private fun dayKeyAt(bridge: HostBridge, millis: Long): String {
        val tzId = try {
            JSONObject(bridge.configJson()).optString("timezone", "").trim()
        } catch (_: Exception) {
            ""
        }
        val tz = if (tzId.isNotEmpty()) TimeZone.getTimeZone(tzId) else TimeZone.getDefault()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = tz
        return fmt.format(Date(millis))
    }
}
