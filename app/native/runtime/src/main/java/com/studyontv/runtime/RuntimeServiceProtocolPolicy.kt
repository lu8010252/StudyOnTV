package com.studyontv.runtime

import com.studyontv.host.AiPromptRequest
import com.studyontv.host.DailyReportInput
import com.studyontv.host.EdgeTtsConfig
import com.studyontv.host.ServiceProtocolPolicy

internal class RuntimeServiceProtocolPolicy : ServiceProtocolPolicy {
    override fun aiProvidersJson(): String = RuntimeAiProtocol.providersJson()
    override fun aiGeneratePrompts(req: AiPromptRequest): Pair<String, String> = RuntimeAiProtocol.generatePrompts(req)
    override fun applyAiRequestFallback(bodyJson: String, error: String?): Pair<String, String>? =
        RuntimeAiProtocol.applyRequestFallback(bodyJson, error)
    override fun localizeAiError(code: Int, rawDetail: String?): String = RuntimeAiProtocol.localizeError(code, rawDetail)
    override fun extractAiErrorDetail(text: String): String = RuntimeAiProtocol.extractErrorDetail(text)
    override fun extractAiJsonObject(text: String): String? = RuntimeAiProtocol.extractJsonObject(text)

    override fun edgeTtsConfig(): EdgeTtsConfig = RuntimeMessagingProtocol.edgeTtsConfig()
    override fun defaultEdgeVoice(language: String): String = RuntimeMessagingProtocol.defaultEdgeVoice(language)
    override fun resolveEdgeVoice(text: String, configuredVoice: String, language: String): String =
        RuntimeMessagingProtocol.resolveEdgeVoice(text, configuredVoice, language)
    override fun buildEdgeConfigMessage(ts: String): String = RuntimeMessagingProtocol.buildEdgeConfigMessage(ts)
    override fun buildEdgeSsmlMessage(reqId: String, ts: String, chosenVoice: String, rateStr: String, text: String): String =
        RuntimeMessagingProtocol.buildEdgeSsmlMessage(reqId, ts, chosenVoice, rateStr, text)
    override fun escapeXml(s: String): String = RuntimeMessagingProtocol.escapeXml(s)

    override fun detectReportChannel(rawUrl: String): String = RuntimeMessagingProtocol.detectReportChannel(rawUrl)
    override fun renderReportText(report: DailyReportInput, markdown: Boolean): String =
        RuntimeMessagingProtocol.renderReportText(report, markdown)
    override fun buildReportPayloadJson(channel: String, report: DailyReportInput): String =
        RuntimeMessagingProtocol.buildReportPayloadJson(channel, report)
    override fun verifyReportResponse(channel: String, httpCode: Int, responseBody: String): String? =
        RuntimeMessagingProtocol.verifyReportResponse(channel, httpCode, responseBody)
    override fun shouldTriggerReportPush(
        enabled: Boolean, hasUrl: Boolean, nowHour: Int, nowMinute: Int,
        targetHour: Int, targetMinute: Int, todayKey: String, lastSentDay: String,
        retryDay: String, retryCount: Int, nowElapsed: Long, nextRetryAt: Long
    ): Boolean = RuntimeMessagingProtocol.shouldTriggerReportPush(
        enabled, hasUrl, nowHour, nowMinute, targetHour, targetMinute,
        todayKey, lastSentDay, retryDay, retryCount, nowElapsed, nextRetryAt
    )
}
