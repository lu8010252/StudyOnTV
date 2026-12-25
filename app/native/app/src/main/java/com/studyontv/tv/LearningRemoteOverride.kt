package com.studyontv.tv

import org.json.JSONObject

/** 判定 TV 深度休眠（STR）生效的最小 CPU 挂起增量：亮屏期间内核持有唤醒锁，该差值接近 0 */
internal const val TV_DEEP_SLEEP_THRESHOLD_MS = 2_000L

/**
 * 计算定时临时解锁 / 临时锁定的剩余毫秒数：
 * 仅在设备提供可靠 boot_count（>= 0）且单调时钟未回退时使用单调时钟，
 * 避免 Android 5/6（boot_count 恒为 -1）重启后 elapsedRealtime 归零导致解锁跨天残留。
 */
internal fun computeRemoteOverrideLeftMs(
    record: JSONObject,
    currentBoot: Int,
    elapsed: Long,
    nowWall: Long
): Long {
    val sameBoot = TimePolicy.isSameBoot(record, currentBoot, elapsed) && record.optLong("untilElapsed") > 0L
    return if (sameBoot) record.optLong("untilElapsed") - elapsed else record.optLong("until") - nowWall
}

/**
 * 判断「到本次关机（untilShutdown）」临时解锁是否已失效：
 * - 所有设备：mode 异常、boot_count 不可用或变化、单调时钟回退（真关机 / 断电 / 重启）均失效；
 * - TV 端（standbyEnds=true）：额外在经历息屏待机（sleepSeq 变化）或 STR 深度休眠
 *   （elapsedRealtime - uptimeMillis 增量 >= 2s）后失效，适配国产智能电视遥控器假关机；
 * - 手机/平板（standbyEnds=false）：待机、锁屏、熄屏不失效，避免误锁屏冲掉临时解锁。
 */
internal fun isUntilShutdownExpired(
    record: JSONObject,
    currentBoot: Int,
    elapsed: Long,
    currentSleepSeq: Long,
    currentDeepSleepMs: Long
): Boolean {
    val mode = record.optString("mode")
    if (mode != "unlock" || currentBoot < 0 || record.optInt("boot", -1) != currentBoot ||
        record.optLong("atElapsed", -1L) !in 0..elapsed) {
        return true
    }
    if (record.optBoolean("standbyEnds", false)) {
        if (record.has("sleepSeq") && record.optLong("sleepSeq", -1L) != currentSleepSeq) return true
        if (record.has("atDeepSleepMs")) {
            val baseSleep = record.optLong("atDeepSleepMs", 0L)
            if (currentDeepSleepMs - baseSleep >= TV_DEEP_SLEEP_THRESHOLD_MS) return true
        }
    }
    return false
}

internal fun LearningEngine.currentSleepSeq(): Long =
    store.get("tv_sleep_seq", "0").toLongOrNull() ?: 0L

internal fun LearningEngine.currentDeepSleepMs(elapsed: Long = elapsedRealtime()): Long =
    (elapsed - uptimeMillis()).coerceAtLeast(0L)

/**
 * 记录设备级亮屏 / 息屏转换：
 * 仅在由亮屏（或未知态）进入息屏时递增 tv_sleep_seq，避免服务在息屏期反复重启时重复递增
 * 而误清「息屏期间由家长远程解锁」的新解锁记录。
 */
internal fun LearningEngine.recordAwakeTransition(awake: Boolean) {
    if (!awake) {
        if (store.get("tv_last_awake") != "0") {
            store.set("tv_last_awake", "0")
            store.set("tv_sleep_seq", (currentSleepSeq() + 1L).toString())
        }
    } else if (store.get("tv_last_awake") != "1") {
        store.set("tv_last_awake", "1")
    }
}

/** 收到快速开机或离线息屏后点亮广播时直接推进待机代次，兜底进程在息屏期未存活的场景 */
internal fun LearningEngine.recordStandbyTransition() {
    store.set("tv_sleep_seq", (currentSleepSeq() + 1L).toString())
}

internal fun LearningEngine.overrideImpl(): JSONObject? {
    val raw = store.get("remote_override").takeIf { it.isNotEmpty() } ?: return null
    val o = try { JSONObject(raw) } catch (_: Exception) { store.set("remote_override", ""); return null }
    val until = o.optLong("until")
    val mode = o.optString("mode")
    val elapsed = elapsedRealtime()
    // 持久化到本次关机：应用重建不失效；断电/重启以及 TV 端遥控器息屏待机/STR 假关机后自动恢复规则。
    if (o.optBoolean("untilShutdown")) {
        val boot = store.bootCount()
        if (isUntilShutdownExpired(o, boot, elapsed, currentSleepSeq(), currentDeepSleepMs(elapsed))) {
            store.set("remote_override", "")
            store.logEvent("remote", JSONObject().put("action", "expired").put("mode", mode).put("untilShutdown", true))
            return null
        }
        return o.put("remainingSeconds", -1)
    }
    if (mode == "indefinite") return o.put("remainingSeconds", -1)
    if (until == 0L) return o.put("remainingSeconds", -1)
    val left = computeRemoteOverrideLeftMs(o, store.bootCount(), elapsed, System.currentTimeMillis())
    if (left <= 0) {
        store.set("remote_override", "")
        store.logEvent("remote", JSONObject().put("action", "expired").put("mode", o.optString("mode")))
        return null
    }
    return o.put("remainingSeconds", (left + 999) / 1000)
}

internal fun LearningEngine.remoteImpl(action: String, minutes: Int, source: String, untilShutdown: Boolean): JSONObject {
    require(!untilShutdown || action == "unlock") { "只有临时解锁支持到本次关机" }
    require(!untilShutdown || minutes == 0) { "到本次关机不能同时指定解锁分钟数" }
    when (action) {
        "credit" -> { day(); time.adjust(minutes, limitConfig(store.config())) }
        "cancel" -> store.set("remote_override", "")
        "indefinite" -> {
            store.set("remote_override", JSONObject().put("mode", "indefinite").put("minutes", 0)
                .put("at", System.currentTimeMillis()).put("source", source).put("boot", store.bootCount())
                .put("until", 0L).put("untilElapsed", 0L).toString())
        }
        "unlock", "lock" -> {
            require(action == "lock" || untilShutdown || minutes in 1..24 * 60) { "解锁时长需要 1 分钟到 24 小时" }
            require(minutes in 0..7 * 24 * 60) { "锁定时长不正确" }
            val boot = store.bootCount()
            require(!untilShutdown || boot >= 0) { "当前设备无法可靠识别开机状态，请使用定时解锁" }
            val ms = minutes * 60000L
            val wall = System.currentTimeMillis()
            val elapsed = elapsedRealtime()
            val record = JSONObject().put("mode", action).put("minutes", minutes)
                .put("at", wall).put("source", source).put("boot", boot)
                .put("untilShutdown", untilShutdown).put("atElapsed", elapsed)
                // 防止旧版把本次开机解锁误读为无期限。
                .put("until", if (untilShutdown) -1L else if (ms == 0L) 0L else wall + ms)
                .put("untilElapsed", if (untilShutdown) -1L else if (ms == 0L) 0L else elapsed + ms)
            if (untilShutdown) {
                record.put("standbyEnds", isTvDevice())
                    .put("sleepSeq", currentSleepSeq())
                    .put("atDeepSleepMs", currentDeepSleepMs(elapsed))
            }
            store.set("remote_override", record.toString())
        }
        "clear_extra" -> {
            val cleared = clearExtraPool().optLong("cleared", 0L)
            store.logEvent("remote", JSONObject().put("action", action).put("cleared", cleared).put("source", source))
            return status()
        }
        else -> throw IllegalArgumentException("未知操作")
    }
    flushUsage()
    store.logEvent("remote", JSONObject().put("action", action).put("minutes", minutes).put("source", source).put("untilShutdown", untilShutdown))
    return status()
}
