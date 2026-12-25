package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONObject

/** 时长策略只保存实际观看量；期限同次开机使用单调时钟，重启后使用持久化期限。 */
class TimePolicy(
    private val store: LocalStore,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val wallTime: () -> Long = System::currentTimeMillis,
    private val boot: () -> Int
) {
    private fun n(key: String) = store.get(key, "0").toLongOrNull() ?: 0L
    private fun put(key: String, value: Long) = store.set(key, value.toString())
    private fun sameBoot(record: JSONObject, bootId: Int, elapsed: Long): Boolean =
        isSameBoot(record, bootId, elapsed)

    fun dailyLimit(config: JSONObject): Long = if (!config.optBoolean("dailyLimitEnabled", true)) Long.MAX_VALUE / 4
        else (config.optLong("dailyMinutes", 40) * 60000L + n("cap_adjust_ms")).coerceAtLeast(0)
    fun left(key: String): Long = resolveLeft(
        raw = store.get(key),
        currentBoot = boot(),
        elapsed = elapsedRealtime(),
        nowWall = wallTime(),
        onCorrupted = {
            Diag.warn("TimePolicy", "invalid deadline JSON for key=$key, clearing corrupted value")
            store.set(key, "")
        }
    )
    fun deadline(key: String, milliseconds: Long) {
        val elapsed = elapsedRealtime()
        store.set(key, JSONObject().put("boot", boot()).put("atElapsed", elapsed)
            .put("untilElapsed", elapsed + milliseconds).put("until", wallTime() + milliseconds).toString())
    }
    /** 强制休息的阈值：家长调小它时，已累计的观看量可能立刻超过新阈值 */
    private fun restWatchMs(config: JSONObject): Long = config.optLong("restWatchMinutes", 40) * 60000

    fun restLeft(config: JSONObject): Long {
        if (!config.optBoolean("restEnabled")) {
            if (n("rest_watched_ms") != 0L) put("rest_watched_ms", 0)
            if (store.get("rest_deadline").isNotEmpty()) store.set("rest_deadline", "")
            return 0
        }
        val left = left("rest_deadline")
        if (left == 0L && store.get("rest_deadline").isNotEmpty()) { store.set("rest_deadline", ""); put("rest_watched_ms", 0) }
        return left
    }

    /**
     * 距离「必须休息」还剩多少毫秒。
     *
     * 旧实现只看 `rest_watched_ms >= restWatchMinutes` 就返回 0，而「真的开始休息」（写
     * rest_deadline）只发生在 [consumed] 里。家长把 restWatchMinutes 调小、跨天残留、或旧数据
     * 都会造出 rest_watched_ms 已到阈值但 rest_deadline 为空的死区：`beforeRest()==0` 且
     * `restLeft()==0` ⇒ [LearningEngine.consume] 一毫秒都扣不动，而 status() 仍因为还有余额
     * 返回 `reason=""`（issue #17：显示还有时间、永远不减少、到点也不弹）。
     *
     * 现在改成「到点即进入休息」：补写 rest_deadline，让 `reason="rest"`、`restSeconds>0`，
     * 与面板显示同一口径；休息结束（restLeft()==0）时 rest_watched_ms 归零，重新可以扣时。
     */
    fun beforeRest(config: JSONObject): Long {
        if (!config.optBoolean("restEnabled")) return Long.MAX_VALUE
        val watch = restWatchMs(config)
        if (watch <= 0) return Long.MAX_VALUE          // 阈值无效（0 / 负数）等同于没有休息，不留死区
        // 顺手清理已经过期的休息（restLeft 会把 rest_watched_ms 归零）
        if (restLeft(config) > 0) return 0
        val watched = n("rest_watched_ms")
        if (watched >= watch) {
            val restMs = config.optLong("restMinutes", 10) * 60000
            deadline("rest_deadline", restMs)
            if (restMs > 0) Diag.warn("Rest", "已观看 ${watched / 60000} 分钟达到阈值 ${watch / 60000} 分钟但没有休息记录 → 立即开始休息（#17 死区自愈）")
            return 0
        }
        return watch - watched
    }
    fun consumed(config: JSONObject, milliseconds: Long) {
        if (!config.optBoolean("restEnabled") || milliseconds <= 0) return
        val watched = n("rest_watched_ms") + milliseconds
        put("rest_watched_ms", watched)
        if (watched >= restWatchMs(config) && left("rest_deadline") == 0L)
            deadline("rest_deadline", config.optLong("restMinutes", 10) * 60000)
    }
    private fun canGrantBootQuota(interval: Long, bootId: Int, elapsed: Long, now: Long): Boolean {
        if (interval == 0L) return true
        val raw = store.get("boot_free_last_grant")
        if (raw.isEmpty()) return true
        val last = try {
            JSONObject(raw)
        } catch (_: Exception) {
            Diag.warn("TimePolicy", "invalid boot_free_last_grant JSON, clearing corrupted value")
            store.set("boot_free_last_grant", "")
            return true
        }
        val sinceGrant = if (sameBoot(last, bootId, elapsed)) elapsed - last.optLong("atElapsed")
            else now - last.optLong("at")
        return sinceGrant >= interval
    }

    fun awake(config: JSONObject, awake: Boolean) {
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            val elapsed = elapsedRealtime()
            val bootId = boot()
            val wasAwake = store.get("boot_free_awake") == "1"
            val newBoot = store.get("boot_free_boot") != bootId.toString() || elapsed < n("boot_free_elapsed")
            if (awake && (newBoot || !wasAwake)) {
                val quota = config.optLong("bootFreeMinutes") * 60000
                val interval = config.optLong("bootFreeIntervalMinutes") * 60000
                val now = wallTime()
                if (quota == 0L) {
                    put("boot_quota_ms", 0)
                } else if (canGrantBootQuota(interval, bootId, elapsed, now)) {
                    put("boot_quota_ms", quota)
                    store.set("boot_free_last_grant", JSONObject()
                        .put("boot", bootId).put("atElapsed", elapsed).put("at", now).toString())
                }
                store.set("boot_free_boot", bootId.toString())
            }
            store.set("boot_free_awake", if (awake) "1" else "0")
            put("boot_free_elapsed", elapsed)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        /**
         * 判断期限记录是否仍属于当前这一次开机：
         * Android 5/6 没有 BOOT_COUNT，`bootCount()` 恒返回 -1，绝不能把 `-1 == -1` 误判为同次开机，
         * 否则断电重启后 elapsedRealtime 归零会导致临时解锁/强制休息跨天不失效。
         */
        internal fun isSameBoot(record: JSONObject, currentBoot: Int, elapsed: Long): Boolean =
            RuntimeManager.withFallback {
                it.learning.isSameBoot(record.optInt("boot", -2), record.optLong("atElapsed"), currentBoot, elapsed)
            }

        /** 解析持久化期限 JSON 并计算剩余毫秒数；坏数据返回 0 并回调清理，避免打崩管控 tick 与状态接口（ST-107） */
        internal fun resolveLeft(
            raw: String,
            currentBoot: Int,
            elapsed: Long,
            nowWall: Long,
            onCorrupted: () -> Unit = {}
        ): Long {
            if (raw.isEmpty()) return 0L
            val deadline = try {
                JSONObject(raw)
            } catch (_: Exception) {
                onCorrupted()
                return 0L
            }
            return RuntimeManager.withFallback {
                it.learning.resolveDeadlineLeft(
                    recordBoot = deadline.optInt("boot", -2),
                    recordAtElapsed = deadline.optLong("atElapsed"),
                    untilElapsed = deadline.optLong("untilElapsed"),
                    untilWall = deadline.optLong("until"),
                    currentBoot = currentBoot,
                    elapsed = elapsed,
                    nowWall = nowWall
                )
            }
        }
        internal data class CreditAdjustment(
            val creditMs: Long,
            val freeQuotaMs: Long,
            val bootQuotaMs: Long,
            val capAdjustMs: Long,
            val clearRest: Boolean,
            val restWatchedMs: Long
        )

        /**
         * 计算家长手动「调时间」后的余额、当日上限补偿与强制休息状态：
         * - 加时：同步把当日上限抬高到至少 `max(当前上限, 已用时长) + delta`，防止已用高于上限时新加时长被钳成 0；
         *   若正处于强制休息或距离下次休息不足 `delta`，同步解除当前休息并退让已累计观看时长，让加时立刻生效；
         * - 扣时：扣减余额，同时最多只收紧尚未用完的当日余量，绝不把 `cap_adjust_ms` 砸成吃掉下次加时的隐形负债。
         */
        internal fun planCreditAdjustment(
            minutes: Int,
            baseDailyMs: Long,
            usedMs: Long,
            creditMs: Long,
            freeQuotaMs: Long,
            bootQuotaMs: Long,
            capAdjustMs: Long,
            restEnabled: Boolean,
            restWatchMs: Long,
            restWatchedMs: Long,
            restActive: Boolean
        ): CreditAdjustment {
            require(minutes != 0 && minutes in -480..480) { "调整时长需要为 -480 到 480 分钟，且不能为 0" }
            val delta = minutes * 60_000L
            val maxAdjust = maxOf(480 * 60_000L, (usedMs - baseDailyMs).coerceAtLeast(0L) + 480 * 60_000L)
            if (delta > 0L) {
                val nextCredit = (creditMs + delta).coerceAtMost(480 * 60_000L)
                val currentLimit = (baseDailyMs + capAdjustMs).coerceAtLeast(0L)
                val targetLimit = maxOf(currentLimit, usedMs) + delta
                val nextCapAdjust = (targetLimit - baseDailyMs).coerceIn(-baseDailyMs, maxAdjust)
                val clearRest = restEnabled && restWatchMs > 0L && (restActive || restWatchedMs + delta > restWatchMs)
                val nextRestWatched = when {
                    !restEnabled || restWatchMs <= 0L -> restWatchedMs
                    restActive -> 0L
                    restWatchedMs + delta > restWatchMs -> (restWatchMs - delta).coerceAtLeast(0L)
                    else -> restWatchedMs
                }
                return CreditAdjustment(nextCredit, freeQuotaMs, bootQuotaMs, nextCapAdjust, clearRest, nextRestWatched)
            }
            var remove = -delta
            val nextCredit = (creditMs - minOf(remove, creditMs)).also { remove -= minOf(remove, creditMs) }
            val nextFree = (freeQuotaMs - minOf(remove, freeQuotaMs)).also { remove -= minOf(remove, freeQuotaMs) }
            val nextBoot = (bootQuotaMs - minOf(remove, bootQuotaMs))
            val headroom = (baseDailyMs + capAdjustMs - usedMs).coerceAtLeast(0L)
            val capDrop = minOf(-delta, headroom)
            val nextCapAdjust = (capAdjustMs - capDrop).coerceIn(-baseDailyMs, maxOf(480 * 60_000L, capAdjustMs))
            return CreditAdjustment(nextCredit, nextFree, nextBoot, nextCapAdjust, false, restWatchedMs)
        }
    }

    fun adjust(minutes: Int, config: JSONObject) {
        val base = config.optLong("dailyMinutes", 40) * 60_000L
        val plan = planCreditAdjustment(
            minutes = minutes,
            baseDailyMs = base,
            usedMs = n("used_ms"),
            creditMs = n("credit_ms"),
            freeQuotaMs = n("free_quota_ms"),
            bootQuotaMs = n("boot_quota_ms"),
            capAdjustMs = n("cap_adjust_ms"),
            restEnabled = config.optBoolean("restEnabled"),
            restWatchMs = restWatchMs(config),
            restWatchedMs = n("rest_watched_ms"),
            restActive = restLeft(config) > 0L
        )
        put("credit_ms", plan.creditMs)
        put("free_quota_ms", plan.freeQuotaMs)
        put("boot_quota_ms", plan.bootQuotaMs)
        put("cap_adjust_ms", plan.capAdjustMs)
        if (plan.clearRest) {
            store.set("rest_deadline", "")
            put("rest_watched_ms", plan.restWatchedMs)
        }
    }
}
