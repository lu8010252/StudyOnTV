package com.studyontv.runtime

import com.studyontv.host.ChildSwitchDecisionData
import com.studyontv.host.ChildSwitchRequest
import com.studyontv.host.HostBridge
import com.studyontv.host.LanAccessCheckRequest
import com.studyontv.host.LanAccessDecision
import com.studyontv.host.LanServerPolicy
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import java.net.URI
import java.util.Locale

/**
 * 热更内核默认的认证规则、局域网三类令牌隔离、CORS 与路由拦截实现。
 * 随主包内置作为离线兜底，也可通过 `runtime-v*` 原地热更新，无需重装主包。
 */
internal class RuntimeLanPolicy(
    private val bridgeProvider: () -> HostBridge? = { null },
    private val accessControl: com.studyontv.host.AccessControlPolicy? = null
) : LanServerPolicy {
    override fun interceptApi(request: RuntimeApiRequest): RuntimeApiResponse? =
        RuntimeRecentApps.interceptApps(request, bridgeProvider(), accessControl)
            ?: RuntimeQuestionFilter.intercept(request, bridgeProvider())
            ?: RuntimeWrongBook.intercept(request, bridgeProvider())
            ?: RuntimeConfigCompat.intercept(request, bridgeProvider())
    override fun lockoutDurationMs(cumulativeFailures: Int): Long = when {
        cumulativeFailures < 5 || cumulativeFailures % 5 != 0 -> 0L
        cumulativeFailures == 5 -> 60_000L
        cumulativeFailures == 10 -> 120_000L
        else -> 300_000L
    }

    override fun sessionTtlMs(remember: Boolean): Long =
        if (remember) 30L * 24 * 60 * 60 * 1000L else 12L * 60 * 60 * 1000L

    override fun recentlyVerifiedWindowMs(): Long = 120_000L

    override fun maxRememberedSessions(): Int = 8

    override fun validatePassword(password: String): String? =
        if (password.length in 6..64) null else "管理密码需要 6–64 位"

    override fun allowedCorsOrigin(origin: String?): String? {
        if (origin == null || origin.isBlank()) return "*"
        val trimmed = origin.trim()
        if (trimmed.equals("null", ignoreCase = true)) return null
        val uri = try { URI(trimmed) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null || (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") || uri.rawQuery != null || uri.rawFragment != null) {
            return null
        }
        val host = uri.host?.lowercase(Locale.US)?.removeSurrounding("[", "]") ?: return null
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan")) {
            return trimmed
        }
        return if (isPrivateIpv4Literal(host)) trimmed else null
    }

    override fun isPublicApi(method: String, path: String): Boolean =
        path == "/api/hello" ||
            (path == "/api/auth" && method == "POST") ||
            (method == "GET" && path.startsWith(MEDIA_PREFIX))

    override fun isDeviceRouteAllowed(method: String, path: String): Boolean = when {
        path.startsWith("/api/runtime-ext/device/") -> true
        method == "GET" && (path == "/api/state" || path == "/api/learning/state") -> true
        method == "POST" && path in DEVICE_POST_ROUTES -> true
        else -> false
    }

    override fun integrationRequiredScope(method: String, path: String): String? = when {
        method == "GET" && path in INTEGRATION_READ_ROUTES -> "read"
        method == "POST" && path in INTEGRATION_CONTROL_ROUTES -> "control"
        else -> null
    }

    override fun checkApiAccess(request: LanAccessCheckRequest): LanAccessDecision? {
        if (!request.path.startsWith("/api/") || isPublicApi(request.method, request.path)) return null
        if (!request.isDevice && !request.isParent && !request.hasIntegration) {
            return LanAccessDecision(401, "unauthorized")
        }
        if (request.hasIntegration && !request.isDevice && !request.isParent) {
            val scope = integrationRequiredScope(request.method, request.path)
                ?: return LanAccessDecision(403, "forbidden", "这个接口需要家长登录")
            if ((scope == "read" && !request.integrationRead) || (scope == "control" && !request.integrationControl)) {
                return LanAccessDecision(403, "forbidden", "集成令牌没有这个权限")
            }
        }
        if (request.isDevice && !request.isParent && !request.hasIntegration &&
            !isDeviceRouteAllowed(request.method, request.path)
        ) {
            return LanAccessDecision(403, "forbidden")
        }
        return null
    }

    override fun maxRequestBodyBytes(path: String, isPublicApi: Boolean, isParent: Boolean, isDevice: Boolean): Long = when {
        !path.startsWith("/api/") || isPublicApi -> MAX_UNAUTH_BODY
        isParent -> MAX_PARENT_BODY
        isDevice -> MAX_DEVICE_BODY
        else -> MAX_INTEGRATION_BODY
    }

    override fun evaluateChildSwitch(
        request: ChildSwitchRequest,
        verifyChildPin: (String) -> Boolean,
        verifyParentPassword: (String) -> Boolean
    ): ChildSwitchDecisionData {
        val needPin = !request.isParent && request.targetHasPin &&
            (request.targetId != request.activeId || request.requirePinForActive)
        if (!needPin) return ChildSwitchDecisionData(allowed = true)
        val candidate = request.pin?.trim().orEmpty()
        if (candidate.isEmpty()) {
            return ChildSwitchDecisionData(false, "child_pin_required", "请输入该孩子的切换密码")
        }
        if (verifyChildPin(candidate) || verifyParentPassword(candidate)) {
            return ChildSwitchDecisionData(allowed = true)
        }
        return ChildSwitchDecisionData(false, "child_pin_invalid", "切换密码错误，请重试")
    }

    override fun formatSyncSuccessMessage(
        scopes: Set<String>,
        mode: String,
        syncedQuestions: Int,
        totalQuestions: Int
    ): String {
        val parts = mutableListOf<String>()
        if ("config" in scopes) parts.add("学习计划")
        if ("questions" in scopes) {
            val modeLabel = if (mode == "replace") "覆盖" else "合并"
            val count = if (mode == "replace") totalQuestions else syncedQuestions
            parts.add("题库（$modeLabel ${count} 题）")
        }
        if ("speech" in scopes) parts.add("朗读设置")
        if ("grading" in scopes) parts.add("AI 模型配置")
        return if (parts.isEmpty()) "同步完成" else "已同步" + parts.joinToString("、")
    }

    private fun isPrivateIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0..3) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' }) return false
            val v = p.toIntOrNull() ?: return false
            if (v !in 0..255) return false
            octets[i] = v
        }
        return octets[0] == 10 ||
            octets[0] == 127 ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 169 && octets[1] == 254)
    }

    companion object {
        private const val MEDIA_PREFIX = "/api/media/"
        private const val MAX_PARENT_BODY = 24_000_000L
        private const val MAX_DEVICE_BODY = 3_000_000L
        private const val MAX_INTEGRATION_BODY = 65_536L
        private const val MAX_UNAUTH_BODY = 4_096L

        private val DEVICE_POST_ROUTES = setOf(
            "/api/children/switch",
            "/api/quiz/start",
            "/api/quiz/answer",
            "/api/quiz/continue",
            "/api/quiz/review",
            "/api/quiz/skip",
            "/api/quiz/memorized",
            "/api/quiz/rate",
            "/api/event"
        )
        private val INTEGRATION_READ_ROUTES = setOf("/api/state", "/api/device", "/api/coverage", "/api/analytics")
        private val INTEGRATION_CONTROL_ROUTES = setOf("/api/remote", "/api/reminder")
    }
}
