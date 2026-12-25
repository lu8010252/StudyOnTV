package com.studyontv.runtime

import com.studyontv.host.AiPromptRequest
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** AI 服务商预设、出题提示词、请求降级、错误本地化与 JSON 提取，随 runtime-v* 热更生效。 */
internal object RuntimeAiProtocol {
    private val thinkBlockRe = Regex("(?is)<(think|thinking)\\b[^>]*>.*?</\\1>")
    private val fenceBlockRe = Regex("(?s)```(?:json|JSON)?\\s*(.*?)\\s*```")
    private val maxTokensRangeBracketRe = Regex("""\[\s*\d+\s*,\s*(\d+)\s*]""")
    private val maxTokensCeilingRe = Regex("""(?:<=|at most|maximum(?:\s+allowed)?(?:\s+is)?|less than or equal to|up to|limit(?:\s+of)?|not exceed|exceeds?)\s*(\d+)""")
    private val maxTokensBetweenRe = Regex("""between\s+\d+\s+and\s+(\d+)""")

    fun providersJson(): String = JSONArray().apply {
        fun p(id: String, name: String, base: String, model: String, vision: String = "", note: String = "", keyUrl: String = "") = put(
            JSONObject().put("id", id).put("name", name).put("baseUrl", base).put("model", model)
                .put("visionModel", vision).put("note", note).put("keyUrl", keyUrl)
        )
        p("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-flash", "deepseek-flash", "性价比高，支持文字与手写图片（开启“模型支持图像”）", "https://platform.deepseek.com/api_keys")
        p("dashscope", "阿里云百炼（通义千问）", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen3.8-flash", "qwen3.8-flash", "", "https://bailian.console.aliyun.com/?apiKey=1")
        p("zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4.7-flash", "glm-4.6v-flash", "有免费模型", "https://open.bigmodel.cn/usercenter/apikeys")
        p("moonshot", "月之暗面 Kimi", "https://api.moonshot.cn/v1", "kimi-k3.1-pro", "kimi-k3.1-pro", "", "https://platform.moonshot.cn/console/api-keys")
        p("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen3-8B", "Qwen/Qwen3-VL-8B-Instruct", "", "https://cloud.siliconflow.cn/account/ak")
        p("volcengine", "火山方舟（豆包）", "https://ark.cn-beijing.volces.com/api/v3", "doubao-seed-2-1-lite-260915", "doubao-seed-2-1-lite-260915", "模型名填写模型 ID（如 doubao-seed-2-1-lite-260915）；也兼容推理接入点 ID", "https://console.volcengine.com/ark")
        p("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-6-luna", "openai/gpt-6-luna", "", "https://openrouter.ai/keys")
        p("openai", "OpenAI", "https://api.openai.com/v1", "gpt-6-luna", "gpt-6-luna", "", "https://platform.openai.com/api-keys")
        p("ollama", "本地 Ollama / LM Studio", "http://192.168.1.10:11434/v1", "qwen3:8b", "qwen3-vl:8b", "局域网内的电脑，地址改成那台电脑的 IP；无需 API Key")
        p("custom", "自定义（OpenAI 兼容）", "", "", "")
    }.toString()

    fun generatePrompts(req: AiPromptRequest): Pair<String, String> {
        val labels = mapOf("single" to "单选", "multiple" to "多选", "boolean" to "判断", "text" to "填空", "subjective" to "主观题")
        val system = """你是认真出题的中小学老师。只返回 JSON，不要 Markdown 代码块，不要解释。
格式：{\"items\":[{\"type\":\"single\",\"q\":\"题干\",\"a\":[\"选项\",\"选项\"],\"k\":1,\"difficulty\":2,\"tip\":\"解析\"}]}
type 只能是：single（单选，答案用 k 表示正确选项下标）、multiple（多选，用 correctIndices 数组）、boolean（判断，a 固定为 [\"正确\",\"错误\"]，k 为 0 或 1）、text（填空，用 answers 数组给出可接受答案）、subjective（主观题，用 modelAnswer 和 rubric）。
每题必须有 q、type、difficulty（1-5）和完整答案；解析放在 tip，没有就填空字符串。题干和选项不要使用 HTML。
涉及数学、物理、化学公式时，优先使用标准 LaTeX 语法（行内公式用 $...$，独立公式用 $$...$$，JSON 字符串中反斜杠需双写如 \\frac{1}{2}）；填空题 answers 仍给出学生可直接键入的纯文本答案（如 "1/2"、"3"）。"""
        val weakPrompt = if (req.weakQuestions.isEmpty()) "" else buildString {
            append("\n以下是孩子近期出错的原题样本，请深入识别每题背后的核心概念与易错陷阱，")
            append("生成【举一反三同考点变式巩固题】：严禁照抄原题题干或数字，必须换用全新数字、情境或逆向问法检验同一知识点，并在 tip 中写出简明分步解析：\n")
            req.weakQuestions.forEachIndexed { idx, (qText, tipText) ->
                append("${idx + 1}. 错题：").append(qText)
                if (tipText.isNotEmpty()) append("（原题解析：").append(tipText).append("）")
                append('\n')
            }
        }
        val difficultyDesc = if (req.difficulty == "mixed") "由易到难混合" else "${req.difficulty} 星"
        val scopeHint = listOfNotNull(
            req.subject.takeIf { it.isNotEmpty() }?.let { "科目：$it" },
            req.level.takeIf { it.isNotEmpty() }?.let { "年级：$it" }
        ).joinToString("，")
        val user = "请出 ${req.count} 道题，范围：${req.topic}。" +
            (if (scopeHint.isNotEmpty()) "$scopeHint。" else "") +
            "题型：${req.types.joinToString("、") { labels[it] ?: it }}。难度：$difficultyDesc。" +
            (if (req.extra.isNotEmpty()) "额外要求：${req.extra}。" else "") +
            (if (!req.withTip) "不需要写解析。" else "每题附清晰易懂的解析。") +
            weakPrompt +
            "只返回 JSON。"
        return system to user
    }

    private fun isMaxTokensRangeError(lower: String): Boolean =
        ("max_tokens" in lower || "max_completion_tokens" in lower) && listOf(
            "range", "exceed", "maximum", "at most", "less than", "<=", "between",
            "too large", "out of", "limit", "invalid max_tokens", "invalid max_completion_tokens"
        ).any { it in lower }

    private fun nextClampedMaxTokens(lower: String, current: Int): Int? {
        val parsed = listOf(maxTokensRangeBracketRe, maxTokensCeilingRe, maxTokensBetweenRe)
            .firstNotNullOfOrNull { re -> re.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        if (parsed != null && parsed in 512 until current) return parsed
        return when {
            current > 8192 -> 8192
            current > 4096 -> 4096
            else -> null
        }
    }

    fun applyRequestFallback(bodyJson: String, error: String?): Pair<String, String>? {
        val message = error.orEmpty()
        if (!message.contains("HTTP 400") && !message.contains("HTTP 422")) return null
        val body = JSONObject(bodyJson)
        val lower = message.lowercase(Locale.US)
        if (isMaxTokensRangeError(lower)) {
            val tokenKey = when {
                body.has("max_tokens") -> "max_tokens"
                body.has("max_completion_tokens") -> "max_completion_tokens"
                else -> null
            } ?: return null
            val clamped = nextClampedMaxTokens(lower, body.optInt(tokenKey, 0)) ?: return null
            body.put(tokenKey, clamped)
            return body.toString() to "clamp $tokenKey → $clamped"
        }
        val reason = when {
            body.has("response_format") && ("response_format" in lower || "json_object" in lower) -> {
                body.remove("response_format"); "without response_format"
            }
            body.has("top_p") && "top_p" in lower -> {
                body.remove("top_p"); "without top_p"
            }
            body.has("max_tokens") && ("max_tokens" in lower || "max_completion_tokens" in lower) -> {
                body.put("max_completion_tokens", body.remove("max_tokens")); "max_tokens → max_completion_tokens"
            }
            else -> return null
        }
        return body.toString() to reason
    }

    fun localizeError(code: Int, rawDetail: String?): String {
        val detail = rawDetail.orEmpty().trim()
        val lower = detail.lowercase(Locale.US)
        return when {
            code == 402 || lower.contains("insufficient balance") || lower.contains("insufficient_quota") || lower.contains("exceeded your current quota") ->
                "账户余额不足，请先到服务商平台充值后再试"
            code == 401 || code == 403 || lower.contains("invalid_api_key") || lower.contains("incorrect api key") || lower.contains("authentication fails") ->
                "API Key 无效或没有权限，请检查密钥是否填写正确"
            code == 404 || lower.contains("model_not_found") || lower.contains("does not exist") ->
                "接口地址或模型名称不存在（HTTP $code），请检查接口地址（如 /v1）与模型名称"
            code == 429 || lower.contains("rate limit") || lower.contains("too many requests") ->
                "请求过于频繁或触发限流，请稍后再试"
            code == 400 && (
                (lower.contains("messages.content.type") && lower.contains("'text'")) ||
                    (lower.contains("image_url") && (lower.contains("not support") || lower.contains("unknown variant") || lower.contains("invalid") || lower.contains("非法"))) ||
                    lower.contains("does not support image") ||
                    lower.contains("vision is not supported")
                ) ->
                "当前所选模型不支持识图，请在 AI 设置里换用视觉模型，或关闭「支持识图（手写批改）」"
            lower.contains("context length") || lower.contains("maximum context") ||
                (lower.contains("token") && lower.contains("limit") && !lower.contains("max_tokens") && !lower.contains("max_completion_tokens")) ->
                "输入内容过长，超出模型单次处理上限，请精简后再试"
            code in listOf(500, 502, 503, 504) || lower.contains("overloaded") || lower.contains("service unavailable") ->
                "AI 服务暂时繁忙（HTTP $code），请稍后再试"
            else -> "服务返回错误（HTTP $code）" + if (detail.isNotEmpty()) "：${detail.take(120)}" else ""
        }
    }

    private fun JSONObject.nonBlankScalar(key: String): String {
        if (isNull(key)) return ""
        val value = opt(key) ?: return ""
        if (value is JSONObject || value is JSONArray) return ""
        return value.toString().trim()
    }

    fun extractErrorDetail(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            val json = JSONObject(trimmed)
            val errorObj = json.optJSONObject("error")
            errorObj?.nonBlankScalar("message").orEmpty()
                .ifBlank { json.nonBlankScalar("message") }
                .ifBlank { json.nonBlankScalar("error") }
                .ifBlank {
                    errorObj?.let {
                        listOf(it.nonBlankScalar("type"), it.nonBlankScalar("code"))
                            .filter(String::isNotEmpty).distinct().joinToString(": ")
                    }.orEmpty()
                }
                .ifBlank { errorObj?.toString()?.takeIf { it != "{}" }?.take(160).orEmpty() }
                .ifBlank { trimmed.take(160) }
        } catch (_: Exception) {
            trimmed.take(160)
        }
    }

    fun extractJsonObject(text: String): String? {
        val stripped = thinkBlockRe.replace(text, "").trim()
        for (match in fenceBlockRe.findAll(stripped)) {
            findFirstJsonObject(match.groupValues[1])?.let { return it }
        }
        return findFirstJsonObject(stripped)
    }

    private fun findFirstJsonObject(input: String): String? {
        var pos = 0
        while (pos < input.length) {
            val start = input.indexOf('{', pos)
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            for (i in start until input.length) {
                val c = input[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) { end = i; break }
                        }
                    }
                }
            }
            if (end > start) {
                val slice = input.substring(start, end + 1)
                try {
                    JSONObject(slice)
                    return slice
                } catch (_: Exception) { }
            }
            pos = start + 1
        }
        return null
    }
}
