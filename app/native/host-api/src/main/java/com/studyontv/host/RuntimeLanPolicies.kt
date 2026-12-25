package com.studyontv.host

/** 局域网 API 鉴权裁决请求。 */
data class LanAccessCheckRequest(
    val method: String,
    val path: String,
    val isDevice: Boolean,
    val isParent: Boolean,
    val hasIntegration: Boolean,
    val integrationRead: Boolean,
    val integrationControl: Boolean
)

/** 局域网 API 拒绝裁决；返回 null 表示放行。 */
data class LanAccessDecision(
    val statusCode: Int,
    val errorCode: String,
    val message: String = ""
)

/** 孩子切换验密裁决请求。 */
data class ChildSwitchRequest(
    val targetId: String,
    val activeId: String,
    val isParent: Boolean,
    val targetHasPin: Boolean,
    val pin: String?,
    val requirePinForActive: Boolean = false
)

/** 孩子切换验密裁决结果。 */
data class ChildSwitchDecisionData(
    val allowed: Boolean,
    val errorCode: String = "",
    val message: String = ""
)

/**
 * 可热更的认证策略、局域网访问控制与路由拦截契约（hostApi = 5）。
 * 宿主 `LanServer` 仅保留底层 ServerSocket 监听壳与应急回退路由（POST /api/runtime/rollback），
 * 鉴权参数、CORS、三类令牌路由规则、孩子切换验密与全量 `/api/` 前置拦截均由热更内核接管。
 */
interface LanServerPolicy {
    // 1. AdminAuth 密码与会话策略
    fun lockoutDurationMs(cumulativeFailures: Int): Long
    fun sessionTtlMs(remember: Boolean): Long
    fun recentlyVerifiedWindowMs(): Long
    fun maxRememberedSessions(): Int
    /** 返回 null 表示密码格式合法，否则返回面向家长的错误提示。 */
    fun validatePassword(password: String): String?

    // 2. LanAccessPolicy 访问控制与限流策略
    fun allowedCorsOrigin(origin: String?): String?
    fun isPublicApi(method: String, path: String): Boolean
    fun isDeviceRouteAllowed(method: String, path: String): Boolean
    fun integrationRequiredScope(method: String, path: String): String?
    fun checkApiAccess(request: LanAccessCheckRequest): LanAccessDecision?
    fun maxRequestBodyBytes(path: String, isPublicApi: Boolean, isParent: Boolean, isDevice: Boolean): Long
    fun evaluateChildSwitch(
        request: ChildSwitchRequest,
        verifyChildPin: (String) -> Boolean,
        verifyParentPassword: (String) -> Boolean
    ): ChildSwitchDecisionData
    fun formatSyncSuccessMessage(scopes: Set<String>, mode: String, syncedQuestions: Int, totalQuestions: Int): String

    // 3. LanServer 全量 `/api/` 前置路由拦截（在宿主内置路由之前执行，返回 null 表示交回宿主继续分发）
    fun interceptApi(request: RuntimeApiRequest): RuntimeApiResponse? = null
}
