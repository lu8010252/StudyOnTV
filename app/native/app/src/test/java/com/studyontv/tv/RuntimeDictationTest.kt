package com.studyontv.tv

import com.studyontv.host.GateTickInput
import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.runtime.RuntimeDictation
import com.studyontv.runtime.RuntimeEntryImpl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuntimeDictationTest {

    private class FakeBridge(
        override val env: HostEnv = HostEnv("tv", "0.7.4", 83, localOnly = true, debug = false),
        var foreground: String = "com.studyontv.tv",
        var hasGate: Boolean = false,
        var launchOk: Boolean = true
    ) : HostBridge {
        val spoken = mutableListOf<Pair<String, String>>()
        val kv = mutableMapOf<String, String>()
        val launched = mutableListOf<String>()
        var refreshCalls = 0

        override fun log(level: String, tag: String, message: String) {}
        override fun configJson(): String = "{}"
        override fun isTv(): Boolean = env.flavor == "tv"
        override fun showGate(reason: String): Boolean = false
        override fun hideGates() {}
        override fun refreshGateNow() { refreshCalls++ }
        override fun kvGet(key: String, childScoped: Boolean): String = kv[key].orEmpty()
        override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean {
            kv[key] = value
            return true
        }
        override fun deviceSnapshotJson(): String = JSONObject()
            .put("foreground", foreground)
            .put("hasGate", hasGate)
            .toString()

        override fun performControlAction(action: String, payloadJson: String): String {
            if (action == "launch_app") {
                val pkg = JSONObject(payloadJson).optString("packageName")
                launched.add(pkg)
                return JSONObject().put("ok", launchOk).toString()
            }
            return JSONObject().put("ok", false).toString()
        }

        override fun speak(text: String, language: String) {
            spoken.add(text to language)
        }
    }

    private val scheduled = ArrayDeque<Pair<Long, Runnable>>()
    private var nowMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        RuntimeDictation.resetForTest()
        scheduled.clear()
        nowMs = 1_700_000_000_000L
        RuntimeDictation.clockMs = { nowMs }
        RuntimeDictation.schedulerOverride = { delayMs, task ->
            val pair = delayMs to task
            scheduled.addLast(pair)
            val cancel: () -> Unit = { scheduled.remove(pair) }
            cancel
        }
    }

    @After
    fun tearDown() {
        RuntimeDictation.resetForTest()
    }

    private fun runNextTask() {
        val next = scheduled.removeFirstOrNull() ?: error("no scheduled dictation task")
        nowMs += next.first
        next.second.run()
    }

    private fun req(
        method: String,
        path: String,
        body: String = "",
        isParent: Boolean = false,
        isDevice: Boolean = false
    ) = RuntimeApiRequest(method, path, emptyMap(), body, isParent = isParent, isDevice = isDevice, isLocal = true)

    @Test
    fun hidesAnswersDuringPlaybackAndRevealsOnCompletionWithAutoLanguage() {
        val bridge = FakeBridge()
        val entry = RuntimeEntryImpl()
        entry.onStart(bridge)

        // 设备令牌禁止调用家长控制接口
        val denied = entry.handleApi(req("POST", "/api/runtime-ext/parent/dictation/start", "{}", isDevice = true))
        assertEquals(403, denied?.statusCode)

        val startBody = JSONObject()
            .put("items", JSONArray(listOf("apple", "床前明月光，疑是地上霜。")))
            .put("repeatCount", 2)
            .put("intervalSeconds", 5)
            .put("language", "auto")
            .toString()
        val started = entry.handleApi(req("POST", "/api/runtime-ext/parent/dictation/start", startBody, isParent = true))
        assertEquals(200, started?.statusCode)

        // 听写中：设备端只拿到进度，answers 必须为空（盲听防偷看不变量）
        val blindBeforeSpeak = JSONObject(
            entry.handleApi(req("GET", "/api/runtime-ext/device/dictation", isDevice = true))!!.jsonBody
        )
        assertEquals("playing", blindBeforeSpeak.getString("state"))
        assertEquals(2, blindBeforeSpeak.getInt("total"))
        assertEquals(0, blindBeforeSpeak.getJSONArray("answers").length())
        assertFalse(blindBeforeSpeak.has("currentItem"))

        // 第 1 词读 2 遍（英文自动识别 en-US）
        runNextTask()
        assertEquals(listOf("apple" to "en-US"), bridge.spoken)
        runNextTask()
        assertEquals(2, bridge.spoken.size)
        assertEquals("apple" to "en-US", bridge.spoken[1])

        // 间隔后读第 2 句 2 遍（中文自动识别 zh-CN）
        runNextTask()
        assertEquals("床前明月光，疑是地上霜。" to "zh-CN", bridge.spoken[2])
        runNextTask()
        assertEquals("床前明月光，疑是地上霜。" to "zh-CN", bridge.spoken[3])

        // 最后一项写完后自动切到 answers，此时才返回完整编号答案
        runNextTask()
        val done = JSONObject(
            entry.handleApi(req("GET", "/api/runtime-ext/device/dictation", isDevice = true))!!.jsonBody
        )
        assertEquals("answers", done.getString("state"))
        val answers = done.getJSONArray("answers")
        assertEquals(2, answers.length())
        assertEquals("apple", answers.getString(0))
        assertEquals("床前明月光，疑是地上霜。", answers.getString(1))

        // 历史词表已写入孩子隔离 KV，家长下次拉取可复用
        val parentView = JSONObject(
            entry.handleApi(req("GET", "/api/runtime-ext/parent/dictation", isParent = true))!!.jsonBody
        )
        assertEquals(2, parentView.getJSONArray("lastItems").length())
    }

    @Test
    fun supportsPauseResumeManualModeAndGateFallbackWhenLauncherHidden() {
        val bridge = FakeBridge(foreground = "com.example.video", hasGate = false, launchOk = false)
        val entry = RuntimeEntryImpl()
        entry.onStart(bridge)

        val startBody = JSONObject()
            .put("rawText", "hello, world\n你好，世界")
            .put("repeatCount", 1)
            .put("intervalSeconds", 0)
            .put("language", "auto")
            .toString()
        entry.handleApi(req("POST", "/api/runtime-ext/parent/dictation/start", startBody, isParent = true))

        // 后台无法拉起主界面时自动启用悬浮/全屏学习页兜底，且不计观看时长
        assertEquals(listOf("com.studyontv.tv"), bridge.launched)
        assertTrue(bridge.refreshCalls >= 1)
        val tick = entry.gate.evaluateTick(
            GateTickInput(
                awake = true,
                monitoring = true,
                ownForeground = false,
                isTv = true,
                pkg = "com.example.video",
                ownPackage = "com.studyontv.tv",
                whitelistedNow = false,
                isExempt = false,
                isExemptNonSettings = false,
                isLauncher = false,
                launcherPlaying = false,
                isTransient = false,
                trafficAssistPlaying = false,
                free = true,
                settingsBlocked = false,
                appRestricted = false,
                reason = "",
                pendingFeedback = false,
                practiceMode = false,
                hasGate = false
            )
        )
        assertEquals("dictation", tick.gateReason)
        assertTrue(tick.gateExpectedNow)
        assertFalse(tick.wasUsing)
        assertFalse(tick.shouldHideGate)

        // 读第 1 项并进入手动等待态
        runNextTask()
        runNextTask()
        val waiting = JSONObject(
            entry.handleApi(req("GET", "/api/runtime-ext/device/dictation", isDevice = true))!!.jsonBody
        )
        assertTrue(waiting.getBoolean("waitingManual"))
        assertEquals(0, waiting.getJSONArray("answers").length())

        // 暂停取消待执行任务，答案依然隐藏
        entry.handleApi(
            req("POST", "/api/runtime-ext/parent/dictation/control", """{"action":"pause"}""", isParent = true)
        )
        val paused = JSONObject(
            entry.handleApi(req("GET", "/api/runtime-ext/device/dictation", isDevice = true))!!.jsonBody
        )
        assertEquals("paused", paused.getString("state"))
        assertEquals(0, paused.getJSONArray("answers").length())

        // 恢复后设备端手动切下一项，再到最后一项结束展示答案
        entry.handleApi(
            req("POST", "/api/runtime-ext/parent/dictation/control", """{"action":"resume"}""", isParent = true)
        )
        runNextTask()
        runNextTask()
        entry.handleApi(
            req("POST", "/api/runtime-ext/device/dictation/action", """{"action":"next"}""", isDevice = true)
        )
        runNextTask()
        assertEquals("你好，世界" to "zh-CN", bridge.spoken.last())
        runNextTask()
        val revealed = JSONObject(
            entry.handleApi(
                req("POST", "/api/runtime-ext/device/dictation/action", """{"action":"next"}""", isDevice = true)
            )!!.jsonBody
        )
        assertEquals("answers", revealed.getString("state"))
        assertEquals(2, revealed.getJSONArray("answers").length())

        // 设备端关闭听写后兜底锁屏自动解除
        val closed = JSONObject(
            entry.handleApi(
                req("POST", "/api/runtime-ext/device/dictation/action", """{"action":"close"}""", isDevice = true)
            )!!.jsonBody
        )
        assertEquals("idle", closed.getString("state"))
        assertFalse(RuntimeDictation.needsGateOverlay())
    }

    @Test
    fun parsesSingleLineWordListsAndPreservesInSentenceCommas() {
        assertEquals(listOf("苹果", "香蕉", "橘子"), RuntimeDictation.parseItems("苹果、香蕉、橘子"))
        assertEquals(listOf("apple", "banana", "orange"), RuntimeDictation.parseItems("apple, banana, orange"))
        assertEquals(listOf("Hello, how are you?"), RuntimeDictation.parseItems("Hello, how are you?"))
        assertEquals(
            listOf("床前明月光，疑是地上霜。", "举头望明月，低头思故乡。"),
            RuntimeDictation.parseItems("床前明月光，疑是地上霜。\n举头望明月，低头思故乡。")
        )
        assertNotNull(RuntimeDictation.estimateSpeakMs("apple"))
    }
}
