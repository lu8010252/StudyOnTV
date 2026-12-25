package com.studyontv.host

enum class ClearExtraAction {
    NONE,
    CLEAR_EXTRA_FLAG,
    SETTLE_PASS,
    SETTLE_FAIL
}

/** 一轮内出题去重、题型配比与策略选择请求（具体 SQL 查询由宿主 LocalStore 执行）。 */
data class QuestionPickRequest(
    val afterWrong: Boolean,
    val focus: String,
    val spaced: Boolean,
    val spacedWrongOnly: Boolean,
    val wrongFirst: Boolean,
    val extraStage: Boolean,
    val lastId: String?,
    val presentedIds: Set<String>,
    val roundTarget: Int = 0,
    val typeMixEnabled: Boolean = false,
    val typeWeights: Map<String, Int> = emptyMap(),
    val roundTypeCounts: Map<String, Int> = emptyMap()
)

data class QuestionPickResult(
    val questionJson: String,
    val cycled: Boolean
)

/** 出题去重、判分归一化、选项乱序、错题加练状态机与时钟期限计算策略。 */
interface LearningPolicy {
    fun formatAnswerDisplay(questionJson: String): String
    fun collapseCjkSpaces(text: String): String
    fun normalizeTextExact(value: String): String
    fun normalizeTextIgnoringPunctuation(value: String): String
    fun matchesTextAnswer(actual: String, expected: String): Boolean
    fun permuteOptions(questionJson: String, order: List<Int>): String

    fun isBaseDone(mode: String, target: Int, answered: Int, correct: Int, streak: Int): Boolean
    fun isVoluntary(roundVoluntary: Boolean, supervisionEnabled: Boolean): Boolean
    fun isExtraEnabled(mode: String, roundVoluntary: Boolean, supervisionEnabled: Boolean, rulesExtraEnabled: Boolean): Boolean
    fun isExtraStage(
        mode: String,
        target: Int,
        answered: Int,
        correct: Int,
        streak: Int,
        roundVoluntary: Boolean,
        supervisionEnabled: Boolean,
        rulesExtraEnabled: Boolean,
        extraPool: Long
    ): Boolean

    fun selectNextExtraQueueId(
        queueIds: List<String>,
        lastId: String?,
        isValid: (String) -> Boolean
    ): Pair<String?, List<String>>

    fun planClearExtraActiveRound(
        hasRound: Boolean,
        hasPendingReview: Boolean,
        mode: String,
        target: Int,
        answered: Int,
        correct: Int,
        streak: Int,
        roundExtra: Boolean,
        passRatio: Double
    ): ClearExtraAction

    fun pickNextQuestion(
        req: QuestionPickRequest,
        query: (excludeIds: Set<String>, onlyWrong: Boolean, missedOnly: Boolean, types: Set<String>) -> String?
    ): QuestionPickResult?

    /** 解析当日有效使用上限分钟数（支持周末 / 节假日独立时长与未来自定义日历规则）。 */
    fun resolveDailyLimitMinutes(configJson: String, dayIndex: Int, isHoliday: Boolean): Int

    fun isSameBoot(recordBoot: Int, recordAtElapsed: Long, currentBoot: Int, elapsed: Long): Boolean
    fun resolveDeadlineLeft(
        recordBoot: Int,
        recordAtElapsed: Long,
        untilElapsed: Long,
        untilWall: Long,
        currentBoot: Int,
        elapsed: Long,
        nowWall: Long
    ): Long
}

data class AiPromptRequest(
    val count: Int,
    val topic: String,
    val subject: String,
    val level: String,
    val types: List<String>,
    val difficulty: String,
    val extra: String,
    val withTip: Boolean,
    val weakQuestions: List<Pair<String, String>>
)

data class EdgeTtsConfig(
    val host: String,
    val trustedToken: String,
    val chromiumVersion: String,
    val userAgent: String,
    val origin: String,
    val outputFormat: String,
    val voices: List<String>
)

data class DailyReportChild(
    val name: String,
    val answered: Int,
    val correct: Int,
    val accuracy: Int,
    val rounds: Int,
    val watchMinutes: Double,
    val dailyLimitMinutes: Int,
    val wrongCount: Int,
    val dueCount: Int,
    val streakDays: Int,
    val pendingReviews: Int
)

data class DailyReportInput(
    val date: String,
    val device: String,
    val children: List<DailyReportChild>
)

/** AI 服务商/提示词/容错、微软 Edge TTS 协议参数与学习日报格式化策略。 */
interface ServiceProtocolPolicy {
    fun aiProvidersJson(): String
    fun aiGeneratePrompts(req: AiPromptRequest): Pair<String, String>
    fun applyAiRequestFallback(bodyJson: String, error: String?): Pair<String, String>?
    fun localizeAiError(code: Int, rawDetail: String?): String
    fun extractAiErrorDetail(text: String): String
    fun extractAiJsonObject(text: String): String?

    fun edgeTtsConfig(): EdgeTtsConfig
    fun defaultEdgeVoice(language: String): String
    fun resolveEdgeVoice(text: String, configuredVoice: String, language: String): String
    fun buildEdgeConfigMessage(ts: String): String
    fun buildEdgeSsmlMessage(reqId: String, ts: String, chosenVoice: String, rateStr: String, text: String): String
    fun escapeXml(s: String): String

    fun detectReportChannel(rawUrl: String): String
    fun renderReportText(report: DailyReportInput, markdown: Boolean): String
    fun buildReportPayloadJson(channel: String, report: DailyReportInput): String
    fun verifyReportResponse(channel: String, httpCode: Int, responseBody: String): String?
    fun shouldTriggerReportPush(
        enabled: Boolean,
        hasUrl: Boolean,
        nowHour: Int,
        nowMinute: Int,
        targetHour: Int,
        targetMinute: Int,
        todayKey: String,
        lastSentDay: String,
        retryDay: String,
        retryCount: Int,
        nowElapsed: Long,
        nextRetryAt: Long
    ): Boolean
}
