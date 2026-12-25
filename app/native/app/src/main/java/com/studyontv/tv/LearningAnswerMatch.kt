package com.studyontv.tv

import org.json.JSONObject

/** 题目答案展示与文本判分归一化门面：实际策略交由 `:runtime` 执行并支持热更。 */
internal fun formatAnswerDisplayImpl(question: JSONObject): String =
    RuntimeManager.withFallback { it.learning.formatAnswerDisplay(question.toString()) }

internal fun collapseCjkSpacesImpl(text: String): String =
    RuntimeManager.withFallback { it.learning.collapseCjkSpaces(text) }

internal fun normalizeTextExactImpl(value: String): String =
    RuntimeManager.withFallback { it.learning.normalizeTextExact(value) }

internal fun normalizeTextIgnoringPunctuationImpl(value: String): String =
    RuntimeManager.withFallback { it.learning.normalizeTextIgnoringPunctuation(value) }

internal fun matchesTextAnswerImpl(actual: String, expected: String): Boolean =
    RuntimeManager.withFallback { it.learning.matchesTextAnswer(actual, expected) }
