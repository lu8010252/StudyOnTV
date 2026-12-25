package com.studyontv.tv

import org.json.JSONObject

/** 只改出题快照，答案索引、选项文本与选项配图一起按同一排列移动；具体置换委托 `:runtime` 执行。 */
object QuestionOptions {
    fun shuffled(question: JSONObject): JSONObject {
        if (question.optString("type", "single") !in listOf("single", "multiple")) return question
        val options = question.optJSONArray("a") ?: return question
        if (options.length() <= 1) return JSONObject(question.toString())
        val order = (0 until options.length()).shuffled()
        return permute(question, order)
    }

    internal fun permute(question: JSONObject, order: List<Int>): JSONObject {
        if (question.optJSONArray("a") == null) return question
        val raw = RuntimeManager.withFallback { it.learning.permuteOptions(question.toString(), order) }
        return JSONObject(raw)
    }
}
