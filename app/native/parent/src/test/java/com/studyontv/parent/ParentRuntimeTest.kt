package com.studyontv.parent

import com.studyontv.parent.host.ParentBrandGuideData
import com.studyontv.parent.host.ParentHostBridge
import com.studyontv.parent.host.ParentHostContract
import com.studyontv.parent.host.ParentHostEnv
import com.studyontv.parent.host.ParentHostWebSocketListener
import com.studyontv.parent.host.ParentInstallParseData
import com.studyontv.parent.host.ParentRuntimeModule
import com.studyontv.parent.runtime.LanDeviceUpgrader
import com.studyontv.parent.runtime.ParentFileExporter
import com.studyontv.parent.runtime.ParentHomeRuntimeView
import com.studyontv.parent.runtime.ParentRemoteCrypto
import com.studyontv.parent.runtime.ParentRemoteFileChooser
import com.studyontv.parent.runtime.ParentRemoteTunnel
import com.studyontv.parent.runtime.ParentRuntimeEntryImpl
import com.studyontv.parent.runtime.TargetApkPreloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ParentRuntimeTest {

    @Test
    fun verifyManifestParsingDualSourceMergeAndUnsignedRejection() {
        val manifestJson = """
            {
              "runtimeVersion": "1.0.1",
              "runtimeCode": 2,
              "minHostApi": 1,
              "maxHostApi": 1,
              "notes": "补充品牌 ADB 指引",
              "apk": {
                "url": "https://raw.githubusercontent.com/chadyi/StudyOnTV/abc123/StudyOnTV-ParentRuntime-v1.0.1.apk",
                "sha256": "ABCDEF01",
                "pgyerAppKey": "parent_rt_key_1"
              }
            }
        """.trimIndent()
        val gh = ParentRuntimeVerify.parseManifestJson(manifestJson, "GitHub")!!
        assertEquals("1.0.1", gh.version)
        assertEquals(2, gh.code)
        assertEquals("abcdef01", gh.sha256)
        assertEquals("parent_rt_key_1", gh.pgyerAppKey)

        val pgyer = ParentRuntimeVerify.RuntimeRelease(
            version = "1.0.1",
            code = 2,
            minHostApi = 1,
            maxHostApi = 1,
            notes = "补充品牌 ADB 指引\n[hostApi=1-1] [runtimeCode=2]",
            downloadUrls = listOf("蒲公英内核" to "https://www.pgyer.com/app/installUpdate/parent_rt_2"),
            pgyerAppKey = "parent_rt_key_1",
            source = "蒲公英内核"
        )
        val merged = ParentRuntimeVerify.mergeDualSourceReleases(pgyer, gh, hostApi = 1, currentCode = 1)
        assertNotNull(merged)
        assertEquals("补充品牌 ADB 指引", merged!!.notes)
        assertEquals(
            listOf(
                "https://www.pgyer.com/app/installUpdate/parent_rt_2",
                "https://api.pgyer.com/app/installUpdate/parent_rt_2",
                "https://raw.githubusercontent.com/chadyi/StudyOnTV/abc123/StudyOnTV-ParentRuntime-v1.0.1.apk"
            ),
            merged.downloadUrls.map { it.second }
        )
        assertNull(ParentRuntimeVerify.mergeDualSourceReleases(pgyer, gh, hostApi = 2, currentCode = 1))
        assertNull(ParentRuntimeVerify.mergeDualSourceReleases(pgyer, gh, hostApi = 1, currentCode = 2))

        assertTrue(ParentRuntimeVerify.shouldAutoApplyRuntime(false, merged, emptySet(), 1))
        assertFalse(ParentRuntimeVerify.shouldAutoApplyRuntime(true, merged, emptySet(), 1))
        assertFalse(ParentRuntimeVerify.shouldAutoApplyRuntime(false, merged, setOf(2), 1))

        val unsigned = File.createTempFile("sotv-parent-rt-unsigned", ".apk")
        try {
            ZipOutputStream(unsigned.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write("dex".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry(ParentRuntimeVerify.MANIFEST_ENTRY))
                zos.write("""{"runtimeVersion":"1.0.1","runtimeCode":2,"minHostApi":1,"maxHostApi":1}""".toByteArray())
                zos.closeEntry()
            }
            assertNull(
                ParentRuntimeVerify.verifySignedRuntimeApk(
                    unsigned,
                    setOf(ParentRuntimeVerify.RELEASE_CERT_SHA256),
                    hostApi = 1
                )
            )
        } finally {
            unsigned.delete()
        }
    }

    @Test
    fun deviceUpgradePolicyAndHotSwapFallbackWorkCorrectly() {
        val base = ParentRuntimeEntryImpl()
        // 在线旧设备触发升级提示，离线 / 仅本地版 / 已是最新版不提示
        assertTrue(base.evaluateDeviceUpgrade("0.5.1", "0.7.1", isOnline = true, localOnly = false).shouldSuggestUpgrade)
        assertTrue(base.evaluateDeviceUpgrade("0.6.10", "0.7.1", isOnline = true, localOnly = false).shouldSuggestUpgrade)
        assertFalse(base.evaluateDeviceUpgrade("0.7.1", "0.7.1", isOnline = true, localOnly = false).shouldSuggestUpgrade)
        assertFalse(base.evaluateDeviceUpgrade("0.5.1", "0.7.1", isOnline = false, localOnly = false).shouldSuggestUpgrade)
        assertFalse(base.evaluateDeviceUpgrade("0.5.1", "0.7.1", isOnline = true, localOnly = true).shouldSuggestUpgrade)

        assertTrue(base.shouldTriggerSilentDeviceUpdateCheck("0.5.1", "0.7.1", localOnly = false))
        assertFalse(base.shouldTriggerSilentDeviceUpdateCheck("0.7.1", "0.7.1", localOnly = false))
        assertFalse(base.shouldTriggerSilentDeviceUpdateCheck("0.5.1", "0.7.1", localOnly = true))

        // 热更模块原地接管品牌指引与安装输出解析，异常时自动退回内置实现
        val patched = object : ParentRuntimeModule by base {
            override val runtimeVersion = "9.9.9"
            override val runtimeCode = 99
            override fun hostApiVersion() = ParentHostContract.HOST_API_VERSION
            override fun brandGuides(localeTag: String): List<ParentBrandGuideData> =
                listOf(ParentBrandGuideData("custom", "新品牌", listOf("步骤1")))
            override fun parseInstallOutput(rawOutput: String): ParentInstallParseData =
                if (rawOutput.contains("CUSTOM_OK")) ParentInstallParseData(true, "OK", "自定义成功")
                else base.parseInstallOutput(rawOutput)
        }
        val crashing = object : ParentRuntimeModule by base {
            override val runtimeVersion = "9.9.8"
            override val runtimeCode = 98
            override fun brandGuides(localeTag: String): List<ParentBrandGuideData> = error("simulated crash")
        }
        try {
            assertEquals(7, BrandGuides.ALL.size)
            ParentRuntimeManager.overrideForTest(patched)
            assertEquals(listOf("custom"), BrandGuides.ALL.map { it.id })
            assertTrue(TvProvisioner.parseInstallOutput("CUSTOM_OK").success)

            ParentRuntimeManager.overrideForTest(crashing)
            assertEquals(7, BrandGuides.ALL.size)
        } finally {
            ParentRuntimeManager.overrideForTest(null)
        }
    }

    @Test
    fun parentHostSecurityGuardsRestrictKvPrefixAndLocalOnlyNetwork() {
        assertTrue(ParentHostBridgeImpl.isValidRuntimeKvKey("rt_remote_relay"))
        assertFalse(ParentHostBridgeImpl.isValidRuntimeKvKey("devices_v1"))
        assertFalse(ParentHostBridgeImpl.isValidRuntimeKvKey("rt_"))
        assertFalse(ParentHostBridgeImpl.isValidRuntimeKvKey("rt_bad/key"))

        assertTrue(ParentRuntimeNet.isLocalUrl("http://192.168.1.88:8099/api/state"))
        assertTrue(ParentRuntimeNet.isLocalUrl("ws://10.0.0.5:8099/ws"))
        assertFalse(ParentRuntimeNet.isLocalUrl("https://example.com/api"))
        assertFalse(ParentRuntimeNet.isLocalUrl("wss://relay.example.com/ws"))

        val blockedHttp = ParentRuntimeNet.httpRequest("""{"url":"https://example.com/ping","method":"GET"}""", localOnly = true)
        assertTrue(blockedHttp.contains("\"status\":403"))

        var wsErr = ""
        val ws = ParentRuntimeNet.openWebSocket(
            url = "wss://relay.example.com/ws",
            headersJson = "{}",
            listener = object : ParentHostWebSocketListener {
                override fun onFailure(message: String) { wsErr = message }
            },
            localOnly = true
        )
        assertNull(ws)
        assertTrue(wsErr.contains("仅本地"))

        // 宿主 adbShell 目标仅允许 RFC1918 私网 IP + 1024..65535 端口
        assertTrue(ParentHostBridgeImpl.isAllowedAdbTarget("192.168.1.10", 5555))
        assertTrue(ParentHostBridgeImpl.isAllowedAdbTarget("10.0.0.5", 5555))
        assertTrue(ParentHostBridgeImpl.isAllowedAdbTarget("172.16.0.9", 37001))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("8.8.8.8", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("127.0.0.1", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("169.254.169.254", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("100.64.1.1", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("tv.example.com", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("192.168.01.1", 5555))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("192.168.1.10", 80))
        assertFalse(ParentHostBridgeImpl.isAllowedAdbTarget("192.168.1.10", 70000))

        // 局域网请求恒禁重定向 + Header 键值换行注入过滤
        assertFalse(ParentRuntimeNet.shouldFollowRedirects("http://192.168.1.88:8099/api/state", localOnly = false))
        assertTrue(ParentRuntimeNet.shouldFollowRedirects("https://example.com/api", localOnly = false))
        assertFalse(ParentRuntimeNet.shouldFollowRedirects("https://example.com/api", localOnly = true))
        val cleanHdrs = ParentRuntimeNet.sanitizeHeaders(
            org.json.JSONObject()
                .put("X-Good", "ok")
                .put("X-BadVal", "ok\r\nX-Injected: 1")
                .put("Bad:Key", "1")
        )
        assertEquals(listOf("X-Good" to "ok"), cleanHdrs)
    }

    @Test
    fun parentRuntimeVerifyRejectsDuplicateZipEntriesAndHttpDownload() {
        val workDir = File.createTempFile("sotv-parent-sec", "").apply { delete(); mkdirs() }
        try {
            fun jdkTool(name: String): String {
                val bin = File(System.getProperty("java.home"), "bin")
                val exe = File(bin, "$name.exe")
                return if (exe.isFile) exe.absolutePath else File(bin, name).takeIf { it.isFile }?.absolutePath ?: name
            }
            fun runTool(vararg cmd: String) {
                val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                assertEquals("tool failed: $out", 0, p.waitFor())
            }
            val ks = File(workDir, "p.jks")
            runTool(
                jdkTool("keytool"), "-genkeypair", "-v",
                "-keystore", ks.absolutePath, "-storepass", "changeit",
                "-alias", "prt", "-keypass", "changeit",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "365",
                "-dname", "CN=StudyOnTVParentTest,OU=QA,O=StudyOnTV,L=SH,ST=SH,C=CN"
            )
            val certSha = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType()).let { store ->
                ks.inputStream().use { store.load(it, "changeit".toCharArray()) }
                ParentRuntimeVerify.sha256Hex(store.getCertificate("prt").encoded)
            }
            val dex = "dex\n035\u0000parent-runtime-bytes".toByteArray()
            val signedApk = File(workDir, "parent-rt.apk")
            ZipOutputStream(signedApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex")); zos.write(dex); zos.closeEntry()
                zos.putNextEntry(ZipEntry("claxses.dex")); zos.write(dex); zos.closeEntry()
                zos.putNextEntry(ZipEntry(ParentRuntimeVerify.MANIFEST_ENTRY))
                zos.write("""{"runtimeVersion":"1.0.1","runtimeCode":2,"minHostApi":1,"maxHostApi":1}""".toByteArray())
                zos.closeEntry()
            }
            runTool(
                jdkTool("jarsigner"), "-keystore", ks.absolutePath,
                "-storepass", "changeit", "-keypass", "changeit",
                "-digestalg", "SHA-256", "-sigalg", "SHA256withRSA",
                signedApk.absolutePath, "prt"
            )

            assertNotNull(ParentRuntimeVerify.verifySignedRuntimeApk(signedApk, setOf(certSha), hostApi = 1))
            assertNull(ParentRuntimeVerify.verifySignedRuntimeApk(signedApk, setOf("f".repeat(64)), hostApi = 1))

            // 构造同名重复 classes.dex 条目必须拒收
            val raw = signedApk.readBytes()
            val f = "claxses.dex".toByteArray(Charsets.US_ASCII)
            val t = "classes.dex".toByteArray(Charsets.US_ASCII)
            var idx = 0
            while (idx <= raw.size - f.size) {
                if ((0 until f.size).all { raw[idx + it] == f[it] }) {
                    System.arraycopy(t, 0, raw, idx, t.size)
                    idx += f.size
                } else idx++
            }
            val dupApk = File(workDir, "dup.apk").apply { writeBytes(raw) }
            assertNull(ParentRuntimeVerify.verifySignedRuntimeApk(dupApk, setOf(certSha), hostApi = 1))

            // 非 HTTPS 下载必须拒绝
            var rejectedHttp = false
            try {
                ParentRuntimeVerify.downloadApk("http://127.0.0.1:9/parent-rt.apk", File(workDir, "out.apk"))
            } catch (e: IllegalArgumentException) {
                rejectedHttp = e.message.orEmpty().contains("HTTPS")
            }
            assertTrue(rejectedHttp)
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun triggerDeviceUpdateCheckSendsBearerTokenBlocksRedirectsAndStripsWsCrlf() {
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val t = Thread {
                repeat(2) { idx ->
                    server.accept().use { sock ->
                        val reader = java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream()))
                        val sb = StringBuilder()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            sb.append(line).append("\n")
                        }
                        seen.add(sb.toString())
                        val resp = if (idx == 0) {
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}"
                        } else {
                            "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/leaked\r\nContent-Length: 0\r\n\r\n"
                        }
                        sock.getOutputStream().write(resp.toByteArray())
                        sock.getOutputStream().flush()
                    }
                }
            }.apply { isDaemon = true; start() }

            assertTrue(ParentRuntimeNet.triggerDeviceUpdateCheck("http://127.0.0.1:$port", "sess_tok_999", localOnly = false))
            assertFalse(ParentRuntimeNet.triggerDeviceUpdateCheck("http://127.0.0.1:$port", "sess_tok_999", localOnly = false))
            assertFalse(ParentRuntimeNet.triggerDeviceUpdateCheck("http://127.0.0.1:$port", "bad\r\nX-Evil: 1", localOnly = false))
            assertFalse(ParentRuntimeNet.triggerDeviceUpdateCheck("http://127.0.0.1:$port", "sess_tok_999", localOnly = true))
            assertFalse(ParentRuntimeNet.triggerDeviceUpdateCheck("http://[invalid", "sess_tok_999", localOnly = false))
            val badUrlRes = org.json.JSONObject(ParentRuntimeNet.httpRequest("""{"url":"http://[invalid","method":"GET"}""", localOnly = false))
            assertFalse(badUrlRes.optBoolean("ok"))
            assertEquals(0, badUrlRes.optInt("status"))

            t.join(3_000)
            assertEquals(2, seen.size)
            assertTrue(seen[0].startsWith("POST /api/update/check "))
            assertTrue(seen[0].contains("Authorization: Bearer sess_tok_999"))
            assertFalse(seen[0].contains("X-Token:"))
        }

        val wsRaw = java.util.concurrent.atomic.AtomicReference("")
        val latch = java.util.concurrent.CountDownLatch(1)
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            Thread {
                server.accept().use { sock ->
                    val reader = java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream()))
                    val sb = StringBuilder()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        sb.append(line).append("\n")
                    }
                    wsRaw.set(sb.toString())
                    sock.getOutputStream().write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    sock.getOutputStream().flush()
                }
            }.apply { isDaemon = true; start() }

            ParentRuntimeNet.openWebSocket(
                url = "ws://127.0.0.1:$port/ws",
                headersJson = org.json.JSONObject().put("X-Safe", "ok").put("X-Bad", "v\r\nX-Injected: 1").toString(),
                listener = object : ParentHostWebSocketListener {
                    override fun onFailure(message: String) = latch.countDown()
                    override fun onClosed(code: Int, reason: String) = latch.countDown()
                },
                localOnly = false
            )
            assertTrue(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(wsRaw.get().contains("X-Safe: ok"))
            assertFalse(wsRaw.get().contains("X-Injected"))
            assertFalse(wsRaw.get().contains("X-Bad"))
        }
    }

    @Test
    fun lanDeviceUpgraderRoutesHttpInstallAndFallsBackToAdbOnLegacyDnsOrError() {
        // 1. 版本分界：v0.5.16 起支持 /api/update/install，更早直接走无线 ADB
        assertFalse(LanDeviceUpgrader.supportsLanRemoteInstall(""))
        assertFalse(LanDeviceUpgrader.supportsLanRemoteInstall("0.5.1"))
        assertFalse(LanDeviceUpgrader.supportsLanRemoteInstall("0.5.15"))
        assertTrue(LanDeviceUpgrader.supportsLanRemoteInstall("0.5.16"))
        assertTrue(LanDeviceUpgrader.supportsLanRemoteInstall("v0.6.8"))
        assertTrue(LanDeviceUpgrader.supportsLanRemoteInstall("1.0.0"))

        val now = 1_700_000_000_000L
        val devicesJson = org.json.JSONArray()
            .put(org.json.JSONObject().put("id", "tv-old").put("name", "客厅电视").put("ip", "192.168.1.20").put("port", 8099).put("scheme", "http").put("version", "0.6.8").put("isTv", true).put("lastSeenAt", now - 30_000L))
            .put(org.json.JSONObject().put("id", "tv-stale").put("name", "卧室电视").put("ip", "192.168.1.21").put("port", 8099).put("scheme", "http").put("version", "0.6.8").put("isTv", true).put("lastSeenAt", now - 3_600_000L))
            .put(org.json.JSONObject().put("id", "tv-latest").put("name", "书房平板").put("ip", "192.168.1.22").put("port", 8099).put("scheme", "http").put("version", "0.7.3").put("isTv", false).put("lastSeenAt", now - 5_000L))
            .toString()

        // 2. 候选设备过滤：仅选中最近在线且低于最新版的设备；LOCAL_ONLY 或 onlineCount=0 返回空
        val candidates = LanDeviceUpgrader.selectUpgradeCandidates(devicesJson, "0.7.3", onlineCount = 1, localOnly = false, nowMs = now)
        assertEquals(listOf("tv-old"), candidates.map { it.id })
        assertTrue(LanDeviceUpgrader.selectUpgradeCandidates(devicesJson, "0.7.3", onlineCount = 0, localOnly = false, nowMs = now).isEmpty())
        assertTrue(LanDeviceUpgrader.selectUpgradeCandidates(devicesJson, "0.7.3", onlineCount = 1, localOnly = true, nowMs = now).isEmpty())

        fun makeBridge(
            localOnly: Boolean = false,
            token: String = "a".repeat(64),
            handler: (method: String, url: String, auth: String) -> String
        ): ParentHostBridge = object : ParentHostBridge {
            override val env = ParentHostEnv("0.7.3", 82, localOnly, debug = true)
            override fun log(level: String, tag: String, message: String) {}
            override fun devicesJson(): String = devicesJson
            override fun getSessionToken(deviceId: String): String = token
            override fun httpRequest(reqJson: String): String {
                val req = org.json.JSONObject(reqJson)
                val auth = req.optJSONObject("headers")?.optString("Authorization").orEmpty()
                return handler(req.optString("method"), req.optString("url"), auth)
            }
        }

        fun resp(status: Int, body: org.json.JSONObject = org.json.JSONObject()): String =
            org.json.JSONObject().put("ok", status in 200..299).put("status", status).put("body", body.toString()).toString()

        val devV68 = candidates.first()
        val devV51 = devV68.copy(id = "tv-v51", version = "0.5.1")

        // 3. v0.5.1 不发任何 HTTP，直接切 ADB
        var called = 0
        val rV51 = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV51, "0.7.3", makeBridge { _, _, _ -> called++; resp(200) }, {}, sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.FALLBACK_ADB, rV51.stage)
        assertEquals(0, called)

        // 4. EU LOCAL_ONLY 严禁发起任何请求
        val rLocal = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3", makeBridge(localOnly = true) { _, _, _ -> called++; resp(200) }, {}, sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.LOCAL_ONLY_DEVICE, rLocal.stage)
        assertEquals(0, called)

        // 5. v0.6.8 已预下载 + device_owner 静默更新成功，且带 Bearer 令牌
        val seenReqs = ArrayList<String>()
        var pollStep = 0
        val rSilent = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3",
            makeBridge { method, url, auth ->
                seenReqs.add("$method $url")
                assertEquals("Bearer ${"a".repeat(64)}", auth)
                when {
                    method == "GET" && pollStep == 0 -> {
                        pollStep++
                        resp(200, org.json.JSONObject().put("hasUpdate", true).put("latest", "0.7.3").put("silentCapability", "device_owner").put("installState", "idle"))
                    }
                    method == "POST" && url.endsWith("/api/update/install") ->
                        resp(200, org.json.JSONObject().put("hasUpdate", true).put("latest", "0.7.3").put("silentCapability", "device_owner").put("installState", "downloading").put("installProgress", 50))
                    else ->
                        resp(200, org.json.JSONObject().put("hasUpdate", true).put("latest", "0.7.3").put("silentCapability", "device_owner").put("installState", "installing"))
                }
            },
            {},
            sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.DONE_SILENT, rSilent.stage)
        assertEquals(
            listOf(
                "GET http://192.168.1.20:8099/api/update",
                "POST http://192.168.1.20:8099/api/update/install",
                "GET http://192.168.1.20:8099/api/update"
            ),
            seenReqs
        )

        // 6. v0.6.8 普通机型（confirm）拉起电视安装确认页
        var confirmStep = 0
        val rConfirm = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3",
            makeBridge { method, _, _ ->
                if (method == "POST") resp(200, org.json.JSONObject().put("installState", "installing").put("silentCapability", "confirm"))
                else {
                    confirmStep++
                    resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "idle").put("silentCapability", "confirm"))
                }
            },
            {},
            sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.DONE_CONFIRM, rConfirm.stage)

        // 7. v0.6.8 未查出新版 -> 触发 /api/update/check 后仍无新版（蒲公英 DNS 失败）-> 自动回退无线 ADB
        val dnsReqs = ArrayList<String>()
        val rDnsFail = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3",
            makeBridge { method, url, _ ->
                dnsReqs.add("$method ${url.substringAfter("8099")}")
                if (method == "POST") resp(200, org.json.JSONObject().put("hasUpdate", false).put("checking", true))
                else resp(200, org.json.JSONObject().put("hasUpdate", false).put("checking", false))
            },
            {},
            sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.FALLBACK_ADB, rDnsFail.stage)
        assertTrue(dnsReqs.contains("POST /api/update/check"))
        assertFalse(dnsReqs.contains("POST /api/update/install"))

        // 8. 触发 /api/update/install 后设备下载报错 -> 自动回退无线 ADB
        val rDlError = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3",
            makeBridge { method, _, _ ->
                if (method == "POST") resp(200, org.json.JSONObject().put("installState", "downloading"))
                else resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "error").put("installMessage", "下载失败"))
            },
            {},
            sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.FALLBACK_ADB, rDlError.stage)

        // 9. 401 未登录 -> 提示去登录或改用 ADB；403 纯本地设备 -> 直接停止不切 ADB；404 -> 自动切 ADB
        assertEquals(
            LanDeviceUpgrader.Stage.NEEDS_LOGIN,
            LanDeviceUpgrader.executeLanFirstUpgrade(devV68, "0.7.3", makeBridge { _, _, _ -> resp(401) }, {}, sleepMs = {}).stage
        )
        assertEquals(
            LanDeviceUpgrader.Stage.LOCAL_ONLY_DEVICE,
            LanDeviceUpgrader.executeLanFirstUpgrade(devV68, "0.7.3", makeBridge { _, _, _ -> resp(403) }, {}, sleepMs = {}).stage
        )
        assertEquals(
            LanDeviceUpgrader.Stage.FALLBACK_ADB,
            LanDeviceUpgrader.executeLanFirstUpgrade(devV68, "0.7.3", makeBridge { _, _, _ -> resp(404) }, {}, sleepMs = {}).stage
        )

        // 10. 预下载并发占位竞态：首次 POST install 撞上预下载中，预下载结束回到 idle+apkReady 后自动补发一次 install 并成功
        var installPosts = 0
        var raceGets = 0
        val rRace = LanDeviceUpgrader.executeLanFirstUpgrade(
            devV68, "0.7.3",
            makeBridge { method, url, _ ->
                if (method == "POST" && url.endsWith("/api/update/install")) {
                    installPosts++
                    if (installPosts == 1) resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "downloading").put("installProgress", 80))
                    else resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "installing").put("silentCapability", "self_update"))
                } else {
                    raceGets++
                    if (raceGets == 1) resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "downloading").put("apkReady", false))
                    else resp(200, org.json.JSONObject().put("hasUpdate", true).put("installState", "idle").put("apkReady", true))
                }
            },
            {},
            sleepMs = {}
        )
        assertEquals(LanDeviceUpgrader.Stage.DONE_SILENT, rRace.stage)
        assertEquals(2, installPosts)
    }

    @Test
    fun parentHomeRuntimeViewValidatesManualHostAndManifestUpdates() {
        // 仅本地版严禁域名与公网/回环/前导零地址
        assertEquals(Triple("192.168.1.20", 8099, "http"), ParentHomeRuntimeView.parseManualHost("192.168.1.20", localOnly = true))
        assertEquals(Triple("10.0.0.5", 9000, "http"), ParentHomeRuntimeView.parseManualHost("10.0.0.5:9000", localOnly = true))
        assertNull(ParentHomeRuntimeView.parseManualHost("tv.example.com", localOnly = true))
        assertNull(ParentHomeRuntimeView.parseManualHost("8.8.8.8", localOnly = true))
        assertNull(ParentHomeRuntimeView.parseManualHost("192.168.01.1", localOnly = true))
        assertNull(ParentHomeRuntimeView.parseManualHost("127.0.0.1", localOnly = true))

        // 标准版允许域名/HTTPS/Tailscale，仍拦截 localhost 与回环
        assertEquals(Triple("tv.example.com", 443, "https"), ParentHomeRuntimeView.parseManualHost("https://tv.example.com", localOnly = false))
        assertEquals(Triple("100.64.1.8", 8099, "http"), ParentHomeRuntimeView.parseManualHost("100.64.1.8", localOnly = false))
        assertNull(ParentHomeRuntimeView.parseManualHost("localhost:8099", localOnly = false))
        assertNull(ParentHomeRuntimeView.parseManualHost("127.0.0.1:8099", localOnly = false))
        assertNull(ParentHomeRuntimeView.parseManualHost("[::1]:8099", localOnly = false))

        val manifest = """
            {
              "version": "0.7.5",
              "versionCode": 85,
              "assets": {
                "tv": {
                  "url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.7.5/StudyOnTV-Android-TV-v0.7.5.apk",
                  "sha256": "${"a".repeat(64)}",
                  "size": 4454273
                },
                "mobile": {
                  "url": "http://insecure.example.com/mobile.apk",
                  "sha256": "${"b".repeat(64)}",
                  "size": 4455001
                },
                "parent": {
                  "version": "0.7.4",
                  "versionCode": 84,
                  "notes": "- 修复深色主题弹窗与按钮对比度",
                  "pgyerUrl": "https://www.pgyer.com/tilegetijiazhangduan",
                  "url": "https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.4/StudyOnTV-Parent-v0.7.4.apk",
                  "sha256": "${"c".repeat(64)}"
                }
              }
            }
        """.trimIndent()
        val (latestDev, parentUpd) = ParentHomeRuntimeView.parseManifestForHome(manifest, "0.7.3", 82)
        assertEquals("0.7.5", latestDev)
        assertNotNull(parentUpd)
        assertEquals("0.7.4", parentUpd!!.version)
        assertEquals("https://www.pgyer.com/tilegetijiazhangduan", parentUpd.url)
        assertEquals("https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.4/StudyOnTV-Parent-v0.7.4.apk", parentUpd.apkUrl)
        assertEquals("c".repeat(64), parentUpd.sha256)

        val (_, noUpd) = ParentHomeRuntimeView.parseManifestForHome(manifest, "0.7.4", 84)
        assertNull(noUpd)

        // parseTargetAssets 仅接收 HTTPS 资源，丢弃 HTTP 明文下载链接
        val targetAssets = TargetApkPreloader.parseTargetAssets(manifest)
        assertEquals(setOf("tv"), targetAssets.keys)
        assertEquals("0.7.5", targetAssets["tv"]!!.version)
        assertEquals("a".repeat(64), targetAssets["tv"]!!.sha256)
        assertEquals(4454273L, targetAssets["tv"]!!.size)

        // ParentUpdater.parseManifestUpdate 同步提取直连 apkUrl 与 sha256
        val hostUpd = ParentUpdater.parseManifestUpdate(manifest, "0.7.3", 82)
        assertNotNull(hostUpd)
        assertEquals("https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.4/StudyOnTV-Parent-v0.7.4.apk", hostUpd!!.apkUrl)
        assertEquals("c".repeat(64), hostUpd.sha256)

        // 蒲公英直查解析与多源合并：旧 CDN 缓存不可覆盖更高版本，同版本保留清单 sha256
        val pgyerJson = """
            {
              "code": 0,
              "data": {
                "haveNewVersion": true,
                "version": "0.7.5",
                "build": "84",
                "downloadURL": "http://www.pgyer.com/app/installUpdate/abc123",
                "appUrl": "https://www.pgyer.com/tilegetijiazhangduan",
                "releaseNote": "- 更换新图标"
              }
            }
        """.trimIndent()
        val (pgyerOk, pgyerUpd) = ParentHomeRuntimeView.parsePgyerUpdate(pgyerJson, "0.7.3", 82)
        assertTrue(pgyerOk)
        assertNotNull(pgyerUpd)
        assertEquals("0.7.5", pgyerUpd!!.version)
        assertEquals("https://www.pgyer.com/app/installUpdate/abc123", pgyerUpd.apkUrl)

        val mergedHigher = ParentHomeRuntimeView.pickNewerParentUpdate(pgyerUpd, parentUpd)
        assertEquals("0.7.5", mergedHigher!!.version)
        val sameVerManifest = parentUpd.copy(version = "0.7.5")
        val mergedSame = ParentHomeRuntimeView.pickNewerParentUpdate(pgyerUpd, sameVerManifest)
        assertEquals("0.7.5", mergedSame!!.version)
        assertEquals("https://www.pgyer.com/app/installUpdate/abc123", mergedSame.apkUrl)
        assertEquals("c".repeat(64), mergedSame.sha256)

        val (pgyerNoNewOk, pgyerNoNew) = ParentHomeRuntimeView.parsePgyerUpdate(
            """{"code":0,"data":{"haveNewVersion":false}}""",
            "0.7.5",
            84
        )
        assertTrue(pgyerNoNewOk)
        assertNull(pgyerNoNew)

        // UDP 发现包必须为标准 JSON 格式，/api/hello 解析必须优先读取 id 与 name 字段
        val discoverObj = org.json.JSONObject(String(ParentHomeRuntimeView.buildDiscoverPacketBytes(), Charsets.UTF_8))
        assertEquals("SOTV_DISCOVER_V1", discoverObj.optString("magic"))
        val helloDev = ParentHomeRuntimeView.parseHelloJson(
            """{"app":"StudyOnTV","id":"5e1a50a3ea3a4832","name":"DBY-W09","version":"0.7.4","isTv":false,"questions":31}""",
            "192.168.31.152",
            8099,
            "http"
        )
        assertNotNull(helloDev)
        assertEquals("5e1a50a3ea3a4832", helloDev!!.id)
        assertEquals("DBY-W09", helloDev.name)
        assertEquals("0.7.4", helloDev.version)
        assertFalse(helloDev.isTv)
        assertEquals(31, helloDev.questions)
    }

    @Test
    fun parentApkProviderAndPreloaderEnforceSecurityAndCacheInvariants() {
        // 1. ParentApkProvider 文件名白名单：严防路径穿越与非 APK 访问
        assertTrue(ParentApkProvider.isSafeApkFileName("parent-update.apk"))
        assertTrue(ParentApkProvider.isSafeApkFileName("StudyOnTV-Parent-v0.7.4.apk"))
        assertFalse(ParentApkProvider.isSafeApkFileName(""))
        assertFalse(ParentApkProvider.isSafeApkFileName("../parent-update.apk"))
        assertFalse(ParentApkProvider.isSafeApkFileName("sub/parent-update.apk"))
        assertFalse(ParentApkProvider.isSafeApkFileName("sub\\parent-update.apk"))
        assertFalse(ParentApkProvider.isSafeApkFileName("parent..apk"))
        assertFalse(ParentApkProvider.isSafeApkFileName("secret.db"))
        assertFalse(ParentApkProvider.isSafeApkFileName("a".repeat(95) + ".apk"))

        // 2. 自身 APK 预下载就绪校验：版本、ZIP 头、大小、SHA-256 全量约束
        val shaOk = "a".repeat(64)
        val shaBad = "b".repeat(64)
        assertTrue(ParentApkPreloader.checkSelfApkReady(true, 4096L, true, "0.7.4", shaOk, "0.7.4", shaOk))
        assertTrue(ParentApkPreloader.checkSelfApkReady(true, 4096L, true, "v0.7.4", "", "0.7.4", shaOk))
        assertFalse(ParentApkPreloader.checkSelfApkReady(false, 4096L, true, "0.7.4", shaOk, "0.7.4", shaOk))
        assertFalse(ParentApkPreloader.checkSelfApkReady(true, 512L, true, "0.7.4", shaOk, "0.7.4", shaOk))
        assertFalse(ParentApkPreloader.checkSelfApkReady(true, 4096L, false, "0.7.4", shaOk, "0.7.4", shaOk))
        assertFalse(ParentApkPreloader.checkSelfApkReady(true, 4096L, true, "0.7.5", shaOk, "0.7.4", shaOk))
        assertFalse(ParentApkPreloader.checkSelfApkReady(true, 4096L, true, "0.7.4", shaOk, "0.7.4", shaBad))

        // 3. 候选下载源构造：优先蒲公英 + 镜像，再 GitHub Release，过滤一切非 HTTPS
        val upd = ParentUpdater.UpdateInfo(
            version = "0.7.4",
            versionCode = 84,
            notes = "",
            pageUrl = "https://www.pgyer.com/tilegetijiazhangduan",
            fallbackUrl = "http://evil.example.com/fake.apk",
            apkUrl = "https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.4/StudyOnTV-Parent-v0.7.4.apk",
            sha256 = shaOk
        )
        val candidates = ParentApkPreloader.buildSelfDownloadCandidates(upd, "https://www.pgyer.com/app/installUpdate/abc123")
        assertEquals(
            listOf(
                "https://www.pgyer.com/app/installUpdate/abc123",
                "https://api.pgyer.com/app/installUpdate/abc123",
                "https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.4/StudyOnTV-Parent-v0.7.4.apk"
            ),
            candidates
        )
        assertTrue(candidates.all { it.startsWith("https://") })

        // 4. 受控端预下载变体决策：空设备预下 TV；有旧版 TV/平板按需预下；全最新则不下载
        assertEquals(listOf(TvProvisioner.TargetFlavor.TV), ParentApkPreloader.resolveTargetFlavorsToPreload(emptyList(), "0.7.3"))
        assertEquals(listOf("tv"), TargetApkPreloader.selectFlavorsToPreload(emptyList(), "0.7.3"))

        val devTvOld = DeviceStore.SavedDevice("1", "电视", "192.168.1.2", 8099, "0.6.8", true, 10, false, 1L)
        val devMobNew = DeviceStore.SavedDevice("2", "平板", "192.168.1.3", 8099, "0.7.3", false, 10, false, 1L)
        val devMobOld = DeviceStore.SavedDevice("3", "旧平板", "192.168.1.4", 8099, "0.7.1", false, 10, false, 1L)
        assertEquals(
            listOf(TvProvisioner.TargetFlavor.TV),
            ParentApkPreloader.resolveTargetFlavorsToPreload(listOf(devTvOld, devMobNew), "0.7.3")
        )
        assertEquals(
            listOf(TvProvisioner.TargetFlavor.TV, TvProvisioner.TargetFlavor.MOBILE),
            ParentApkPreloader.resolveTargetFlavorsToPreload(listOf(devTvOld, devMobOld), "0.7.3")
        )
        assertTrue(ParentApkPreloader.resolveTargetFlavorsToPreload(listOf(devMobNew), "0.7.3").isEmpty())
        assertEquals(listOf("tv"), TargetApkPreloader.selectFlavorsToPreload(listOf(true to "0.6.8", false to "0.7.3"), "0.7.3"))
        assertTrue(TargetApkPreloader.selectFlavorsToPreload(listOf(false to "0.7.3"), "0.7.3").isEmpty())

        // 5. 预下载缓存校验、旧缓存清理与 HTTPS 强制拦截
        val workDir = File.createTempFile("sotv-preload-cache", "").apply { delete(); mkdirs() }
        try {
            val fOld = TargetApkPreloader.cachedApkFile(workDir, "tv", "0.7.2")
            val fNew = TargetApkPreloader.cachedApkFile(workDir, "tv", "0.7.3")
            val fMob = TargetApkPreloader.cachedApkFile(workDir, "mobile", "0.7.2")
            fun writeFakeApk(file: File, payload: String) {
                ZipOutputStream(file.outputStream()).use { zos ->
                    zos.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
                    zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                    zos.write(payload.repeat(250).toByteArray())
                    zos.closeEntry()
                }
            }
            writeFakeApk(fOld, "old-tv-")
            writeFakeApk(fNew, "new-tv-")
            writeFakeApk(fMob, "old-mob-")
            assertTrue(fNew.length() >= 1024L)
            assertTrue(TargetApkPreloader.isValidCachedApk(fNew, "", fNew.length()))
            assertFalse(TargetApkPreloader.isValidCachedApk(fNew, shaBad, 0L))
            assertFalse(TargetApkPreloader.isValidCachedApk(fNew, "", fNew.length() + 1))

            TargetApkPreloader.cleanupStaleCachedApks(workDir, "tv", keepFileName = fNew.name)
            assertFalse(fOld.exists())
            assertTrue(fNew.exists())
            assertTrue(fMob.exists())

            var hostRejectedHttp = false
            try {
                ParentApkPreloader.downloadVerifiedApk(listOf("http://127.0.0.1:9/a.apk"), File(workDir, "x.apk"), "", 1024L * 1024L) {}
            } catch (e: IllegalArgumentException) {
                hostRejectedHttp = e.message.orEmpty().contains("HTTPS")
            }
            assertTrue(hostRejectedHttp)

            var rtRejectedHttp = false
            try {
                TargetApkPreloader.downloadVerifiedApk(listOf("http://127.0.0.1:9/a.apk"), File(workDir, "y.apk"), "")
            } catch (e: IllegalArgumentException) {
                rtRejectedHttp = e.message.orEmpty().contains("HTTPS")
            }
            assertTrue(rtRejectedHttp)
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun homeAndRemoteDeviceListsKeepStableOrderAcrossRepeatedProbes() {
        val existing = listOf(
            ParentHomeRuntimeView.SavedDev("tv-1", "家里电视", "192.168.31.10", 8099, "http", "0.7.5", true, 349, false, 100L),
            ParentHomeRuntimeView.SavedDev("mob-2", "我的手机", "192.168.31.11", 8099, "http", "0.6.7", false, 357, false, 200L),
            ParentHomeRuntimeView.SavedDev("pad-3", "小米平板", "192.168.31.12", 8099, "http", "0.7.4", false, 417, false, 300L)
        )
        val afterHit2 = ParentHomeRuntimeView.mergeDevicesStable(
            existing,
            listOf(existing[1].copy(lastSeenAt = 10_000L, version = "0.7.5"))
        )
        assertEquals(listOf("tv-1", "mob-2", "pad-3"), afterHit2.map { it.id })
        val afterHit1 = ParentHomeRuntimeView.mergeDevicesStable(
            afterHit2,
            listOf(existing[0].copy(lastSeenAt = 10_500L))
        )
        assertEquals(listOf("tv-1", "mob-2", "pad-3"), afterHit1.map { it.id })

        // 远程设备探测刷新在线状态时原地更新，不把后回包的设备顶到第一条
        val kv = mutableMapOf<String, String>()
        val bridge = object : ParentHostBridge {
            override val env = ParentHostEnv("0.7.6", 85, localOnly = false, debug = true)
            override fun log(level: String, tag: String, message: String) {}
            override fun kvGet(key: String): String = kv[key].orEmpty()
            override fun kvSet(key: String, value: String): Boolean { kv[key] = value; return true }
        }
        val codeA = "sotv1:${ParentRemoteCrypto.encodeBase64Url(ByteArray(32) { (it + 1).toByte() })}@wss://relay.example.com/ws"
        val codeB = "sotv1:${ParentRemoteCrypto.encodeBase64Url(ByteArray(32) { (it + 65).toByte() })}@wss://relay.example.com/ws"
        val parsedA = ParentRemoteCrypto.parsePairCode(codeA)!!
        val parsedB = ParentRemoteCrypto.parsePairCode(codeB)!!
        val roomA = ParentRemoteCrypto.deriveKeys(parsedA.rawKey).roomId
        val roomB = ParentRemoteCrypto.deriveKeys(parsedB.rawKey).roomId
        val devA = ParentRemoteTunnel.RemoteDevice("rem-a", "电视A", parsedA.normalizedCode, parsedA.relayUrl, roomA, "0.7.5", true, 100, 100L)
        val devB = ParentRemoteTunnel.RemoteDevice("rem-b", "平板B", parsedB.normalizedCode, parsedB.relayUrl, roomB, "0.7.5", false, 200, 200L)
        ParentRemoteTunnel.saveOrUpdate(bridge, devA)
        val both = ParentRemoteTunnel.saveOrUpdate(bridge, devB)
        assertEquals(listOf("rem-a", "rem-b"), both.map { it.id })
        val afterProbeB = ParentRemoteTunnel.saveOrUpdate(bridge, devB.copy(lastSeenAt = 9_999L, questions = 201))
        assertEquals(listOf("rem-a", "rem-b"), afterProbeB.map { it.id })
        assertEquals(201, afterProbeB[1].questions)
    }

    @Test
    fun exportFileSecuritySanitizesPathTraversalAndResolvesWeChatSafeShareMime() {
        assertTrue(ParentApkProvider.isSafeExportFileName("studyontv-logs-20261223-2100.zip"))
        assertTrue(ParentApkProvider.isSafeExportFileName("wrong-questions-小明-语文-20261223.md"))
        assertFalse(ParentApkProvider.isSafeExportFileName("../evil.zip"))
        assertFalse(ParentApkProvider.isSafeExportFileName("sub/file.json"))
        assertFalse(ParentApkProvider.isSafeExportFileName(".hidden.json"))
        assertFalse(ParentApkProvider.isSafeExportFileName("payload.apk"))
        assertFalse(ParentApkProvider.isSafeExportFileName("bad\u0000name.zip"))

        assertEquals("secret.zip", ParentFileExporter.sanitizeFileName("../../secret.zip"))
        assertEquals("payload.txt", ParentFileExporter.sanitizeFileName("payload.apk"))
        assertEquals("wrong-questions-小明.md", ParentFileExporter.sanitizeFileName("wrong-questions-小明.md"))
        assertEquals("application/zip", ParentFileExporter.resolveShareMime("a.zip"))
        assertEquals("image/jpeg", ParentFileExporter.resolveShareMime("shot.jpg"))
        assertEquals("application/octet-stream", ParentFileExporter.resolveShareMime("backup.json"))
        assertEquals("application/octet-stream", ParentFileExporter.resolveShareMime("wrong.md"))
        assertEquals("application/octet-stream", ParentFileExporter.resolveMediaStoreMime("wrong.md"))
    }

    @Test
    fun remoteFileChooserResolvesBroadMimeForDocumentsAndHandlesEmptyCancel() {
        assertEquals("*/*", ParentRemoteFileChooser.resolveFileChooserMimeType(null))
        assertEquals("*/*", ParentRemoteFileChooser.resolveFileChooserMimeType(emptyArray()))
        assertEquals(
            "*/*",
            ParentRemoteFileChooser.resolveFileChooserMimeType(arrayOf(".json", ".docx", ".pdf", ".txt", "application/json"))
        )
        assertEquals(
            "*/*",
            ParentRemoteFileChooser.resolveFileChooserMimeType(arrayOf("image/*", ".json"))
        )
        assertEquals("image/*", ParentRemoteFileChooser.resolveFileChooserMimeType(arrayOf("image/*", ".svg", "image/svg+xml")))
        assertEquals("audio/*", ParentRemoteFileChooser.resolveFileChooserMimeType(arrayOf(".mp3", "audio/wav")))
        assertEquals("video/*", ParentRemoteFileChooser.resolveFileChooserMimeType(arrayOf("video/mp4", ".webm")))

        assertNull(ParentRemoteFileChooser.extractSelectedUris(android.app.Activity.RESULT_CANCELED, null))
        assertNull(ParentRemoteFileChooser.extractSelectedUris(android.app.Activity.RESULT_OK, null))
    }
}
