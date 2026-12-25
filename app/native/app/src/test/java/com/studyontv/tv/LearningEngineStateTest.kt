package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LearningEngineStateTest {

    private fun flashcardRound(
        id: String = "r-1",
        focus: String = "memorize",
        deckIds: List<String> = listOf("q1", "q2"),
        ratedIds: List<String> = emptyList(),
        ratedCorrectIds: List<String> = emptyList()
    ): JSONObject {
        val deck = JSONArray()
        deckIds.forEach { deck.put(JSONObject().put("id", it)) }
        return JSONObject()
            .put("id", id)
            .put("focus", focus)
            .put("studyDeck", deck)
            .put("ratedIds", JSONArray(ratedIds))
            .put("ratedCorrectIds", JSONArray(ratedCorrectIds))
    }

    @Test
    fun rateFlashcardRejectsMismatchedOrMissingRoundId() {
        val round = flashcardRound(id = "r-current")
        try {
            LearningEngine.planFlashcardRate(round, "r-stale", "q1", 4)
            fail("Expected IllegalArgumentException for mismatched roundId")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("任务已更新"))
        }
        try {
            LearningEngine.planFlashcardRate(null, "r-stale", "q1", 4)
            fail("Expected IllegalArgumentException when no active round exists")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("任务已更新"))
        }
    }

    @Test
    fun rateFlashcardRejectsQuestionOutsideStudyDeck() {
        val round = flashcardRound(id = "r-1", deckIds = listOf("q1", "q2"))
        try {
            LearningEngine.planFlashcardRate(round, "r-1", "q999", 4)
            fail("Expected IllegalArgumentException for question outside deck")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("不在当前闪卡轮次"))
        }
    }

    @Test
    fun rateFlashcardIsIdempotentForDuplicateQidAndCompletesMemorizeRound() {
        val round = flashcardRound(id = "r-1", focus = "memorize", deckIds = listOf("q1", "q2"))

        val first = LearningEngine.planFlashcardRate(round, "r-1", "q1", 4)
        assertFalse(first.alreadyRated)
        assertFalse(first.finished)
        assertTrue(first.correct)
        assertEquals(listOf("q1"), first.updatedRatedIds)
        assertEquals(listOf("q1"), first.updatedCorrectIds)

        // Persist first rating onto round and submit duplicate rating for q1
        round.put("ratedIds", JSONArray(first.updatedRatedIds))
        round.put("ratedCorrectIds", JSONArray(first.updatedCorrectIds))

        val duplicate = LearningEngine.planFlashcardRate(round, "r-1", "q1", 5)
        assertTrue(duplicate.alreadyRated)
        assertFalse(duplicate.finished)
        assertEquals(listOf("q1"), duplicate.updatedRatedIds)

        // Rate remaining card q2 with quality=1 (again -> incorrect) -> finishes memorize round
        val last = LearningEngine.planFlashcardRate(round, "r-1", "q2", 1)
        assertFalse(last.alreadyRated)
        assertTrue(last.finished)
        assertFalse(last.correct)
        assertEquals(listOf("q1", "q2"), last.updatedRatedIds)
        assertEquals(listOf("q1"), last.updatedCorrectIds)
        assertEquals(2, last.deckSize)
    }

    @Test
    fun extraStageRespectsStreakBaseDoneAndExtraPool() {
        val streakRound = JSONObject()
            .put("mode", "streak")
            .put("target", 5)
            .put("answered", 5)
            .put("correct", 4)
            .put("streak", 2)
            .put("voluntary", false)
            .put("rules", JSONObject().put("extraEnabled", true))

        // answered >= target, but streak < target => NOT baseDone => must NOT enter extraStage
        assertFalse(LearningEngine.isBaseDone(streakRound))
        assertFalse(LearningEngine.isExtraStage(streakRound, extraPool = 2L, supervisionEnabled = true))

        // Once streak reaches target and extraPool > 0 => enters extraStage
        streakRound.put("streak", 5)
        assertTrue(LearningEngine.isBaseDone(streakRound))
        assertTrue(LearningEngine.isExtraStage(streakRound, extraPool = 2L, supervisionEnabled = true))

        // When extraPool is 0 => must NOT enter extraStage even if baseDone
        assertFalse(LearningEngine.isExtraStage(streakRound, extraPool = 0L, supervisionEnabled = true))
    }

    @Test
    fun extraStageNeverActivatesForVoluntaryOrPureStudyOrCountMode() {
        val voluntaryPractice = JSONObject()
            .put("mode", "practice")
            .put("target", 5)
            .put("answered", 0)
            .put("voluntary", true)
            .put("rules", JSONObject().put("extraEnabled", true))
        assertFalse(LearningEngine.isExtraEnabled(voluntaryPractice, supervisionEnabled = true))
        assertFalse(LearningEngine.isExtraStage(voluntaryPractice, extraPool = 3L, supervisionEnabled = true))

        // Non-voluntary practice with supervision ON and extraPool > 0 enters extraStage
        val supervisedPractice = JSONObject(voluntaryPractice.toString()).put("voluntary", false)
        assertTrue(LearningEngine.isExtraEnabled(supervisedPractice, supervisionEnabled = true))
        assertTrue(LearningEngine.isExtraStage(supervisedPractice, extraPool = 3L, supervisionEnabled = true))
        // But with supervision OFF (pure study mode), voluntary becomes true => no extraStage
        assertFalse(LearningEngine.isExtraEnabled(supervisedPractice, supervisionEnabled = false))
        assertFalse(LearningEngine.isExtraStage(supervisedPractice, extraPool = 3L, supervisionEnabled = false))

        // Count mode never enters extraStage
        val countRound = JSONObject()
            .put("mode", "count")
            .put("target", 5)
            .put("answered", 5)
            .put("correct", 5)
            .put("voluntary", false)
            .put("rules", JSONObject().put("extraEnabled", true))
        assertTrue(LearningEngine.isBaseDone(countRound))
        assertFalse(LearningEngine.isExtraEnabled(countRound, supervisionEnabled = true))
        assertFalse(LearningEngine.isExtraStage(countRound, extraPool = 3L, supervisionEnabled = true))
    }

    @Test
    fun computeCanExitAllowsFreeQuotaAndBlocksActiveReasons() {
        // Free quota alone (remaining=0, free=false, supervision=true, reason="") => canExit = true
        assertTrue(LearningEngine.hasUsableWatchQuota(remainingMs = 0L, freeQuotaMs = 60_000L))
        assertTrue(LearningEngine.computeCanExit(supervision = true, reason = "", remainingMs = 0L, freeQuotaMs = 60_000L, free = false))
        // Sub-second freeQuota (< 1000ms) does not grant exit
        assertFalse(LearningEngine.computeCanExit(supervision = true, reason = "", remainingMs = 0L, freeQuotaMs = 500L, free = false))
        // Blocking reason overrides even if freeQuota > 0
        for (blocked in listOf("locked", "rest", "feedback", "quota", "schedule")) {
            assertFalse(LearningEngine.computeCanExit(supervision = true, reason = blocked, remainingMs = 0L, freeQuotaMs = 60_000L, free = false))
        }
        // Pure study mode (supervision=false) always allows exit
        assertTrue(LearningEngine.computeCanExit(supervision = false, reason = "feedback", remainingMs = 0L, freeQuotaMs = 0L, free = false))
    }

    @Test
    fun findNextAvailableSlotReturnsZeroWhenAllDaysDisabledAndFindsNextSlotOtherwise() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val nowCal = java.util.Calendar.getInstance(utc).apply {
            set(2026, java.util.Calendar.JUNE, 15, 10, 15, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val allZero = List(7) { "0".repeat(48) }
        val dayOfWeekIndex: (java.util.Calendar) -> Int = { cal -> (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 }

        // All disabled => must return 0L for both tomorrow=false and tomorrow=true
        assertEquals(0L, LearningEngine.findNextAvailableSlotMillis(allZero, nowCal.timeInMillis, tomorrow = false, timeZone = utc, dayIndexOf = dayOfWeekIndex))
        assertEquals(0L, LearningEngine.findNextAvailableSlotMillis(allZero, nowCal.timeInMillis, tomorrow = true, timeZone = utc, dayIndexOf = dayOfWeekIndex))

        // Monday (2026-06-15) has slot 22 (11:00) enabled => returns 11:00 UTC today when tomorrow=false
        val mondayEleven = "0".repeat(22) + "1" + "0".repeat(25)
        val tuesdayNine = "0".repeat(18) + "1" + "0".repeat(29)
        val slots = listOf(mondayEleven, tuesdayNine, "0".repeat(48), "0".repeat(48), "0".repeat(48), "0".repeat(48), "0".repeat(48))

        val expectedToday = (nowCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 11); set(java.util.Calendar.MINUTE, 0)
        }.timeInMillis
        assertEquals(expectedToday, LearningEngine.findNextAvailableSlotMillis(slots, nowCal.timeInMillis, tomorrow = false, timeZone = utc, dayIndexOf = dayOfWeekIndex))

        val expectedTomorrow = (nowCal.clone() as java.util.Calendar).apply {
            add(java.util.Calendar.DAY_OF_YEAR, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 0)
        }.timeInMillis
        assertEquals(expectedTomorrow, LearningEngine.findNextAvailableSlotMillis(slots, nowCal.timeInMillis, tomorrow = true, timeZone = utc, dayIndexOf = dayOfWeekIndex))
    }

    @Test
    fun planUsageDeductionRemovesFiveSecondCapAndSpillsRemainderToCredit() {
        // 大步长 12_000ms 与 25_000ms 不再被 5 秒硬截断
        val creditOnly12s = LearningEngine.planUsageDeduction(
            requestedMs = 12_000L,
            availableMs = 600_000L,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            creditMs = 600_000L
        )
        assertEquals(0L, creditOnly12s.freeQuotaConsumed)
        assertEquals(0L, creditOnly12s.bootQuotaConsumed)
        assertEquals(12_000L, creditOnly12s.creditConsumed)
        assertEquals(12_000L, creditOnly12s.totalConsumed)

        val creditOnly25s = LearningEngine.planUsageDeduction(
            requestedMs = 25_000L,
            availableMs = 600_000L,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            creditMs = 600_000L
        )
        assertEquals(25_000L, creditOnly25s.creditConsumed)
        assertEquals(25_000L, creditOnly25s.totalConsumed)

        // freeQuota 耗尽后，余数无缝继续扣减 bootQuota 与 credit_ms（不丢尾数）
        val spillover = LearningEngine.planUsageDeduction(
            requestedMs = 25_000L,
            availableMs = 600_000L,
            freeQuotaMs = 4_000L,
            bootQuotaMs = 3_000L,
            creditMs = 50_000L
        )
        assertEquals(4_000L, spillover.freeQuotaConsumed)
        assertEquals(3_000L, spillover.bootQuotaConsumed)
        assertEquals(18_000L, spillover.creditConsumed)
        assertEquals(25_000L, spillover.totalConsumed)

        // 受 availableMs 与 MAX_SINGLE_CONSUME_MS 双重安全封顶
        val cappedByMax = LearningEngine.planUsageDeduction(
            requestedMs = LearningEngine.MAX_SINGLE_CONSUME_MS + 60_000L,
            availableMs = LearningEngine.MAX_SINGLE_CONSUME_MS * 2,
            freeQuotaMs = 0L,
            bootQuotaMs = 0L,
            creditMs = LearningEngine.MAX_SINGLE_CONSUME_MS * 2
        )
        assertEquals(LearningEngine.MAX_SINGLE_CONSUME_MS, cappedByMax.totalConsumed)

        val cappedByAvailable = LearningEngine.planUsageDeduction(
            requestedMs = 25_000L,
            availableMs = 10_000L,
            freeQuotaMs = 6_000L,
            bootQuotaMs = 0L,
            creditMs = 50_000L
        )
        assertEquals(6_000L, cappedByAvailable.freeQuotaConsumed)
        assertEquals(4_000L, cappedByAvailable.creditConsumed)
        assertEquals(10_000L, cappedByAvailable.totalConsumed)
    }

    @Test
    fun dailyGoalDoneUnlocksWatchWhileRespectingLockScheduleQuotaAndRest() {
        assertFalse(LearningEngine.isDailyGoalDone(targetQuestions = 0, todayCorrect = 50))
        assertFalse(LearningEngine.isDailyGoalDone(targetQuestions = 10, todayCorrect = 9))
        assertTrue(LearningEngine.isDailyGoalDone(targetQuestions = 10, todayCorrect = 10))
        assertTrue(LearningEngine.isDailyGoalDone(targetQuestions = 10, todayCorrect = 15))

        fun reason(
            locked: Boolean = false,
            restMs: Long = 0L,
            usedMs: Long = 0L,
            dailyLimitMs: Long = 2_400_000L,
            inWindow: Boolean = true,
            dailyGoalDone: Boolean = true
        ) = LearningEngine.resolveStatusReason(
            supervision = true, locked = locked, free = false, restMs = restMs, holdMs = 0L,
            usedMs = usedMs, dailyLimitMs = dailyLimitMs, scheduleMode = "allow", inWindow = inWindow,
            dailyGoalDone = dailyGoalDone, freeQuotaMs = 0L, roundsLimitEnabled = true,
            rounds = 3, roundsPerDay = 3, remainingMs = 0L
        )

        // 达标后在允许时段且未超每日上限时免弹题放行，且允许退出学习页
        assertEquals("", reason(dailyGoalDone = true))
        assertTrue(LearningEngine.computeCanExit(true, "", 0L, 0L, free = false, dailyGoalDone = true))

        // 家长手动锁定、休息中、已达每日观看上限、不在允许时段内仍必须拦截
        assertEquals("locked", reason(locked = true))
        assertEquals("rest", reason(restMs = 30_000L))
        assertEquals("quota", reason(usedMs = 2_400_000L, dailyLimitMs = 2_400_000L))
        assertEquals("schedule", reason(inWindow = false))
        for (blocked in listOf("locked", "rest", "quota", "schedule")) {
            assertFalse(LearningEngine.computeCanExit(true, blocked, 0L, 0L, free = false, dailyGoalDone = true))
        }

        // 未达标且无剩余额度/次数已满时照常拦截
        assertEquals("rounds", reason(dailyGoalDone = false))

        // 达标自由观看期间仍按 availableMs 累计已用时长（保障每日上限与定时休息生效），且不误扣奖励额度
        val goalDeduct = LearningEngine.planUsageDeduction(
            requestedMs = 60_000L, availableMs = 45_000L,
            freeQuotaMs = 0L, bootQuotaMs = 0L, creditMs = 300_000L, dailyGoalDone = true
        )
        assertEquals(0L, goalDeduct.creditConsumed)
        assertEquals(45_000L, goalDeduct.goalFreeConsumed)
        assertEquals(45_000L, goalDeduct.totalConsumed)
    }

    @Test
    fun configValidationEnforcesBoundsAndRejectsFractionsForGoalAndAutoNext() {
        val goalRange = CONFIG_INT_RANGES.getValue("dailyFreeAfterQuestions")
        assertEquals(0, validateConfigIntField(JSONObject().put("dailyFreeAfterQuestions", 0), "dailyFreeAfterQuestions", goalRange))
        assertEquals(500, validateConfigIntField(JSONObject().put("dailyFreeAfterQuestions", 500), "dailyFreeAfterQuestions", goalRange))
        assertEquals(30, validateConfigIntField(JSONObject().put("autoNextSeconds", 30), "autoNextSeconds", 0..30))

        for ((key, badVal, range) in listOf(
            Triple("dailyFreeAfterQuestions", -1, goalRange),
            Triple("dailyFreeAfterQuestions", 501, goalRange),
            Triple("dailyFreeAfterQuestions", 12.5, goalRange),
            Triple("autoNextSeconds", -1, 0..30),
            Triple("autoNextSeconds", 31, 0..30),
            Triple("autoNextSeconds", 2.5, 0..30)
        )) {
            var threw = false
            try {
                validateConfigIntField(JSONObject().put(key, badVal), key, range)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected failure for $key=$badVal", threw)
        }
    }

    @Test
    fun startDecisionAlignsDailyGoalDoneWithWatchingAndVoluntary() {
        // 非显式学习且每日已达标（无剩余时长/免费时长）：直接返回 WATCHING 放行，不再强开新轮次或强拉公益视频
        val watchDecision = LearningEngine.planStartDecision(
            supervision = true, playMode = "round", explicitStudy = false,
            free = false, reason = "", remainingSeconds = 0L, freeQuotaSeconds = 0L,
            dailyGoalDone = true, hasGradedReviewFeedback = false
        )
        assertEquals(LearningEngine.Companion.StartAction.WATCHING, watchDecision.action)
        assertTrue(watchDecision.voluntary)

        // 未达标且无观看时长：正常进入答题（non-voluntary）
        val mandatoryDecision = LearningEngine.planStartDecision(
            supervision = true, playMode = "round", explicitStudy = false,
            free = false, reason = "timeup", remainingSeconds = 0L, freeQuotaSeconds = 0L,
            dailyGoalDone = false, hasGradedReviewFeedback = false
        )
        assertEquals(LearningEngine.Companion.StartAction.PROCEED, mandatoryDecision.action)
        assertFalse(mandatoryDecision.voluntary)

        // 显式主动刷题且每日已达标：允许进入但 voluntary=true（可自由切专项、答错不罚加练、完成不发额外奖励）
        val voluntaryDecision = LearningEngine.planStartDecision(
            supervision = true, playMode = "round", explicitStudy = true,
            free = false, reason = "", remainingSeconds = 0L, freeQuotaSeconds = 0L,
            dailyGoalDone = true, hasGradedReviewFeedback = false
        )
        assertEquals(LearningEngine.Companion.StartAction.PROCEED, voluntaryDecision.action)
        assertTrue(voluntaryDecision.voluntary)

        // 即使每日达标，locked / rest / quota / schedule 拦截仍必须优先于 WATCHING
        for (blockedReason in listOf("locked", "rest", "quota", "schedule")) {
            val blocked = LearningEngine.planStartDecision(
                supervision = true, playMode = "round", explicitStudy = false,
                free = false, reason = blockedReason, remainingSeconds = 0L, freeQuotaSeconds = 0L,
                dailyGoalDone = true, hasGradedReviewFeedback = false
            )
            assertEquals("Expected BLOCKED for $blockedReason", LearningEngine.Companion.StartAction.BLOCKED, blocked.action)
        }
    }

    @Test
    fun gateAutoDismissCoversDailyGoalDoneWhileProtectingRestrictedReasons() {
        // 家长调低阈值令孩子达标后，普通锁屏原因的全屏 GateActivity 必须自动收起
        assertTrue(
            GatePresentation.shouldAutoDismissGateActivity(
                awake = true, gateExpected = false, underlyingWhitelisted = false, free = false,
                canExit = true, freeQuotaSeconds = 0L, dailyGoalDone = true, launchReason = "timeup"
            )
        )
        // 未达标且无免费额度时不得收起
        assertFalse(
            GatePresentation.shouldAutoDismissGateActivity(
                awake = true, gateExpected = false, underlyingWhitelisted = false, free = false,
                canExit = true, freeQuotaSeconds = 0L, dailyGoalDone = false, launchReason = "timeup"
            )
        )
        // canExit=false（如仍被配额/时段拦截）时不得收起
        assertFalse(
            GatePresentation.shouldAutoDismissGateActivity(
                awake = true, gateExpected = false, underlyingWhitelisted = false, free = false,
                canExit = false, freeQuotaSeconds = 0L, dailyGoalDone = true, launchReason = "timeup"
            )
        )
        // 设置锁 / 受限应用锁绝不得因每日达标被收起
        assertFalse(
            GatePresentation.shouldAutoDismissGateActivity(
                awake = true, gateExpected = false, underlyingWhitelisted = false, free = false,
                canExit = true, freeQuotaSeconds = 0L, dailyGoalDone = true, launchReason = "settings"
            )
        )
        assertFalse(
            GatePresentation.shouldAutoDismissGateActivity(
                awake = true, gateExpected = false, underlyingWhitelisted = false, free = false,
                canExit = true, freeQuotaSeconds = 0L, dailyGoalDone = true, launchReason = "app_restricted"
            )
        )
    }

    @Test
    fun applyGradedHeldFeedbackWritesReviewIdForWrongReviewCountdownWithoutWrongAnswerNext() {
        // wrongAnswerNext=false 但 wrongReviewSeconds>0（存在 feedback_deadline）：必须写入 reviewId 以便 continueFeedback 清理 review_feedback
        val heldCountdown = JSONObject().put("correct", false).put("wrongAnswerNext", false).put("tip", "解析")
        assertTrue(applyGradedHeldFeedback(heldCountdown, "rev-1", 40.0, "步骤不完整", hasFeedbackDeadline = true))
        assertEquals("rev-1", heldCountdown.getString("reviewId"))
        assertTrue(heldCountdown.getString("tip").contains("40.0"))
        assertTrue(heldCountdown.getString("tip").contains("步骤不完整"))

        // wrongAnswerNext=true（即使 0 秒倒计时）：同样写入 reviewId
        val autoNext = JSONObject().put("correct", false).put("wrongAnswerNext", true).put("tip", "")
        assertTrue(applyGradedHeldFeedback(autoNext, "rev-2", 50.0, "再想想", hasFeedbackDeadline = false))
        assertEquals("rev-2", autoNext.getString("reviewId"))

        // 无倒计时且未开 wrongAnswerNext（或答对）：不写入 heldFeedback
        val plainWrong = JSONObject().put("correct", false).put("wrongAnswerNext", false)
        assertFalse(applyGradedHeldFeedback(plainWrong, "rev-3", 45.0, "略", hasFeedbackDeadline = false))
        assertFalse(plainWrong.has("reviewId"))

        val passed = JSONObject().put("correct", true).put("wrongAnswerNext", false)
        assertFalse(applyGradedHeldFeedback(passed, "rev-4", 95.0, "很好", hasFeedbackDeadline = false))
        assertFalse(passed.has("reviewId"))
    }
}
