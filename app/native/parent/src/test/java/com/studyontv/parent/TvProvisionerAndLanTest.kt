package com.studyontv.parent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvProvisionerAndLanTest {

    @Test
    fun privateLanIpValidationRejectsPublicLoopbackAndOctal() {
        assertTrue(LanNet.isPrivateLanIp("10.0.0.1"))
        assertTrue(LanNet.isPrivateLanIp("172.16.0.1"))
        assertTrue(LanNet.isPrivateLanIp("172.31.255.254"))
        assertTrue(LanNet.isPrivateLanIp("192.168.31.85"))

        assertFalse(LanNet.isPrivateLanIp("8.8.8.8"))
        assertFalse(LanNet.isPrivateLanIp("127.0.0.1"))
        assertFalse(LanNet.isPrivateLanIp("169.254.1.10"))
        assertFalse(LanNet.isPrivateLanIp("172.15.0.1"))
        assertFalse(LanNet.isPrivateLanIp("172.32.0.1"))
        assertFalse(LanNet.isPrivateLanIp("192.168.01.1"))
        assertFalse(LanNet.isPrivateLanIp("192.168.1.256"))
        assertFalse(LanNet.isPrivateLanIp("example.com"))
    }

    @Test
    fun parsePrivateLanHostHandlesPrefixesPathsAndPorts() {
        assertEquals(LanNet.ParsedHost("192.168.31.85", 8099), LanNet.parsePrivateLanHost("192.168.31.85"))
        assertEquals(
            LanNet.ParsedHost("192.168.31.85", 5555),
            LanNet.parsePrivateLanHost("http://192.168.31.85:5555/admin/", 8099)
        )
        assertNull(LanNet.parsePrivateLanHost("192.168.31.85:80"))
        assertNull(LanNet.parsePrivateLanHost("8.8.8.8:8099"))
        assertNull(LanNet.parsePrivateLanHost("192.168.31.85:70000"))
    }

    @Test
    fun parsePeerPacketValidatesMagicAndPrivateSender() {
        val json = """{"magic":"SOTV_PEER_V1","id":"dev-1","name":"客厅电视","port":8099,"version":"0.5.9","isTv":true,"questions":42}"""
        val bytes = json.toByteArray(Charsets.UTF_8)

        val ok = LanNet.parsePeerPacket(bytes, bytes.size, "192.168.1.50", nowMs = 1000L)
        assertNotNull(ok)
        assertEquals("dev-1", ok!!.id)
        assertEquals("客厅电视", ok.name)
        assertEquals(42, ok.questions)

        assertNull(LanNet.parsePeerPacket(bytes, bytes.size, "8.8.8.8"))
        val badMagic = """{"magic":"OTHER","port":8099}""".toByteArray()
        assertNull(LanNet.parsePeerPacket(badMagic, badMagic.size, "192.168.1.50"))
    }

    @Test
    fun buildSubnetScanIpsExcludesSelfAndCovers253Hosts() {
        val ips = LanNet.buildSubnetScanIps(listOf("192.168.31.85"))
        assertEquals(253, ips.size)
        assertFalse(ips.contains("192.168.31.85"))
        assertTrue(ips.contains("192.168.31.1"))
        assertTrue(ips.contains("192.168.31.254"))
        assertTrue(ips.all { LanNet.isPrivateLanIp(it) })
        // 非私网 IP 不得生成任何扫描目标
        assertTrue(LanNet.buildSubnetScanIps(listOf("8.8.8.8", "127.0.0.1")).isEmpty())
    }

    @Test
    fun lanScannerPoolSizeAvoidsStarvationAndTriggersSubnetFallbackOnlyWhenNeeded() {
        assertEquals(4, ParentLanScanner.computeScanPoolSize(0))
        assertEquals(4, ParentLanScanner.computeScanPoolSize(2))
        assertEquals(10, ParentLanScanner.computeScanPoolSize(8))
        assertEquals(12, ParentLanScanner.computeScanPoolSize(10))
        assertEquals(12, ParentLanScanner.computeScanPoolSize(25))

        // 在线为 0 -> 触发子网兜底（即使没有已存设备）
        assertTrue(ParentLanScanner.shouldRunSubnetFallback(emptySet(), emptySet()))
        assertTrue(ParentLanScanner.shouldRunSubnetFallback(setOf("tv-1"), emptySet()))
        // 已存设备未全部在线（如 IP 变动） -> 触发子网兜底
        assertTrue(ParentLanScanner.shouldRunSubnetFallback(setOf("tv-1", "tv-2"), setOf("tv-1")))
        // 全部已存设备都已在线（含额外新设备） -> 跳过子网兜底
        assertFalse(ParentLanScanner.shouldRunSubnetFallback(setOf("tv-1", "tv-2"), setOf("tv-1", "tv-2")))
        assertFalse(ParentLanScanner.shouldRunSubnetFallback(setOf("tv-1"), setOf("tv-1", "tv-new")))
        // 无已存设备但已搜到在线设备 -> 跳过子网兜底
        assertFalse(ParentLanScanner.shouldRunSubnetFallback(emptySet(), setOf("tv-new")))
    }

    @Test
    fun lanScannerPrefersLiveChannelsOverStaleMdnsAndDetectsQuestionChanges() {
        val staleMdns = ParentLanScanner.Candidate(
            LanNet.DiscoveredDevice("pad-1", "大宝", "192.168.1.20", 8099, "0.6.9", false, 600, 100L),
            ParentLanScanner.SOURCE_MDNS
        )
        val liveUdp = ParentLanScanner.Candidate(
            LanNet.DiscoveredDevice("pad-1", "大宝", "192.168.1.20", 8099, "0.6.9", false, 1280, 120L),
            ParentLanScanner.SOURCE_UDP
        )
        val liveHello = ParentLanScanner.Candidate(
            LanNet.DiscoveredDevice("pad-1", "大宝", "192.168.1.20", 8099, "0.6.9", false, 1280, 130L),
            ParentLanScanner.SOURCE_HELLO
        )

        // mDNS 后到不得覆盖 UDP 或 /api/hello 的实时题数
        assertTrue(ParentLanScanner.shouldAcceptCandidate(null, staleMdns))
        assertTrue(ParentLanScanner.shouldAcceptCandidate(staleMdns, liveUdp))
        assertTrue(ParentLanScanner.shouldAcceptCandidate(liveUdp, liveHello))
        assertFalse(ParentLanScanner.shouldAcceptCandidate(liveUdp, staleMdns))
        assertFalse(ParentLanScanner.shouldAcceptCandidate(liveHello, staleMdns))
        assertFalse(ParentLanScanner.shouldAcceptCandidate(liveHello, liveUdp))

        // 仅收到 mDNS 时不得跳过 /api/hello 直连探测
        assertFalse(ParentLanScanner.shouldSkipHelloProbe(null))
        assertFalse(ParentLanScanner.shouldSkipHelloProbe(staleMdns))
        assertTrue(ParentLanScanner.shouldSkipHelloProbe(liveUdp))
        assertTrue(ParentLanScanner.shouldSkipHelloProbe(liveHello))

        // 仅题数或版本变化也必须触发列表流式刷新
        assertTrue(ParentLanScanner.hasDisplayChange(staleMdns.device, liveUdp.device))
        assertFalse(ParentLanScanner.hasDisplayChange(liveUdp.device, liveHello.device))
    }

    @Test
    fun lanInterfaceFilterExcludesVpnCellularAndPrioritizesWifiAndEthernet() {
        assertTrue(LanNet.isLanInterfaceCandidate("wlan0", isUp = true, isLoopback = false, isPointToPoint = false))
        assertTrue(LanNet.isLanInterfaceCandidate("eth0", isUp = true, isLoopback = false, isPointToPoint = false))
        assertTrue(LanNet.isLanInterfaceCandidate("ap0", isUp = true, isLoopback = false, isPointToPoint = false))

        assertFalse(LanNet.isLanInterfaceCandidate("wlan0", isUp = false, isLoopback = false, isPointToPoint = false))
        assertFalse(LanNet.isLanInterfaceCandidate("lo", isUp = true, isLoopback = true, isPointToPoint = false))
        assertFalse(LanNet.isLanInterfaceCandidate("wlan0", isUp = true, isLoopback = false, isPointToPoint = true))
        for (excluded in listOf("tun0", "TUN1", "tap0", "wg0", "ppp0", "rmnet_data0", "ccmni0", "pdp0", "wwan0", "clat4", "v4-rmnet0", "")) {
            assertFalse(
                "Expected excluded interface: $excluded",
                LanNet.isLanInterfaceCandidate(excluded, isUp = true, isLoopback = false, isPointToPoint = false)
            )
        }

        assertEquals(0, LanNet.lanInterfacePriority("wlan0"))
        assertEquals(0, LanNet.lanInterfacePriority("eth0"))
        assertEquals(1, LanNet.lanInterfacePriority("ap0"))
        assertTrue(LanNet.lanInterfacePriority("wlan0") < LanNet.lanInterfacePriority("br0"))
    }

    @Test
    fun deviceStoreMergeTracksIpChangeAndPreservesPin() {
        val existing = listOf(
            DeviceStore.SavedDevice(
                id = "tv-001",
                name = "客厅电视",
                ip = "192.168.31.10",
                port = 8099,
                version = "0.5.8",
                pinned = true,
                lastSeenAt = 100L
            ),
            DeviceStore.SavedDevice(
                id = "pad-002",
                name = "学习平板",
                ip = "192.168.31.20",
                port = 8099,
                version = "0.5.9",
                pinned = false,
                lastSeenAt = 500L
            )
        )
        val discovered = listOf(
            LanNet.DiscoveredDevice("tv-001", "客厅电视", "192.168.31.99", 8099, "0.5.9", true, 120, lastSeenAt = 300L)
        )

        val merged = DeviceStore.mergeDiscovered(existing, discovered)
        assertEquals(2, merged.size)
        // 置顶设备仍排第一，且 IP 自动更新为 192.168.31.99
        assertEquals("tv-001", merged[0].id)
        assertEquals("192.168.31.99", merged[0].ip)
        assertEquals("0.5.9", merged[0].version)
        assertTrue(merged[0].pinned)
        assertEquals("pad-002", merged[1].id)

        // 多个未置顶设备即使回包时间先后不同，也不得按 lastSeenAt 调换顺序
        val multiExisting = listOf(
            DeviceStore.SavedDevice(id = "tv-a", name = "家里电视", ip = "192.168.31.11", lastSeenAt = 100L),
            DeviceStore.SavedDevice(id = "mob-b", name = "我的手机", ip = "192.168.31.12", lastSeenAt = 200L),
            DeviceStore.SavedDevice(id = "pad-c", name = "小米平板", ip = "192.168.31.13", lastSeenAt = 300L)
        )
        val afterSecondRepliesFirst = DeviceStore.mergeDiscovered(
            multiExisting,
            listOf(LanNet.DiscoveredDevice("mob-b", "我的手机", "192.168.31.12", 8099, "0.7.5", false, 357, lastSeenAt = 9_000L))
        )
        assertEquals(listOf("tv-a", "mob-b", "pad-c"), afterSecondRepliesFirst.map { it.id })
        val afterFirstRepliesLater = DeviceStore.mergeDiscovered(
            afterSecondRepliesFirst,
            listOf(LanNet.DiscoveredDevice("tv-a", "家里电视", "192.168.31.11", 8099, "0.7.5", true, 349, lastSeenAt = 9_500L))
        )
        assertEquals(listOf("tv-a", "mob-b", "pad-c"), afterFirstRepliesLater.map { it.id })
    }

    @Test
    fun mergeAccessibilityServicesPreservesExistingAndDeduplicates() {
        val target = "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService"

        assertEquals(target, TvProvisioner.mergeAccessibilityServices(null, target))
        assertEquals(target, TvProvisioner.mergeAccessibilityServices("null\n", target))

        val withTalkBack = "com.google.android.marvin.talkback/.TalkBackService"
        assertEquals(
            "$withTalkBack:$target",
            TvProvisioner.mergeAccessibilityServices(withTalkBack, target)
        )

        // 已存在简写类名时不重复追加
        val alreadyShort = "$withTalkBack:com.studyontv.tv/.WatchAccessibilityService"
        assertEquals(alreadyShort, TvProvisioner.mergeAccessibilityServices(alreadyShort, target))
    }

    @Test
    fun detectIsTvAndResolveTargetPackage() {
        assertTrue(TvProvisioner.detectIsTv("tv,nosdcard", ""))
        assertTrue(TvProvisioner.detectIsTv("default", "feature:android.software.leanback"))
        assertFalse(TvProvisioner.detectIsTv("tablet", "feature:android.hardware.touchscreen"))

        val tvWithApp = TvProvisioner.DeviceInfo("Xiaomi", "MiTV", 28, isTv = true, tvInstalled = true, mobileInstalled = false)
        assertEquals(
            TvProvisioner.PKG_TV,
            TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.FIX_PERMISSIONS_ONLY, null, tvWithApp)
        )
        val emptyTv = tvWithApp.copy(tvInstalled = false)
        assertNull(TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.FIX_PERMISSIONS_ONLY, null, emptyTv))
        assertEquals(
            TvProvisioner.PKG_TV,
            TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.INSTALL_AND_CONFIGURE, null, emptyTv)
        )
    }

    @Test
    fun parseInstallOutputClassifiesSuccessAndCommonFailures() {
        assertTrue(TvProvisioner.parseInstallOutput("Success\n").success)

        val cert = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]")
        assertFalse(cert.success)
        assertTrue(cert.message.contains("签名不一致"))

        val storage = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]")
        assertFalse(storage.success)
        assertTrue(storage.message.contains("存储空间不足"))

        val restricted = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]")
        assertFalse(restricted.success)
        assertTrue(restricted.message.contains("拦截"))
    }

    @Test
    fun buildPermissionPlanAdaptsToAndroidSdk() {
        val api21 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 21, "a/b", "other/.L:com.studyontv.tv/com.studyontv.tv.RevivalListener")
        assertFalse(api21.any { it.id == "perm_install" })
        assertFalse(api21.any { it.id == "perm_battery" })
        assertTrue(api21.any { it.command.contains("GET_USAGE_STATS") })
        val api21Revival = api21.first { it.id == "perm_revival" }
        assertTrue(api21Revival.command.contains("enabled_notification_listeners 'other/.L:com.studyontv.tv/com.studyontv.tv.RevivalListener'"))
        assertNull(api21Revival.fallbackCommand)

        val api29 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 29, "a/b", "other/.L:com.studyontv.tv/com.studyontv.tv.RevivalListener")
        assertTrue(api29.any { it.id == "perm_install" })
        assertTrue(api29.any { it.id == "perm_battery" })
        assertTrue(api29.any { it.command.contains("WRITE_SECURE_SETTINGS") })
        val api29Revival = api29.first { it.id == "perm_revival" }
        assertEquals("cmd notification allow_listener com.studyontv.tv/com.studyontv.tv.RevivalListener", api29Revival.command)
        assertTrue(api29Revival.fallbackCommand!!.contains("enabled_notification_listeners"))
        assertFalse(api29.any { it.id == "perm_notify" })

        val api33 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 33, "a/b")
        assertTrue(api33.any { it.id == "perm_notify" && it.command.contains("POST_NOTIFICATIONS") })
        assertTrue(api33.any { it.id == "perm_revival" })

        assertTrue(TvProvisioner.isCommandOutputError("Unknown command: allow_listener"))
        assertEquals(
            "com.vendor/.Listener:com.studyontv.tv/com.studyontv.tv.RevivalListener",
            TvProvisioner.mergeNotificationListeners(
                "com.vendor/.Listener:null:bad;cmd",
                "com.studyontv.tv/com.studyontv.tv.RevivalListener"
            )
        )
        assertEquals(
            "com.vendor/.Listener:com.studyontv.tv/.RevivalListener",
            TvProvisioner.mergeNotificationListeners(
                "com.vendor/.Listener:com.studyontv.tv/.RevivalListener",
                "com.studyontv.tv/com.studyontv.tv.RevivalListener"
            )
        )
    }

    @Test
    fun deviceStoreValidatesSessionTokenFormat() {
        assertTrue(DeviceStore.isValidSessionToken("a".repeat(64)))
        assertTrue(DeviceStore.isValidSessionToken("0123456789abcdef".repeat(4)))
        assertFalse(DeviceStore.isValidSessionToken(""))
        assertFalse(DeviceStore.isValidSessionToken("a".repeat(63)))
        assertFalse(DeviceStore.isValidSessionToken("g".repeat(64)))
        assertFalse(DeviceStore.isValidSessionToken("A".repeat(64)))
    }

    @Test
    fun resolveFileChooserMimeTypeNeverRestrictsDocumentOrJsonToNarrowMime() {
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(null))
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(emptyArray()))
        assertEquals(
            "*/*",
            DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json", ".docx", ".pdf", ".txt", "application/json"))
        )
        assertEquals(
            "*/*",
            DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json,.docx,.pdf,.txt,application/json"))
        )
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json", "application/json")))
        assertEquals("image/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf("image/*")))
        assertEquals("image/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".png", ".jpg", "image/webp")))
        assertEquals("audio/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf("audio/*")))
    }

    @Test
    fun parentDiagOssKeyRotationAndCrashRetryInvariants() {
        assertTrue(ParentDiag.isAliyunOssEndpoint("https://sotv-logs-bj.oss-cn-beijing.aliyuncs.com"))
        assertFalse(ParentDiag.isAliyunOssEndpoint("https://worker.example.com/upload"))
        assertFalse(ParentDiag.isAliyunOssEndpoint("not-a-url"))

        val key = ParentDiag.ossObjectKey("parent-crash", nowMillis = 1_764_300_000_000L)
        assertTrue(key.startsWith("logs/20251128/1764300000_"))
        assertTrue(key.contains("_parent-crash_"))
        assertTrue(key.endsWith(".zip"))

        val tmpDir = kotlin.io.path.createTempDirectory("parent-diag-test").toFile()
        try {
            val current = java.io.File(tmpDir, "parent.log")
            current.writeText("x".repeat(120))
            ParentDiag.rotateInDir(tmpDir, maxBytes = 100L, keep = 2)
            assertFalse(current.exists())
            assertTrue(java.io.File(tmpDir, "parent.log.1").exists())
        } finally {
            tmpDir.deleteRecursively()
        }

        var writtenBack = ""
        val failed = ParentDiag.runPendingCrashUpload(
            readAndClear = { "RuntimeException: boom" },
            writePending = { writtenBack = it },
            buildZip = { byteArrayOf(1, 2, 3) },
            upload = { 503 }
        )
        assertFalse(failed)
        assertEquals("RuntimeException: boom", writtenBack)

        writtenBack = ""
        val ok = ParentDiag.runPendingCrashUpload(
            readAndClear = { "RuntimeException: boom" },
            writePending = { writtenBack = it },
            buildZip = { byteArrayOf(1, 2, 3) },
            upload = { 200 }
        )
        assertTrue(ok)
        assertEquals("", writtenBack)
    }

    @Test
    fun parentUpdaterSemVerAndManifestPgyerPreference() {
        assertTrue(ParentUpdater.isNewer("0.5.15", "0.5.14"))
        assertTrue(ParentUpdater.isNewer("0.5.14", "0.5.14-beta"))
        assertFalse(ParentUpdater.isNewer("0.5.14", "0.5.14"))
        assertFalse(ParentUpdater.isNewer("0.5.13", "0.5.14"))

        val manifestWithPgyer = """
            {
              "version": "0.5.15",
              "versionCode": 62,
              "notes": "修复若干问题",
              "assets": {
                "parent": {
                  "url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.5.15/StudyOnTV-Parent-v0.5.15.apk",
                  "pgyerUrl": "https://www.pgyer.com/StudyOnTVParent",
                  "pgyerKey": "abc123key"
                }
              }
            }
        """.trimIndent()
        val parsed = ParentUpdater.parseManifestUpdate(manifestWithPgyer, "0.5.14", 61)
        assertNotNull(parsed)
        assertEquals("0.5.15", parsed!!.version)
        assertEquals("https://www.pgyer.com/StudyOnTVParent", parsed.pageUrl)
        assertTrue(parsed.isPgyerPage)
        assertEquals("abc123key", parsed.pgyerKey)

        // 当前已是同版本或更新版本时返回 null
        assertNull(ParentUpdater.parseManifestUpdate(manifestWithPgyer, "0.5.15", 62))
        assertNull(ParentUpdater.parseManifestUpdate(manifestWithPgyer, "0.5.16", 63))

        // 家长端独立发版（assets.parent 自带 version/versionCode/notes）优先于顶层电视版本
        val decoupledManifest = """
            {
              "version": "0.7.1",
              "versionCode": 80,
              "notes": "电视端说明",
              "assets": {
                "parent": {
                  "version": "0.7.2",
                  "versionCode": 81,
                  "notes": "家长端专属更新",
                  "url": "https://github.com/chadyi/StudyOnTV/releases/download/parent-v0.7.2/StudyOnTV-Parent-v0.7.2.apk",
                  "pgyerUrl": "https://www.pgyer.com/tilegetijiazhangduan",
                  "pgyerKey": "parentkey"
                }
              }
            }
        """.trimIndent()
        val decoupled = ParentUpdater.parseManifestUpdate(decoupledManifest, "0.7.1", 80)
        assertNotNull(decoupled)
        assertEquals("0.7.2", decoupled!!.version)
        assertEquals(81, decoupled.versionCode)
        assertEquals("家长端专属更新", decoupled.notes)
        assertNull(ParentUpdater.parseManifestUpdate(decoupledManifest, "0.7.2", 81))

        // 无蒲公英链接时回退到 GitHub APK 直链，再回退到 Releases 页
        assertEquals(
            "https://github.com/chadyi/StudyOnTV/releases/download/v0.5.15/StudyOnTV-Parent-v0.5.15.apk",
            ParentUpdater.resolveDownloadUrl("", "https://github.com/chadyi/StudyOnTV/releases/download/v0.5.15/StudyOnTV-Parent-v0.5.15.apk")
        )
        assertEquals(
            ParentUpdater.RELEASES_FALLBACK_URL,
            ParentUpdater.resolveDownloadUrl("http://insecure.example", "")
        )
    }

    @Test
    fun parseManualHostSupportsAnySubnetAndDomainWhileAutoScanStaysPrivateLan() {
        // Tailscale / CGNAT、公网 IP、域名、HTTPS 反向代理、IPv6 均放行
        assertEquals(LanNet.ParsedHost("100.64.12.34", 8099, "http"), LanNet.parseManualHost("100.64.12.34", localOnly = false))
        assertEquals(LanNet.ParsedHost("47.92.1.2", 18099, "http"), LanNet.parseManualHost("47.92.1.2:18099", localOnly = false))
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 8099, "http"), LanNet.parseManualHost("tv.myhome.example", localOnly = false))
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 443, "https"), LanNet.parseManualHost("https://tv.myhome.example/admin/", localOnly = false))
        assertEquals("https://tv.myhome.example/admin/", LanNet.parseManualHost("https://tv.myhome.example", localOnly = false)!!.adminUrl)
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 8443, "https"), LanNet.parseManualHost("https://tv.myhome.example:8443", localOnly = false))
        assertEquals(LanNet.ParsedHost("[fd7a:115c::1]", 8099, "http"), LanNet.parseManualHost("[fd7a:115c::1]", localOnly = false))

        // 回环、云元数据、非法协议、userinfo、八进制伪装依然拒绝
        for (bad in listOf("127.0.0.1", "0.0.0.0:8099", "169.254.169.254:8099", "localhost:8099", "[::1]:8099", "[fe80::1]:8099", "192.168.01.1:8099", "ftp://tv.example.com", "user@tv.example.com")) {
            assertNull("Should reject $bad", LanNet.parseManualHost(bad, localOnly = false))
        }

        // EU Local-Only 强制退回 RFC1918 私有局域网
        assertNull(LanNet.parseManualHost("100.64.12.34", localOnly = true))
        assertNull(LanNet.parseManualHost("https://tv.myhome.example", localOnly = true))
        assertNotNull(LanNet.parseManualHost("192.168.31.85", localOnly = true))

        // DeviceStore 持久化与合并支持手动添加的域名 / Tailscale / HTTPS 设备
        val remote = LanNet.DiscoveredDevice("ts-1", "老家电视", "tv.myhome.example", 443, "0.5.14", true, 66, lastSeenAt = 2000L, scheme = "https")
        val merged = DeviceStore.mergeDiscovered(emptyList(), listOf(remote))
        assertEquals(1, merged.size)
        assertEquals("https://tv.myhome.example/admin/", merged[0].adminUrl)
        val reloaded = DeviceStore.SavedDevice.fromJson(merged[0].toJson())
        assertNotNull(reloaded)
        assertEquals("https", reloaded!!.scheme)
        assertEquals(443, reloaded.port)
    }

    @Test
    fun adbProbeAcceptsRealAdbHeaderAndRejectsSilentVpnFakeConnectOrHttp() {
        // 1. 真实 ADB 服务回 A_AUTH 帧 -> 通过
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val t = Thread {
                server.accept().use { sock ->
                    val req = AdbClient.readPacket(sock.getInputStream(), AdbClient.ADB_VERSION)
                    if (req.command == AdbClient.A_CNXN) {
                        AdbClient.writePacket(
                            sock.getOutputStream(),
                            AdbClient.Packet(AdbClient.A_AUTH, AdbClient.AUTH_TOKEN, 0, ByteArray(20) { 7 })
                        )
                    }
                }
            }.apply { isDaemon = true; start() }
            assertTrue(AdbClient.probeAdbSocket("127.0.0.1", server.localPort, 400, 600, allowLoopback = true))
            t.join(1_500)
        }

        // 2. 模拟 VPN/Clash TUN 假建连（TCP 握手成功但不回任何 ADB 数据） -> 必须拒绝
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val t = Thread {
                try {
                    server.accept().use { Thread.sleep(600) }
                } catch (_: Exception) { }
            }.apply { isDaemon = true; start() }
            assertFalse(AdbClient.probeAdbSocket("127.0.0.1", server.localPort, 300, 150, allowLoopback = true))
            t.join(1_500)
        }

        // 3. 普通 HTTP 服务端口（非 ADB 魔数） -> 必须拒绝
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val t = Thread {
                try {
                    server.accept().use { sock ->
                        sock.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray())
                        sock.getOutputStream().flush()
                    }
                } catch (_: Exception) { }
            }.apply { isDaemon = true; start() }
            assertFalse(AdbClient.probeAdbSocket("127.0.0.1", server.localPort, 300, 300, allowLoopback = true))
            t.join(1_500)
        }

        // 4. 默认入口严格拒绝回环与公网地址
        assertFalse(AdbClient.probeAdbEndpoint("127.0.0.1", 5555))
        assertFalse(AdbClient.probeAdbEndpoint("8.8.8.8", 5555))

        // 5. 自动形态决策：已装平板版时强制原地覆盖平板版，避免同机双图标
        val tabletWithMobile = TvProvisioner.DeviceInfo("HUAWEI", "DBY-W09", 31, isTv = false, tvInstalled = false, mobileInstalled = true)
        assertEquals(TvProvisioner.TargetFlavor.MOBILE, TvProvisioner.resolveAutoFlavor(TvProvisioner.TargetFlavor.TV, tabletWithMobile))
        val tvWithTv = TvProvisioner.DeviceInfo("Xiaomi", "MiTV", 28, isTv = true, tvInstalled = true, mobileInstalled = false)
        assertEquals(TvProvisioner.TargetFlavor.TV, TvProvisioner.resolveAutoFlavor(TvProvisioner.TargetFlavor.MOBILE, tvWithTv))
        val freshTv = TvProvisioner.DeviceInfo("Xiaomi", "MiTV", 28, isTv = true, tvInstalled = false, mobileInstalled = false)
        assertEquals(TvProvisioner.TargetFlavor.TV, TvProvisioner.resolveAutoFlavor(TvProvisioner.TargetFlavor.TV, freshTv))
    }
}
