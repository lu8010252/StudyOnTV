package com.studyontv.tv

import com.studyontv.host.ChildSwitchRequest
import com.studyontv.host.LanAccessCheckRequest
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

/**
 * 局域网 HTTP 服务的访问控制与编解码入口：
 * 路径解码与精确读包留在宿主，CORS、三类令牌隔离、公开接口、请求体上限、孩子切换验密与文案全部委托热更内核（含内置兜底）。
 */
internal object LanAccessPolicy {
    /** 按 RFC 3986 路径段规则解码 UTF-8 百分号编码（保留字面 `+`，拒绝非法 `%` 序列）。 */
    fun decodePathSegment(raw: String): String {
        if ('%' !in raw) return raw
        val out = ByteArrayOutputStream(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%') {
                require(i + 2 < raw.length) { "路径参数编码无效" }
                val hi = Character.digit(raw[i + 1], 16)
                val lo = Character.digit(raw[i + 2], 16)
                require(hi in 0..15 && lo in 0..15) { "路径参数编码无效" }
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                if (ch.code < 0x80) out.write(ch.code)
                else out.write(ch.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** 严格按 Content-Length 读取完整请求体；若客户端中途断连导致 EOF 则抛 EOFException 中止请求。 */
    fun readExactBody(input: InputStream, length: Int): String {
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n < 0) throw EOFException("请求体未接收完整（已读 $read / $length 字节）")
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    fun allowedCorsOrigin(origin: String?): String? =
        RuntimeManager.withFallback { it.lan.allowedCorsOrigin(origin) }

    fun isPublicApi(method: String, path: String): Boolean =
        RuntimeManager.withFallback { it.lan.isPublicApi(method, path) }

    fun isDeviceRouteAllowed(method: String, path: String): Boolean =
        RuntimeManager.withFallback { it.lan.isDeviceRouteAllowed(method, path) }

    fun maxRequestBodyBytes(path: String, isPublicApi: Boolean, isParent: Boolean, isDevice: Boolean): Long =
        RuntimeManager.withFallback { it.lan.maxRequestBodyBytes(path, isPublicApi, isParent, isDevice) }

    /** 解析可选 pin 字段：未传或 null 返回 null（不改动）；传 "" 表示清空；非空返回字符串。 */
    fun extractOptionalPin(input: JSONObject): String? =
        if (input.has("pin") && !input.isNull("pin")) input.optString("pin", "") else null

    fun evaluateChildSwitch(
        targetId: String,
        activeId: String,
        isParent: Boolean,
        targetHasPin: Boolean,
        pin: String?,
        verifyChildPin: (String) -> Boolean,
        verifyParentPassword: (String) -> Boolean,
        requirePinForActive: Boolean = false
    ): LanServer.Companion.ChildSwitchDecision {
        val res = RuntimeManager.withFallback {
            it.lan.evaluateChildSwitch(
                ChildSwitchRequest(targetId, activeId, isParent, targetHasPin, pin, requirePinForActive),
                verifyChildPin,
                verifyParentPassword
            )
        }
        return LanServer.Companion.ChildSwitchDecision(res.allowed, res.errorCode, res.message)
    }

    /** 统一 `/api/` 接口鉴权裁决：返回 `null` 表示放行；否则返回 `(httpStatus, message)`。 */
    fun checkApiAccess(
        method: String,
        path: String,
        deviceAccess: Boolean,
        parent: Boolean,
        integration: IntegrationAuth.Scope?
    ): Pair<Int, String>? {
        val decision = RuntimeManager.withFallback {
            it.lan.checkApiAccess(
                LanAccessCheckRequest(
                    method = method,
                    path = path,
                    isDevice = deviceAccess,
                    isParent = parent,
                    hasIntegration = integration != null,
                    integrationRead = integration?.read == true,
                    integrationControl = integration?.control == true
                )
            )
        } ?: return null
        return decision.statusCode to decision.message.ifEmpty { decision.errorCode }
    }

    fun formatSyncSuccessMessage(
        scopes: Set<String>,
        mode: String,
        syncedQuestions: Int,
        totalQuestions: Int
    ): String = RuntimeManager.withFallback {
        it.lan.formatSyncSuccessMessage(scopes, mode, syncedQuestions, totalQuestions)
    }
}
