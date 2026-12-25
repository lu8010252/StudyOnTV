package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimePolicyTest {

    @Test
    fun clearsCorruptedDeadlineJsonAndReturnsZero() {
        var cleared = false
        val left1 = TimePolicy.resolveLeft(
            raw = "{truncated",
            currentBoot = 1,
            elapsed = 10_000L,
            nowWall = 1_700_000_000_000L,
            onCorrupted = { cleared = true }
        )
        assertEquals(0L, left1)
        assertTrue(cleared)

        var clearedAgain = false
        val left2 = TimePolicy.resolveLeft(
            raw = "",
            currentBoot = 1,
            elapsed = 11_000L,
            nowWall = 1_700_000_001_000L,
            onCorrupted = { clearedAgain = true }
        )
        assertEquals(0L, left2)
        assertFalse(clearedAgain)
    }

    @Test
    fun preservesValidMonotonicAndWallClockDeadlines() {
        val raw = JSONObject()
            .put("boot", 3)
            .put("atElapsed", 5_000L)
            .put("untilElapsed", 65_000L)
            .put("until", 1_700_000_060_000L)
            .toString()

        // 同次开机走单调时钟
        assertEquals(
            50_000L,
            TimePolicy.resolveLeft(raw, currentBoot = 3, elapsed = 15_000L, nowWall = 1_700_000_999_000L)
        )
        // 重启后（boot 改变）走墙钟
        assertEquals(
            45_000L,
            TimePolicy.resolveLeft(raw, currentBoot = 4, elapsed = 2_000L, nowWall = 1_700_000_015_000L)
        )
    }

    @Test
    fun negativeBootCountAlwaysUsesWallClockAcrossRebootAndMidnight() {
        // Android 5/6 无 BOOT_COUNT，boot 恒为 -1；昨晚开机 6 小时后解锁 30 分钟，次日重启后 elapsedRealtime 归零
        val unlockWall = 1_763_800_000_000L
        val record = JSONObject()
            .put("mode", "unlock")
            .put("boot", -1)
            .put("atElapsed", 21_600_000L)
            .put("untilElapsed", 23_400_000L)
            .put("until", unlockWall + 1_800_000L)

        // 重启后虽然 elapsed 只有 10 分钟（远小于昨天的 untilElapsed），但墙钟已过次日，必须立即判过期
        val nextDayWall = unlockWall + 12 * 3_600_000L
        assertTrue(
            computeRemoteOverrideLeftMs(record, currentBoot = -1, elapsed = 600_000L, nowWall = nextDayWall) < 0L
        )
        assertEquals(
            0L,
            TimePolicy.resolveLeft(record.toString(), currentBoot = -1, elapsed = 600_000L, nowWall = nextDayWall)
        )

        // 即使重启后 elapsed 已超过昨天的 atElapsed（例如昨天开机 1 分钟就设了休息），boot == -1 仍必须走墙钟
        val earlyRecord = JSONObject()
            .put("boot", -1)
            .put("atElapsed", 60_000L)
            .put("untilElapsed", 660_000L)
            .put("until", unlockWall + 600_000L)
        assertEquals(
            0L,
            TimePolicy.resolveLeft(earlyRecord.toString(), currentBoot = -1, elapsed = 120_000L, nowWall = nextDayWall)
        )

        // 未到墙钟截止时间时，仍按墙钟准确返回剩余时长
        assertEquals(
            600_000L,
            computeRemoteOverrideLeftMs(record, currentBoot = -1, elapsed = 22_200_000L, nowWall = unlockWall + 1_200_000L)
        )
    }

    @Test
    fun stuckBootCountAfterRebootFallsBackToWallClockWhenElapsedRegresses() {
        // 少数固件重启后 boot_count 停在 0 不递增；elapsed < atElapsed 说明已重启，必须改走墙钟
        val unlockWall = 1_763_800_000_000L
        val record = JSONObject()
            .put("boot", 0)
            .put("atElapsed", 500_000L)
            .put("untilElapsed", 2_300_000L)
            .put("until", unlockWall + 1_800_000L)

        assertTrue(
            computeRemoteOverrideLeftMs(record, currentBoot = 0, elapsed = 30_000L, nowWall = unlockWall + 3_600_000L) < 0L
        )
        assertEquals(
            0L,
            TimePolicy.resolveLeft(record.toString(), currentBoot = 0, elapsed = 30_000L, nowWall = unlockWall + 3_600_000L)
        )
    }

    @Test
    fun untilShutdownExpiresOnTvStandbyAndDeepSleepButStaysAliveOnMobileScreenOff() {
        val tvRecord = JSONObject()
            .put("mode", "unlock")
            .put("untilShutdown", true)
            .put("boot", 41)
            .put("atElapsed", 100_000L)
            .put("standbyEnds", true)
            .put("sleepSeq", 3L)
            .put("atDeepSleepMs", 12_000L)

        // TV 亮屏观看中（含应用重启、±10ms 时钟采样抖动）保持解锁
        assertFalse(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 150_000L, currentSleepSeq = 3L, currentDeepSleepMs = 11_990L))
        assertFalse(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 150_000L, currentSleepSeq = 3L, currentDeepSleepMs = 12_500L))
        // TV 遥控器息屏/假关机（sleepSeq 推进，即使 boot_count 未变）必须立即恢复规则
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 155_000L, currentSleepSeq = 4L, currentDeepSleepMs = 12_000L))
        // TV 熄屏期进程被杀错过广播，但经历 >= 2s STR 深度休眠（elapsed - uptime 增长）也必须恢复规则
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 160_000L, currentSleepSeq = 3L, currentDeepSleepMs = 14_000L))
        // TV 真冷重启（boot_count 递增或 elapsed 回退）同样恢复规则
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 42, elapsed = 15_000L, currentSleepSeq = 3L, currentDeepSleepMs = 0L))
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 50_000L, currentSleepSeq = 3L, currentDeepSleepMs = 12_000L))

        val mobileRecord = JSONObject()
            .put("mode", "unlock")
            .put("untilShutdown", true)
            .put("boot", 41)
            .put("atElapsed", 100_000L)
            .put("standbyEnds", false)
            .put("sleepSeq", 3L)
            .put("atDeepSleepMs", 12_000L)

        // 手机/平板普通锁屏息屏、深度休眠仍保持解锁，只有真关机/重启才恢复规则
        assertFalse(isUntilShutdownExpired(mobileRecord, currentBoot = 41, elapsed = 300_000L, currentSleepSeq = 9L, currentDeepSleepMs = 90_000L))
        assertTrue(isUntilShutdownExpired(mobileRecord, currentBoot = 42, elapsed = 10_000L, currentSleepSeq = 9L, currentDeepSleepMs = 0L))
    }

    @Test
    fun creditAdjustmentLiftsCapAboveUsageClearsRestAndAvoidsNegativeHole() {
        val min = 60_000L
        // 1. 已用 60 分钟高于调小后的每日上限 40 分钟时再加 15 分钟，必须同步抬高当日上限使 15 分钟真实可用
        val overCap = TimePolicy.planCreditAdjustment(
            minutes = 15,
            baseDailyMs = 40 * min,
            usedMs = 60 * min,
            creditMs = 0L,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            capAdjustMs = 0L,
            restEnabled = false,
            restWatchMs = 0L,
            restWatchedMs = 0L,
            restActive = false
        )
        assertEquals(15 * min, overCap.creditMs)
        assertEquals(35 * min, overCap.capAdjustMs) // 40 + 35 = 75 -> 75 - 60 = 15 分钟可用

        // 2. 处于强制休息时手动加时 15 分钟，应同步解除当前休息并清零本轮已看时长，否则新加时长立刻被锁死
        val duringRest = TimePolicy.planCreditAdjustment(
            minutes = 15,
            baseDailyMs = 60 * min,
            usedMs = 40 * min,
            creditMs = 0L,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            capAdjustMs = 0L,
            restEnabled = true,
            restWatchMs = 40 * min,
            restWatchedMs = 40 * min,
            restActive = true
        )
        assertEquals(15 * min, duringRest.creditMs)
        assertTrue(duringRest.clearRest)
        assertEquals(0L, duringRest.restWatchedMs)

        // 3. 余额已为 0 且达到上限时点扣时 30 分钟，不得把 cap_adjust_ms 砸成负坑吃掉下一次加时
        val subtractAtZero = TimePolicy.planCreditAdjustment(
            minutes = -30,
            baseDailyMs = 40 * min,
            usedMs = 40 * min,
            creditMs = 0L,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            capAdjustMs = 0L,
            restEnabled = false,
            restWatchMs = 0L,
            restWatchedMs = 0L,
            restActive = false
        )
        assertEquals(0L, subtractAtZero.creditMs)
        assertEquals(0L, subtractAtZero.capAdjustMs)

        val addBack = TimePolicy.planCreditAdjustment(
            minutes = 15,
            baseDailyMs = 40 * min,
            usedMs = 40 * min,
            creditMs = subtractAtZero.creditMs,
            freeQuotaMs = subtractAtZero.freeQuotaMs,
            bootQuotaMs = subtractAtZero.bootQuotaMs,
            capAdjustMs = subtractAtZero.capAdjustMs,
            restEnabled = false,
            restWatchMs = 0L,
            restWatchedMs = 0L,
            restActive = false
        )
        assertEquals(15 * min, addBack.creditMs)
        assertEquals(15 * min, addBack.capAdjustMs)
    }
}
