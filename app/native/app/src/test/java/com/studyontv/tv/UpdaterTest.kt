package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdaterTest {
    @Before
    fun resetState() {
        Updater.resetInstallState()
    }

    @Test
    fun releaseVersionIsNewerThanSameCoreBeta() {
        assertTrue(Updater.isNewer("0.4.4", "0.4.4-beta"))
        assertTrue(Updater.isNewer("v0.4.4", "0.4.4-beta"))
        assertFalse(Updater.isNewer("0.4.4-beta", "0.4.4"))
        assertFalse(Updater.isNewer("0.4.4-beta", "0.4.4-beta"))
    }

    @Test
    fun comparesCoreMajorMinorPatchAndPreReleaseSegments() {
        assertTrue(Updater.isNewer("0.4.5", "0.4.4"))
        assertTrue(Updater.isNewer("0.4.5-beta", "0.4.4"))
        assertTrue(Updater.isNewer("0.5.0", "0.4.99"))
        assertTrue(Updater.isNewer("1.0.0", "0.9.9-beta"))
        assertFalse(Updater.isNewer("0.4.4", "0.4.4"))
        assertFalse(Updater.isNewer("0.4.3", "0.4.4-beta"))
        assertTrue(Updater.isNewer("0.4.4-beta.2", "0.4.4-beta.1"))
        assertFalse(Updater.isNewer("0.4.4-beta.1", "0.4.4-beta.2"))
        assertFalse(Updater.isNewer("", "0.4.4"))
    }

    @Test
    fun remoteInstallPreconditionBlocksLocalOnlyAndMissingUpdate() {
        val validInfo = Updater.Info(
            latest = "0.5.5",
            current = "0.5.4",
            force = false,
            notes = "notes",
            url = "https://www.pgyer.com/app/installUpdate/test"
        )
        val localOnlyRes = Updater.validateRemoteInstallPrecondition(localOnly = true, newerInfo = validInfo)
        assertEquals(403, localOnlyRes?.first)
        assertTrue(localOnlyRes!!.second.contains("纯本地版本"))

        val noUpdateRes = Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = null)
        assertEquals(400, noUpdateRes?.first)
        assertTrue(noUpdateRes!!.second.contains("没有可安装的新版本"))

        val blankUrlRes = Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = validInfo.copy(url = ""))
        assertEquals(400, blankUrlRes?.first)

        assertNull(Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = validInfo))
    }

    @Test
    fun remoteInstallStateMachinePreventsReentryAndSerializesStatusFields() {
        val t0 = 1_000_000L
        assertEquals("idle", Updater.currentInstallSnapshot(t0).state)
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0).state)
        assertEquals("0.5.5", Updater.currentInstallSnapshot(t0).version)

        // Concurrent re-entry while downloading must be rejected
        assertFalse(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 1_000L))

        Updater.updateInstallState("installing", 150, "请在设备上确认安装", "0.5.5", nowMs = t0 + 5_000L)
        val json = Updater.appendInstallStatus(JSONObject(), Updater.currentInstallSnapshot(t0 + 6_000L))
        assertEquals("installing", json.getString("installState"))
        assertEquals(100, json.getInt("installProgress"))
        assertEquals("请在设备上确认安装", json.getString("installMessage"))
        assertEquals("0.5.5", json.getString("installVersion"))

        // Concurrent re-entry while installing within cooldown (15s) must be rejected
        assertFalse(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS - 1L))

        // After cooldown elapses (e.g. user canceled installer or Android 10+ silently blocked background start), retry is allowed
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS).state)

        // After error, retry is allowed immediately
        Updater.updateInstallState("error", 0, "网络中断", "0.5.5", nowMs = t0 + 30_000L)
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 30_001L))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0 + 30_001L).state)
    }

    @Test
    fun installingStateTurnsIntoRetryableErrorAfterTtl() {
        val t0 = 2_000_000L
        Updater.updateInstallState("installing", 100, "请在设备屏幕上确认安装", "0.5.5", nowMs = t0)
        // Before TTL (60s): remains installing
        assertEquals("installing", Updater.currentInstallSnapshot(t0 + Updater.INSTALLING_TTL_MS - 1L).state)
        // At/after TTL: cannot silently go back to idle, otherwise the parent panel loses the "waiting for confirmation" state
        val expired = Updater.currentInstallSnapshot(t0 + Updater.INSTALLING_TTL_MS)
        assertEquals("error", expired.state)
        assertEquals(100, expired.progress)
        assertTrue(expired.message.contains("安装尚未完成"))
        assertEquals("0.5.5", expired.version)
        // Still retryable immediately after the stale state is surfaced
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + Updater.INSTALLING_TTL_MS + 1L))
    }

    @Test
    fun restoredInstallingSnapshotRespectsHandoffGraceAndWaitingUserConfirmWindow() {
        val t0 = 5_000_000L
        val installing = Updater.InstallSnapshot(
            state = "installing",
            progress = 100,
            message = "请在设备屏幕上确认安装",
            version = "0.6.2",
            updatedAtMs = t0
        )

        // #225：刚 commit 就被小米/澎湃 ROM 强停重启（3 分钟交接宽限内）不能误报「上次安装未完成」
        val withinGrace = InstallStateStore.reconcile(installing, "0.5.20", t0 + 10_000L)
        assertEquals("installing", withinGrace?.state)
        assertEquals("0.6.2", withinGrace?.version)
        assertEquals(t0, withinGrace?.updatedAtMs)

        // 等待用户确认中（waitingUser=true）使用 15 分钟窗口，进程重启后仍保持 installing
        val waiting = installing.copy(waitingUser = true)
        val restoredWaiting = InstallStateStore.reconcile(waiting, "0.5.20", t0 + Updater.CONFIRM_TTL_MS - 1_000L)
        assertEquals("installing", restoredWaiting?.state)
        assertTrue(restoredWaiting?.waitingUser == true)
        assertTrue(restoredWaiting!!.message.contains("继续更新"))

        // 即使 waitingUser 未落盘，但系统 PackageInstaller 仍有本应用活跃会话，也保持等待确认
        val restoredBySession = InstallStateStore.reconcile(
            installing,
            "0.5.20",
            t0 + Updater.HANDOFF_RESTORE_GRACE_MS + 60_000L,
            hasActiveSession = true
        )
        assertEquals("installing", restoredBySession?.state)
        assertTrue(restoredBySession?.waitingUser == true)

        // 超过 3 分钟宽限且无活跃会话、无 waitingUser：转成可重试 error
        val expiredGrace = InstallStateStore.reconcile(installing, "0.5.20", t0 + Updater.HANDOFF_RESTORE_GRACE_MS + 1_000L)
        assertEquals("error", expiredGrace?.state)
        assertEquals("0.6.2", expiredGrace?.version)
        assertTrue(expiredGrace!!.message.contains("上次安装未完成"))
        assertTrue(expiredGrace.message.contains("0.6.2"))

        // 超过 15 分钟确认超时：即使 waitingUser=true 也转为可重试 error
        val expiredConfirm = InstallStateStore.reconcile(waiting, "0.5.20", t0 + Updater.CONFIRM_TTL_MS + 1_000L)
        assertEquals("error", expiredConfirm?.state)
        assertFalse(expiredConfirm?.waitingUser == true)

        // Install actually succeeded: current version already caught up, so the stale snapshot must be dropped
        assertNull(InstallStateStore.reconcile(installing, "0.6.2", t0 + 10_000L))
        assertNull(InstallStateStore.reconcile(waiting, "0.6.3", t0 + 10_000L))

        // A real failure message should survive a restart unchanged
        val failed = installing.copy(state = "error", message = "安装已取消")
        assertEquals(failed, InstallStateStore.reconcile(failed, "0.5.20", t0 + 10_000L))
        assertNull(InstallStateStore.reconcile(failed, "0.6.2", t0 + 10_000L))

        // Non-install states are ignored
        assertNull(InstallStateStore.reconcile(Updater.InstallSnapshot(), "0.5.20", t0))
        assertNull(InstallStateStore.reconcile(installing.copy(state = "downloading"), "0.5.20", t0))
    }

    @Test
    fun restoredHandoffKeepsConfirmationWindowAndBlocksDuplicateSessions() {
        val t0 = 5_500_000L
        val saved = Updater.InstallSnapshot(
            state = "installing",
            progress = 100,
            version = "0.6.2",
            updatedAtMs = t0
        )
        // 确认回调尚未落盘、系统会话查询不可用时，重启恢复不能重新启用 60 秒失败和 15 秒重试。
        val restored = InstallStateStore.reconcile(saved, "0.5.20", t0 + 10_000L)!!
        Updater.updateInstallState(
            restored.state, restored.progress, restored.message, restored.version,
            nowMs = restored.updatedAtMs, waitingUser = restored.waitingUser
        )
        assertFalse(Updater.tryBeginInstall("0.6.2", nowMs = t0 + 16_000L))
        assertEquals("installing", Updater.currentInstallSnapshot(t0 + 60_000L).state)
        assertFalse(Updater.tryBeginInstall("0.6.2", nowMs = t0 + 899_999L))

        // 重复重启不会刷新原始时间戳，也不会无限延长确认窗口。
        val restarted = InstallStateStore.reconcile(restored, "0.5.20", t0 + 600_000L)!!
        assertEquals(t0, restarted.updatedAtMs)
        assertEquals("error", Updater.currentInstallSnapshot(t0 + 900_000L).state)
        assertEquals("error", InstallStateStore.reconcile(restarted, "0.5.20", t0 + 900_000L)?.state)
        assertTrue(Updater.tryBeginInstall("0.6.2", nowMs = t0 + 900_001L))
    }

    @Test
    fun waitingUserBlocksDuplicateInstallSessionsAndWorksFromIdle() {
        val t0 = 6_000_000L
        // #227：电视端直接发起安装后收到 STATUS_PENDING_USER_ACTION，即使此前处于 idle 也要切到 waitingUser=true
        Updater.resetInstallState()
        Updater.onInstallPendingUserAction(nowMs = t0, version = "0.6.3")
        val snap = Updater.currentInstallSnapshot(t0 + 1_000L)
        assertEquals("installing", snap.state)
        assertTrue(snap.waitingUser)
        assertEquals("0.6.3", snap.version)

        // #225：等待用户点确认期间（15 分钟内）拒绝重复提交新会话，避免顶掉屏幕上的确认页
        assertFalse(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.INSTALLING_RETRY_COOLDOWN_MS + 5_000L))
        assertFalse(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.CONFIRM_TTL_MS - 1L))
        // 15 分钟超时后自动转为 error，允许重新发起
        val expired = Updater.currentInstallSnapshot(t0 + Updater.CONFIRM_TTL_MS)
        assertEquals("error", expired.state)
        assertTrue(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.CONFIRM_TTL_MS + 1L))

        // #232：等待确认期间用户主动取消（resetInstallState）后，必须立即解锁并允许重新发起安装
        Updater.onInstallPendingUserAction(nowMs = t0, version = "0.6.6")
        assertFalse(Updater.tryBeginInstall("0.6.6", nowMs = t0 + 30_000L))
        Updater.resetInstallState()
        assertEquals("idle", Updater.currentInstallSnapshot(t0 + 30_001L).state)
        assertTrue(Updater.tryBeginInstall("0.6.6", nowMs = t0 + 30_001L))
    }

    @Test
    fun resolveSilentCapabilityCoversAllThreeModes() {
        val pkg = "com.studyontv.tv"
        // Device Owner always wins (Android 9+ / API 28+)
        assertEquals(Updater.SILENT_DEVICE_OWNER, Updater.resolveSilentCapability(true, 28, null, pkg))
        assertEquals(Updater.SILENT_DEVICE_OWNER, Updater.resolveSilentCapability(true, 34, pkg, pkg))

        // Android 12+ (API 31+) installed by self -> self_update
        assertEquals(Updater.SILENT_SELF_UPDATE, Updater.resolveSilentCapability(false, 31, pkg, pkg))
        assertEquals(Updater.SILENT_SELF_UPDATE, Updater.resolveSilentCapability(false, 34, pkg, pkg))

        // Below Android 12 -> confirm even if installer matches
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 30, pkg, pkg))

        // Android 12+ installed by store / adb / unknown -> confirm
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, "com.android.vending", pkg))
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, null, pkg))
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, "", ""))
    }

    @Test
    fun checkApkReadyValidatesFileVersionAndSha256() {
        val sha = "a1b2c3d4e5f6"
        // Exact match (case-insensitive SHA-256)
        assertTrue(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", "A1B2C3D4E5F6"))
        // Empty expected SHA-256 passes when file + version match
        assertTrue(Updater.checkApkReady(true, 1024L, "0.5.6", "", "0.5.6", ""))
        // Missing or empty file fails
        assertFalse(Updater.checkApkReady(false, 1024L, "0.5.6", sha, "0.5.6", sha))
        assertFalse(Updater.checkApkReady(true, 0L, "0.5.6", sha, "0.5.6", sha))
        // Version mismatch or blank version fails
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.5", sha))
        assertFalse(Updater.checkApkReady(true, 1024L, "", sha, "", sha))
        // SHA-256 mismatch fails
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", "deadbeef"))
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", ""))
    }

    @Test
    fun autoDownloadAndPreDownloadEnforceLocalOnlyIsolation() {
        // EU Local-Only always forces autoDownload = false
        assertFalse(Updater.resolveAutoDownloadSetting(requested = true, localOnly = true))
        assertFalse(Updater.resolveAutoDownloadSetting(requested = false, localOnly = true))
        assertTrue(Updater.resolveAutoDownloadSetting(requested = true, localOnly = false))
        assertFalse(Updater.resolveAutoDownloadSetting(requested = false, localOnly = false))

        val info = Updater.Info(
            latest = "0.5.6",
            current = "0.5.5",
            force = false,
            notes = "notes",
            url = "https://www.pgyer.com/app/installUpdate/test",
            sha256 = "abc123"
        )
        assertTrue(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = true, autoDownload = true, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = false, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = null, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info.copy(url = ""), apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info, apkReady = true))
    }

    @Test
    fun installReceiverCallbacksSyncUpdaterState() {
        val t0 = 3_000_000L
        Updater.updateInstallState("installing", 100, "正在后台静默安装 v0.5.6…", "0.5.6", nowMs = t0)

        Updater.onInstallPendingUserAction(nowMs = t0 + 1_000L)
        val pending = Updater.currentInstallSnapshot(t0 + 1_000L)
        assertEquals("installing", pending.state)
        assertTrue(pending.message.contains("确认安装"))
        assertEquals("0.5.6", pending.version)

        Updater.onInstallResult(success = false, message = "安装被取消", nowMs = t0 + 2_000L)
        val failed = Updater.currentInstallSnapshot(t0 + 2_000L)
        assertEquals("error", failed.state)
        assertEquals("安装被取消", failed.message)
        assertEquals("0.5.6", failed.version)

        Updater.updateInstallState("installing", 100, "正在后台静默安装 v0.5.6…", "0.5.6", nowMs = t0 + 3_000L)
        Updater.onInstallResult(success = true, message = "安装成功", nowMs = t0 + 4_000L)
        val done = Updater.currentInstallSnapshot(t0 + 4_000L)
        assertEquals("idle", done.state)
        assertEquals(0, done.progress)
    }

    @Test
    fun compareAndUpdateInstallStateDoesNotOverwriteEarlierReceiverCallback() {
        val t0 = 4_000_000L
        // Normal path: no receiver callback intervened -> CAS updates message
        val before1 = Updater.updateInstallState("installing", 100, "正在后台静默安装 v0.5.6…", "0.5.6", nowMs = t0)
        assertTrue(Updater.compareAndUpdateInstallState(before1, "installing", 100, "已提交后台静默更新", "0.5.6", nowMs = t0 + 100L))
        assertEquals("已提交后台静默更新", Updater.currentInstallSnapshot(t0 + 100L).message)

        // Race path 1: receiver reports failure BEFORE install() returns -> CAS must NOT overwrite error back to installing
        val before2 = Updater.updateInstallState("installing", 100, "正在后台静默安装 v0.5.6…", "0.5.6", nowMs = t0 + 200L)
        Updater.onInstallResult(success = false, message = "安装被取消", nowMs = t0 + 250L)
        assertFalse(Updater.compareAndUpdateInstallState(before2, "installing", 100, "已提交后台静默更新", "0.5.6", nowMs = t0 + 300L))
        val afterRace1 = Updater.currentInstallSnapshot(t0 + 300L)
        assertEquals("error", afterRace1.state)
        assertEquals("安装被取消", afterRace1.message)

        // Race path 2: receiver reports STATUS_PENDING_USER_ACTION BEFORE install() returns -> CAS must NOT overwrite confirm prompt
        val before3 = Updater.updateInstallState("installing", 100, "正在后台静默安装 v0.5.6…", "0.5.6", nowMs = t0 + 400L)
        Updater.onInstallPendingUserAction(nowMs = t0 + 450L)
        assertFalse(Updater.compareAndUpdateInstallState(before3, "installing", 100, "已提交后台静默更新", "0.5.6", nowMs = t0 + 500L))
        val afterRace2 = Updater.currentInstallSnapshot(t0 + 500L)
        assertEquals("installing", afterRace2.state)
        assertTrue(afterRace2.message.contains("确认安装"))
    }

    @Test
    fun validateSignatureSetsAllowsMatchAndEmptyRomFallbackRejectsMismatch() {
        val certA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val certB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        // Exact match passes
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA), setOf(certA)))
        // Overlapping multi-signer / key rotation history passes
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA, certB), setOf(certB)))
        // Genuine mismatch when both sides parsed certificates must be rejected
        val mismatch = ApkInstaller.validateSignatureSets(setOf(certA), setOf(certB))
        assertTrue(mismatch != null && mismatch.contains("安装包签名与当前版本不一致"))
        // Android 9/10 ROM bug: archive signature parse returns empty -> defer to OS PackageInstaller instead of false rejection
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA), emptySet()))
        assertNull(ApkInstaller.validateSignatureSets(emptySet(), setOf(certA)))
        assertNull(ApkInstaller.validateSignatureSets(emptySet(), emptySet()))
    }

    @Test
    fun devicePromptWaitsForReadyApkWhenAutoDownloadEnabled() {
        // 开启后台自动下载时：未下好前不打扰，下好后再弹提示；强制更新不受限制
        assertFalse(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = false, force = false))
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = true, force = false))
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = false, force = true))
        // 关闭自动下载时保持立即提示
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = false, apkReady = false, force = false))
        // 家长关闭「设备端提醒更新」后，非强制更新一律不在电视/孩子端弹窗，强制更新仍保留
        assertFalse(Updater.shouldPromptOnDevice(autoDownload = false, apkReady = true, force = false, devicePrompt = false))
        assertFalse(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = true, force = false, devicePrompt = false))
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = false, force = true, devicePrompt = false))
    }

    @Test
    fun preDownloadRetryRespectsCooldownAndResetsOnNewVersion() {
        val t0 = 5_000_000L
        assertTrue(Updater.canRetryPreDownload(0L, "", "0.5.13", t0))
        assertFalse(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.13", t0 + UpdateDownload.PRE_DOWNLOAD_RETRY_COOLDOWN_MS - 1L))
        assertTrue(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.13", t0 + UpdateDownload.PRE_DOWNLOAD_RETRY_COOLDOWN_MS))
        assertTrue(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.14", t0 + 1_000L))
    }

    @Test
    fun parseReleaseJsonHandlesGitHubReleasesAndCustomManifestWhileSkippingSpecialApks() {
        val ghJson = """
            {
              "tag_name": "v0.6.10",
              "body": "修复若干问题 [force]\n---\nSHA256SUMS",
              "assets": [
                {"name": "StudyOnTV-Android-TV-EU-LocalOnly-v0.6.10.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Android-TV-EU-LocalOnly-v0.6.10.apk"},
                {"name": "StudyOnTV-Parent-v0.6.10.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Parent-v0.6.10.apk"},
                {"name": "StudyOnTV-Android-TV-v0.6.10.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Android-TV-v0.6.10.apk"},
                {"name": "StudyOnTV-Mobile-v0.6.10.apk", "browser_download_url": "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Mobile-v0.6.10.apk"}
              ]
            }
        """.trimIndent()

        val tvInfo = Updater.parseReleaseJson(ghJson, current = "0.6.9", flavor = "tv")!!
        assertEquals("0.6.10", tvInfo.latest)
        assertTrue(tvInfo.force)
        assertEquals("修复若干问题 [force]", tvInfo.notes)
        assertTrue(tvInfo.url.endsWith("/StudyOnTV-Android-TV-v0.6.10.apk"))

        val mobileInfo = Updater.parseReleaseJson(ghJson, current = "0.6.9", flavor = "mobile")!!
        assertTrue(mobileInfo.url.endsWith("/StudyOnTV-Mobile-v0.6.10.apk"))

        // 同版本或更旧版本返回 null
        assertNull(Updater.parseReleaseJson(ghJson, current = "0.6.10", flavor = "tv"))

        // 自定义 update.json 清单格式
        val manifestJson = """
            {
              "version": "0.6.11",
              "notes": "常规更新",
              "force": false,
              "assets": {
                "tv": {"url": "https://mirror.example.com/tv.apk", "sha256": "deadbeef"}
              }
            }
        """.trimIndent()
        val manifestInfo = Updater.parseReleaseJson(manifestJson, current = "0.6.10", flavor = "tv", source = "自定义源")!!
        assertEquals("0.6.11", manifestInfo.latest)
        assertEquals("https://mirror.example.com/tv.apk", manifestInfo.url)
        assertEquals("deadbeef", manifestInfo.sha256)
        assertEquals("自定义源", manifestInfo.source)
    }

    @Test
    fun buildDownloadCandidatesProvidesPgyerFallbackMirrorAndGitHubUrls() {
        assertEquals(
            "https://api.pgyer.com/app/installUpdate/abc",
            Pgyer.alternateHostUrl("https://www.pgyer.com/app/installUpdate/abc")
        )
        assertEquals(
            "https://www.pgyer.com/app/installUpdate/abc",
            Pgyer.alternateHostUrl("https://api.pgyer.com/app/installUpdate/abc")
        )
        assertNull(Pgyer.alternateHostUrl("https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/a.apk"))

        val pgyerCandidates = Updater.buildDownloadCandidates(
            url = "https://www.pgyer.com/app/installUpdate/abc",
            mirrors = listOf("https://ghproxy.example.com/"),
            flavor = "tv",
            version = "0.6.10"
        )
        // (二改) 蒲公英直链被剔除，只回退到二改仓库 GitHub Release / 镜像
        assertEquals(
            listOf(
                "https://ghproxy.example.com/https://github.com/lu8010252/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Android-TV-v0.6.10.apk",
                "https://github.com/lu8010252/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Android-TV-v0.6.10.apk"
            ),
            pgyerCandidates.map { it.second }
        )

        val ghUrl = "https://github.com/chadyi/StudyOnTV/releases/download/v0.6.10/StudyOnTV-Mobile-v0.6.10.apk"
        val ghCandidates = Updater.buildDownloadCandidates(
            url = ghUrl,
            mirrors = listOf(
                "https://ghproxy.example.com",
                "https://ghproxy.example.com/",
                "https://proxy.example.com/fetch?url="
            ),
            flavor = "mobile",
            version = "0.6.10"
        )
        assertEquals(
            listOf(
                ghUrl,
                "https://ghproxy.example.com/$ghUrl",
                "https://proxy.example.com/fetch?url=$ghUrl"
            ),
            ghCandidates.map { it.second }
        )
    }

    @Test
    fun planCheckSourcesPrioritizesCustomApiAndFormatsQueryMirrors() {
        val withCustom = Updater.planCheckSources(
            customApi = "https://updates.myhome.example/update.json",
            mirrors = listOf("https://ghproxy.example.com", "https://proxy.example.com/get?url=")
        )
        assertEquals(
            listOf("自定义源", "镜像", "镜像", "GitHub Release"),
            withCustom.map { it.label }
        )
        assertEquals("https://updates.myhome.example/update.json", withCustom[0].target)
        assertEquals("https://ghproxy.example.com/${Updater.GITHUB_RELEASES_API}", withCustom[1].target)
        assertEquals("https://proxy.example.com/get?url=${Updater.GITHUB_RELEASES_API}", withCustom[2].target)

        // (二改) 未配置或非 https 自定义源时，只查二改仓库 GitHub Release
        val defaultOrder = Updater.planCheckSources(customApi = "", mirrors = emptyList())
        assertEquals(listOf("GitHub Release"), defaultOrder.map { it.label })
        val httpIgnored = Updater.planCheckSources(customApi = "http://insecure.example/update.json", mirrors = emptyList())
        assertEquals(listOf("GitHub Release"), httpIgnored.map { it.label })
    }

    @Test
    fun shouldKeepReadyApkDropsWithdrawnOrSupersededCachedApk() {
        assertTrue(UpdateDownload.shouldKeepReadyApk("0.7.2", "0.7.1", null))
        assertTrue(UpdateDownload.shouldKeepReadyApk("0.7.2", "0.7.1", "0.7.2"))
        // 线上版本已撤回（无新版本）或已有更新目标版本时，本地预下载包必须作废清理
        assertFalse(UpdateDownload.shouldKeepReadyApk("0.7.2", "0.7.1", ""))
        assertFalse(UpdateDownload.shouldKeepReadyApk("0.7.2", "0.7.1", "0.7.3"))
        assertFalse(UpdateDownload.shouldKeepReadyApk("0.7.1", "0.7.1", null))
    }
}
