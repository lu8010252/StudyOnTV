package com.studyontv.tv

import android.media.AudioAttributes
import android.media.AudioTrack
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechReaderTest {
    @Test
    fun cloudSuccessUpdatesStatusAndStaleFailureDoesNotPolluteIt() {
        val req1 = SpeechReader.bumpGeneration()
        val req2 = SpeechReader.bumpGeneration()
        val started = System.currentTimeMillis()

        // Newer request starts cloud playback successfully.
        SpeechReader.notify(true, "deepseek", "ok", "zh-CN", "zh-CN", false, "", req2)
        val afterSuccess = SpeechReader.status()
        assertTrue(afterSuccess.getBoolean("ok"))
        assertEquals("deepseek", afterSuccess.getString("mode"))
        assertEquals("ok", afterSuccess.getString("reason"))
        assertTrue(afterSuccess.getLong("at") >= started)

        // Cancelled earlier request fails asynchronously: must not overwrite newer status.
        SpeechReader.notify(false, "edge", "cloud-unavailable", "zh-CN", "", true, "云端朗读失败：timeout", req1)
        val afterStaleFail = SpeechReader.status()
        assertTrue(afterStaleFail.getBoolean("ok"))
        assertEquals("deepseek", afterStaleFail.getString("mode"))
        assertEquals("ok", afterStaleFail.getString("reason"))
    }

    @Test
    fun validatePcmBufferSizeRejectsErrorCodesAndFloorsValidSize() {
        assertEquals(16 * 1024, SpeechReader.validatePcmBufferSize(4096))
        assertEquals(32 * 1024, SpeechReader.validatePcmBufferSize(32 * 1024))
    }

    @Test(expected = IllegalArgumentException::class)
    fun validatePcmBufferSizeRejectsNegativeErrorCode() {
        SpeechReader.validatePcmBufferSize(AudioTrack.ERROR_BAD_VALUE)
    }

    @Test
    fun validateAudioTrackStateAcceptsInitialized() {
        SpeechReader.validateAudioTrackState(AudioTrack.STATE_INITIALIZED)
    }

    @Test(expected = IllegalStateException::class)
    fun validateAudioTrackStateRejectsUninitialized() {
        SpeechReader.validateAudioTrackState(AudioTrack.STATE_UNINITIALIZED)
    }

    @Test
    fun validatePcmWriteDistinguishesInterruptFromHardwareError() {
        assertEquals(2048, SpeechReader.validatePcmWrite(2048, isCurrent = true))
        // Cancelled / interrupted write returns 0 cleanly without throwing.
        assertEquals(0, SpeechReader.validatePcmWrite(AudioTrack.ERROR_DEAD_OBJECT, isCurrent = false))
        assertEquals(0, SpeechReader.validatePcmWrite(0, isCurrent = false))
    }

    @Test(expected = IllegalStateException::class)
    fun validatePcmWriteThrowsOnActiveNegativeError() {
        SpeechReader.validatePcmWrite(AudioTrack.ERROR_DEAD_OBJECT, isCurrent = true)
    }

    @Test
    fun resolveRecognizeKeyBlocksInLocalOnlyAndReusesGradingKeyOtherwise() {
        val speechAuto = """{"recognizeMode":"auto"}"""
        val speechOwn = """{"recognizeMode":"deepseek","deepseekKey":"sk-speech-own"}"""
        val speechSystem = """{"recognizeMode":"system","deepseekKey":"sk-speech-own"}"""
        val gradingDeepseek = """{"provider":"deepseek","endpoint":"https://api.deepseek.com/v1","apiKey":"sk-grading-reused"}"""

        // EU Local-Only must always return empty string.
        assertEquals("", SpeechReader.resolveRecognizeKey(true, speechOwn) { gradingDeepseek })
        assertEquals("", SpeechReader.resolveRecognizeKey(true, speechAuto) { gradingDeepseek })

        // System mode returns empty string.
        assertEquals("", SpeechReader.resolveRecognizeKey(false, speechSystem) { gradingDeepseek })

        // Own key takes precedence.
        assertEquals("sk-speech-own", SpeechReader.resolveRecognizeKey(false, speechOwn) { gradingDeepseek })

        // Reuses grading key from supplied provider when own key is empty.
        assertEquals("sk-grading-reused", SpeechReader.resolveRecognizeKey(false, speechAuto) { gradingDeepseek })

        // Does not reuse non-DeepSeek provider key.
        val gradingOther = """{"provider":"openai","endpoint":"https://api.openai.com/v1","apiKey":"sk-openai"}"""
        assertEquals("", SpeechReader.resolveRecognizeKey(false, speechAuto) { gradingOther })
    }

    @Test
    fun cloudChunksAndSafeTruncateNeverSplitSurrogatePairs() {
        // Place emoji (2 UTF-16 code units) straddling index 149..150 (150-char boundary)
        val text = "a".repeat(149) + "📐" + "b".repeat(20)
        val chunks = SpeechReader.cloudChunks(text, "edge")
        assertEquals(2, chunks.size)
        assertEquals(text, chunks.joinToString(""))
        assertFalse(Character.isHighSurrogate(chunks[0].last()))
        assertFalse(Character.isLowSurrogate(chunks[1].first()))

        val truncated = SpeechReader.safeTruncate("a".repeat(9) + "📐", 10)
        assertEquals("a".repeat(9), truncated)
    }

    @Test
    fun invalidCloudResponseIsNeverCachedAndCorruptedDiskCacheSelfHeals() {
        val dir = java.nio.file.Files.createTempDirectory("sotv-tts-cache-test").toFile()
        try {
            val cacheKey = "test-deepseek-key-${System.nanoTime()}"
            val badJson = """{"error":{"message":"rate limit exceeded on gateway 200 wrapper"}}""".toByteArray(Charsets.UTF_8)
            val validWav = VoiceCapture.wav(ByteArray(320) { 1 })

            // 1. Bad HTTP-200 JSON must fail validation and NOT be cached.
            var failed = false
            try {
                SpeechReader.synthWithCacheCore(dir, "deepseek", cacheKey) { badJson }
            } catch (_: IllegalStateException) {
                failed = true
            }
            assertTrue(failed)
            assertEquals(0, dir.listFiles()?.size ?: 0)

            // 2. Subsequent valid WAV succeeds and writes atomically (no leftover .tmp files).
            val ok = SpeechReader.synthWithCacheCore(dir, "deepseek", cacheKey) { validWav }
            assertEquals(validWav.size, ok.size)
            val files = dir.listFiles().orEmpty()
            assertEquals(1, files.size)
            assertTrue(files[0].name.endsWith(".bin"))

            // 3. Corrupt disk file (0 bytes) -> readDiskCacheFromDir deletes it and returns null.
            files[0].writeBytes(ByteArray(0))
            assertEquals(null, SpeechReader.readDiskCacheFromDir(dir, "deepseek", cacheKey))
            assertFalse(files[0].exists())

            // 4. MP3 validation rejects JSON/HTML and accepts valid MPEG frame sync.
            assertFalse(SpeechReader.isValidCachedAudio("edge", badJson + ByteArray(200) { ' '.code.toByte() }))
            val fakeMp3 = ByteArray(256).apply { this[0] = 0xFF.toByte(); this[1] = 0xF3.toByte() }
            assertTrue(SpeechReader.isValidCachedAudio("edge", fakeMp3))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test(expected = IllegalStateException::class)
    fun requireCloudHttpAllowedBlocksInLocalOnlyMode() {
        SpeechReader.requireCloudHttpAllowed("语音合成", localOnly = true)
    }

    @Test
    fun openCloudConnectionDisablesRedirectsAndEnforcesLocalOnly() {
        val conn = SpeechReader.openCloudConnection("https://example.invalid/tts", "语音合成", localOnly = false)
        try {
            assertFalse(conn.instanceFollowRedirects)
        } finally {
            conn.disconnect()
        }

        var blocked = false
        try {
            SpeechReader.openCloudConnection("https://example.invalid/tts", "语音合成", localOnly = true)
        } catch (_: IllegalStateException) {
            blocked = true
        }
        assertTrue(blocked)
    }

    @Test
    fun applySpeechKeyMutationsClearsBeforeApplyingNewKeys() {
        val next = org.json.JSONObject()
            .put("azureKey", "old-azure")
            .put("aliyunSecret", "old-aliyun")
            .put("deepseekKey", "old-ds")

        // clearKeys=true + new deepseekKey: clears old keys first, keeps newly submitted deepseekKey.
        SpeechReader.applySpeechKeyMutations(
            next,
            org.json.JSONObject().put("clearKeys", true).put("deepseekKey", "  sk-new-ds  ")
        )
        assertFalse(next.has("azureKey"))
        assertFalse(next.has("aliyunSecret"))
        assertEquals("sk-new-ds", next.optString("deepseekKey"))

        // clearKeys=true alone: removes all keys.
        SpeechReader.applySpeechKeyMutations(next, org.json.JSONObject().put("clearKeys", true))
        assertFalse(next.has("deepseekKey"))
    }

    @Test
    fun resolveAudioUsageRoutesAroundMutedMusicStreamOnlyWhenMediaPauseMutedIt() {
        // Music stream NOT muted: always keep USAGE_MEDIA (preserves Huawei/TCL HDMI speaker routing).
        assertEquals(
            AudioAttributes.USAGE_MEDIA,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = false,
                sdkInt = 31,
                accessibilityAudible = true,
                alarmAudible = true,
                notificationAudible = true
            )
        )

        // Music muted on API 26+ with audible accessibility stream -> USAGE_ASSISTANCE_ACCESSIBILITY (#196).
        assertEquals(
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = true,
                sdkInt = 26,
                accessibilityAudible = true,
                alarmAudible = true,
                notificationAudible = true
            )
        )

        // Music muted on API 25 (no STREAM_ACCESSIBILITY) -> falls back to USAGE_ALARM.
        assertEquals(
            AudioAttributes.USAGE_ALARM,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = true,
                sdkInt = 25,
                accessibilityAudible = true,
                alarmAudible = true,
                notificationAudible = true
            )
        )

        // Accessibility muted/zero -> USAGE_ALARM; alarm also muted -> USAGE_NOTIFICATION; none audible -> USAGE_MEDIA.
        assertEquals(
            AudioAttributes.USAGE_ALARM,
            SpeechAudioPlayer.resolveAudioUsage(true, 31, false, true, true)
        )
        assertEquals(
            AudioAttributes.USAGE_NOTIFICATION,
            SpeechAudioPlayer.resolveAudioUsage(true, 31, false, false, true)
        )
        assertEquals(
            AudioAttributes.USAGE_MEDIA,
            SpeechAudioPlayer.resolveAudioUsage(true, 31, false, false, false)
        )

        // 海信 VIDAA 避开 STREAM_ACCESSIBILITY，优先切闹钟/通知流，两者均不可听时再兜底回无障碍流（#209）
        assertEquals(
            AudioAttributes.USAGE_ALARM,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = true,
                sdkInt = 29,
                accessibilityAudible = true,
                alarmAudible = true,
                notificationAudible = true,
                avoidAccessibilityStream = true
            )
        )
        assertEquals(
            AudioAttributes.USAGE_NOTIFICATION,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = true,
                sdkInt = 29,
                accessibilityAudible = true,
                alarmAudible = false,
                notificationAudible = true,
                avoidAccessibilityStream = true
            )
        )
        assertEquals(
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY,
            SpeechAudioPlayer.resolveAudioUsage(
                musicMuted = true,
                sdkInt = 29,
                accessibilityAudible = true,
                alarmAudible = false,
                notificationAudible = false,
                avoidAccessibilityStream = true
            )
        )
    }

    @Test
    fun computeFallbackGainMatchesPreMuteMusicRatioAndClampsBounds() {
        // 正常走媒体流不额外衰减
        assertEquals(1f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_MEDIA, 0.3f, 1f), 0.001f)
        // 切到满音量闹钟流时按原媒体流比例衰减，避免换题突然变响
        assertEquals(0.33f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_ALARM, 0.33f, 1f), 0.001f)
        // 备用流本身比原媒体流更轻时封顶 1.0，不放大失真
        assertEquals(1f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_ALARM, 0.8f, 0.4f), 0.001f)
        // 极低比例保底 0.08，避免静音不可闻
        assertEquals(0.08f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_ALARM, 0.02f, 1f), 0.001f)
        // 缺少有效读数时回退 1.0
        assertEquals(1f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_ALARM, null, 1f), 0.001f)
        assertEquals(1f, SpeechAudioPlayer.computeFallbackGain(AudioAttributes.USAGE_ALARM, 0.5f, 0f), 0.001f)
    }

    @Test
    fun resolveChildReadingPrefsInheritsLegacyAndAllowsIndependentOverride() {
        val legacyOn = JSONObject().put("autoRead", true).put("readScope", "questionOptions")
        // 老版本升级后孩子尚未单独存过朗读字段：无缝继承历史配置
        assertEquals(true to "questionOptions", SpeechSettings.resolveChildReadingPrefs(JSONObject(), legacyOn))

        // 孩子2（高年级）显式关闭自动朗读并只读题干：覆盖旧版共享值，不影响孩子1
        val child2 = JSONObject().put("autoRead", false).put("readScope", "question")
        assertEquals(false to "question", SpeechSettings.resolveChildReadingPrefs(child2, legacyOn))

        // 孩子1（低年级）只覆写了 autoRead，readScope 仍兼容兜底；非法 readScope 自动回退 question
        val badLegacy = JSONObject().put("autoRead", false).put("readScope", "invalid_scope")
        assertEquals(false to "question", SpeechSettings.resolveChildReadingPrefs(JSONObject(), badLegacy))
    }

    @Test
    fun extractChildReadingPatchValidatesScopeAndPreservesOmittedFields() {
        // 只改 TTS 密钥/模式不传 autoRead/readScope 时，不能误清当前孩子的朗读偏好
        val keyOnly = SpeechSettings.extractChildReadingPatch(JSONObject().put("mode", "edge"))
        assertEquals(0, keyOnly.length())

        val valid = SpeechSettings.extractChildReadingPatch(
            JSONObject().put("autoRead", true).put("readScope", "questionOptionsAnswer")
        )
        assertTrue(valid.getBoolean("autoRead"))
        assertEquals("questionOptionsAnswer", valid.getString("readScope"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun extractChildReadingPatchRejectsUnknownReadScope() {
        SpeechSettings.extractChildReadingPatch(JSONObject().put("readScope", "all"))
    }

    @Test
    fun shouldRebuildOnStartTimeoutOnlyTriggersOnceForActiveUnstartedGeneration() {
        assertEquals(4500L, SpeechReader.START_TIMEOUT_MS)
        assertTrue(SpeechReader.shouldRebuildOnStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = false, engineSpeaking = false))
        // 引擎本身已在播报（部分电视 TTS 不回调 onStart 但 isSpeaking=true）时绝不误杀重建或清零 speaking
        assertFalse(SpeechReader.shouldRebuildOnStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = false, engineSpeaking = true))
        assertEquals(
            SpeechReader.StartTimeoutAction.IGNORE,
            SpeechReader.evaluateStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = false, engineSpeaking = true)
        )
        assertEquals(
            SpeechReader.StartTimeoutAction.IGNORE,
            SpeechReader.evaluateStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = true, engineSpeaking = true)
        )
        // 已开始播放（收到 onStart/onDone）后不再触发重建
        assertFalse(SpeechReader.shouldRebuildOnStartTimeout(requestGen = 5, currentGen = 5, started = true, alreadyRetried = false))
        // 已经重建重试过一次且仍未在播报时进入 FAIL，不再死循环重建
        assertFalse(SpeechReader.shouldRebuildOnStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = true))
        assertEquals(
            SpeechReader.StartTimeoutAction.FAIL,
            SpeechReader.evaluateStartTimeout(requestGen = 5, currentGen = 5, started = false, alreadyRetried = true, engineSpeaking = false)
        )
        // 过期的旧请求代际不能误重建当前朗读引擎
        assertFalse(SpeechReader.shouldRebuildOnStartTimeout(requestGen = 4, currentGen = 5, started = false, alreadyRetried = false))
        assertEquals(
            SpeechReader.StartTimeoutAction.IGNORE,
            SpeechReader.evaluateStartTimeout(requestGen = 4, currentGen = 5, started = false, alreadyRetried = true, engineSpeaking = false)
        )
    }
}
