package com.studyontv.tv

import android.database.DatabaseUtils
import org.json.JSONArray
import org.json.JSONObject

internal fun LocalStore.presentedImpl(id: String, child: String) {
    writableDatabase.execSQL("INSERT OR IGNORE INTO question_stats(qid,child) VALUES(?,?)", arrayOf(id, child))
    writableDatabase.execSQL(
        "UPDATE question_stats SET presented=presented+1,last_at=? WHERE qid=? AND child=?",
        arrayOf<Any>(clockReading().millis, id, child)
    )
}

internal fun LocalStore.answeredImpl(id: String, correct: Boolean, child: String, wrongAnswer: String = "") {
    val flag = if (correct) 1 else 0
    val cleanWrong = wrongAnswer.trim().take(200)
    writableDatabase.execSQL("INSERT OR IGNORE INTO question_stats(qid,child) VALUES(?,?)", arrayOf(id, child))
    if (!correct && cleanWrong.isNotEmpty()) {
        writableDatabase.execSQL(
            "UPDATE question_stats SET answered=answered+1,correct=correct+?,last_correct=?,last_at=?,last_wrong_answer=? WHERE qid=? AND child=?",
            arrayOf<Any>(flag, flag, clockReading().millis, cleanWrong, id, child)
        )
    } else {
        writableDatabase.execSQL(
            "UPDATE question_stats SET answered=answered+1,correct=correct+?,last_correct=?,last_at=? WHERE qid=? AND child=?",
            arrayOf<Any>(flag, flag, clockReading().millis, id, child)
        )
    }
}

internal fun LocalStore.idsInBankImpl(bank: String): List<String> {
    require(bank.isNotBlank()) { "请选择题库" }
    val ids = mutableListOf<String>()
    readableDatabase.rawQuery("SELECT id FROM questions WHERE bank=?", arrayOf(bank)).use { cursor ->
        while (cursor.moveToNext()) ids.add(cursor.getString(0))
    }
    return ids
}

internal fun LocalStore.hasQuestionsInBanks(banks: List<String>): Boolean {
    if (banks.isEmpty()) return false
    val filter = LocalStore.buildScopeFilter(banks = banks)
    return readableDatabase.rawQuery(
        "SELECT 1 FROM questions WHERE 1=1${filter.clause} LIMIT 1",
        filter.args.toTypedArray()
    ).use { it.moveToFirst() }
}

internal fun LocalStore.allStemsImpl(): List<String> {
    val out = ArrayList<String>()
    readableDatabase.rawQuery("SELECT stem FROM questions", null).use { c ->
        while (c.moveToNext()) c.getString(0)?.let { out.add(it) }
    }
    return out
}

internal fun LocalStore.questionExistsImpl(id: String): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM questions WHERE id=? LIMIT 1", arrayOf(id)).use {
        it.moveToFirst()
    }

internal fun buildQuestionOrderSql(
    nowMs: Long,
    spaced: Boolean,
    spacedWrongOnly: Boolean,
    sortBy: String,
    wrongFirst: Boolean,
    coverageFirst: Boolean,
    newFirst: Boolean
): String {
    val base = if (spaced) {
        // 仅错题复习只限制「哪些题享受到期优先」，不能用 WHERE 排除未学新题，否则一旦有过历史错题就永远抽不到新题
        val dueClause = if (spacedWrongOnly) {
            "progress.due_at<=$nowMs AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0))"
        } else {
            "progress.due_at<=$nowMs"
        }
        "CASE WHEN $dueClause THEN 0 WHEN progress.qid IS NULL THEN 1 ELSE 2 END, progress.due_at ASC, RANDOM()"
    } else when (sortBy) {
        "newest" -> "questions.created_at DESC, questions.rowid DESC"
        "oldest" -> "questions.created_at ASC, questions.rowid ASC"
        else -> "RANDOM()"
    }
    val tiers = mutableListOf<String>()
    if (wrongFirst) tiers.add("CASE WHEN stats.last_correct=0 THEN 0 ELSE 1 END")
    // 闪卡旧数据可能存在 answered>0 但 presented=0，且展示未答的题仍计入「未接触」：先出全新题，再出展示未答题，最后出已作答题
    if (newFirst) tiers.add(
        "CASE WHEN COALESCE(stats.answered,0)=0 AND COALESCE(stats.presented,0)=0 THEN 0 " +
            "WHEN COALESCE(stats.answered,0)=0 THEN 1 ELSE 2 END"
    )
    if (coverageFirst) tiers.add("CASE WHEN COALESCE(stats.correct,0)=0 THEN 0 ELSE 1 END, COALESCE(stats.presented,0) ASC")
    return (tiers + base).joinToString(", ")
}

internal fun LocalStore.buildQuestionOrder(
    spaced: Boolean,
    sortBy: String,
    wrongFirst: Boolean,
    coverageFirst: Boolean,
    newFirst: Boolean,
    spacedWrongOnly: Boolean = false
): String = buildQuestionOrderSql(
    nowMs = clockReading().millis,
    spaced = spaced,
    spacedWrongOnly = spacedWrongOnly,
    sortBy = sortBy,
    wrongFirst = wrongFirst,
    coverageFirst = coverageFirst,
    newFirst = newFirst
)

internal fun LocalStore.pickQuestionImpl(
    subjects: List<String>,
    levels: List<String>,
    selectedLevel: String,
    banks: List<String>,
    spaced: Boolean,
    spacedWrongOnly: Boolean,
    wrongFirst: Boolean,
    coverageFirst: Boolean,
    newFirst: Boolean,
    excludeId: String?,
    onlyWrong: Boolean,
    missedOnly: Boolean,
    child: String,
    gradeSubjects: Map<String, List<String>>,
    explicitSubjectFilter: Boolean,
    excludeIds: Collection<String>,
    types: Set<String> = emptySet(),
    minStar: Int = 1
): JSONObject? {
    val items = pickDeck(
        count = 1, subjects = subjects, levels = levels, selectedLevel = selectedLevel,
        banks = banks, spaced = spaced, spacedWrongOnly = spacedWrongOnly, wrongFirst = wrongFirst,
        coverageFirst = coverageFirst, newFirst = newFirst, excludeId = excludeId,
        onlyWrong = onlyWrong, missedOnly = missedOnly, child = child,
        gradeSubjects = gradeSubjects, explicitSubjectFilter = explicitSubjectFilter, excludeIds = excludeIds,
        types = types, minStar = minStar
    )
    return if (items.length() > 0) items.getJSONObject(0) else null
}

internal fun LocalStore.pickDeckImpl(
    count: Int,
    subjects: List<String>,
    levels: List<String>,
    selectedLevel: String,
    banks: List<String>,
    spaced: Boolean,
    spacedWrongOnly: Boolean,
    wrongFirst: Boolean,
    coverageFirst: Boolean,
    newFirst: Boolean,
    excludeId: String?,
    onlyWrong: Boolean,
    missedOnly: Boolean,
    child: String,
    gradeSubjects: Map<String, List<String>>,
    explicitSubjectFilter: Boolean,
    excludeIds: Collection<String>,
    types: Set<String> = emptySet(),
    minStar: Int = 1
): JSONArray {
    val where = StringBuilder("questions.enabled=1")
    val args = mutableListOf<String>()
    appendScopeFilters(where, args, subjects, levels, selectedLevel, banks, gradeSubjects, explicitSubjectFilter)
    // (二改) 最低星级：调用方在挑不出题时会放宽到 1 星
    if (minStar > 1) { where.append(" AND questions.difficulty>=?"); args.add(minStar.toString()) }
    if (types.isNotEmpty()) {
        where.append(" AND questions.type IN (${types.joinToString(",") { DatabaseUtils.sqlEscapeString(it) }})")
    }
    if (!excludeId.isNullOrEmpty()) {
        where.append(" AND questions.id!=?")
        args.add(excludeId)
    }
    if (excludeIds.isNotEmpty()) {
        // 持续练习可能超过旧版 SQLite 的 999 个绑定参数上限，集合值由平台统一转义。
        where.append(" AND questions.id NOT IN (${excludeIds.joinToString(",") { DatabaseUtils.sqlEscapeString(it) }})")
    }
    if (onlyWrong) {
        where.append(" AND stats.last_correct=0")
    } else if (missedOnly) {
        where.append(" AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0))")
    }
    val joinArgs = mutableListOf<String>()
    val progressJoin = if (spaced) {
        joinArgs.add(child)
        " LEFT JOIN question_progress progress ON questions.id=progress.qid AND progress.child=?"
    } else ""
    joinArgs.add(child)
    val source = "questions$progressJoin LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?"
    val order = buildQuestionOrder(spaced, "random", wrongFirst, coverageFirst, newFirst, spacedWrongOnly)
    return readQuestions(
        "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
            "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct " +
            "FROM $source WHERE $where ORDER BY $order LIMIT ${count.coerceIn(1, 100)}",
        (joinArgs + args).toTypedArray()
    )
}

internal fun LocalStore.distinctLevelsImpl(
    allowedLevels: List<String>,
    subjects: List<String>,
    banks: List<String>,
    gradeSubjects: Map<String, List<String>>,
    explicitSubjectFilter: Boolean
): List<String> {
    val where = StringBuilder("questions.enabled=1 AND TRIM(COALESCE(questions.level,''))!=''")
    val args = mutableListOf<String>()
    appendScopeFilters(where, args, subjects, allowedLevels, "", banks, gradeSubjects, explicitSubjectFilter)
    val out = ArrayList<String>()
    readableDatabase.rawQuery(
        "SELECT DISTINCT questions.level FROM questions WHERE $where",
        args.toTypedArray()
    ).use { c ->
        while (c.moveToNext()) {
            val lvl = c.getString(0)?.trim().orEmpty()
            if (lvl.isNotEmpty()) out.add(lvl)
        }
    }
    return out.distinct().sorted()
}

internal fun LocalStore.questionByIdImpl(id: String, enabledOnly: Boolean, child: String): JSONObject? {
    if (id.isBlank()) return null
    val enabledClause = if (enabledOnly) " AND questions.enabled=1" else ""
    val arr = readQuestions(
        "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
            "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct " +
            "FROM questions LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=? " +
            "WHERE questions.id=?$enabledClause LIMIT 1",
        arrayOf(child, id)
    )
    return if (arr.length() > 0) arr.getJSONObject(0) else null
}

internal fun LocalStore.questionsImpl(
    subject: String?,
    level: String?,
    limit: Int,
    spaced: Boolean,
    enabledOnly: Boolean,
    sortBy: String,
    wrongFirst: Boolean,
    coverageFirst: Boolean,
    newFirst: Boolean,
    child: String
): JSONArray {
    val where = StringBuilder(if (enabledOnly) "questions.enabled=1" else "1=1")
    val args = mutableListOf<String>()
    if (!subject.isNullOrEmpty()) { where.append(" AND questions.subject=?"); args.add(subject) }
    if (!level.isNullOrEmpty()) { where.append(" AND questions.level=?"); args.add(level) }
    val joinArgs = mutableListOf<String>()
    val progressJoin = if (spaced) {
        joinArgs.add(child)
        " LEFT JOIN question_progress progress ON questions.id=progress.qid AND progress.child=?"
    } else ""
    joinArgs.add(child)
    val source = "questions$progressJoin LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?"
    val order = buildQuestionOrder(spaced, sortBy, wrongFirst, coverageFirst, newFirst)
    return readQuestions(
        "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
            "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct " +
            "FROM $source WHERE $where ORDER BY $order LIMIT ${limit.coerceIn(1, 50000)}",
        (joinArgs + args).toTypedArray()
    )
}

/** 题目行的统一映射：出题、题库页、导出共用，保证返回字段口径一致。 */
internal fun LocalStore.readQuestions(sql: String, args: Array<String>): JSONArray {
    val out = JSONArray()
    readableDatabase.rawQuery(sql, args).use { c ->
        while (c.moveToNext()) {
            val details = c.getString(c.getColumnIndexOrThrow("details"))
            val item = if (details.isNullOrEmpty()) JSONObject() else JSONObject(details)
            item.put("id", c.getString(c.getColumnIndexOrThrow("id")))
                .put("q", c.getString(c.getColumnIndexOrThrow("stem")))
                .put("a", JSONArray(c.getString(c.getColumnIndexOrThrow("options"))))
                .put("k", c.getInt(c.getColumnIndexOrThrow("answer")))
                .put("difficulty", c.getInt(c.getColumnIndexOrThrow("difficulty")))
                .put("tip", c.getString(c.getColumnIndexOrThrow("tip")) ?: "")
                .put("subject", c.getString(c.getColumnIndexOrThrow("subject")) ?: "")
                .put("level", c.getString(c.getColumnIndexOrThrow("level")) ?: "")
                .put("bank", (c.getString(c.getColumnIndexOrThrow("bank")) ?: "").ifBlank { item.optString("bank").ifBlank { "默认题库" } })
                .put("enabled", c.getInt(c.getColumnIndexOrThrow("enabled")) != 0)
                .put("stats", JSONObject().put("presented", c.getInt(c.getColumnIndexOrThrow("presented")))
                    .put("answered", c.getInt(c.getColumnIndexOrThrow("answered_count")))
                    .put("correct", c.getInt(c.getColumnIndexOrThrow("correct_count")))
                    .put("lastCorrect", c.getInt(c.getColumnIndexOrThrow("last_correct")).let { if (it < 0) JSONObject.NULL else it == 1 })
                    .apply {
                        val lwIdx = c.getColumnIndex("last_wrong_answer")
                        if (lwIdx >= 0) {
                            val lw = c.getString(lwIdx).orEmpty()
                            if (lw.isNotEmpty()) put("lastWrongAnswer", lw)
                        }
                    })
            if (!item.has("type")) item.put("type", (c.getString(c.getColumnIndexOrThrow("type")) ?: "").ifBlank { "single" })
            out.put(item)
        }
    }
    return out
}

enum class QuestionAnswerStatus { ALL, WRONG, MASTERED }

internal fun LocalStore.questionPageImpl(
    subject: String?,
    level: String?,
    bank: String?,
    search: String?,
    type: String?,
    difficulty: Int?,
    answerStatus: QuestionAnswerStatus,
    enabledOnly: Boolean,
    pausedOnly: Boolean = false,
    sortBy: String,
    limit: Int,
    offset: Int,
    inlineMedia: Boolean,
    child: String
): JSONObject {
    val where = StringBuilder(
        when {
            pausedOnly -> "questions.enabled=0"
            enabledOnly -> "questions.enabled=1"
            else -> "1=1"
        }
    )
    val args = mutableListOf<String>()
    if (!subject.isNullOrEmpty()) { where.append(" AND questions.subject=?"); args.add(subject) }
    if (!level.isNullOrEmpty()) { where.append(" AND questions.level=?"); args.add(level) }
    if (!bank.isNullOrEmpty()) { where.append(" AND questions.bank=?"); args.add(bank) }
    if (!type.isNullOrEmpty()) { where.append(" AND questions.type=?"); args.add(type) }
    if (difficulty != null) { where.append(" AND questions.difficulty=?"); args.add(difficulty.toString()) }
    when (answerStatus) {
        QuestionAnswerStatus.ALL -> Unit
        QuestionAnswerStatus.WRONG -> where.append(" AND stats.last_correct=0")
        QuestionAnswerStatus.MASTERED -> where.append(" AND stats.answered>0 AND stats.last_correct=1")
    }
    val keyword = search?.trim()?.takeIf { it.isNotEmpty() }
    if (keyword != null) {
        val like = "%${escapeLike(keyword)}%"
        where.append(" AND (questions.stem LIKE ? ESCAPE '\\' OR questions.tip LIKE ? ESCAPE '\\' OR questions.options LIKE ? ESCAPE '\\' OR questions.subject LIKE ? ESCAPE '\\' OR questions.level LIKE ? ESCAPE '\\')")
        repeat(5) { args.add(like) }
    }
    val source = "questions LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?"
    val queryArgs = (listOf(child) + args).toTypedArray()
    val total = readableDatabase.rawQuery("SELECT COUNT(*) FROM $source WHERE $where", queryArgs).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }
    val order = when (sortBy) {
        "random" -> "RANDOM()"
        "oldest" -> "questions.created_at ASC, questions.rowid ASC"
        "diff", "difficulty" -> "questions.difficulty DESC, questions.rowid DESC"
        "type" -> "questions.type ASC, questions.difficulty DESC, questions.rowid DESC"
        else -> "questions.created_at DESC, questions.rowid DESC"
    }
    val page = limit.coerceIn(1, 50000)
    val start = offset.coerceAtLeast(0)
    val rawItems = readQuestions(
        "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
            "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct," +
            "COALESCE(stats.last_wrong_answer,'') AS last_wrong_answer " +
            "FROM $source WHERE $where ORDER BY $order LIMIT $page OFFSET $start",
        queryArgs
    )
    val items = if (!inlineMedia) rawItems else JSONArray().also { arr ->
        for (i in 0 until rawItems.length()) arr.put(MediaStore.inlineQuestionMedia(mediaDir, rawItems.getJSONObject(i)))
    }
    return JSONObject().put("items", items).put("total", total).put("offset", start).put("limit", page)
}

/** 单次扫描聚合 `/api/questions/meta` 字段，供题库总览与单测共用。 */
internal class QuestionMetaAccumulator {
    val banks = sortedSetOf<String>()
    private val subjects = sortedSetOf<String>()
    private val levels = sortedSetOf<String>()
    private val bankStats = LinkedHashMap<String, IntArray>()
    var total = 0
        private set
    var enabled = 0
        private set
    private var wrong = 0

    fun add(rawBank: String?, rawSubject: String?, rawLevel: String?, isEnabled: Boolean, isWrong: Boolean) {
        total++
        val bank = (rawBank ?: "").ifBlank { "默认题库" }
        banks.add(bank)
        (rawSubject ?: "").takeIf { it.isNotBlank() }?.let { subjects.add(it) }
        (rawLevel ?: "").takeIf { it.isNotBlank() }?.let { levels.add(it) }
        if (isEnabled) enabled++
        if (isWrong) wrong++
        val stat = bankStats.getOrPut(bank) { intArrayOf(0, 0, 0) }
        stat[0]++
        if (isEnabled) stat[1]++
        if (isWrong) stat[2]++
    }

    fun toJson(activeScopeCount: Int): JSONObject {
        val statsJson = JSONObject()
        for (bank in banks) {
            val s = bankStats[bank] ?: continue
            statsJson.put(bank, JSONObject().put("total", s[0]).put("enabled", s[1]).put("wrong", s[2]))
        }
        return JSONObject()
            .put("banks", JSONArray(banks.toList()))
            .put("subjects", JSONArray(subjects.toList()))
            .put("levels", JSONArray(levels.toList()))
            .put("total", total).put("enabled", enabled).put("paused", total - enabled).put("wrong", wrong)
            .put("bankStats", statsJson)
            .put("activeScopeCount", activeScopeCount)
    }
}

/** 与 pickDeck / effectiveBanks 同口径构建当前孩子的生效出题范围 SQL 条件。 */
internal fun buildQuestionMetaScopeFilter(
    config: JSONObject,
    existingBanks: Set<String>
): LocalStore.Companion.SqlFilter {
    val selectedBanks = scopeValues(config, "quizBanks")
    val effectiveBanks = if (selectedBanks.any { it in existingBanks }) selectedBanks else emptyList()
    return LocalStore.buildScopeFilter(
        subjects = scopeValues(config, "quizSubjects"),
        levels = scopeValues(config, "quizLevels"),
        banks = effectiveBanks,
        gradeSubjects = LocalStore.parseGradeSubjects(config.optJSONObject("gradeSubjects"))
    )
}

/** 题库页的筛选项和计数：题库名 / 科目 / 年级 + 总题数、启用、暂停、当前孩子的错题数、分库统计与命中范围题数。 */
internal fun LocalStore.questionMetaImpl(child: String): JSONObject {
    val acc = QuestionMetaAccumulator()
    readableDatabase.rawQuery(
        "SELECT questions.bank,questions.subject,questions.level,questions.enabled," +
            "CASE WHEN stats.last_correct=0 THEN 1 ELSE 0 END AS wrong " +
            "FROM questions LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?",
        arrayOf(child)
    ).use { c ->
        while (c.moveToNext()) {
            acc.add(c.getString(0), c.getString(1), c.getString(2), c.getInt(3) != 0, c.getInt(4) == 1)
        }
    }
    val scopeFilter = buildQuestionMetaScopeFilter(config(child), acc.banks)
    val activeScopeCount = when {
        acc.enabled == 0 -> 0
        scopeFilter.clause.isEmpty() -> acc.enabled
        else -> readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM questions WHERE questions.enabled=1${scopeFilter.clause}",
            scopeFilter.args.toTypedArray()
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }
    return acc.toJson(activeScopeCount)
}

internal fun LocalStore.countQuestionsImpl(): Int =
    readableDatabase.rawQuery("SELECT COUNT(*) FROM questions WHERE enabled=1", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }
