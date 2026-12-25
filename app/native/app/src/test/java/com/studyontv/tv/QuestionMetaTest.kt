package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionMetaTest {

    private data class Row(
        val bank: String,
        val subject: String,
        val level: String,
        val enabled: Boolean,
        val wrongByChild: Map<String, Boolean> = emptyMap()
    )

    /** 直接解析并执行 buildScopeFilter 生成的 SQL 片段与参数，避免在测试里复写筛选规则。 */
    private fun countMatchingSqlFilter(rows: List<Row>, filter: LocalStore.Companion.SqlFilter): Int {
        if (filter.clause.isEmpty()) return rows.count { it.enabled }
        val args = filter.args
        var cursor = 0
        val predicates = ArrayList<(Row) -> Boolean>()

        fun unwrapOuterParens(raw: String): String {
            var s = raw.trim()
            while (s.startsWith("(") && s.endsWith(")")) {
                var d = 0
                var wrapsAll = true
                for (i in s.indices) {
                    if (s[i] == '(') d++ else if (s[i] == ')') d--
                    if (d == 0 && i < s.lastIndex) { wrapsAll = false; break }
                }
                if (!wrapsAll) break
                s = s.substring(1, s.lastIndex).trim()
            }
            return s
        }

        fun splitTopLevel(s: String, sep: String): List<String> {
            val out = ArrayList<String>()
            var d = 0
            var start = 0
            var i = 0
            while (i <= s.length - sep.length) {
                when (s[i]) {
                    '(' -> { d++; i++ }
                    ')' -> { d--; i++ }
                    else -> if (d == 0 && s.startsWith(sep, i)) {
                        out.add(s.substring(start, i))
                        i += sep.length
                        start = i
                    } else i++
                }
            }
            out.add(s.substring(start))
            return out
        }

        fun parseSingle(expr: String): (Row) -> Boolean {
            val trimmed = unwrapOuterParens(expr)
            val orParts = splitTopLevel(trimmed, " OR ")
            if (orParts.size > 1 && !trimmed.contains("questions.bank=''")) {
                val branches = orParts.map { parseSingle(it) }
                return { row: Row -> branches.any { it(row) } }
            }
            val andParts = splitTopLevel(trimmed, " AND ")
            if (andParts.size > 1) {
                val sub = andParts.map { parseSingle(it) }
                return { row: Row -> sub.all { it(row) } }
            }
            return when {
                trimmed == "1=0" -> ({ _: Row -> false })
                trimmed.startsWith("questions.level=?") -> {
                    val expected = args[cursor++]
                    ({ row: Row -> row.level == expected })
                }
                trimmed.startsWith("questions.subject IN (") -> {
                    val n = trimmed.count { it == '?' }
                    val allowed = args.subList(cursor, cursor + n).toSet()
                    cursor += n
                    ({ row: Row -> row.subject in allowed })
                }
                trimmed.startsWith("questions.level IN (") -> {
                    val n = trimmed.count { it == '?' }
                    val allowed = args.subList(cursor, cursor + n).toSet()
                    cursor += n
                    ({ row: Row -> row.level in allowed })
                }
                trimmed.startsWith("questions.bank IN (") -> {
                    val allowBlank = trimmed.contains("OR questions.bank=''")
                    val n = trimmed.count { it == '?' }
                    val allowed = args.subList(cursor, cursor + n).toSet()
                    cursor += n
                    ({ row: Row -> row.bank in allowed || (allowBlank && row.bank.isEmpty()) })
                }
                else -> error("Unexpected SQL predicate: $trimmed")
            }
        }

        splitTopLevel(filter.clause.removePrefix(" AND "), " AND ").forEach { predicates.add(parseSingle(it)) }
        assertEquals("All SQL args should be consumed", args.size, cursor)
        return rows.count { row -> row.enabled && predicates.all { it(row) } }
    }

    private fun computeMeta(rows: List<Row>, child: String, config: JSONObject): JSONObject {
        val acc = QuestionMetaAccumulator()
        for (row in rows) {
            acc.add(row.bank, row.subject, row.level, row.enabled, row.wrongByChild[child] == true)
        }
        val filter = buildQuestionMetaScopeFilter(config, acc.banks)
        val activeCount = if (acc.enabled == 0) 0 else countMatchingSqlFilter(rows, filter)
        return acc.toJson(activeCount)
    }

    @Test
    fun questionMetaComputesBankStatsActiveScopeZeroIntersectionAndChildIsolation() {
        val rows = listOf(
            Row(bank = "", subject = "数学", level = "二年级", enabled = true, wrongByChild = mapOf("c1" to true)),
            Row(bank = "二年级数学", subject = "数学", level = "二年级", enabled = true, wrongByChild = mapOf("c1" to true)),
            Row(bank = "二年级数学", subject = "数学", level = "二年级", enabled = false),
            Row(bank = "英语词汇", subject = "英语", level = "三年级", enabled = true, wrongByChild = mapOf("c2" to true)),
            Row(bank = "英语词汇", subject = "英语", level = "三年级", enabled = true),
            Row(bank = "英语词汇", subject = "英语", level = "三年级", enabled = false, wrongByChild = mapOf("c2" to true))
        )

        // 孩子 c1：选了「二年级数学」但学科限定「英语」-> 交集为 0，且错题统计仅计 c1
        val c1Config = JSONObject()
            .put("quizBanks", JSONArray(listOf("二年级数学")))
            .put("quizSubjects", JSONArray(listOf("英语")))
        val c1Meta = computeMeta(rows, "c1", c1Config)
        assertEquals(6, c1Meta.getInt("total"))
        assertEquals(4, c1Meta.getInt("enabled"))
        assertEquals(2, c1Meta.getInt("paused"))
        assertEquals(2, c1Meta.getInt("wrong"))
        assertEquals(0, c1Meta.getInt("activeScopeCount"))

        val c1BankStats = c1Meta.getJSONObject("bankStats")
        val defaultStat = c1BankStats.getJSONObject("默认题库")
        assertEquals(1, defaultStat.getInt("total"))
        assertEquals(1, defaultStat.getInt("enabled"))
        assertEquals(1, defaultStat.getInt("wrong"))
        val mathStat = c1BankStats.getJSONObject("二年级数学")
        assertEquals(2, mathStat.getInt("total"))
        assertEquals(1, mathStat.getInt("enabled"))
        assertEquals(1, mathStat.getInt("wrong"))
        val enStatC1 = c1BankStats.getJSONObject("英语词汇")
        assertEquals(3, enStatC1.getInt("total"))
        assertEquals(2, enStatC1.getInt("enabled"))
        assertEquals(0, enStatC1.getInt("wrong"))

        // 孩子 c2：仅启用「英语词汇」-> 命中 2 道启用题（排除暂停题），错题隔离仅计 c2
        val c2Config = JSONObject().put("quizBanks", JSONArray(listOf("英语词汇")))
        val c2Meta = computeMeta(rows, "c2", c2Config)
        assertEquals(2, c2Meta.getInt("activeScopeCount"))
        assertEquals(2, c2Meta.getInt("wrong"))
        assertEquals(0, c2Meta.getJSONObject("bankStats").getJSONObject("二年级数学").getInt("wrong"))
        assertEquals(2, c2Meta.getJSONObject("bankStats").getJSONObject("英语词汇").getInt("wrong"))

        // 按年级选学科 + 默认题库（空串归一化）：忽略遗留 quizSubjects，命中空串题库的启用数学题
        val c3Config = JSONObject()
            .put("quizBanks", JSONArray(listOf("默认题库")))
            .put("quizSubjects", JSONArray(listOf("英语")))
            .put("gradeSubjects", JSONObject().put("二年级", JSONArray(listOf("数学"))))
        val c3Meta = computeMeta(rows, "c1", c3Config)
        assertEquals(1, c3Meta.getInt("activeScopeCount"))

        // 已删除的旧题库回退为全库（与 pickDeck / effectiveBanks 口径一致）
        val staleFilter = buildQuestionMetaScopeFilter(
            JSONObject().put("quizBanks", JSONArray(listOf("已删题库"))),
            setOf("默认题库", "二年级数学", "英语词汇")
        )
        assertTrue(staleFilter.clause.isEmpty())
        assertEquals(4, computeMeta(rows, "c1", JSONObject().put("quizBanks", JSONArray(listOf("已删题库")))).getInt("activeScopeCount"))
    }
}
