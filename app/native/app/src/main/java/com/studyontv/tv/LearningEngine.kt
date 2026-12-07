package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.min

class LearningEngine(
    internal val store: LocalStore,
    internal val usageDayStart: (Long) -> Long = { store.startOfTodayAt(it) },
    internal val isTvDevice: () -> Boolean = { DeviceBridge.isTv(store.appContext) },
    internal val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    internal val uptimeMillis: () -> Long = SystemClock::uptimeMillis
) {
    companion object {
        internal val SECRET_QUESTION_FIELDS = listOf("k", "answers", "correctIndices", "tip", "modelAnswer", "rubric")
        /** 单次扣时安全封顶（60 分钟），避免 OEM 后台节流吞掉真实活跃时长 */
        internal const val MAX_SINGLE_CONSUME_MS = 60 * 60 * 1000L

        internal data class UsageDeduction(
            val freeQuotaConsumed: Long,
            val bootQuotaConsumed: Long,
            val creditConsumed: Long
        ) {
            val totalConsumed: Long get() = freeQuotaConsumed + bootQuotaConsumed + creditConsumed
        }

        internal fun planUsageDeduction(
            requestedMs: Long,
            availableMs: Long,
            freeQuotaMs: Long,
            bootQuotaMs: Long,
            creditMs: Long,
            maxSingleMs: Long = MAX_SINGLE_CONSUME_MS
        ): UsageDeduction = planUsageDeductionImpl(requestedMs, availableMs, freeQuotaMs, bootQuotaMs, creditMs, maxSingleMs)

        internal data class FlashcardRatePlan(
            val quality: Int,
            val correct: Boolean,
            val alreadyRated: Boolean,
            val finished: Boolean,
            val updatedRatedIds: List<String>,
            val updatedCorrectIds: List<String>,
            val deckSize: Int
        )

        internal fun planFlashcardRate(round: JSONObject?, roundId: String, qid: String, quality: Int): FlashcardRatePlan =
            planFlashcardRateImpl(round, roundId, qid, quality)

        internal fun isBaseDone(round: JSONObject): Boolean = isBaseDoneImpl(round)

        internal fun isVoluntary(round: JSONObject, supervisionEnabled: Boolean): Boolean =
            isVoluntaryImpl(round, supervisionEnabled)

        internal fun isExtraEnabled(round: JSONObject, supervisionEnabled: Boolean): Boolean =
            isExtraEnabledImpl(round, supervisionEnabled)

        internal fun isExtraStage(round: JSONObject, extraPool: Long, supervisionEnabled: Boolean): Boolean =
            isExtraStageImpl(round, extraPool, supervisionEnabled)

        internal fun selectNextExtraQueueId(
            queueIds: List<String>,
            lastId: String?,
            isValid: (String) -> Boolean
        ): Pair<String?, List<String>> = selectNextExtraQueueIdImpl(queueIds, lastId, isValid)

        /** 清空加练池时对进行中轮次的收敛动作，防止电视端卡在「加练中 0/0」。 */
        internal enum class ClearExtraRoundAction { NONE, SETTLE_PASS, SETTLE_FAIL, CLEAR_EXTRA_FLAG }

        internal fun planClearExtraActiveRound(round: JSONObject?, supervisionEnabled: Boolean): ClearExtraRoundAction =
            planClearExtraActiveRoundImpl(round, supervisionEnabled)

        internal fun hasUsableWatchQuota(remainingMs: Long, freeQuotaMs: Long): Boolean =
            hasUsableWatchQuotaImpl(remainingMs, freeQuotaMs)

        internal fun computeCanExit(
            supervision: Boolean,
            reason: String,
            remainingMs: Long,
            freeQuotaMs: Long,
            free: Boolean
        ): Boolean = computeCanExitImpl(supervision, reason, remainingMs, freeQuotaMs, free)

        internal fun findNextAvailableSlotMillis(
            slots: List<String>,
            nowMs: Long,
            tomorrow: Boolean,
            timeZone: TimeZone,
            dayIndexOf: (Calendar) -> Int
        ): Long = findNextAvailableSlotMillisImpl(slots, nowMs, tomorrow, timeZone, dayIndexOf)

        internal fun formatAnswerDisplay(question: JSONObject): String = formatAnswerDisplayImpl(question)

        internal fun collapseCjkSpaces(text: String): String = collapseCjkSpacesImpl(text)

        internal fun normalizeTextExact(value: String): String = normalizeTextExactImpl(value)

        internal fun normalizeTextIgnoringPunctuation(value: String): String =
            normalizeTextIgnoringPunctuationImpl(value)

        internal fun matchesTextAnswer(actual: String, expected: String): Boolean =
            matchesTextAnswerImpl(actual, expected)
    }

    @Volatile var exitSnapshot = LearningExitSnapshot(false, 0)
        private set

    internal fun updateExitSnapshot(snapshot: LearningExitSnapshot) {
        exitSnapshot = snapshot
    }

    internal fun number(key: String) = store.get(key, "0").toLongOrNull() ?: 0L
    internal fun put(key: String, value: Long) = store.set(key, value.toString())
    internal val time = TimePolicy(store, elapsedRealtime = elapsedRealtime, wallTime = { store.clockReading().millis }) { store.bootCount() }
    internal val videos = VideoLessons(store)
    internal var lastLoggedRollbackDay: Long? = null
    internal var pendingUsageMs = 0L

    /** 测试可以固定时钟（例如验证跨午夜窗口）；生产环境统一由 DeviceClock 取时。 */
    internal var now: () -> Calendar = { DeviceClock.calendar(store) }

    /** 导航快照刷新失败不应把已提交的业务操作变成错误。 */
    internal fun publishNavigation() {
        try {
            if (!store.writableDatabase.inTransaction()) status()
        } catch (e: Exception) {
            exitSnapshot = LearningExitSnapshot(false, SystemClock.elapsedRealtime())
            android.util.Log.w("StudyOnTV", "Navigation snapshot unavailable", e)
        }
    }

    @Synchronized
    fun switchChild(id: String) {
        flushUsage()
        store.switchChild(id)
        status()
    }

    @Synchronized
    fun deleteChild(id: String): Boolean {
        flushUsage()
        val deleted = store.deleteChild(id)
        status()
        return deleted
    }

    @Synchronized
    fun awake(awake: Boolean) {
        day()
        recordAwakeTransition(awake)
        time.awake(store.config(), awake)
        publishNavigation()
    }

    /** 电视收到息屏 / 关机 / 快速开机等事件时递增全局待机代次，使所有孩子的「到本次关机」解锁失效 */
    @Synchronized
    fun recordStandby() {
        recordStandbyTransition()
        publishNavigation()
    }

    @Synchronized fun saveConfig(input: JSONObject): JSONObject = saveConfigImpl(input)

    @Synchronized fun override(): JSONObject? = overrideImpl()

    @Synchronized
    fun remote(action: String, minutes: Int, source: String, untilShutdown: Boolean = false): JSONObject =
        remoteImpl(action, minutes, source, untilShutdown)

    @Synchronized fun addWrongToExtraPool(ids: List<String>): JSONObject = addWrongToExtraPoolImpl(ids)

    @Synchronized fun clearExtraPool(): JSONObject = clearExtraPoolImpl()

    /** 扣时并直接返回最新状态：消除 GateService 单 tick 内 publishNavigation() + status() 的重复查库 */
    @Synchronized fun consumeAndStatus(milliseconds: Long): JSONObject = consumeAndStatusImpl(milliseconds)

    @Synchronized
    fun status(): JSONObject {
        day()
        val inTransaction = store.writableDatabase.inTransaction()
        val c = store.config()
        val supervision = c.optBoolean("supervisionEnabled", true)
        val remaining = usableCredit(c)
        val used = number("used_ms")
        val settledUsageDay = if (inTransaction) store.get("usage_day").toLongOrNull() else null
        val rounds = if (settledUsageDay == null) store.roundsDoneToday() else store.roundsDoneToday(settledUsageDay)
        val o = if (supervision) override() else null
        val point = if (supervision) activeWindow(c) else null
        val limit = if (point?.mode == "counted") JSONObject(c.toString()).put("dailyMinutes", point.dailyMinutes) else c
        val free = freeNow(c, point)
        val freeQuota = usableFree(c)
        val rest = if (supervision) time.restLeft(c) else 0L
        val hold = time.left("feedback_deadline")
        val reason = when {
            !supervision -> if (hold > 0) "feedback" else ""
            o?.optString("mode") == "lock" -> "locked"
            free -> ""
            rest > 0 -> "rest"
            hold > 0 -> "feedback"
            used >= time.dailyLimit(limit) -> "quota"
            c.optString("scheduleMode", "allow") != "control" && !inWindow(c) -> "schedule"
            freeQuota > 0 -> ""
            c.optBoolean("roundsLimitEnabled", true) && rounds >= c.getInt("roundsPerDay") && remaining <= 0 -> "rounds"
            c.optBoolean("roundsLimitEnabled", true) && rounds >= c.getInt("roundsPerDay") -> ""
            remaining > 0 -> ""
            else -> "timeup"
        }
        val nextAt = if (reason == "locked") o?.optLong("until") ?: 0L
            else if (reason in listOf("quota", "rounds", "schedule")) nextAvailable(c, reason != "schedule") else 0L
        // 每日免费、开机免费和奖励额度都可以放行返回键和 Home 键。
        val canExit = computeCanExit(supervision, reason, remaining, freeQuota, free)
        val result = JSONObject().put("remainingSeconds", remaining / 1000).put("usedMinutes", used / 60000.0)
            .put("supervisionEnabled", supervision)
            .put("quizGeneration", number("quiz_generation"))
            .put("extraPool", number("extra_pool")).put("wrongProgress", number("wrong_progress"))
            .put("nextAvailableAt", nextAt).put("nextAtText", if (nextAt > 0) DeviceClock.format(nextAt, store) else "").put("free", free)
            .put("restSeconds", (rest + 999) / 1000).put("feedbackSeconds", (hold + 999) / 1000)
            .put("todayLimitMinutes", if (supervision && c.optBoolean("dailyLimitEnabled", true)) time.dailyLimit(limit) / 60000.0 else JSONObject.NULL)
            .put("bootFreeSeconds", min(number("boot_quota_ms"), freeQuota) / 1000)
            .put("freeQuotaSeconds", freeQuota / 1000)
            .put("roundsDoneToday", rounds).put("reason", reason).put("override", o ?: JSONObject.NULL).put("awaitingReview", active()?.has("pendingReview") == true)
            .put("points", PointsSync.brief(store)).put("version", BuildConfig.VERSION_NAME).put("monitor", GateService.monitorMode).put("diag", GateService.diag)
            // 学生端用 activePoint 显示「网课时间 · 数学」/「大人豁免 · 看电影」
            .put("activePoint", point?.let { JSONObject().put("name", it.name).put("mode", it.mode).put("until", it.until) } ?: JSONObject.NULL)
            .put("canExit", canExit)
            .put("scheduleText", scheduleText(c))
        // A result computed inside a transaction must not expose an uncommitted reward/unlock.
        if (!inTransaction)
            exitSnapshot = LearningExitSnapshot(canExit, android.os.SystemClock.elapsedRealtime())
        return result
    }

    @Synchronized
    fun consume(milliseconds: Long) {
        try { consumeUsage(milliseconds) } finally { publishNavigation() }
    }

    private fun consumeUsage(milliseconds: Long) {
        day()
        val config = store.config()
        if (!config.optBoolean("supervisionEnabled", true)) { flushUsage(); return }
        if (time.restLeft(config) > 0 || time.left("feedback_deadline") > 0) { flushUsage(); return }
        if (freeNow(config)) { flushUsage(); return }
        if (config.optString("scheduleMode", "allow") != "control" && !inWindow(config)) { flushUsage(); return }
        val available = capacity(config)
        val freeKey = if (number("free_quota_ms") > 0) "free_quota_ms" else "boot_quota_ms"
        val freeQuotaNow = number(freeKey)
        if (freeQuotaNow > 0) {
            val freeConsumed = min(milliseconds.coerceIn(0, 5000), min(freeQuotaNow, available))
            if (freeConsumed > 0) {
                val db = store.writableDatabase
                db.beginTransaction()
                try {
                    put(freeKey, freeQuotaNow - freeConsumed)
                    if (freeKey == "free_quota_ms") put("free_used_ms", number("free_used_ms") + freeConsumed)
                    time.consumed(config, freeConsumed)
                    put("used_ms", number("used_ms") + freeConsumed)
                    pendingUsageMs += freeConsumed
                    if (pendingUsageMs >= 30000 || freeQuotaNow == freeConsumed) flushUsage()
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                return
            }
            flushUsage(); return
        }
        val amount = min(milliseconds.coerceIn(0, 5000), min(number("credit_ms"), available))
        if (amount <= 0) { flushUsage(); return }
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            put("credit_ms", number("credit_ms") - amount)
            put("used_ms", number("used_ms") + amount)
            pendingUsageMs += amount
            time.consumed(config, amount)
            if (pendingUsageMs >= 30000 || number("credit_ms") <= 0) flushUsage()
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun consumeRecovered(milliseconds: Long) {
        var left = milliseconds.coerceAtLeast(0)
        while (left > 0) {
            consume(minOf(left, 5000L))
            left -= 5000L
        }
    }

    @Synchronized
    fun deleteQuestions(ids: List<String>, expectedChild: String? = null): Int {
        requireActiveChild(expectedChild)
        return deleteQuestionsImpl(ids)
    }

    @Synchronized
    fun setQuestionsEnabled(ids: List<String>, enabled: Boolean, expectedChild: String? = null): Int {
        requireActiveChild(expectedChild)
        return setQuestionsEnabledImpl(ids, enabled)
    }

    private fun requireActiveChild(expectedChild: String?) {
        require(expectedChild == null || expectedChild == store.activeChild()) { "正在使用的孩子已切换，请重新筛选题目" }
    }

    @Synchronized
    fun flushUsage() {
        if (pendingUsageMs <= 0) return
        store.logEvent("usage", JSONObject().put("milliseconds", pendingUsageMs))
        pendingUsageMs = 0
    }

    private fun active(): JSONObject? = store.get("active_round").takeIf { it.isNotEmpty() }?.let { JSONObject(it) }

    private fun healPendingReview(round: JSONObject?) {
        val id = round?.optString("pendingReview")?.takeIf { it.isNotEmpty() } ?: return
        val review = store.review(id)
        val state = review?.optString("state") ?: "missing"
        if (state == "pending") return
        round.remove("pendingReview")
        store.set("active_round", round.toString())
        if (state == "graded") store.set("review_feedback", id)
        store.logEvent("review_healed", JSONObject().put("id", id).put("state", state))
        Diag.warn("Quiz", "pendingReview 已失效（$state），自动恢复 id=$id")
    }

    /**
     * 家长删题或暂停题目后修补进行中的一轮：孩子手上的题失效时立刻换成可用题目并升高 quiz_generation。
     */
    private fun repairActiveRound(removed: Set<String>, allCleared: Boolean): Boolean {
        val round = active() ?: return false
        val question = round.optJSONObject("question")
        val pendingId = round.optString("pendingReview")
        val reviewQuestionId = pendingId.takeIf { it.isNotEmpty() }?.let { store.review(it) }?.optJSONObject("question")?.optString("id") ?: ""
        val deck = round.optJSONArray("studyDeck")
        val deckHit = deck != null && (allCleared || (0 until deck.length()).any { deck.optJSONObject(it)?.optString("id") in removed })
        val hit = allCleared || deckHit || (question != null && question.optString("id") in removed) || (reviewQuestionId.isNotEmpty() && reviewQuestionId in removed)
        if (!hit) return false
        if (pendingId.isNotEmpty()) {
            store.review(pendingId)?.let { review ->
                if (review.optString("state") == "pending") {
                    review.put("state", "skipped").put("feedback", "家长删除了这道题")
                    store.saveReview(review)
                }
            }
            round.remove("pendingReview")
        }
        if (deck != null) {
            val filtered = JSONArray()
            if (!allCleared) {
                for (i in 0 until deck.length()) {
                    val card = deck.optJSONObject(i) ?: continue
                    if (card.optString("id") !in removed) filtered.put(card)
                }
            }
            if (filtered.length() == 0) {
                round.remove("studyDeck")
                round.put("studyPhase", "quiz")
            } else {
                round.put("studyDeck", filtered)
                round.put("target", minOf(round.optInt("target", filtered.length()), filtered.length()))
                if (round.optString("studyPhase") == "memorize") {
                    round.put("question", filtered.getJSONObject(0)).put("nonce", UUID.randomUUID().toString())
                    store.set("active_round", round.toString())
                    put("quiz_generation", number("quiz_generation") + 1)
                    return true
                }
            }
        }
        val replaced = try { nextQuestion(round); true } catch (e: Exception) {
            Diag.warn("Quiz", "题目删空或已全部暂停，作废进行中的一轮: ${e.message}")
            false
        }
        if (replaced) {
            store.set("active_round", round.toString())
            store.logEvent("round_replaced", JSONObject().put("reason", "questions_deleted"))
        } else {
            for (key in listOf("active_round", "last_answer", "feedback_result", "feedback_deadline", "review_feedback")) store.set(key, "")
            store.logEvent("round_cleared", JSONObject().put("reason", "questions_deleted"))
        }
        put("quiz_generation", number("quiz_generation") + 1)
        return true
    }

    @Synchronized
    fun deleteQuestions(ids: List<String>): Int {
        val db = store.writableDatabase
        var committed = false
        val deleted: Int
        db.beginTransaction()
        try {
            deleted = store.deleteQuestions(ids)
            repairActiveRound(ids.toSet(), false)
            db.setTransactionSuccessful()
            committed = true
        } finally { db.endTransaction(); publishNavigation() }
        if (committed) store.pruneMedia()
        return deleted
    }

    /** 暂停题目时同样立即检查孩子手上的当前题，避免孩子继续答已经被家长暂停的题。 */
    @Synchronized
    fun setQuestionsEnabled(ids: List<String>, enabled: Boolean): Int {
        val db = store.writableDatabase
        val updated: Int
        db.beginTransaction()
        try {
            updated = store.setEnabled(ids, enabled)
            if (!enabled) repairActiveRound(ids.toSet(), false)
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); publishNavigation() }
        return updated
    }

    /** 后台自动题库同步等外部路径删除题目后，原子修复可能受影响的进行中轮次并递增代次。 */
    @Synchronized
    fun onExternalQuestionsRemoved(ids: Set<String>): Boolean {
        if (ids.isEmpty()) return false
        val db = store.writableDatabase
        val repaired: Boolean
        db.beginTransaction()
        try {
            repaired = repairActiveRound(ids, false)
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); publishNavigation() }
        return repaired
    }

    private fun scopeValues(config: JSONObject, key: String): List<String> {
        val array = config.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }
    }

    private fun effectiveSubjects(config: JSONObject, round: JSONObject): List<String> {
        val specific = round.optString("subjectFilter").trim()
        return if (specific.isNotEmpty()) listOf(specific) else scopeValues(config, "quizSubjects")
    }

    private fun effectiveBanks(config: JSONObject, round: JSONObject): List<String> {
        val specific = round.optString("bankFilter").trim()
        return if (specific.isNotEmpty()) listOf(specific) else scopeValues(config, "quizBanks")
    }

    private fun nextQuestion(round: JSONObject) {
        val config = store.config()
        val subjects = effectiveSubjects(config, round)
        // (二改) 抽题偏好：最低星级 + 本轮最近 30 题不重复；挑不出来时依次放宽星级、已出过的题
        val minStar = Tune.minStar(store)
        val recent = round.optJSONArray("recent") ?: JSONArray().also { round.put("recent", it) }
        val skip = HashSet<String>()
        for (i in 0 until recent.length()) skip.add(recent.optString(i))
        val hasExplicitSubject = round.optString("subjectFilter").trim().isNotEmpty()
        val levels = scopeValues(config, "quizLevels")
        val selectedLevel = round.optString("level")
        val banks = effectiveBanks(config, round)
        val gradeSubjects = LocalStore.parseGradeSubjects(config.optJSONObject("gradeSubjects"))
        val focus = round.optString("focus")
        val spaced = config.optBoolean("spacedRepetitionEnabled") || focus == "due"
        val spacedWrongOnly = config.optString("spacedScope") == "wrong_only"
        val wrongFirst = config.optBoolean("wrongFirst") || focus == "wrong"
        val coverageFirst = config.optBoolean("coverageFirst")
        val newFirst = config.optBoolean("newFirst")

        val supervisionEnabled = config.optBoolean("supervisionEnabled", true)
        val extraStage = isExtraStage(round, number("extra_pool"), supervisionEnabled)

        // 「先背再测」进入小测阶段后，按刚背过的卡组逐题考查；只有触发错题加练后才回到题库随机补题
        val deck = round.optJSONArray("studyDeck")
        if (!extraStage && round.optString("studyPhase") == "quiz" && deck != null && deck.length() > 0) {
            var idx = round.optInt("deckIndex", -1) + 1
            while (idx < deck.length()) {
                val candidate = deck.optJSONObject(idx)
                val cid = candidate?.optString("id").orEmpty()
                if (cid.isNotEmpty() && store.questionExists(cid)) {
                    val presented = if (config.optBoolean("shuffleOptions")) QuestionOptions.shuffled(candidate!!) else JSONObject(candidate!!.toString())
                    store.presented(presented.getString("id"))
                    round.put("deckIndex", idx).put("question", presented).put("nonce", UUID.randomUUID().toString()).put("extra", false)
                    return
                }
                idx++
            }
        }

        val last = round.optJSONObject("question")?.optString("id")?.takeIf { it.isNotEmpty() }

        // ST-601：加练阶段优先从家长精准加入的 extra_queue 取有效题目，自动清理已删或已暂停的失效项
        var queuedQuestion: JSONObject? = null
        if (extraStage) {
            val queueIds = store.extraQueue()
            if (queueIds.isNotEmpty()) {
                val fetched = HashMap<String, JSONObject>()
                val (pickedId, staleIds) = selectNextExtraQueueId(queueIds, last) { qid ->
                    val found = store.questionById(qid, enabledOnly = true)
                    if (found != null) fetched[qid] = found
                    found != null
                }
                for (stale in staleIds) store.popExtraQueue(stale)
                if (pickedId != null) queuedQuestion = fetched[pickedId]
            }
        }

        fun query(exclude: String?, onlyWrong: Boolean = false, missedOnly: Boolean = false): JSONObject? {
            fun pick(star: Int, ids: Collection<String>) = store.pickQuestion(
                subjects = subjects, levels = levels, selectedLevel = selectedLevel, banks = banks,
                spaced = spaced, wrongFirst = wrongFirst, coverageFirst = coverageFirst, newFirst = newFirst,
                excludeId = exclude, onlyWrong = onlyWrong, missedOnly = missedOnly,
                minStar = star, excludeIds = ids,
                gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject
            )
            return pick(minStar, skip) ?: (if (minStar > 1) pick(1, skip) else null) ?: pick(1, emptyList())
        }

        val question = queuedQuestion ?: when {
            focus == "wrong" -> query(last, onlyWrong = true) ?: query(null, onlyWrong = true)
                ?: query(last) ?: query(null)
            wrongFirst && extraStage -> query(last, onlyWrong = true)
                ?: (if (spaced && spacedWrongOnly) query(last, missedOnly = true) else null)
                ?: query(last) ?: query(null)
            spaced && spacedWrongOnly -> query(last, missedOnly = true) ?: query(null, missedOnly = true)
                ?: query(last) ?: query(null)
            else -> query(last) ?: query(null)
        } ?: throw IllegalArgumentException(
            if (subjects.isNotEmpty() || levels.isNotEmpty() || banks.isNotEmpty() || gradeSubjects.isNotEmpty())
                "当前答题范围没有题目，请检查题库的科目 / 年级或调整答题范围"
            else "题库为空，请由家长添加题目"
        )

        recent.put(question.optString("id"))
        if (recent.length() > 30) {
            val kept = JSONArray()
            for (i in recent.length() - 30 until recent.length()) kept.put(recent.optString(i))
            round.put("recent", kept)
        }
        val presented = if (config.optBoolean("shuffleOptions")) QuestionOptions.shuffled(question) else question
        store.presented(presented.getString("id"))
        round.put("question", presented).put("nonce", UUID.randomUUID().toString())
        round.put("extra", extraStage)
    }

    private fun buildStudyCards(deck: JSONArray, ratedIds: Set<String>): JSONArray {
        val cards = JSONArray()
        for (i in 0 until deck.length()) {
            val item = deck.optJSONObject(i) ?: continue
            val qid = item.optString("id")
            val card = JSONObject()
                .put("id", qid)
                .put("q", item.optString("q"))
                .put("type", item.optString("type", "single"))
                .put("a", item.optJSONArray("a") ?: JSONArray())
                .put("tip", item.optString("tip"))
                .put("language", item.optString("language", ""))
                .put("image", item.optString("image"))
                .put("audio", item.optString("audio"))
                .put("subject", item.optString("subject"))
                .put("level", item.optString("level"))
                .put("answerDisplay", formatAnswerDisplay(item))
                .put("intervals", store.previewIntervals(qid))
                .put("rated", qid in ratedIds)
            item.optJSONArray("optionImages")?.let { card.put("optionImages", it) }
            item.optJSONArray("images")?.let { card.put("images", it) }
            cards.put(card)
        }
        return cards
    }

    private fun publicRound(round: JSONObject): JSONObject {
        val copy = JSONObject(round.toString())
        copy.optJSONObject("question")?.let { question ->
            SECRET_QUESTION_FIELDS.forEach { question.remove(it) }
        }
        if (copy.optString("studyPhase") == "memorize") {
            val deck = round.optJSONArray("studyDeck") ?: JSONArray()
            val ratedArr = round.optJSONArray("ratedIds") ?: JSONArray()
            val ratedSet = (0 until ratedArr.length()).map { ratedArr.optString(it) }.toSet()
            copy.put("studyCards", buildStudyCards(deck, ratedSet))
        }
        copy.remove("studyDeck")
        copy.remove("rules"); copy.remove("recent")
        return copy.put("extraPool", number("extra_pool")).put("status", status()).put("study", store.studySummary())
    }

    @Synchronized
    fun start(level: String? = null, fromGate: Boolean = false): JSONObject =
        start(JSONObject().apply {
            if (level != null) put("level", level)
            if (fromGate) put("fromGate", true)
        })

    @Synchronized fun start(options: JSONObject): JSONObject = startImpl(options)

    @Synchronized fun memorized(roundId: String = ""): JSONObject = memorizedImpl(roundId)

    @Synchronized fun rateFlashcard(roundId: String, qid: String, quality: Int): JSONObject =
        rateFlashcardImpl(roundId, qid, quality)

    @Synchronized
    fun clearQuestions(bank: String? = null): Int {
        val db = store.writableDatabase
        var committed = false
        val deleted: Int
        db.beginTransaction()
        try {
            val removed = if (bank == null) emptySet() else store.idsInBank(bank).toSet()
            deleted = if (bank == null) store.clearQuestions() else store.deleteQuestions(removed.toList())
            repairActiveRound(removed, bank == null)
            db.setTransactionSuccessful()
            committed = true
        } finally { db.endTransaction(); publishNavigation() }
        if (committed) store.pruneMedia()
        return deleted
    }

    @Synchronized fun videoProgress(id: String, playing: Boolean): JSONObject {
        val state = status()
        require(state.optString("reason") !in listOf("locked", "rest", "schedule", "quota", "rounds", "feedback")) { "当前暂不可进行视频学习" }
        return videos.progress(id, playing)
    }

    @Synchronized fun completeVideo(id: String): JSONObject {
        videoProgress(id, false)
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            videos.complete(id)
            val config = store.config()
            val supervision = config.optBoolean("supervisionEnabled", true)
            val grant = if (!supervision) 0L else minOf(
                config.optLong("sessionMinutes", 10) * 60000,
                (time.dailyLimit(limitConfig(config)) - number("used_ms") - number("credit_ms") - freeBalance()).coerceAtLeast(0)
            )
            if (grant > 0) put("credit_ms", number("credit_ms") + grant)
            store.logEvent("quiz", JSONObject().put("native", true).put("video", true).put("total", 0).put("correct", 0).put("passed", true))
            if (supervision) store.logEvent("quiz_pass", JSONObject().put("roundId", id).put("minutes", grant / 60000.0).put("video", true))
            val result = JSONObject().put("rewardMinutes", grant / 60000.0).put("status", status())
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction(); publishNavigation() }
    }

    @Synchronized
    fun continueFeedback(): JSONObject {
        require(time.left("feedback_deadline") == 0L) { "请先等待解析倒计时结束" }
        store.set("feedback_result", "")
        store.set("feedback_deadline", "")
        return JSONObject().put("status", status())
    }

    @Synchronized
    fun acknowledgeReview(id: String): JSONObject {
        if (store.get("review_feedback") == id) store.set("review_feedback", "")
        return JSONObject().put("ok", true).put("status", status())
    }

    @Synchronized
    fun skipPending(): JSONObject {
        val round = active() ?: return JSONObject().put("error", "round_missing")
        val id = round.optString("pendingReview")
        if (id.isEmpty()) return JSONObject().put("pending", false).put("status", status())
        store.review(id)?.let {
            it.put("state", "skipped").put("feedback", "孩子选择先跳过，等待家长处理").put("skippedAt", store.clockReading().millis)
            store.saveReview(it)
        }
        round.remove("pendingReview")
        nextQuestion(round)
        store.set("active_round", round.toString())
        store.logEvent("review_skipped", JSONObject().put("id", id))
        Diag.warn("Quiz", "review skipped id=$id")
        return publicRound(round)
    }

    @Synchronized
    fun grade(reviewId: String, score: Double, feedback: String, source: String): JSONObject {
        require(score.isFinite() && score in 0.0..100.0) { "分数需要在 0–100 之间" }
        val review = store.review(reviewId) ?: throw IllegalArgumentException("待批题目不存在")
        require(review.getString("state") != "skipped") { "这道题已被跳过，不再批改" }
        if (review.getString("state") == "graded") return review
        val reviewChild = review.optString("child", LocalStore.DEFAULT_CHILD)
        require(store.childExists(reviewChild)) { "该题目所属的孩子档案已删除" }
        val settings = JSONObject(store.get("grading_settings", "{}"))
        val threshold = settings.optDouble("passScore", 60.0)
        if (reviewChild != store.activeChild()) flushUsage()
        store.withChild(reviewChild) { day() }
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            // 即使电视当前已切换到另一个孩子，批改奖励、错题统计、复习进度与通知也必须结清到原答题孩子名下
            store.withChild(reviewChild) {
                val quality = when { score < threshold -> 1; score >= 90 -> 5; score >= 75 -> 4; else -> 3 }
                val result = answer(review.getJSONObject("input"), score >= threshold, quality)
                require(!result.has("error") && !result.has("blocked")) { "当前任务暂不可结算，请在可用时段重试" }
                review.put("state", "graded").put("score", score).put("feedback", feedback.take(5000))
                    .put("source", source).put("gradedAt", store.clockReading().millis).put("result", result)
                store.saveReview(review)
                store.set("review_feedback", reviewId)
                store.logEvent("review_graded", JSONObject().put("id", reviewId).put("score", score).put("source", source))
            }
            db.setTransactionSuccessful()
            return review
        } finally { db.endTransaction(); publishNavigation() }
    }

    private fun normalize(value: String): String = normalizeTextExact(value)

    @Synchronized
    fun answer(input: JSONObject, verdict: Boolean? = null, quality: Int? = null): JSONObject {
        day()
        val last = store.get("last_answer")
        if (verdict == null && last.isNotEmpty()) {
            val cached = JSONObject(last)
            if (cached.optString("nonce") == input.optString("nonce")) return cached.getJSONObject("result")
        }
        val round = active() ?: return JSONObject().put("error", "round_missing")
        if (verdict == null && round.has("pendingReview")) return JSONObject().put("pending", true).put("reviewId", round.getString("pendingReview")).put("status", status())
        if (verdict == null && round.optJSONObject("question")?.optString("id")?.let { !store.questionExists(it) } == true) {
            Diag.warn("Quiz", "作答的题目已被删除，重新出题")
            store.logEvent("answer_question_deleted", JSONObject().put("roundId", round.optString("id")))
            val replaced = try { nextQuestion(round); true } catch (e: Exception) { Diag.warn("Quiz", "删题后无题可用: ${e.message}"); false }
            if (replaced) store.set("active_round", round.toString())
            else for (key in listOf("active_round", "last_answer", "feedback_result", "feedback_deadline", "review_feedback")) store.set(key, "")
            put("quiz_generation", number("quiz_generation") + 1)
            val recovered = JSONObject().put("recovered", true).put("finished", false).put("correct", false)
                .put("correctIndices", JSONArray()).put("status", status())
            if (!replaced) recovered.put("quizEmpty", true).put("quizEmptyMessage", "题库为空，请由家长添加题目")
            return recovered
        }
        require(input.getString("roundId") == round.getString("id") && input.getString("nonce") == round.getString("nonce")) { "题目已更新，请重新加载" }
        val st = status()
        val supervisionEnabled = store.config().optBoolean("supervisionEnabled", true)
        val voluntary = isVoluntary(round, supervisionEnabled)
        if (verdict == null && !voluntary && round.getString("mode") != "practice" &&
            st.getString("reason") in listOf("schedule", "quota", "rounds", "rest", "feedback", "locked")) {
            return JSONObject().put("blocked", st.getString("reason"))
        }
        val question = round.getJSONObject("question")
        val type = question.optString("type", "single")
        if (verdict == null && (type == "subjective" || input.optString("drawing").isNotEmpty())) {
            val rawDrawing = input.optString("drawing").trim()
            require(input.optString("text").isNotBlank() || rawDrawing.isNotEmpty()) { "请先作答" }
            require(
                rawDrawing.isEmpty() ||
                    MediaStore.isMediaPath(rawDrawing) ||
                    (rawDrawing.startsWith("data:image/png;base64,", ignoreCase = true) && rawDrawing.length <= 2_000_000)
            ) { "手写图片格式不正确或过大" }
            val savedDrawing = when {
                rawDrawing.isEmpty() -> ""
                MediaStore.isMediaPath(rawDrawing) -> rawDrawing
                else -> MediaStore.saveDataUrl(store.mediaDir, rawDrawing, 2_000_000)
            }
            val cleanInput = JSONObject(input.toString()).apply {
                if (savedDrawing.isEmpty()) remove("drawing") else put("drawing", savedDrawing)
            }
            val id = UUID.randomUUID().toString()
            val review = JSONObject().put("id", id).put("state", "pending").put("ts", store.clockReading().millis)
                .put("child", store.activeChild())
                .put("question", question).put("input", cleanInput).put("feedback", "等待批改")
            val db = store.writableDatabase
            db.beginTransaction()
            try {
                store.saveReview(review)
                round.put("pendingReview", id)
                store.set("active_round", round.toString())
                store.logEvent("review_submitted", JSONObject().put("id", id))
                db.setTransactionSuccessful()
            } finally { db.endTransaction(); publishNavigation() }
            return JSONObject().put("pending", true).put("reviewId", id).put("status", status())
        }
        val expected = when (type) {
            "multiple" -> question.getJSONArray("correctIndices")
            "text", "subjective" -> JSONArray()
            else -> JSONArray().put(question.optInt("k"))
        }
        fun indices(array: JSONArray): Set<Int> = (0 until array.length()).map { array.getInt(it) }.toSet()
        val correct = if (verdict != null) verdict else if (type == "text") {
            val rawText = input.optString("text")
            val accepted = question.getJSONArray("answers")
            rawText.isNotBlank() && (0 until accepted.length()).any { matchesTextAnswer(rawText, accepted.getString(it)) }
        } else {
            val selections = input.getJSONArray("selections")
            require(selections.length() > 0 && (0 until selections.length()).all { selections.getInt(it) in 0 until question.getJSONArray("a").length() }) { "请选择有效答案" }
            indices(expected) == indices(selections)
        }
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            round.remove("pendingReview")
            val rules = round.getJSONObject("rules")
            val wasExtra = round.optBoolean("extra")
            val mode = round.getString("mode")
            var pointsEarned = 0
            val extraEnabled = isExtraEnabled(round, supervisionEnabled)
            if (!correct && !voluntary && mode != "count" && extraEnabled) {
                var wrong = number("wrong_progress") + 1
                if (wrong >= rules.getInt("wrongThreshold")) {
                    val extra = rules.getLong("extraQuestions")
                    put("extra_pool", number("extra_pool") + extra)
                    wrong -= rules.getInt("wrongThreshold")
                    store.logEvent("extra_added", JSONObject().put("count", extra))
                }
                put("wrong_progress", wrong)
            }
            if (correct && wasExtra && extraEnabled && number("extra_pool") > 0) put("extra_pool", number("extra_pool") - 1)
            if (correct) store.popExtraQueue(question.getString("id"))
            if (mode == "streak" && !correct && !wasExtra) round.put("earnedMs", 0)
            if (!wasExtra || mode == "practice") {
                round.put("answered", round.getInt("answered") + 1)
                if (correct) {
                    round.put("correct", round.getInt("correct") + 1)
                    pointsEarned += PointsSync.earnForAnswer(store, question.optInt("difficulty", 2))
                }
                round.put("streak", if (correct) round.getInt("streak") + 1 else 0)
                if (correct && rules.optBoolean("difficultyRewardEnabled")) {
                    val minutes = rules.getJSONObject("difficultyRewards").getDouble(question.optInt("difficulty", 2).toString())
                    round.put("earnedMs", round.getLong("earnedMs") + (minutes * 60000).toLong())
                }
            }
            store.recordProgress(question.getString("id"), quality ?: if (correct) 4 else 1)
            store.answered(question.getString("id"), correct)
            store.logEvent("answer", JSONObject().put("qid", question.getString("id")).put("correct", correct)
                .put("difficulty", question.optInt("difficulty", 2)).put("extra", wasExtra).put("mode", mode))
            val baseDone = isBaseDone(round)
            val passed = mode in listOf("streak", "count") || round.getInt("correct") >= ceil(round.getInt("target") * rules.getDouble("passRatio")).toInt()
            val finished = mode != "practice" && baseDone && (!passed || !extraEnabled || number("extra_pool") == 0L)
            val answerText = when (type) {
                "text" -> question.optJSONArray("answers")?.optString(0).orEmpty()
                "subjective" -> question.optString("modelAnswer")
                else -> ""
            }
            val result = JSONObject()
                .put("correct", correct)
                .put("correctIndices", if (type == "text" || type == "subjective") JSONArray() else expected)
                .put("answerText", answerText)
                .put("tip", question.optString("tip"))
                .put("finished", finished)
                .put("passed", finished && passed)
            if (finished) {
                var grant = 0L
                if (passed && !voluntary) {
                    val requested = if (rules.optBoolean("difficultyRewardEnabled")) round.getLong("earnedMs") else rules.getLong("sessionMinutes") * 60000
                    val budget = time.dailyLimit(limitConfig(store.config())) - number("used_ms") - number("credit_ms") - freeBalance()
                    grant = min(requested, budget.coerceAtLeast(0))
                    put("credit_ms", number("credit_ms") + grant)
                    pointsEarned += PointsSync.earnForPass(store)
                    store.logEvent("quiz_pass", JSONObject().put("roundId", round.getString("id")).put("minutes", grant / 60000.0))
                }
                store.logEvent("quiz", JSONObject().put("native", true).put("voluntary", voluntary)
                    .put("total", round.getInt("answered")).put("correct", round.getInt("correct")).put("passed", passed))
                store.set("active_round", "")
                result.put("rewardMinutes", grant / 60000.0)
            } else {
                var aborted = false
                if (mode == "count" && !correct) {
                    round.put("nonce", UUID.randomUUID().toString())
                    store.presented(question.getString("id"))
                } else {
                    try { nextQuestion(round) } catch (e: IllegalArgumentException) {
                        aborted = true
                        Diag.warn("Quiz", "无法生成下一题，作废本轮: ${e.message}")
                        store.logEvent("round_aborted", JSONObject().put("reason", "empty_bank").put("message", e.message ?: ""))
                        store.set("active_round", "")
                        put("quiz_generation", number("quiz_generation") + 1)
                        result.put("quizEmpty", true).put("quizEmptyMessage", e.message ?: "题库为空，请由家长添加题目")
                    }
                }
                if (!aborted) {
                    store.set("active_round", round.toString())
                    result.put("next", publicRound(round))
                }
            }
            if (!correct && rules.optInt("wrongReviewSeconds") > 0) {
                time.deadline("feedback_deadline", rules.optInt("wrongReviewSeconds") * 1000L)
                val sanitizedQuestion = JSONObject(question.toString()).apply {
                    SECRET_QUESTION_FIELDS.forEach { remove(it) }
                }
                store.set("feedback_result", JSONObject().put("result", JSONObject(result.toString()))
                    .put("question", sanitizedQuestion).toString())
            }
            result.put("pointsEarned", pointsEarned)
            if (pointsEarned > 0) PointsSync.kick(store)
            result.put("status", status()).put("study", store.studySummary())
            store.set("last_answer", JSONObject().put("nonce", input.getString("nonce")).put("result", result).toString())
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction(); publishNavigation() }
    }
}
