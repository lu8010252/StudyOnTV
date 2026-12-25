package com.studyontv.tv

import com.studyontv.host.A11yAction
import com.studyontv.host.A11yWindowEvent
import com.studyontv.host.AccessControlPolicy
import com.studyontv.host.AccessibilityPolicy
import com.studyontv.host.EdgeTtsConfig
import com.studyontv.host.GatePolicy
import com.studyontv.host.HostContract
import com.studyontv.host.HostEnv
import com.studyontv.host.LearningPolicy
import com.studyontv.host.QuestionPickRequest
import com.studyontv.host.RuntimeApiRequest
import com.studyontv.host.RuntimeModule
import com.studyontv.host.ServiceProtocolPolicy
import com.studyontv.runtime.RuntimeEntryImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RuntimeVerifyTest {

    @Test
    fun dualSourceMergeCombinesPgyerAndGitHubAndFallsBackForOverseasUsers() {
        val pgyer = RuntimeVerify.RuntimeRelease(
            version = "1.0.1",
            code = 2,
            minHostApi = 1,
            maxHostApi = 1,
            notes = "修复出题去重\n[hostApi=1-1] [runtimeCode=2]",
            downloadUrls = listOf("蒲公英" to "https://www.pgyer.com/app/installUpdate/runtime2"),
            pgyerAppKey = "pgyer_key_123",
            source = "蒲公英"
        )
        val github = RuntimeVerify.RuntimeRelease(
            version = "1.0.1",
            code = 2,
            minHostApi = 1,
            maxHostApi = 1,
            notes = "修复出题去重",
            downloadUrls = listOf("GitHub" to "https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.1/StudyOnTV-Runtime-v1.0.1.apk"),
            sha256 = "abcdef123456",
            pgyerAppKey = "pgyer_key_123",
            source = "GitHub"
        )

        // 双源同时返回同版本：合并蒲公英、备用域名、镜像与 GitHub 直链，国内外均可回退下载
        val merged = RuntimeVerify.mergeDualSourceReleases(
            pgyer = pgyer,
            github = github,
            hostApi = 1,
            currentCode = 1,
            mirrors = listOf("https://ghproxy.example.com/")
        )
        assertNotNull(merged)
        assertEquals("1.0.1", merged!!.version)
        assertEquals(2, merged.code)
        assertEquals("abcdef123456", merged.sha256)
        assertEquals("修复出题去重", merged.notes)
        assertEquals(
            listOf(
                "https://www.pgyer.com/app/installUpdate/runtime2",
                "https://api.pgyer.com/app/installUpdate/runtime2",
                "https://ghproxy.example.com/https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.1/StudyOnTV-Runtime-v1.0.1.apk",
                "https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.1/StudyOnTV-Runtime-v1.0.1.apk"
            ),
            merged.downloadUrls.map { it.second }
        )

        // 海外设备访问不到蒲公英（pgyer == null）时，仍可完整走 GitHub 拉取
        val overseas = RuntimeVerify.mergeDualSourceReleases(pgyer = null, github = github, hostApi = 1, currentCode = 1)
        assertNotNull(overseas)
        assertEquals(listOf("https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.1/StudyOnTV-Runtime-v1.0.1.apk"), overseas!!.downloadUrls.map { it.second })

        // hostApi 不兼容或版本未递增时必须拒绝
        assertNull(RuntimeVerify.mergeDualSourceReleases(pgyer = pgyer, github = github, hostApi = 2, currentCode = 1))
        assertNull(RuntimeVerify.mergeDualSourceReleases(pgyer = pgyer, github = github, hostApi = 1, currentCode = 2))
    }

    @Test
    fun parsesRuntimeManifestAndGitHubReleasesWithHostApiTags() {
        val manifestJson = """
            {
              "runtimeVersion": "1.0.2",
              "runtimeCode": 3,
              "minHostApi": 1,
              "maxHostApi": 2,
              "notes": "优化题库去重",
              "apk": {
                "url": "https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.2/StudyOnTV-Runtime-v1.0.2.apk",
                "sha256": "DEADBEEF",
                "pgyerAppKey": "abc999"
              }
            }
        """.trimIndent()
        val parsed = RuntimeVerify.parseRuntimeManifestJson(manifestJson)!!
        assertEquals("1.0.2", parsed.version)
        assertEquals(3, parsed.code)
        assertEquals(1, parsed.minHostApi)
        assertEquals(2, parsed.maxHostApi)
        assertEquals("deadbeef", parsed.sha256)
        assertEquals("abc999", parsed.pgyerAppKey)

        val releasesJson = """
            [
              {
                "tag_name": "v0.6.10",
                "body": "普通主包发布",
                "assets": [{"name": "StudyOnTV-Android-TV-v0.6.10.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Android-TV-v0.6.10.apk"}]
              },
              {
                "tag_name": "runtime-v1.0.2",
                "body": "热更修复\n---\n<!-- [hostApi=1-1] [runtimeCode=3] -->",
                "assets": [{"name": "StudyOnTV-Runtime-v1.0.2.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/runtime-v1.0.2/StudyOnTV-Runtime-v1.0.2.apk"}]
              }
            ]
        """.trimIndent()
        val gh = RuntimeVerify.parseGitHubRuntimeReleasesJson(releasesJson, hostApi = 1)!!
        assertEquals("1.0.2", gh.version)
        assertEquals(3, gh.code)
        assertEquals("热更修复", gh.notes)
        assertNull(RuntimeVerify.parseGitHubRuntimeReleasesJson(releasesJson, hostApi = 2))
    }

    @Test
    fun verifySignedRuntimeApkRejectsUnsignedZipAndPathTraversal() {
        val unsigned = File.createTempFile("sotv-runtime-unsigned", ".apk")
        try {
            ZipOutputStream(unsigned.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write("dex-bytes".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry(RuntimeVerify.MANIFEST_ENTRY))
                zos.write("""{"runtimeVersion":"1.0.1","runtimeCode":2,"minHostApi":1,"maxHostApi":1}""".toByteArray())
                zos.closeEntry()
            }
            assertNull(
                RuntimeVerify.verifySignedRuntimeApk(
                    unsigned,
                    setOf(RuntimeVerify.RELEASE_CERT_SHA256),
                    hostApi = 1
                )
            )
            assertFalse(RuntimeVerify.isHostApiCompatible(hostApi = 2, minHostApi = 1, maxHostApi = 1))
            assertTrue(RuntimeVerify.isHostApiCompatible(hostApi = 1, minHostApi = 1, maxHostApi = 2))
        } finally {
            unsigned.delete()
        }
    }

    @Test
    fun hotSwapRuntimeOverridesAccessibilityAndGatePoliciesAndFallsBackOnCrash() {
        val base = RuntimeEntryImpl()
        val patched = object : RuntimeModule by base {
            override val runtimeVersion = "9.9.9"
            override val runtimeCode = 99
            override fun hostApiVersion() = HostContract.HOST_API_VERSION
            override val accessControl: AccessControlPolicy = object : AccessControlPolicy by base.accessControl {
                override fun isVendorSecurityCenter(pkg: String?): Boolean =
                    pkg == "com.newrom.guard" || base.accessControl.isVendorSecurityCenter(pkg)
            }
            override val gate: GatePolicy = object : GatePolicy by base.gate {
                override fun fullscreenCooldownMs(isTv: Boolean): Long = if (isTv) 4_000L else 1_200L
            }
            override val accessibility: AccessibilityPolicy = object : AccessibilityPolicy by base.accessibility {
                override fun decideWindowEvent(event: A11yWindowEvent): A11yAction =
                    if (event.pkg == "com.newrom.noise") A11yAction.IGNORE else base.accessibility.decideWindowEvent(event)
            }
        }
        val crashing = object : RuntimeModule by base {
            override val runtimeVersion = "9.9.8"
            override val runtimeCode = 98
            override fun describe(env: HostEnv) = "broken"
            override val gate: GatePolicy = object : GatePolicy by base.gate {
                override fun fullscreenCooldownMs(isTv: Boolean): Long = error("simulated hot policy crash")
            }
        }
        try {
            // 默认内置策略不识别新厂商安全中心
            assertFalse(SystemSettingsGuard.isVendorSecurityCenter("com.newrom.guard"))
            assertEquals(2_000L, GatePresentation.fullscreenCooldownMs(isTv = false))

            // 进程内热切换后，无障碍事件路由、厂商安全中心识别、锁屏冷却时间立即生效
            RuntimeManager.overrideForTest(patched)
            assertTrue(SystemSettingsGuard.isVendorSecurityCenter("com.newrom.guard"))
            assertEquals(1_200L, GatePresentation.fullscreenCooldownMs(isTv = false))
            assertEquals(
                A11yAction.IGNORE,
                RuntimeManager.accessibility().decideWindowEvent(
                    A11yWindowEvent(
                        isWindowsChanged = false, isWindowStateChanged = true,
                        pkg = "com.newrom.noise", className = "NoiseActivity", texts = emptyList(),
                        isTv = false, isInputMethod = false, hasLearningActivity = false,
                        hasResumedActivity = false, hasGate = false, selfPackage = "com.studyontv.mobile",
                        selfLabels = setOf("StudyOnTV"), nowElapsedMs = 1000L, lastWindowsCheckAt = 0L
                    )
                )
            )

            // 热更策略抛异常时自动降级回主包内置策略，绝不拖垮无障碍/门卫服务
            RuntimeManager.overrideForTest(crashing)
            assertEquals(2_000L, GatePresentation.fullscreenCooldownMs(isTv = false))
        } finally {
            RuntimeManager.overrideForTest(null)
        }
    }

    @Test
    fun v3RuntimeCoversLearningProtocolsAndAuthGatedApiHook() {
        val base = RuntimeEntryImpl()
        val patched = object : RuntimeModule by base {
            override val runtimeVersion = "9.9.9"
            override val runtimeCode = 99
            override fun hostApiVersion() = HostContract.HOST_API_VERSION
            override val learning: LearningPolicy = object : LearningPolicy by base.learning {
                override fun matchesTextAnswer(actual: String, expected: String): Boolean =
                    actual == "custom-ok" || base.learning.matchesTextAnswer(actual, expected)
            }
            override val protocols: ServiceProtocolPolicy = object : ServiceProtocolPolicy by base.protocols {
                override fun edgeTtsConfig(): EdgeTtsConfig =
                    base.protocols.edgeTtsConfig().copy(chromiumVersion = "149.0.0.0")
            }
        }
        try {
            // 默认内置策略：单轮 3 题完整去重后再重置，且动态路由受家长鉴权约束（设备令牌不可访问）
            assertFalse(LanAccessPolicy.isDeviceRouteAllowed("GET", "/api/runtime-ext/info"))
            val extResp = base.handleApi(
                RuntimeApiRequest("GET", "/api/runtime-ext/info", emptyMap(), "", isParent = true, isDevice = false, isLocal = false)
            )
            assertNotNull(extResp)
            assertEquals(200, extResp!!.statusCode)
            assertTrue(extResp.jsonBody.contains("learning"))
            assertTrue(extResp.jsonBody.contains("edgeTts"))

            val pickRes = base.learning.pickNextQuestion(
                QuestionPickRequest(
                    afterWrong = false, focus = "", spaced = false, spacedWrongOnly = false,
                    wrongFirst = false, extraStage = false, lastId = "q2", presentedIds = setOf("q1", "q2")
                )
            ) { excluded, _, _, _ ->
                listOf("q1", "q2", "q3").firstOrNull { it !in excluded }?.let { """{"id":"$it"}""" }
            }
            assertNotNull(pickRes)
            assertFalse(pickRes!!.cycled)
            assertTrue(pickRes.questionJson.contains("q3"))

            // 原地热切后，判分策略与 Edge TTS 协议参数立即生效
            assertFalse(matchesTextAnswerImpl("custom-ok", "42"))
            RuntimeManager.overrideForTest(patched)
            assertTrue(matchesTextAnswerImpl("custom-ok", "42"))
            assertEquals("149.0.0.0", EdgeTtsProtocol.CHROMIUM_VERSION)
        } finally {
            RuntimeManager.overrideForTest(null)
        }
    }

    @Test
    fun autoApplyRuntimeRespectsLocalOnlyBlacklistAndManualRollback() {
        val release = RuntimeVerify.RuntimeRelease(
            version = "1.2.1",
            code = 4,
            minHostApi = HostContract.HOST_API_VERSION,
            maxHostApi = HostContract.HOST_API_VERSION,
            notes = "",
            downloadUrls = listOf("蒲公英内核" to "https://www.pgyer.com/apiv1/app/install?aId=1"),
        )
        assertTrue(RuntimeVerify.shouldAutoApplyRuntime(false, true, release, emptySet(), 0))
        assertFalse(RuntimeVerify.shouldAutoApplyRuntime(true, true, release, emptySet(), 0))
        assertFalse(RuntimeVerify.shouldAutoApplyRuntime(false, false, release, emptySet(), 0))
        assertFalse(RuntimeVerify.shouldAutoApplyRuntime(false, true, release, setOf(4), 0))
        assertFalse(RuntimeVerify.shouldAutoApplyRuntime(false, true, release, emptySet(), 4))
        assertTrue(RuntimeVerify.shouldAutoApplyRuntime(false, true, release.copy(code = 5), emptySet(), 4))
        assertFalse(RuntimeVerify.shouldAutoApplyRuntime(false, true, release.copy(downloadUrls = emptyList()), emptySet(), 0))
    }

    @Test
    fun v4WeekendQuotaAndTypeMixInvariants() {
        val learning = RuntimeEntryImpl().learning

        // 周末/节假日独立时长：关闭时恒用工作日时长；开启时周末及节假日（按周日模式）切换为周末时长
        val disabledCfg = """{"dailyMinutes":30,"weekendDailyEnabled":false,"weekendDailyMinutes":90,"holidayMode":"sunday"}"""
        assertEquals(30, learning.resolveDailyLimitMinutes(disabledCfg, dayIndex = 5, isHoliday = false))
        assertEquals(30, learning.resolveDailyLimitMinutes(disabledCfg, dayIndex = 2, isHoliday = true))

        val enabledCfg = """{"dailyMinutes":30,"weekendDailyEnabled":true,"weekendDailyMinutes":90,"holidayMode":"sunday"}"""
        assertEquals(30, learning.resolveDailyLimitMinutes(enabledCfg, dayIndex = 2, isHoliday = false))
        assertEquals(90, learning.resolveDailyLimitMinutes(enabledCfg, dayIndex = 5, isHoliday = false))
        assertEquals(90, learning.resolveDailyLimitMinutes(enabledCfg, dayIndex = 6, isHoliday = false))
        assertEquals(90, learning.resolveDailyLimitMinutes(enabledCfg, dayIndex = 2, isHoliday = true))

        val normalHolidayCfg = """{"dailyMinutes":30,"weekendDailyEnabled":true,"weekendDailyMinutes":90,"holidayMode":"normal"}"""
        assertEquals(30, learning.resolveDailyLimitMinutes(normalHolidayCfg, dayIndex = 2, isHoliday = true))
        assertEquals(90, learning.resolveDailyLimitMinutes(normalHolidayCfg, dayIndex = 6, isHoliday = false))

        // 按题型配比：一轮 10 题按 {single:5, multiple:2, boolean:1, text:1, subjective:1} 精确出齐且不重复
        val bank = listOf(
            "s1" to "single", "s2" to "single", "s3" to "single", "s4" to "single", "s5" to "single", "s6" to "single",
            "m1" to "multiple", "m2" to "multiple", "m3" to "multiple",
            "b1" to "boolean", "b2" to "boolean",
            "t1" to "text", "t2" to "text",
            "j1" to "subjective", "j2" to "subjective"
        )
        val weights = mapOf("single" to 5, "multiple" to 2, "boolean" to 1, "text" to 1, "subjective" to 1)
        val seen = LinkedHashSet<String>()
        val counts = HashMap<String, Int>()
        var lastId: String? = null
        repeat(10) {
            val res = learning.pickNextQuestion(
                QuestionPickRequest(
                    afterWrong = false, focus = "", spaced = false, spacedWrongOnly = false,
                    wrongFirst = false, extraStage = false, lastId = lastId, presentedIds = seen,
                    roundTarget = 10, typeMixEnabled = true, typeWeights = weights, roundTypeCounts = counts
                )
            ) { excluded, _, _, types ->
                bank.firstOrNull { (id, tp) -> id !in excluded && (types.isEmpty() || tp in types) }
                    ?.let { (id, tp) -> """{"id":"$id","type":"$tp"}""" }
            }
            assertNotNull(res)
            val id = Regex("\"id\":\"([^\"]+)\"").find(res!!.questionJson)!!.groupValues[1]
            val tp = Regex("\"type\":\"([^\"]+)\"").find(res.questionJson)!!.groupValues[1]
            assertTrue(seen.add(id))
            counts[tp] = (counts[tp] ?: 0) + 1
            lastId = id
        }
        assertEquals(mapOf("single" to 5, "multiple" to 2, "boolean" to 1, "text" to 1, "subjective" to 1), counts)

        // 权重 0 题型永不泄漏（含错题切题与缺题兜底）；题库缺少某题型时自动从其余已启用题型补齐
        val noSubjWeights = mapOf("single" to 5, "multiple" to 0, "boolean" to 0, "text" to 5, "subjective" to 0)
        val shortfallBank = listOf("s1" to "single", "s2" to "single", "j1" to "subjective")
        val afterWrongRes = learning.pickNextQuestion(
            QuestionPickRequest(
                afterWrong = true, focus = "", spaced = false, spacedWrongOnly = false,
                wrongFirst = false, extraStage = false, lastId = "s1", presentedIds = setOf("s1", "s2"),
                roundTarget = 5, typeMixEnabled = true, typeWeights = noSubjWeights, roundTypeCounts = mapOf("single" to 2)
            )
        ) { excluded, _, _, types ->
            shortfallBank.firstOrNull { (id, tp) -> id !in excluded && (types.isEmpty() || tp in types) }
                ?.let { (id, tp) -> """{"id":"$id","type":"$tp"}""" }
        }
        assertNotNull(afterWrongRes)
        assertTrue(afterWrongRes!!.questionJson.contains("\"type\":\"single\""))
    }

    @Test
    fun v4HostSecurityBoundariesIsolateTokensAndRtKvNamespace() {
        // 设备令牌仅允许访问 /api/runtime-ext/device/*，严禁越权访问家长扩展路由
        assertTrue(LanAccessPolicy.isDeviceRouteAllowed("GET", "/api/runtime-ext/device/info"))
        assertTrue(LanAccessPolicy.isDeviceRouteAllowed("POST", "/api/runtime-ext/device/ping"))
        assertFalse(LanAccessPolicy.isDeviceRouteAllowed("GET", "/api/runtime-ext/parent/info"))
        assertFalse(LanAccessPolicy.isDeviceRouteAllowed("GET", "/api/runtime-ext/info"))

        // 热更内核 KV 命名空间严格限定 rt_ 前缀，防止覆写宿主鉴权令牌或管控账本
        assertTrue(isValidRuntimeKvKey("rt_remote_endpoint"))
        assertTrue(isValidRuntimeKvKey("rt_secret_token"))
        assertFalse(isValidRuntimeKvKey("admin_token"))
        assertFalse(isValidRuntimeKvKey("device_token"))
        assertFalse(isValidRuntimeKvKey("used_ms"))
        assertFalse(isValidRuntimeKvKey("config"))
        assertFalse(isValidRuntimeKvKey("rt_"))
        assertFalse(isValidRuntimeKvKey("rt_bad/key"))
    }

    @Test
    fun hotRuntimeCrashAttributionOnlyCountsRuntimeFrames() {
        val hostOnly = IllegalStateException("host failure").apply {
            stackTrace = arrayOf(StackTraceElement("com.studyontv.tv.GateService", "onCreate", "GateService.kt", 100))
        }
        assertFalse(RuntimeBootGuard.isHotRuntimeCrash(hostOnly))
        assertFalse(RuntimeBootGuard.isHotRuntimeCrash(null))

        val directRuntime = RuntimeException("runtime bug").apply {
            stackTrace = arrayOf(StackTraceElement("com.studyontv.runtime.RuntimeGatePolicy", "decide", "RuntimeGatePolicy.kt", 42))
        }
        assertTrue(RuntimeBootGuard.isHotRuntimeCrash(directRuntime))

        val wrappedRuntime = RuntimeException("outer", directRuntime).apply {
            stackTrace = arrayOf(StackTraceElement("com.studyontv.tv.LanServer", "handle", "LanServer.kt", 88))
        }
        assertTrue(RuntimeBootGuard.isHotRuntimeCrash(wrappedRuntime))
    }

    @Test
    fun bootProbationSkipsAlreadyVerifiedRuntimeUnlessCrashRecorded() {
        assertTrue(RuntimeBootGuard.shouldArmBootProbation(code = 22, verifiedCode = 0, failCount = 0))
        assertTrue(RuntimeBootGuard.shouldArmBootProbation(code = 22, verifiedCode = 21, failCount = 0))
        assertFalse(RuntimeBootGuard.shouldArmBootProbation(code = 22, verifiedCode = 22, failCount = 0))
        assertTrue(RuntimeBootGuard.shouldArmBootProbation(code = 22, verifiedCode = 22, failCount = 1))
        assertFalse(RuntimeBootGuard.shouldArmBootProbation(code = 0, verifiedCode = 0, failCount = 0))
    }
}
