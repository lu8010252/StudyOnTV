package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class DailyReportWebhookTest {

    private fun sampleReport(): DailyReportFormatter.ReportData = DailyReportFormatter.ReportData(
        date = "2026-11-29",
        device = "客厅电视",
        children = listOf(
            DailyReportFormatter.ChildSnapshot(
                name = "小明",
                answered = 15,
                correct = 13,
                accuracy = 87,
                rounds = 3,
                watchMinutes = 24.4,
                dailyLimitMinutes = 40,
                wrongCount = 4,
                dueCount = 6,
                streakDays = 5,
                pendingReviews = 1
            )
        )
    )

    @Test
    fun detectChannelMatchesKnownHostsAndFallsBackToCustom() {
        assertEquals("wecom", DailyReportWebhook.detectChannel("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=abc"))
        assertEquals("feishu", DailyReportWebhook.detectChannel("https://open.feishu.cn/open-apis/bot/v2/hook/xyz"))
        assertEquals("feishu", DailyReportWebhook.detectChannel("https://open.larksuite.com/open-apis/bot/v2/hook/xyz"))
        assertEquals("dingtalk", DailyReportWebhook.detectChannel("https://oapi.dingtalk.com/robot/send?access_token=abc"))
        assertEquals("bark", DailyReportWebhook.detectChannel("https://api.day.app/MySecretDeviceKey"))
        assertEquals("serverchan", DailyReportWebhook.detectChannel("https://sctapi.ftqq.com/SCT123.send"))
        assertEquals("serverchan", DailyReportWebhook.detectChannel("https://1234.push.ft07.com/send/sctp123.send"))
        assertEquals("custom", DailyReportWebhook.detectChannel("http://192.168.1.50:8123/api/webhook/study"))
    }

    @Test
    fun validateUrlEnforcesHttpsOnPublicHostsAndLocalOnlyGuard() {
        // Public HTTPS allowed in standard build
        val pub = DailyReportWebhook.validateUrl("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=secret", localOnly = false)
        assertEquals("qyapi.weixin.qq.com", pub.host)

        // Public HTTP rejected (would send webhook token in plaintext)
        var rejectedHttp = false
        try {
            DailyReportWebhook.validateUrl("http://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=secret", localOnly = false)
        } catch (_: IllegalArgumentException) {
            rejectedHttp = true
        }
        assertTrue(rejectedHttp)

        // LAN HTTP allowed in both standard and EU Local-Only
        val lan = DailyReportWebhook.validateUrl("http://192.168.1.20:8123/api/webhook/daily", localOnly = true)
        assertEquals("192.168.1.20", lan.host)

        // Public HTTPS blocked in EU Local-Only
        var blockedEu = false
        try {
            DailyReportWebhook.validateUrl("https://open.feishu.cn/open-apis/bot/v2/hook/token", localOnly = true)
        } catch (e: IllegalArgumentException) {
            blockedEu = e.message.orEmpty().contains("仅本地隐私版")
        }
        assertTrue(blockedEu)

        // Credentials in URL rejected
        var rejectedUserInfo = false
        try {
            DailyReportWebhook.validateUrl("https://user:pass@example.com/hook", localOnly = false)
        } catch (_: IllegalArgumentException) {
            rejectedUserInfo = true
        }
        assertTrue(rejectedUserInfo)
    }

    @Test
    fun maskUrlHidesPathAndQueryTokensCompletely() {
        val maskedWecom = DailyReportWebhook.maskUrl("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=TOP_SECRET_KEY")
        assertEquals("https://qyapi.weixin.qq.com/••••", maskedWecom)
        assertFalse(maskedWecom.contains("TOP_SECRET_KEY"))

        val maskedBark = DailyReportWebhook.maskUrl("https://api.day.app/MyPrivateBarkKey")
        assertEquals("https://api.day.app/••••", maskedBark)
        assertFalse(maskedBark.contains("MyPrivateBarkKey"))

        val maskedLan = DailyReportWebhook.maskUrl("http://192.168.1.10:8123/api/webhook/my-token")
        assertEquals("http://192.168.1.10:8123/••••", maskedLan)
        assertFalse(maskedLan.contains("my-token"))
    }

    @Test
    fun signDingTalkUrlAppendsTimestampAndValidHmacSignature() {
        val base = "https://oapi.dingtalk.com/robot/send?access_token=abc"
        // No secret -> unchanged
        assertEquals(base, DailyReportWebhook.signDingTalkUrl(base, "", 1700000000000L))

        val signed = DailyReportWebhook.signDingTalkUrl(base, "SECtestsecret", 1700000000000L)
        assertTrue(signed.startsWith("$base&timestamp=1700000000000&sign="))
        val encodedSign = signed.substringAfter("&sign=")
        val decodedSign = URLDecoder.decode(encodedSign, "UTF-8")
        // Verify against fresh HMAC-SHA256
        val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply {
            init(javax.crypto.spec.SecretKeySpec("SECtestsecret".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        }
        val expected = MediaStore.encodeBase64(mac.doFinal("1700000000000\nSECtestsecret".toByteArray(Charsets.UTF_8)))
        assertEquals(expected, decodedSign)
    }

    @Test
    fun buildPayloadAndVerifyProviderResponseCoverAllChannels() {
        val report = sampleReport()

        val wecom = DailyReportWebhook.buildPayload("wecom", report)
        assertEquals("markdown", wecom.getString("msgtype"))
        assertTrue(wecom.getJSONObject("markdown").getString("content").contains("小明"))
        assertNull(DailyReportWebhook.verifyProviderResponse("wecom", 200, """{"errcode":0,"errmsg":"ok"}"""))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("wecom", 200, """{"errcode":93000,"errmsg":"invalid key"}"""))

        val feishu = DailyReportWebhook.buildPayload("feishu", report)
        assertEquals("text", feishu.getString("msg_type"))
        assertTrue(feishu.getJSONObject("content").getString("text").contains("正确率 87%"))
        assertNull(DailyReportWebhook.verifyProviderResponse("feishu", 200, """{"code":0,"msg":"success"}"""))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("feishu", 200, """{"code":19024,"msg":"Key Words Not Found"}"""))

        val dingtalk = DailyReportWebhook.buildPayload("dingtalk", report)
        assertEquals("markdown", dingtalk.getString("msgtype"))
        assertTrue(dingtalk.getJSONObject("markdown").getString("title").contains("学习日报"))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("dingtalk", 200, """{"errcode":310000,"errmsg":"sign not match"}"""))

        val bark = DailyReportWebhook.buildPayload("bark", report)
        assertEquals("题了个题", bark.getString("group"))
        assertTrue(bark.getString("body").contains("待家长批改：1 题"))
        assertNull(DailyReportWebhook.verifyProviderResponse("bark", 200, """{"code":200,"message":"success"}"""))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("bark", 200, """{"code":400,"message":"failed to get device token"}"""))

        val serverchan = DailyReportWebhook.buildPayload("serverchan", report)
        assertTrue(serverchan.getString("desp").contains("连胜：5 天"))
        assertNull(DailyReportWebhook.verifyProviderResponse("serverchan", 200, """{"code":0,"message":""}"""))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("serverchan", 200, """{"code":40001,"message":"invalid sendkey"}"""))

        val custom = DailyReportWebhook.buildPayload("custom", report)
        assertEquals("daily_report", custom.getString("event"))
        assertEquals(1, custom.getJSONArray("children").length())
        assertEquals(15, custom.getJSONArray("children").getJSONObject(0).getInt("answered"))
        assertNotNull(DailyReportWebhook.verifyProviderResponse("custom", 502, "Bad Gateway"))
    }

    @Test
    fun scheduledPushRunsOncePerDayAndEnforcesRetryBackoffCap() {
        // Before target 21:00 -> do not trigger
        assertFalse(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 20, nowMinute = 59, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "2026-11-28",
                retryDay = "", retryCount = 0, nowElapsed = 1000L, nextRetryAt = 0L
            )
        )
        // At 21:00 -> trigger
        assertTrue(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 21, nowMinute = 0, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "2026-11-28",
                retryDay = "", retryCount = 0, nowElapsed = 1000L, nextRetryAt = 0L
            )
        )
        // Already sent today -> never duplicate
        assertFalse(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 21, nowMinute = 30, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "2026-11-29",
                retryDay = "", retryCount = 0, nowElapsed = 1000L, nextRetryAt = 0L
            )
        )
        // In retry backoff window -> wait
        assertFalse(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 21, nowMinute = 2, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "",
                retryDay = "2026-11-29", retryCount = 1, nowElapsed = 100_000L, nextRetryAt = 300_000L
            )
        )
        // After backoff window -> retry allowed
        assertTrue(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 21, nowMinute = 6, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "",
                retryDay = "2026-11-29", retryCount = 1, nowElapsed = 350_000L, nextRetryAt = 300_000L
            )
        )
        // Reached max 3 daily retries -> stop for today, resume next day
        assertFalse(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 22, nowMinute = 0, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-29", lastSentDay = "",
                retryDay = "2026-11-29", retryCount = 3, nowElapsed = 9_000_000L, nextRetryAt = 300_000L
            )
        )
        assertTrue(
            DailyReportWebhook.shouldTriggerScheduledPush(
                enabled = true, hasUrl = true,
                nowHour = 21, nowMinute = 0, targetHour = 21, targetMinute = 0,
                todayKey = "2026-11-30", lastSentDay = "",
                retryDay = "2026-11-29", retryCount = 3, nowElapsed = 9_000_000L, nextRetryAt = 9_999_999L
            )
        )
    }

    @Test
    fun backupSecurityAndRouteIsolationProtectWebhookCredentials() {
        assertTrue("daily_report_settings" in LocalStore.SECRET_KV_KEYS)
        // 星星屋令牌在 points_settings 里，默认孩子和 child:<id>: 前缀两种键都不能进备份
        assertTrue(LocalStore.isSecretKvKey("points_settings"))
        assertTrue(LocalStore.isSecretKvKey("child:abc:points_settings"))
        assertFalse(LocalStore.isSecretKvKey("child:abc:config"))
        // 伪造/旧备份不能注入 rt_secret 键（恢复侧与导出侧同口径）
        assertTrue(LocalStore.isSecretKvKey("rt_secret_remote_relay"))
        assertTrue(LocalStore.isSecretKvKey("child:abc:rt_secret_token"))
        assertTrue("daily_report_settings" in LocalStore.SHARED_KEYS)
        assertTrue(LocalStore.isEphemeralKvKey("daily_report_status"))

        val raw = JSONObject()
            .put("enabled", true)
            .put("url", "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=secret")
            .put("secret", "SEC123")
            .toString()
        val sanitized = JSONObject(LocalStore.sanitizeKvValueForLocalOnly("daily_report_settings", raw, localOnly = true))
        assertFalse(sanitized.getBoolean("enabled"))
        assertEquals("", sanitized.getString("url"))
        assertEquals("", sanitized.getString("secret"))

        // Only parent sessions can read/edit/test /api/daily-report
        val readIntegration = IntegrationAuth.Scope(read = true, control = true)
        assertNotNull(LanServer.checkApiAccess("GET", "/api/daily-report", deviceAccess = true, parent = false, integration = null))
        assertNotNull(LanServer.checkApiAccess("PUT", "/api/daily-report", deviceAccess = false, parent = false, integration = readIntegration))
        assertNotNull(LanServer.checkApiAccess("POST", "/api/daily-report/test", deviceAccess = false, parent = false, integration = readIntegration))
        assertNull(LanServer.checkApiAccess("GET", "/api/daily-report", deviceAccess = false, parent = true, integration = null))
        assertNull(LanServer.checkApiAccess("POST", "/api/daily-report/test", deviceAccess = false, parent = true, integration = null))
    }
}
