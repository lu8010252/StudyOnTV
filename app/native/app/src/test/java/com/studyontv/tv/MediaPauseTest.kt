package com.studyontv.tv

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPauseTest {

    @Test
    fun restoreVolumePlanRefreshesHalAfterUnmuteWhilePreservingFixedAndUserVolume() {
        // #116 fixed-volume box (volume=0): never write volume 0 before or after unmute.
        assertNull(MediaPause.computePreRestoreVolume(originallyMuted = false, touched = false, savedVolume = 0, current = 0))
        assertNull(MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = false, touched = false, savedVolume = 0, userVolume = 0, nowVolume = 0))

        // Originally muted by user: never unmute or write volume.
        assertNull(MediaPause.computePreRestoreVolume(originallyMuted = true, touched = false, savedVolume = 0, current = 0))
        assertNull(MediaPause.computePostUnmuteVolume(originallyMuted = true, preWrote = false, touched = false, savedVolume = 0, userVolume = 0, nowVolume = 10))

        // Firmware zeroed volume during mute: pre-write savedVolume, no redundant post-write.
        assertEquals(20, MediaPause.computePreRestoreVolume(originallyMuted = false, touched = false, savedVolume = 20, current = 0))
        assertNull(MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = true, touched = false, savedVolume = 20, userVolume = 0, nowVolume = 20))

        // #197 Sony BRAVIA: volume remained 23 while muted; perform idempotent post-unmute write of 23 to refresh audio_hal.
        assertNull(MediaPause.computePreRestoreVolume(originallyMuted = false, touched = false, savedVolume = 23, current = 23))
        assertEquals(23, MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = false, touched = false, savedVolume = 23, userVolume = 0, nowVolume = 23))

        // User lowered volume from 17 -> 10 during quiz:
        // If unmute bounced back to 17, restore 10; if it stayed at 10, keep 10; if user moved to 8, keep 8.
        assertEquals(10, MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = false, touched = true, savedVolume = 17, userVolume = 10, nowVolume = 17))
        assertEquals(10, MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = false, touched = true, savedVolume = 17, userVolume = 10, nowVolume = 10))
        assertEquals(8, MediaPause.computePostUnmuteVolume(originallyMuted = false, preWrote = false, touched = true, savedVolume = 17, userVolume = 10, nowVolume = 8))
    }

    @Test
    fun canAllowStreamMutePreservesFixedVolumeAndSystemDenyFuse() {
        assertTrue(MediaPause.canAllowStreamMute(muteDenied = false, originalVolume = 12, originalMuted = false))
        // #116 天猫魔盒 HDMI 固定音量（读数 0）：绝不允许全局静音
        assertFalse(MediaPause.canAllowStreamMute(muteDenied = false, originalVolume = 0, originalMuted = false))
        // 用户原本已静音：绝不允许介入全局静音与后续反向解除
        assertFalse(MediaPause.canAllowStreamMute(muteDenied = false, originalVolume = 12, originalMuted = true))
        // 固件抛出 SecurityException 触发熔断后保持禁用
        assertFalse(MediaPause.canAllowStreamMute(muteDenied = true, originalVolume = 12, originalMuted = false))
    }

    @Test
    fun focusChangeRestoresHoldingOnGainAndFocusSlotReusesHandleWithoutLeak() {
        assertFalse(MediaPause.nextHoldingAfterFocusChange(true, AudioManager.AUDIOFOCUS_LOSS))
        assertFalse(MediaPause.nextHoldingAfterFocusChange(true, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertTrue(MediaPause.nextHoldingAfterFocusChange(false, AudioManager.AUDIOFOCUS_GAIN))
        assertTrue(MediaPause.nextHoldingAfterFocusChange(true, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))

        var created = 0
        val abandoned = mutableListOf<String>()
        // 首次申请失败不得写入槽位
        val (slotAfterFail, grantedFail) = MediaPause.requestFocusSlot<String>(
            existing = null,
            create = { "req-${++created}" },
            request = { false },
            abandon = { abandoned.add(it) }
        )
        assertNull(slotAfterFail)
        assertFalse(grantedFail)
        assertEquals(1, created)

        // 首次申请成功写入句柄
        val (slot1, granted1) = MediaPause.requestFocusSlot<String>(
            existing = null,
            create = { "req-${++created}" },
            request = { true },
            abandon = { abandoned.add(it) }
        )
        assertEquals("req-2", slot1)
        assertTrue(granted1)
        assertEquals(2, created)

        // 再次申请（如 enforce 重试）直接复用同一句柄，绝不新建泄漏句柄
        val (slot2, granted2) = MediaPause.requestFocusSlot(
            existing = slot1,
            create = { "req-${++created}" },
            request = { true },
            abandon = { abandoned.add(it) }
        )
        assertSame(slot1, slot2)
        assertTrue(granted2)
        assertEquals(2, created)

        // 复用重申失败时仍保留原句柄以便后续 release 正确释放
        val (slot3, granted3) = MediaPause.requestFocusSlot(
            existing = slot1,
            create = { "req-${++created}" },
            request = { false },
            abandon = { abandoned.add(it) }
        )
        assertSame(slot1, slot3)
        assertFalse(granted3)
        assertEquals(2, created)
        assertTrue(abandoned.isEmpty())
    }
}
