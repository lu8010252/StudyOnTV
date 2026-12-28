package com.studyontv.tv

import android.content.ContentValues
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * 热更内核通用文档集合表 `rt_docs`、受控 `rt_` 键值读写与 JSON 化题库查询统计。
 * 所有 SQL 均严格兼容 Android 5（API 21）SQLite，绝不依赖 JSON_EXTRACT。
 */
private val RT_NS_RE = Regex("^[a-zA-Z0-9._-]{1,48}$")
private val RT_KEY_RE = Regex("^rt_[a-zA-Z0-9._:-]{1,92}$")
private const val MAX_RT_VALUE_LEN = 131_072
private val VALID_QUESTION_TYPES = setOf("single", "multiple", "boolean", "text", "subjective")

internal fun createRuntimeDocsTable(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS rt_docs(" +
            "ns TEXT NOT NULL, id TEXT NOT NULL, child TEXT NOT NULL DEFAULT '', " +
            "tag TEXT NOT NULL DEFAULT '', sort_key INTEGER NOT NULL DEFAULT 0, " +
            "data TEXT NOT NULL, updated_at INTEGER NOT NULL, " +
            "PRIMARY KEY(ns, child, id))"
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_rt_docs_query ON rt_docs(ns, child, tag, sort_key)")
}

internal fun isValidRuntimeKvKey(key: String): Boolean = RT_KEY_RE.matches(key)

internal fun LocalStore.rtKvGetImpl(key: String, childScoped: Boolean): String {
    if (!isValidRuntimeKvKey(key)) return ""
    val dbKey = if (childScoped) scoped(key) else key
    return rawGet(dbKey, "")
}

internal fun LocalStore.rtKvSetImpl(key: String, value: String, childScoped: Boolean): Boolean {
    if (!isValidRuntimeKvKey(key) || value.length > MAX_RT_VALUE_LEN) return false
    val dbKey = if (childScoped) scoped(key) else key
    rawSet(dbKey, value)
    return true
}

internal fun LocalStore.rtKvRemoveImpl(key: String, childScoped: Boolean): Boolean {
    if (!isValidRuntimeKvKey(key)) return false
    val dbKey = if (childScoped) scoped(key) else key
    writableDatabase.delete("kv", "k=?", arrayOf(dbKey))
    return true
}

internal fun LocalStore.rtDocPutImpl(
    ns: String,
    id: String,
    dataJson: String,
    tag: String,
    sortKey: Long,
    childScoped: Boolean
): Boolean {
    val cleanId = id.trim()
    val cleanTag = tag.trim().take(64)
    if (!RT_NS_RE.matches(ns) || cleanId.isEmpty() || cleanId.length > 96 || dataJson.length > MAX_RT_VALUE_LEN) return false
    val child = if (childScoped) activeChild() else ""
    writableDatabase.insertWithOnConflict("rt_docs", null, ContentValues().apply {
        put("ns", ns)
        put("id", cleanId)
        put("child", child)
        put("tag", cleanTag)
        put("sort_key", sortKey)
        put("data", dataJson)
        put("updated_at", System.currentTimeMillis())
    }, SQLiteDatabase.CONFLICT_REPLACE)
    return true
}

internal fun LocalStore.rtDocGetImpl(ns: String, id: String, childScoped: Boolean): String? {
    val cleanId = id.trim()
    if (!RT_NS_RE.matches(ns) || cleanId.isEmpty()) return null
    val child = if (childScoped) activeChild() else ""
    return readableDatabase.rawQuery(
        "SELECT data FROM rt_docs WHERE ns=? AND child=? AND id=? LIMIT 1",
        arrayOf(ns, child, cleanId)
    ).use { if (it.moveToFirst()) it.getString(0) else null }
}

internal fun LocalStore.rtDocQueryImpl(
    ns: String,
    tag: String,
    limit: Int,
    offset: Int,
    descending: Boolean,
    childScoped: Boolean
): String {
    if (!RT_NS_RE.matches(ns)) return "[]"
    val child = if (childScoped) activeChild() else ""
    val cleanTag = tag.trim()
    val args = mutableListOf(ns, child)
    val where = StringBuilder("ns=? AND child=?")
    if (cleanTag.isNotEmpty()) {
        where.append(" AND tag=?")
        args.add(cleanTag)
    }
    val dir = if (descending) "DESC" else "ASC"
    val lim = limit.coerceIn(1, 200)
    val off = offset.coerceAtLeast(0)
    val out = JSONArray()
    readableDatabase.rawQuery(
        "SELECT id,tag,sort_key,data,updated_at FROM rt_docs WHERE $where ORDER BY sort_key $dir, updated_at $dir LIMIT $lim OFFSET $off",
        args.toTypedArray()
    ).use { c ->
        while (c.moveToNext()) {
            val rawData = c.getString(3) ?: "{}"
            val parsed: Any = try { JSONObject(rawData) } catch (_: Exception) { rawData }
            out.put(
                JSONObject()
                    .put("id", c.getString(0))
                    .put("tag", c.getString(1))
                    .put("sortKey", c.getLong(2))
                    .put("data", parsed)
                    .put("updatedAt", c.getLong(4))
            )
        }
    }
    return out.toString()
}

internal fun LocalStore.rtDocDeleteImpl(ns: String, id: String, childScoped: Boolean): Boolean {
    val cleanId = id.trim()
    if (!RT_NS_RE.matches(ns) || cleanId.isEmpty()) return false
    val child = if (childScoped) activeChild() else ""
    return writableDatabase.delete("rt_docs", "ns=? AND child=? AND id=?", arrayOf(ns, child, cleanId)) > 0
}

internal fun LocalStore.exportRuntimeDocsImpl(): JSONArray {
    val arr = JSONArray()
    readableDatabase.rawQuery(
        "SELECT ns,id,child,tag,sort_key,data,updated_at FROM rt_docs ORDER BY updated_at DESC LIMIT 2000",
        null
    ).use { c ->
        while (c.moveToNext()) {
            val ns = c.getString(0) ?: continue
            if (ns.startsWith("secret")) continue
            arr.put(
                JSONObject()
                    .put("ns", ns)
                    .put("id", c.getString(1))
                    .put("child", c.getString(2) ?: "")
                    .put("tag", c.getString(3) ?: "")
                    .put("sortKey", c.getLong(4))
                    .put("data", c.getString(5) ?: "{}")
                    .put("updatedAt", c.getLong(6))
            )
        }
    }
    return arr
}

internal fun LocalStore.restoreRuntimeDocsImpl(db: SQLiteDatabase, arr: JSONArray?, conflictPolicy: Int) {
    if (arr == null) return
    for (i in 0 until minOf(arr.length(), 2000)) {
        val item = arr.optJSONObject(i) ?: continue
        val ns = item.optString("ns").trim()
        val id = item.optString("id").trim()
        val data = item.optString("data")
        if (!RT_NS_RE.matches(ns) || ns.startsWith("secret") || id.isEmpty() || id.length > 96 || data.length > MAX_RT_VALUE_LEN) continue
        db.insertWithOnConflict("rt_docs", null, ContentValues().apply {
            put("ns", ns)
            put("id", id)
            put("child", item.optString("child", ""))
            put("tag", item.optString("tag", "").take(64))
            put("sort_key", item.optLong("sortKey", 0L))
            put("data", data)
            put("updated_at", item.optLong("updatedAt", System.currentTimeMillis()))
        }, conflictPolicy)
    }
}

private fun jsonStringList(obj: JSONObject, key: String): List<String> {
    val arr = obj.optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
}

internal fun LocalStore.queryQuestionsByFilterJsonImpl(filterJson: String): String {
    val f = try { JSONObject(filterJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
    val types = jsonStringList(f, "types").filter { it in VALID_QUESTION_TYPES }.toSet()
    val excludeIds = jsonStringList(f, "excludeIds").toSet()
    val difficulties = (f.optJSONArray("difficulties") ?: JSONArray()).let { arr ->
        (0 until arr.length()).map { arr.optInt(it, 0) }.filter { it in 1..5 }.toSet()
    }
    val child = f.optString("child").ifBlank { activeChild() }
    val limit = f.optInt("limit", 20).coerceIn(1, 100)
    val where = StringBuilder("questions.enabled=1")
    val args = mutableListOf<String>()
    appendScopeFilters(
        where, args,
        subjects = jsonStringList(f, "subjects"),
        levels = jsonStringList(f, "levels"),
        selectedLevel = f.optString("selectedLevel"),
        banks = jsonStringList(f, "banks"),
        gradeSubjects = LocalStore.parseGradeSubjects(f.optJSONObject("gradeSubjects")),
        explicitSubjectFilter = f.optBoolean("explicitSubjectFilter", false)
    )
    if (types.isNotEmpty()) where.append(" AND questions.type IN (${types.joinToString(",") { DatabaseUtils.sqlEscapeString(it) }})")
    if (difficulties.isNotEmpty()) where.append(" AND questions.difficulty IN (${difficulties.joinToString(",")})")
    if (excludeIds.isNotEmpty()) where.append(" AND questions.id NOT IN (${excludeIds.joinToString(",") { DatabaseUtils.sqlEscapeString(it) }})")
    if (f.optBoolean("onlyWrong")) where.append(" AND stats.last_correct=0")
    else if (f.optBoolean("missedOnly")) where.append(" AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0))")
    val spaced = f.optBoolean("spaced")
    val joinArgs = mutableListOf<String>()
    val progressJoin = if (spaced || f.optBoolean("dueOnly")) {
        joinArgs.add(child)
        " LEFT JOIN question_progress progress ON questions.id=progress.qid AND progress.child=?"
    } else ""
    if (f.optBoolean("dueOnly")) where.append(" AND progress.due_at<=${clockReading().millis}")
    joinArgs.add(child)
    val source = "questions$progressJoin LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?"
    val order = buildQuestionOrder(
        spaced = spaced,
        sortBy = f.optString("order", "random"),
        wrongFirst = f.optBoolean("wrongFirst"),
        coverageFirst = f.optBoolean("coverageFirst"),
        newFirst = f.optBoolean("newFirst"),
        spacedWrongOnly = f.optBoolean("spacedWrongOnly")
    )
    return readQuestions(
        "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
            "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct " +
            "FROM $source WHERE $where ORDER BY $order LIMIT $limit",
        (joinArgs + args).toTypedArray()
    ).toString()
}

internal fun LocalStore.questionStatsByFilterJsonImpl(filterJson: String): String {
    val f = try { JSONObject(filterJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
    val where = StringBuilder("questions.enabled=1")
    val args = mutableListOf<String>()
    appendScopeFilters(
        where, args,
        subjects = jsonStringList(f, "subjects"),
        levels = jsonStringList(f, "levels"),
        selectedLevel = f.optString("selectedLevel"),
        banks = jsonStringList(f, "banks"),
        gradeSubjects = LocalStore.parseGradeSubjects(f.optJSONObject("gradeSubjects")),
        explicitSubjectFilter = f.optBoolean("explicitSubjectFilter", false)
    )
    val byType = JSONObject()
    for (t in VALID_QUESTION_TYPES) byType.put(t, 0)
    var total = 0
    readableDatabase.rawQuery(
        "SELECT questions.type, COUNT(*) FROM questions WHERE $where GROUP BY questions.type",
        args.toTypedArray()
    ).use { c ->
        while (c.moveToNext()) {
            val t = c.getString(0) ?: "single"
            val cnt = c.getInt(1)
            byType.put(t, cnt)
            total += cnt
        }
    }
    return JSONObject().put("total", total).put("byType", byType).toString()
}
