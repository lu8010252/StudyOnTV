package com.studyontv.runtime

import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeApiResponse
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 词句听写引擎（随热更内核分发，复用宿主朗读通路，零新增外联）：
 * - 听写进行中（playing / paused）设备端接口绝不返回词句文本，保证屏幕盲听防偷看；
 * - 听写结束进入 answers 状态后才向设备端下发完整编号答案，供孩子对照订正；
 * - 历史词表按当前孩子隔离持久化在运行时 KV 中，家长下次打开可直接续用。
 */
object RuntimeDictation {
    const val STATE_IDLE = "idle"
    const val STATE_PLAYING = "playing"
    const val STATE_PAUSED = "paused"
    const val STATE_ANSWERS = "answers"

    private const val KV_LAST_KEY = "dictation_last"
    private const val MAX_ITEMS = 100
    private const val MAX_ITEM_LENGTH = 120
    private const val PAUSED_EXPIRE_MS = 30L * 60_000L
    private const val ANSWERS_EXPIRE_MS = 60L * 60_000L
    private const val REPEAT_GAP_MS = 2_200L
    private const val LAUNCH_LEAD_IN_MS = 1_400L
    private const val VISIBLE_LEAD_IN_MS = 450L

    private val lock = Any()
    private var executor: ScheduledExecutorService? = null
    private var pendingTask: ScheduledFuture<*>? = null
    @Volatile private var activeBridge: HostBridge? = null

    private var sessionId = 0L
    private var stepToken = 0L
    private var state = STATE_IDLE
    private var items: List<String> = emptyList()
    private var currentIndex = 0
    private var repeatCount = 2
    private var repeatIndex = 0
    private var intervalSeconds = 8
    private var language = "auto"
    private var waitingManual = false
    private var updatedAt = 0L
    @Volatile private var gateFallbackActive = false

    fun needsGateOverlay(): Boolean = gateFallbackActive && state != STATE_IDLE

    /** 可注入时钟与调度器，供纯 JVM 单元测试验证状态机与并发不变量。 */
    var clockMs: () -> Long = { System.currentTimeMillis() }
    var schedulerOverride: ((Long, Runnable) -> (() -> Unit))? = null
    private var overrideCancel: (() -> Unit)? = null

    fun startRuntime(bridge: HostBridge) {
        synchronized(lock) {
            activeBridge = bridge
        }
    }

    fun stopRuntime() {
        val bridgeToRefresh: HostBridge?
        synchronized(lock) {
            cancelScheduledLocked()
            val hadGate = gateFallbackActive
            gateFallbackActive = false
            state = STATE_IDLE
            items = emptyList()
            currentIndex = 0
            repeatIndex = 0
            waitingManual = false
            updatedAt = 0L
            bridgeToRefresh = if (hadGate) activeBridge else null
            activeBridge = null
            executor?.shutdownNow()
            executor = null
        }
        try { bridgeToRefresh?.refreshGateNow() } catch (_: Throwable) { }
    }

    fun resetForTest() {
        synchronized(lock) {
            cancelScheduledLocked()
            sessionId = 0L
            stepToken = 0L
            state = STATE_IDLE
            items = emptyList()
            currentIndex = 0
            repeatCount = 2
            repeatIndex = 0
            intervalSeconds = 8
            language = "auto"
            waitingManual = false
            updatedAt = 0L
            gateFallbackActive = false
            clockMs = { System.currentTimeMillis() }
            schedulerOverride = null
        }
    }

    fun handleApi(request: RuntimeApiRequest, bridge: HostBridge?): RuntimeApiResponse? {
        val path = request.path
        if (!path.startsWith("/api/runtime-ext/parent/dictation") &&
            !path.startsWith("/api/runtime-ext/device/dictation")
        ) return null
        val host = bridge ?: activeBridge ?: return err(503, "runtime_unavailable", "听写服务尚未就绪")

        if (path.startsWith("/api/runtime-ext/parent/dictation")) {
            if (!request.isParent) return err(403, "forbidden", "这个接口需要家长登录")
            return when {
                request.method == "GET" && path == "/api/runtime-ext/parent/dictation" ->
                    ok(parentStateJson(host))
                request.method == "POST" && path == "/api/runtime-ext/parent/dictation/start" ->
                    handleStart(request.body, host)
                request.method == "POST" && path == "/api/runtime-ext/parent/dictation/control" ->
                    handleParentControl(request.body, host)
                else -> err(405, "method_not_allowed", "不支持的请求方式")
            }
        }

        if (!request.isDevice && !request.isParent) return err(403, "forbidden", "拒绝访问")
        return when {
            request.method == "GET" && path == "/api/runtime-ext/device/dictation" ->
                ok(deviceStateJson())
            request.method == "POST" && path == "/api/runtime-ext/device/dictation/action" ->
                handleDeviceAction(request.body, host)
            else -> err(405, "method_not_allowed", "不支持的请求方式")
        }
    }

    /** 解析词句列表：多行输入按行拆分以保留句内逗号；单行词表按顿号/分号/逗号智能拆分。 */
    fun parseItems(rawText: String): List<String> {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val rawList = if (lines.size > 1) {
            lines
        } else {
            val single = lines[0]
            when {
                single.any { it == '、' || it == '；' || it == ';' } ->
                    single.split('、', '；', ';')
                (single.contains('，') || single.contains(',')) && shouldSplitSingleLineByComma(single) ->
                    single.split('，', ',')
                else -> listOf(single)
            }
        }
        return rawList.mapNotNull { part ->
            val cleaned = part.trim().take(MAX_ITEM_LENGTH)
            cleaned.takeIf { it.isNotEmpty() }
        }.take(MAX_ITEMS)
    }

    private fun shouldSplitSingleLineByComma(text: String): Boolean {
        if (text.endsWith('。') || text.endsWith('！') || text.endsWith('？') ||
            text.endsWith('.') || text.endsWith('!') || text.endsWith('?')
        ) return false
        val parts = text.split('，', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return false
        return parts.all { p -> p.length <= 24 && p.none { it in "。！？.!?" } }
    }

    fun resolveLanguage(item: String, setting: String): String {
        val normalized = setting.trim()
        if (normalized == "zh-CN" || normalized == "en-US" || normalized == "en-GB" || normalized == "zh-TW" || normalized == "zh-HK") {
            return normalized
        }
        var hasCjk = false
        var hasLatin = false
        for (ch in item) {
            val code = ch.code
            if (code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF) {
                hasCjk = true
                break
            }
            if (ch in 'a'..'z' || ch in 'A'..'Z') hasLatin = true
        }
        return when {
            hasCjk -> "zh-CN"
            hasLatin -> "en-US"
            else -> ""
        }
    }

    fun estimateSpeakMs(text: String): Long {
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (ch.isWhitespace()) continue
            val code = ch.code
            if (code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF) cjk++ else other++
        }
        return (cjk * 280L + other * 95L + 900L).coerceIn(1_400L, 18_000L)
    }

    internal fun ownPackage(env: HostEnv): String {
        val base = if (env.flavor == "mobile") "com.studyontv.mobile" else "com.studyontv.tv"
        return if (env.debug) "$base.debug" else base
    }

    private fun handleStart(body: String, host: HostBridge): RuntimeApiResponse {
        val input = try { JSONObject(body.ifBlank { "{}" }) } catch (_: Exception) {
            return err(400, "bad_request", "请求格式不正确")
        }
        val parsed = extractItems(input)
        if (parsed.isEmpty()) return err(400, "empty_items", "请先输入要听写的词句")
        val repeats = input.optInt("repeatCount", 2).coerceIn(1, 3)
        val rawInterval = input.optInt("intervalSeconds", 8)
        val interval = if (rawInterval <= 0) 0 else rawInterval.coerceIn(3, 60)
        val lang = normalizeLangSetting(input.optString("language", "auto"))

        saveLastPreset(host, parsed, repeats, interval, lang)
        val sid: Long
        val tok: Long
        synchronized(lock) {
            cancelScheduledLocked()
            sessionId++
            stepToken++
            state = STATE_PLAYING
            items = parsed
            currentIndex = 0
            repeatCount = repeats
            repeatIndex = 0
            intervalSeconds = interval
            language = lang
            waitingManual = false
            updatedAt = clockMs()
            sid = sessionId
            tok = stepToken
        }
        val launchedExternal = ensureDisplayVisible(host)
        val leadInMs = if (launchedExternal) LAUNCH_LEAD_IN_MS else VISIBLE_LEAD_IN_MS
        synchronized(lock) {
            if (sid == sessionId && tok == stepToken && state == STATE_PLAYING) {
                scheduleLocked(leadInMs) { runStep(host, sid, tok, index = 0, nextRepeat = 1) }
            }
        }
        host.log("info", "Dictation", "started items=${parsed.size} repeat=$repeats interval=$interval lang=$lang launched=$launchedExternal")
        return ok(parentStateJson(host))
    }

    private fun handleParentControl(body: String, host: HostBridge): RuntimeApiResponse {
        val input = try { JSONObject(body.ifBlank { "{}" }) } catch (_: Exception) {
            return err(400, "bad_request", "请求格式不正确")
        }
        val action = input.optString("action").trim()
        var refreshGate = false
        synchronized(lock) {
            expireIfStaleLocked()
            when (action) {
                "pause" -> {
                    if (state == STATE_PLAYING) {
                        cancelScheduledLocked()
                        stepToken++
                        state = STATE_PAUSED
                        updatedAt = clockMs()
                    }
                }
                "resume" -> {
                    if (state == STATE_PAUSED && items.isNotEmpty()) {
                        startSpeakingLocked(host, currentIndex)
                    }
                }
                "repeat" -> {
                    if ((state == STATE_PLAYING || state == STATE_PAUSED) && items.isNotEmpty()) {
                        startSpeakingLocked(host, currentIndex)
                    }
                }
                "prev" -> {
                    if ((state == STATE_PLAYING || state == STATE_PAUSED) && items.isNotEmpty()) {
                        startSpeakingLocked(host, (currentIndex - 1).coerceAtLeast(0))
                    }
                }
                "next" -> {
                    if ((state == STATE_PLAYING || state == STATE_PAUSED) && items.isNotEmpty()) {
                        if (currentIndex + 1 < items.size) {
                            startSpeakingLocked(host, currentIndex + 1)
                        } else {
                            enterAnswersLocked()
                        }
                    }
                }
                "finish" -> {
                    if (state == STATE_PLAYING || state == STATE_PAUSED) {
                        enterAnswersLocked()
                    }
                }
                "close" -> {
                    refreshGate = closeSessionLocked()
                }
                else -> return err(400, "bad_action", "不支持的听写操作")
            }
        }
        if (refreshGate) try { host.refreshGateNow() } catch (_: Throwable) { }
        return ok(parentStateJson(host))
    }

    private fun handleDeviceAction(body: String, host: HostBridge): RuntimeApiResponse {
        val input = try { JSONObject(body.ifBlank { "{}" }) } catch (_: Exception) {
            return err(400, "bad_request", "请求格式不正确")
        }
        val action = input.optString("action").trim()
        var refreshGate = false
        var answerToSpeak: Pair<String, String>? = null
        synchronized(lock) {
            expireIfStaleLocked()
            when (action) {
                "close" -> refreshGate = closeSessionLocked()
                "repeat" -> {
                    if ((state == STATE_PLAYING || state == STATE_PAUSED) && items.isNotEmpty()) {
                        startSpeakingLocked(host, currentIndex)
                    }
                }
                "next" -> {
                    if (state == STATE_PLAYING && waitingManual && items.isNotEmpty()) {
                        if (currentIndex + 1 < items.size) {
                            startSpeakingLocked(host, currentIndex + 1)
                        } else {
                            enterAnswersLocked()
                        }
                    }
                }
                "speak_answer" -> {
                    val idx = input.optInt("index", -1)
                    if (state == STATE_ANSWERS && idx in items.indices) {
                        val word = items[idx]
                        answerToSpeak = word to resolveLanguage(word, language)
                    }
                }
                else -> return err(400, "bad_action", "不支持的设备端操作")
            }
        }
        if (refreshGate) try { host.refreshGateNow() } catch (_: Throwable) { }
        answerToSpeak?.let { (word, lang) -> try { host.speak(word, lang) } catch (_: Throwable) { } }
        return ok(deviceStateJson())
    }

    private fun startSpeakingLocked(host: HostBridge, targetIndex: Int) {
        cancelScheduledLocked()
        stepToken++
        state = STATE_PLAYING
        currentIndex = targetIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        repeatIndex = 0
        waitingManual = false
        updatedAt = clockMs()
        val sid = sessionId
        val tok = stepToken
        scheduleLocked(60L) { runStep(host, sid, tok, index = currentIndex, nextRepeat = 1) }
    }

    private fun enterAnswersLocked() {
        cancelScheduledLocked()
        stepToken++
        state = STATE_ANSWERS
        waitingManual = false
        updatedAt = clockMs()
    }

    private fun closeSessionLocked(): Boolean {
        cancelScheduledLocked()
        stepToken++
        state = STATE_IDLE
        currentIndex = 0
        repeatIndex = 0
        waitingManual = false
        updatedAt = clockMs()
        val hadGate = gateFallbackActive
        gateFallbackActive = false
        return hadGate
    }

    private fun runStep(host: HostBridge, sid: Long, tok: Long, index: Int, nextRepeat: Int) {
        val word: String
        val lang: String
        synchronized(lock) {
            if (sid != sessionId || tok != stepToken || state != STATE_PLAYING) return
            if (index !in items.indices) {
                enterAnswersLocked()
                return
            }
            currentIndex = index
            repeatIndex = nextRepeat
            waitingManual = false
            updatedAt = clockMs()
            word = items[index]
            lang = resolveLanguage(word, language)

            val speakMs = estimateSpeakMs(word)
            if (nextRepeat < repeatCount) {
                scheduleLocked(speakMs + REPEAT_GAP_MS) {
                    runStep(host, sid, tok, index = index, nextRepeat = nextRepeat + 1)
                }
            } else if (intervalSeconds <= 0) {
                scheduleLocked(speakMs) {
                    synchronized(lock) {
                        if (sid == sessionId && tok == stepToken && state == STATE_PLAYING && currentIndex == index) {
                            waitingManual = true
                            updatedAt = clockMs()
                        }
                    }
                }
            } else {
                val gapMs = speakMs + intervalSeconds * 1000L
                if (index + 1 < items.size) {
                    scheduleLocked(gapMs) {
                        runStep(host, sid, tok, index = index + 1, nextRepeat = 1)
                    }
                } else {
                    scheduleLocked(gapMs) {
                        synchronized(lock) {
                            if (sid == sessionId && tok == stepToken && state == STATE_PLAYING) {
                                enterAnswersLocked()
                            }
                        }
                    }
                }
            }
        }
        try {
            host.speak(word, lang)
        } catch (t: Throwable) {
            host.log("warn", "Dictation", "speak failed: ${t.message.orEmpty().take(100)}")
        }
    }

    private fun ensureDisplayVisible(host: HostBridge): Boolean {
        val snap = try { JSONObject(host.deviceSnapshotJson()) } catch (_: Throwable) { JSONObject() }
        val hasGate = snap.optBoolean("hasGate", false)
        val fg = snap.optString("foreground", "")
        val pkg = ownPackage(host.env)
        if (hasGate || fg == pkg) {
            gateFallbackActive = false
            return false
        }
        val payload = JSONObject().put("packageName", pkg).toString()
        val raw = try { host.performControlAction("launch_app", payload) } catch (_: Throwable) { "" }
        val launched = try { JSONObject(raw).optBoolean("ok", false) } catch (_: Exception) { false }
        if (launched) {
            gateFallbackActive = false
            return true
        }
        // 隐藏桌面图标或系统拦截后台拉起 Activity 时，借用悬浮/全屏学习页承接听写画面
        gateFallbackActive = true
        try { host.refreshGateNow() } catch (_: Throwable) { }
        return true
    }

    private fun scheduleLocked(delayMs: Long, task: Runnable) {
        cancelScheduledLocked()
        val override = schedulerOverride
        if (override != null) {
            overrideCancel = override(delayMs.coerceAtLeast(0L), task)
            return
        }
        val exec = executor ?: Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "sotv-dictation").apply { isDaemon = true }
        }.also { executor = it }
        pendingTask = exec.schedule(task, delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
    }

    private fun cancelScheduledLocked() {
        pendingTask?.cancel(false)
        pendingTask = null
        overrideCancel?.invoke()
        overrideCancel = null
    }

    private fun expireIfStaleLocked() {
        val now = clockMs()
        if (state == STATE_PAUSED && updatedAt > 0L && now - updatedAt >= PAUSED_EXPIRE_MS) {
            closeSessionLocked()
        } else if (state == STATE_ANSWERS && updatedAt > 0L && now - updatedAt >= ANSWERS_EXPIRE_MS) {
            closeSessionLocked()
        }
    }

    private fun deviceStateJson(): JSONObject = synchronized(lock) {
        expireIfStaleLocked()
        val answers = JSONArray()
        // 盲听防偷看不变量：只有进入 answers 状态后设备端接口才返回答案列表
        if (state == STATE_ANSWERS) {
            items.forEach { answers.put(it) }
        }
        JSONObject()
            .put("sessionId", sessionId)
            .put("state", state)
            .put("currentIndex", currentIndex)
            .put("total", items.size)
            .put("repeatIndex", repeatIndex)
            .put("repeatCount", repeatCount)
            .put("intervalSeconds", intervalSeconds)
            .put("waitingManual", waitingManual)
            .put("updatedAt", updatedAt)
            .put("answers", answers)
    }

    private fun parentStateJson(host: HostBridge): JSONObject {
        val preset = loadLastPreset(host)
        return synchronized(lock) {
            expireIfStaleLocked()
            val curItems = JSONArray().apply { items.forEach { put(it) } }
            val currentItem = if ((state == STATE_PLAYING || state == STATE_PAUSED) && currentIndex in items.indices) {
                items[currentIndex]
            } else ""
            JSONObject()
                .put("sessionId", sessionId)
                .put("state", state)
                .put("currentIndex", currentIndex)
                .put("total", items.size)
                .put("currentItem", currentItem)
                .put("repeatIndex", repeatIndex)
                .put("repeatCount", repeatCount)
                .put("intervalSeconds", intervalSeconds)
                .put("language", language)
                .put("waitingManual", waitingManual)
                .put("updatedAt", updatedAt)
                .put("items", curItems)
                .put("lastItems", preset.optJSONArray("items") ?: JSONArray())
                .put("lastRepeatCount", preset.optInt("repeatCount", 2).coerceIn(1, 3))
                .put("lastIntervalSeconds", preset.optInt("intervalSeconds", 8))
                .put("lastLanguage", normalizeLangSetting(preset.optString("language", "auto")))
        }
    }

    private fun extractItems(input: JSONObject): List<String> {
        val arr = input.optJSONArray("items")
        if (arr != null && arr.length() > 0) {
            val list = ArrayList<String>(arr.length().coerceAtMost(MAX_ITEMS))
            for (i in 0 until arr.length()) {
                val cleaned = arr.optString(i).trim().take(MAX_ITEM_LENGTH)
                if (cleaned.isNotEmpty()) {
                    list.add(cleaned)
                    if (list.size >= MAX_ITEMS) break
                }
            }
            if (list.isNotEmpty()) return list
        }
        return parseItems(input.optString("rawText", ""))
    }

    private fun normalizeLangSetting(raw: String): String = when (raw.trim()) {
        "zh-CN", "en-US", "auto" -> raw.trim()
        else -> "auto"
    }

    private fun saveLastPreset(host: HostBridge, list: List<String>, repeats: Int, interval: Int, lang: String) {
        val payload = JSONObject()
            .put("items", JSONArray().apply { list.forEach { put(it) } })
            .put("repeatCount", repeats)
            .put("intervalSeconds", interval)
            .put("language", lang)
            .toString()
        try { host.kvSet(KV_LAST_KEY, payload, childScoped = true) } catch (_: Throwable) { }
    }

    private fun loadLastPreset(host: HostBridge): JSONObject {
        val raw = try { host.kvGet(KV_LAST_KEY, childScoped = true) } catch (_: Throwable) { "" }
        if (raw.isBlank()) return JSONObject()
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    private fun ok(obj: JSONObject) = RuntimeApiResponse(200, obj.toString())
    private fun err(code: Int, error: String, message: String) =
        RuntimeApiResponse(code, JSONObject().put("error", error).put("message", message).toString())
}
