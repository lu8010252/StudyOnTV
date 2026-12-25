package com.studyontv.runtime

import com.studyontv.host.AccessControlPolicy
import com.studyontv.host.AccessibilityPolicy
import com.studyontv.host.GatePolicy
import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.LanServerPolicy
import com.studyontv.host.LearningPolicy
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import com.studyontv.host.RuntimeModule
import com.studyontv.host.ServiceProtocolPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * 热更内核入口：同时打进主包 APK 作为离线兜底，以及独立热更包 `com.studyontv.runtime`。
 */
class RuntimeEntryImpl : RuntimeModule {
    override val runtimeVersion: String = BuildConfig.RUNTIME_VERSION
    override val runtimeCode: Int = BuildConfig.RUNTIME_CODE
    override fun hostApiVersion(): Int = BuildConfig.HOST_API_VERSION

    @Volatile private var bridge: HostBridge? = null

    private val gatePolicy = RuntimeGatePolicy { bridge }
    override val accessControl: AccessControlPolicy = RuntimeAccessControlPolicy { bridge }
    override val accessibility: AccessibilityPolicy = RuntimeAccessibilityPolicy(accessControl)
    override val gate: GatePolicy = gatePolicy
    override val learning: LearningPolicy = RuntimeLearningPolicy()
    override val protocols: ServiceProtocolPolicy = RuntimeServiceProtocolPolicy()
    override val lan: LanServerPolicy = RuntimeLanPolicy({ bridge }, accessControl)

    override fun onStart(bridge: HostBridge) {
        this.bridge = bridge
        gatePolicy.resetState()
        RuntimeRecentApps.resetInMemoryState()
        RuntimeAppDailyLimits.resetInMemoryState()
        RuntimeRemoteRelay.start(bridge)
        RuntimeDictation.startRuntime(bridge)
        bridge.log("info", "Runtime", "runtime policy started: ${describe(bridge.env)}")
    }

    override fun onStop() {
        gatePolicy.resetState()
        RuntimeRecentApps.resetInMemoryState()
        RuntimeAppDailyLimits.resetInMemoryState()
        RuntimeDictation.stopRuntime()
        RuntimeRemoteRelay.stop()
        bridge = null
    }

    override fun onEvent(type: String, payloadJson: String) {
        when (type) {
            "screen_changed" -> {
                val awake = try { JSONObject(payloadJson).optBoolean("awake", true) } catch (_: Exception) { true }
                RuntimeAppDailyLimits.onScreenChanged(awake)
            }
            "day_changed" -> {
                val dayStart = try { JSONObject(payloadJson).optLong("dayStart", 0L) } catch (_: Exception) { 0L }
                RuntimeAppDailyLimits.onDayChanged(bridge, dayStart)
            }
        }
    }

    override fun handleApi(request: RuntimeApiRequest): RuntimeApiResponse? {
        RuntimeRemoteRelay.handleApi(request, bridge)?.let { return it }
        RuntimeDictation.handleApi(request, bridge)?.let { return it }
        if (request.method == "GET" && (
                request.path == "/api/runtime-ext/info" ||
                    request.path == "/api/runtime-ext/device/info" ||
                    request.path == "/api/runtime-ext/parent/info"
                )
        ) {
            val payload = JSONObject()
                .put("runtimeVersion", runtimeVersion)
                .put("runtimeCode", runtimeCode)
                .put("hostApi", hostApiVersion())
                .put(
                    "capabilities",
                    JSONArray(
                        listOf(
                            "accessibility", "gate", "gateTick", "accessControl", "learning",
                            "aiProtocol", "edgeTts", "dailyReport", "apiHook",
                            "storage", "net", "websocket", "localApi", "control",
                            "bridge", "events", "typeMix", "weekendQuota",
                            "lanAuth", "lanRouteIntercept", "dictation", "appDailyLimits"
                        )
                    )
                )
            return RuntimeApiResponse(200, payload.toString())
        }
        return null
    }

    override fun handleBridge(action: String, payloadJson: String): String? {
        if (action == "ping") {
            return JSONObject()
                .put("ok", true)
                .put("runtimeVersion", runtimeVersion)
                .put("runtimeCode", runtimeCode)
                .put("hostApi", hostApiVersion())
                .toString()
        }
        return null
    }

    override fun describe(env: HostEnv): String =
        "runtime=$runtimeVersion($runtimeCode) host=${env.flavor}/${env.versionName}(${env.versionCode}) api=${hostApiVersion()}"
}
