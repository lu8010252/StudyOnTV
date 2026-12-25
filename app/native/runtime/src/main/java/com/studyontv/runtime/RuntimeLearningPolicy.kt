package com.studyontv.runtime

import com.studyontv.host.ClearExtraAction
import com.studyontv.host.LearningPolicy
import com.studyontv.host.QuestionPickRequest
import com.studyontv.host.QuestionPickResult
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.ceil

/**
 * 出题去重、判分归一化、选项乱序、错题加练状态机与时钟期限计算，随 runtime-v* 热更生效。
 */
internal class RuntimeLearningPolicy : LearningPolicy {

    override fun formatAnswerDisplay(questionJson: String): String {
        val question = JSONObject(questionJson)
        return when (question.optString("type", "single")) {
            "boolean" -> {
                val opts = question.optJSONArray("a")
                val k = question.optInt("k", 0)
                opts?.optString(k).orEmpty().ifEmpty { if (k == 0) "正确" else "错误" }
            }
            "multiple" -> {
                val opts = question.optJSONArray("a")
                val indices = question.optJSONArray("correctIndices") ?: JSONArray()
                (0 until indices.length()).map { i ->
                    val k = indices.optInt(i)
                    val label = ('A' + k).toString()
                    val text = opts?.optString(k).orEmpty().trim()
                    if (text.isEmpty()) label else "$label. $text"
                }.joinToString(" / ")
            }
            "text" -> {
                val answers = question.optJSONArray("answers") ?: JSONArray()
                (0 until answers.length()).map { answers.optString(it).trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
            }
            "subjective" -> question.optString("modelAnswer").trim()
            else -> {
                val opts = question.optJSONArray("a")
                val k = question.optInt("k", 0)
                val label = ('A' + k).toString()
                val text = opts?.optString(k).orEmpty().trim()
                if (text.isEmpty()) label else "$label. $text"
            }
        }
    }

    private fun isCjkChar(c: Char): Boolean =
        c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF'

    override fun collapseCjkSpaces(text: String): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isWhitespace()) {
                var j = i + 1
                while (j < text.length && text[j].isWhitespace()) j++
                val prevIsCjk = sb.isNotEmpty() && isCjkChar(sb[sb.length - 1])
                val nextIsCjk = j < text.length && isCjkChar(text[j])
                if (!(prevIsCjk && nextIsCjk)) sb.append(text, i, j)
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    override fun normalizeTextExact(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")

    override fun normalizeTextIgnoringPunctuation(value: String): String {
        val base = normalizeTextExact(value)
        if (base.isEmpty()) return ""
        val sb = StringBuilder(base.length)
        for (i in base.indices) {
            val c = base[i]
            val keepMath = c == '+' || c == '-' || c == '*' || c == '/' ||
                c == '%' || c == '=' || c == '<' || c == '>' || c == '^'
            val keepDecimal = c == '.' && i > 0 && i + 1 < base.length && base[i - 1].isDigit() && base[i + 1].isDigit()
            if (keepMath || keepDecimal) {
                sb.append(c)
                continue
            }
            val type = Character.getType(c).toByte()
            val isPunctuation = type == Character.DASH_PUNCTUATION ||
                type == Character.START_PUNCTUATION ||
                type == Character.END_PUNCTUATION ||
                type == Character.CONNECTOR_PUNCTUATION ||
                type == Character.OTHER_PUNCTUATION ||
                type == Character.INITIAL_QUOTE_PUNCTUATION ||
                type == Character.FINAL_QUOTE_PUNCTUATION
            sb.append(if (isPunctuation) ' ' else c)
        }
        return collapseCjkSpaces(sb.toString().trim().replace(Regex("\\s+"), " "))
    }

    override fun matchesTextAnswer(actual: String, expected: String): Boolean {
        val exactActual = normalizeTextExact(actual)
        val exactExpected = normalizeTextExact(expected)
        if (exactActual.isEmpty() || exactExpected.isEmpty()) return false
        if (exactActual == exactExpected) return true
        val strippedActual = normalizeTextIgnoringPunctuation(actual)
        val strippedExpected = normalizeTextIgnoringPunctuation(expected)
        return strippedActual.isNotEmpty() && strippedActual == strippedExpected
    }

    override fun permuteOptions(questionJson: String, order: List<Int>): String {
        val question = JSONObject(questionJson)
        val options = question.optJSONArray("a") ?: return questionJson
        val copy = JSONObject(question.toString())
        copy.put("a", JSONArray(order.map { options.getString(it) }))
        val optionImages = question.optJSONArray("optionImages")
        if (optionImages != null && optionImages.length() > 0) {
            copy.put("optionImages", JSONArray(order.map { optionImages.optString(it) }))
        }
        if (question.optString("type", "single") == "multiple") {
            val correct = question.getJSONArray("correctIndices")
            copy.put("correctIndices", JSONArray((0 until correct.length()).map { order.indexOf(correct.getInt(it)) }.sorted()))
        } else {
            copy.put("k", order.indexOf(question.getInt("k")))
        }
        return copy.toString()
    }

    override fun isBaseDone(mode: String, target: Int, answered: Int, correct: Int, streak: Int): Boolean = when (mode) {
        "streak" -> streak >= target
        "count" -> correct >= target
        else -> answered >= target
    }

    override fun isVoluntary(roundVoluntary: Boolean, supervisionEnabled: Boolean): Boolean =
        roundVoluntary || !supervisionEnabled

    override fun isExtraEnabled(mode: String, roundVoluntary: Boolean, supervisionEnabled: Boolean, rulesExtraEnabled: Boolean): Boolean {
        if (isVoluntary(roundVoluntary, supervisionEnabled)) return false
        if (mode == "count") return false
        return rulesExtraEnabled
    }

    override fun isExtraStage(
        mode: String,
        target: Int,
        answered: Int,
        correct: Int,
        streak: Int,
        roundVoluntary: Boolean,
        supervisionEnabled: Boolean,
        rulesExtraEnabled: Boolean,
        extraPool: Long
    ): Boolean {
        if (!isExtraEnabled(mode, roundVoluntary, supervisionEnabled, rulesExtraEnabled) || extraPool <= 0L) return false
        return mode == "practice" || isBaseDone(mode, target, answered, correct, streak)
    }

    override fun selectNextExtraQueueId(
        queueIds: List<String>,
        lastId: String?,
        isValid: (String) -> Boolean
    ): Pair<String?, List<String>> {
        val stale = mutableListOf<String>()
        var fallback: String? = null
        for (qid in queueIds) {
            if (!isValid(qid)) {
                stale.add(qid)
                continue
            }
            if (qid != lastId) return qid to stale
            if (fallback == null) fallback = qid
        }
        return fallback to stale
    }

    override fun planClearExtraActiveRound(
        hasRound: Boolean,
        hasPendingReview: Boolean,
        mode: String,
        target: Int,
        answered: Int,
        correct: Int,
        streak: Int,
        roundExtra: Boolean,
        passRatio: Double
    ): ClearExtraAction {
        if (!hasRound || hasPendingReview) return ClearExtraAction.NONE
        if (mode == "practice" || !isBaseDone(mode, target, answered, correct, streak)) {
            return if (roundExtra) ClearExtraAction.CLEAR_EXTRA_FLAG else ClearExtraAction.NONE
        }
        val passed = mode in listOf("streak", "count") || correct >= ceil(target * passRatio).toInt()
        return if (passed) ClearExtraAction.SETTLE_PASS else ClearExtraAction.SETTLE_FAIL
    }

    override fun resolveDailyLimitMinutes(configJson: String, dayIndex: Int, isHoliday: Boolean): Int {
        val cfg = try { JSONObject(configJson) } catch (_: Exception) { JSONObject() }
        val base = cfg.optInt("dailyMinutes", 40).coerceIn(1, 480)
        if (!cfg.optBoolean("weekendDailyEnabled", false)) return base
        val holidayAsWeekend = cfg.optString("holidayMode", "sunday") == "sunday" && isHoliday
        return if (dayIndex >= 5 || holidayAsWeekend) cfg.optInt("weekendDailyMinutes", 60).coerceIn(1, 480) else base
    }

    internal fun allocateTypeQuotas(target: Int, weights: Map<String, Int>): Map<String, Int> {
        if (target <= 0) return emptyMap()
        val orderedTypes = listOf("single", "multiple", "boolean", "text", "subjective")
        val active = weights.entries.filter { it.value > 0 }
        val totalWeight = active.sumOf { it.value }
        if (totalWeight <= 0) return emptyMap()
        val floors = LinkedHashMap<String, Int>()
        val remainders = ArrayList<Triple<String, Double, Int>>()
        var assigned = 0
        for ((type, weight) in active) {
            val exact = target.toDouble() * weight.toDouble() / totalWeight.toDouble()
            val floor = kotlin.math.floor(exact).toInt()
            floors[type] = floor
            assigned += floor
            val orderIdx = orderedTypes.indexOf(type).let { if (it >= 0) it else orderedTypes.size }
            remainders.add(Triple(type, exact - floor, orderIdx))
        }
        val left = (target - assigned).coerceAtLeast(0)
        remainders.sortWith(
            compareByDescending<Triple<String, Double, Int>> { it.second }
                .thenByDescending { weights[it.first] ?: 0 }
                .thenBy { it.third }
        )
        for (i in 0 until minOf(left, remainders.size)) {
            val type = remainders[i].first
            floors[type] = (floors[type] ?: 0) + 1
        }
        return floors
    }

    override fun pickNextQuestion(
        req: QuestionPickRequest,
        query: (excludeIds: Set<String>, onlyWrong: Boolean, missedOnly: Boolean, types: Set<String>) -> String?
    ): QuestionPickResult? {
        val seen = HashSet<String>(req.presentedIds)
        val lastId = req.lastId?.takeIf { it.isNotEmpty() }
        if (lastId != null) seen.add(lastId)
        val onlyLast = setOfNotNull(lastId)
        val allowedTypes = if (req.typeMixEnabled) req.typeWeights.filterValues { it > 0 }.keys else emptySet()

        if (req.afterWrong) {
            if (allowedTypes.isNotEmpty()) {
                val unseen = query(seen, false, false, allowedTypes)
                if (unseen != null) return QuestionPickResult(unseen, cycled = false)
                val cycledAllowed = query(onlyLast, false, false, allowedTypes) ?: query(emptySet(), false, false, allowedTypes)
                if (cycledAllowed != null) return QuestionPickResult(cycledAllowed, cycled = true)
            }
            val unseen = query(seen, false, false, emptySet())
            if (unseen != null) return QuestionPickResult(unseen, cycled = false)
            val fallback = query(onlyLast, false, false, emptySet()) ?: query(emptySet(), false, false, emptySet()) ?: return null
            return QuestionPickResult(fallback, cycled = true)
        }

        val useTypeMix = allowedTypes.isNotEmpty() && !req.extraStage && req.focus !in setOf("wrong", "due")
        if (useTypeMix) {
            val baseTarget = req.roundTarget.coerceAtLeast(1)
            val totalCounted = req.roundTypeCounts.values.sum()
            val effectiveTarget = ((totalCounted / baseTarget) + 1) * baseTarget
            val quotas = allocateTypeQuotas(effectiveTarget, req.typeWeights)
            val deficitTypes = allowedTypes.filter { (req.roundTypeCounts[it] ?: 0) < (quotas[it] ?: 0) }.toSet()

            val unseen = (if (deficitTypes.isNotEmpty()) query(seen, false, false, deficitTypes) else null)
                ?: query(seen, false, false, allowedTypes)
            if (unseen != null) return QuestionPickResult(unseen, cycled = false)

            val cycled = (if (deficitTypes.isNotEmpty()) query(onlyLast, false, false, deficitTypes) else null)
                ?: query(onlyLast, false, false, allowedTypes)
                ?: query(emptySet(), false, false, allowedTypes)
            if (cycled != null) return QuestionPickResult(cycled, cycled = true)
        }

        val unseen = when {
            req.focus == "wrong" -> query(seen, true, false, emptySet()) ?: query(seen, false, false, emptySet())
            req.focus == "due" && req.spacedWrongOnly -> query(seen, false, true, emptySet()) ?: query(seen, false, false, emptySet())
            req.wrongFirst && req.extraStage -> query(seen, true, false, emptySet())
                ?: (if (req.spaced && req.spacedWrongOnly) query(seen, false, true, emptySet()) else null)
                ?: query(seen, false, false, emptySet())
            else -> query(seen, false, false, emptySet())
        }
        if (unseen != null) return QuestionPickResult(unseen, cycled = false)

        val fallback = when {
            req.focus == "wrong" -> query(onlyLast, true, false, emptySet()) ?: query(emptySet(), true, false, emptySet())
                ?: query(onlyLast, false, false, emptySet()) ?: query(emptySet(), false, false, emptySet())
            req.focus == "due" && req.spacedWrongOnly -> query(onlyLast, false, true, emptySet()) ?: query(emptySet(), false, true, emptySet())
                ?: query(onlyLast, false, false, emptySet()) ?: query(emptySet(), false, false, emptySet())
            req.wrongFirst && req.extraStage -> query(onlyLast, true, false, emptySet())
                ?: (if (req.spaced && req.spacedWrongOnly) query(onlyLast, false, true, emptySet()) else null)
                ?: query(onlyLast, false, false, emptySet()) ?: query(emptySet(), false, false, emptySet())
            else -> query(onlyLast, false, false, emptySet()) ?: query(emptySet(), false, false, emptySet())
        } ?: return null
        return QuestionPickResult(fallback, cycled = true)
    }

    override fun isSameBoot(recordBoot: Int, recordAtElapsed: Long, currentBoot: Int, elapsed: Long): Boolean =
        currentBoot >= 0 && recordBoot == currentBoot && elapsed >= recordAtElapsed

    override fun resolveDeadlineLeft(
        recordBoot: Int,
        recordAtElapsed: Long,
        untilElapsed: Long,
        untilWall: Long,
        currentBoot: Int,
        elapsed: Long,
        nowWall: Long
    ): Long {
        val same = isSameBoot(recordBoot, recordAtElapsed, currentBoot, elapsed)
        return (if (same) untilElapsed - elapsed else untilWall - nowWall).coerceAtLeast(0L)
    }
}
