package com.studyontv.tv

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent

/** Pause cooperative players first; keep a reversible music-stream mute for players that ignore pause. */
object MediaPause {
    private const val PAUSE_WAIT_MS = 1500L
    internal fun nextHoldingAfterFocusChange(currentHolding: Boolean, focusChange: Int): Boolean = when (focusChange) {
        AudioManager.AUDIOFOCUS_GAIN -> true
        AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> false
        else -> currentHolding
    }

    internal fun <T : Any> requestFocusSlot(
        existing: T?,
        create: () -> T,
        request: (T) -> Boolean,
        abandon: (T) -> Unit = {}
    ): Pair<T?, Boolean> {
        val candidate = existing ?: create()
        val granted = request(candidate)
        if (granted) {
            if (existing != null && existing !== candidate) abandon(existing)
            return candidate to true
        }
        return existing to false
    }

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        holding = nextHoldingAfterFocusChange(holding, change)
    }
    // 用 Any? 持有 API 26+ AudioFocusRequest，避免 Android 5/6 类校验触发 NoClassDefFoundError
    private var focusRequest: Any? = null
    // 主线程之外（无障碍服务、家长面板）也可能 release，用线程安全的集合避免持有者被漏掉/重复添加。
    private val owners = java.util.concurrent.CopyOnWriteArraySet<Context>()
    @Volatile private var holding = false
    private var muted = false
    private var attempts = 0
    private var lastKey = 0L
    private var originalVolume = 0
    private var originalMuted = false
    private var lastRestoreWarnAt = 0L
    // 只有读到的媒体流「有音量且未静音」时才允许改全局静音。
    // HDMI 固定音量 / 部分 Amlogic 盒子会读到 volume=0（甚至 isStreamMute=true）但实际有声音，
    // 在这种设备上 mute 可能把整机声音锁死，解锁后也不再恢复（issue #116 天猫魔盒 M16S）。
    private var canMute = false
    // 少数厂商定制固件在调用 adjustStreamVolume 时会抛出 SecurityException(UPDATE_DEVICE_STATS)，
    // 一旦触发立刻熔断静音降级，避免解锁/轮询反复重试刷屏。
    @Volatile private var muteDeniedBySystem = false
    val active: Boolean get() = owners.isNotEmpty()
    /** 静音持有者数量；诊断用（>1 时说明有多个 Context 各自持有） */
    val ownerCount: Int get() = owners.size
    /** 音乐流是否已经被我们静音（enforce 落库后的状态） */
    val levelMuted: Boolean get() = muted

    /**
     * 静音前记录的媒体音量比例（0..1）；供朗读在 STREAM_MUSIC 被静音后切到备用音频流时对齐响度，
     * 避免备用流（如闹钟/无障碍流）默认满音量导致换题突然变响。
     */
    @Synchronized
    fun targetMusicVolumeRatio(context: Context): Float? {
        if (!muted) return null
        val audio = audio(context) ?: return null
        val max = try { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { 0 }
        if (max <= 0) return null
        val p = prefs(context)
        val desired = if (p?.getBoolean("media_user_touched", false) == true) {
            p.getInt("media_user_volume", originalVolume)
        } else {
            originalVolume.takeIf { it > 0 } ?: (p?.getInt("media_original_volume", 0) ?: 0)
        }
        if (desired <= 0) return null
        return (desired.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }
    /** 累计写音量的次数；诊断用（#162 家长可以把数字发给我们核对） */
    val writeCount: Int get() = muteWrites
    /** 最近一次开始静音的时间（elapsedRealtime），用于诊断「静音了多久」 */
    @Volatile var lastPauseAt: Long = 0L
        private set
    /** 最近一次暂停时是否真的有音频在播：#122 用来判断“画面上是视频”，据此优先走全屏学习页 */
    @Volatile var lastPauseHadAudio: Boolean = false
        private set
    @Volatile var lastReleaseAt: Long = 0L
        private set

    private fun audio(context: Context) = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private fun prefs(context: Context): android.content.SharedPreferences? = try {
        context.getSharedPreferences("sotv", Context.MODE_PRIVATE)
    } catch (e: Throwable) {
        android.util.Log.w("StudyOnTV", "SharedPreferences unavailable", e)
        null
    }
    private fun sendPause(audio: AudioManager, includeStop: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        if (includeStop) {
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_STOP, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_STOP, 0))
        }
        lastKey = SystemClock.elapsedRealtime()
    }

    @Suppress("DEPRECATION")
    private fun requestFocus(audio: AudioManager): Boolean = try {
        if (Build.VERSION.SDK_INT >= 26) {
            val (nextReq, granted) = requestFocusSlot(
                existing = focusRequest as? android.media.AudioFocusRequest,
                create = {
                    val attrs = android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                    android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setAcceptsDelayedFocusGain(false)
                        .setOnAudioFocusChangeListener(listener)
                        .build()
                },
                request = { req -> audio.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED },
                abandon = { old -> try { audio.abandonAudioFocusRequest(old) } catch (_: Exception) { } }
            )
            focusRequest = nextReq
            granted
        } else {
            audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    } catch (_: Throwable) {
        false
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus(audio: AudioManager) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                (focusRequest as? android.media.AudioFocusRequest)?.let { audio.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                audio.abandonAudioFocus(listener)
            }
        } catch (e: Exception) {
            android.util.Log.w("StudyOnTV", "Release audio focus failed", e)
        }
    }

    internal fun canAllowStreamMute(muteDenied: Boolean, originalVolume: Int, originalMuted: Boolean): Boolean =
        !muteDenied && originalVolume > 0 && !originalMuted

    // 只在状态确实要变时才写音量：厂商音量面板靠音量变化广播判断显隐（#162），
    // 每秒 tick 重复写同一个值既没用也会让面板闪。写入次数顺手记进诊断日志。
    private var muteWrites = 0

    @Suppress("DEPRECATION")
    private fun setMuted(audio: AudioManager, value: Boolean) {
        val already = try {
            if (Build.VERSION.SDK_INT >= 23) audio.isStreamMute(AudioManager.STREAM_MUSIC)
            else audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } catch (_: Exception) { false }
        // 流已经是目标状态就不写；这和「用户刚用遥控器调过音量」不冲突，
        // 那种情况下 enforce 会先把状态读出来再决定要不要写。
        if (already == value) return
        muteWrites++
        Diag.info("Audio", "mute write $value (#$muteWrites)")
        if (Build.VERSION.SDK_INT >= 23) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                if (value) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            // 部分电视 ROM（雷鸟/MTK 等）对 ADJUST_MUTE 偶发无效：核验未生效时补一次 setStreamMute
            if (value && !try { audio.isStreamMute(AudioManager.STREAM_MUSIC) } catch (_: Exception) { true }) {
                try {
                    audio.setStreamMute(AudioManager.STREAM_MUSIC, true)
                } catch (e: SecurityException) {
                    throw e
                } catch (_: Exception) { }
            }
        } else {
            audio.setStreamMute(AudioManager.STREAM_MUSIC, value)
        }
    }

    private fun clearMuteRecord(context: Context) {
        try {
            prefs(context)?.edit()?.remove("media_muted")?.remove("media_original_volume")?.remove("media_original_muted")
                ?.remove("media_user_touched")?.remove("media_user_volume")?.remove("media_restore_attempts")?.commit()
        } catch (_: Throwable) { }
    }

    private fun markMuteDenied(context: Context, where: String, error: SecurityException) {
        val first = !muteDeniedBySystem
        muteDeniedBySystem = true
        canMute = false
        muted = false
        clearMuteRecord(context)
        if (first) {
            Diag.warn("Audio", "volume control denied by firmware in $where (${error.message.orEmpty().take(120)}), disabling mute fallback")
        }
    }

    internal fun computePreRestoreVolume(originallyMuted: Boolean, touched: Boolean, savedVolume: Int, current: Int): Int? =
        if (!originallyMuted && !touched && savedVolume > 0 && current <= 0) savedVolume else null

    internal fun computePostUnmuteVolume(
        originallyMuted: Boolean,
        preWrote: Boolean,
        touched: Boolean,
        savedVolume: Int,
        userVolume: Int,
        nowVolume: Int
    ): Int? {
        if (originallyMuted) return null
        if (touched && userVolume > 0 && nowVolume != userVolume && (nowVolume <= 0 || nowVolume == savedVolume)) {
            return userVolume
        }
        // 未执行过音量写回时，按当前档位幂等回写一次，刷新 Sony BRAVIA 等固件底层 audio_hal 的通道静音状态（#197）
        if (!preWrote && nowVolume > 0) return nowVolume
        return null
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun pause(context: Context) {
        if (owners.contains(context)) return
        val audio = audio(context) ?: return
        if (owners.isNotEmpty()) { owners.add(context); Diag.info("Audio", "add owner (${owners.size}), already active"); return }
        recover(context)
        try {
            originalVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            originalMuted = if (Build.VERSION.SDK_INT >= 23) audio.isStreamMute(AudioManager.STREAM_MUSIC) else originalVolume == 0
            canMute = canAllowStreamMute(muteDeniedBySystem, originalVolume, originalMuted)
            attempts = 0
            lastKey = SystemClock.elapsedRealtime()
            lastPauseAt = lastKey
            owners.add(context)
            val ownSpeech = SpeechReader.speakingRecently()
            lastPauseHadAudio = audio.isMusicActive && !ownSpeech
            Diag.info("Audio", "pause start volume=$originalVolume muted=$originalMuted canMute=$canMute api=${Build.VERSION.SDK_INT} music=${audio.isMusicActive} ownSpeech=$ownSpeech owners=${owners.size}")
            if (audio.isMusicActive && !ownSpeech) { sendPause(audio); attempts = 1 }
            holding = requestFocus(audio)
        } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Pause media failed", e) }
    }

    @Synchronized
    fun enforce(context: Context) {
        if (!active) return
        // 题目朗读 / 题目音频走的是 STREAM_MUSIC，朗读期间及结束后短暂缓冲期内不能误判成「后台播放器无视暂停」而静音（#168）
        if (SpeechReader.speakingRecently()) return
        val audio = audio(context) ?: return
        try {
            if (!audio.isMusicActive) return
            if (muted) {
                // A volume key can undo stream mute while the quiz is still covering the player.
                val audible = if (Build.VERSION.SDK_INT >= 23) !audio.isStreamMute(AudioManager.STREAM_MUSIC)
                    else audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
                if (audible) {
                    // 遥控器音量键会先解除静音再调音量：记下用户此刻的音量，
                    // 解锁时以它为准，不能再用静音前的旧值覆盖（音量卡在 17，用户反馈）。
                    val p = prefs(context)
                    val nowVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (p != null && (!p.getBoolean("media_user_touched", false) || p.getInt("media_user_volume", -1) != nowVolume)) {
                        try { p.edit().putBoolean("media_user_touched", true).putInt("media_user_volume", nowVolume).apply() } catch (_: Throwable) { }
                    }
                    setMuted(audio, true)
                }
                return
            }
            if (SystemClock.elapsedRealtime() - lastKey < PAUSE_WAIT_MS) return
            if (!holding) holding = requestFocus(audio)
            if (!canMute) {
                // 音量读数为 0：可能本来就没声音，也可能是固定音量设备。继续尝试暂停，
                // 但绝不写全局静音，避免把整机音频锁死。
                if (attempts < 2) { sendPause(audio, includeStop = true); attempts++ }
                return
            }
            if (attempts < 2) { sendPause(audio, includeStop = true); attempts++; return }
            // Commit the recovery record before changing global audio state.
            val p = prefs(context) ?: return
            if (!p.edit().putBoolean("media_muted", true)
                    .putInt("media_original_volume", originalVolume)
                    .putBoolean("media_original_muted", originalMuted)
                    .putBoolean("media_user_touched", false)
                    .putInt("media_user_volume", 0)
                    .putInt("media_restore_attempts", 0).commit()) return
            muted = true
            setMuted(audio, true)
            Diag.warn("Audio", "enforce: player ignored pause, muted music stream (original volume=$originalVolume, originally muted=$originalMuted)")
        } catch (e: SecurityException) {
            markMuteDenied(context, "enforce", e)
        } catch (e: Throwable) { android.util.Log.w("StudyOnTV", "Enforce pause failed", e) }
    }

    @Suppress("DEPRECATION")
    private fun restore(context: Context): Boolean {
        val state = prefs(context) ?: return false
        val wasMediaMuted = try { state.getBoolean("media_muted", false) } catch (_: Throwable) { return false }
        if (!wasMediaMuted) {
            muted = false
            return true
        }
        val audio = audio(context) ?: return false
        return try {
            val wasMuted = state.getBoolean("media_original_muted", false)
            // 电视 / HDMI 设备可能使用固定音量，系统读到的媒体音量是 0 但实际有声音。
            // 这种情况下不要把音量写回 0，只解除我们自己的静音即可，否则解锁后会一直无声。
            val savedVolume = state.getInt("media_original_volume", 0)
            // 原始音量为 0 + 原始状态静音，才视为「用户本来就静音」；读到正音量却标记静音
            // 通常是设备误报，必须恢复，否则一次弹题后整机再无声音。
            val originallyMuted = wasMuted && savedVolume <= 0
            val touched = state.getBoolean("media_user_touched", false)
            val userVolume = state.getInt("media_user_volume", 0)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            // 静音只是把流静掉，音量档位一般不动；只有读回 0（少数电视静音时把档位写成 0）
            // 才需要把原值写回去。用户自己动过音量时一律不写，否则会把孩子/家长刚调低的
            // 音量顶回静音前的旧值（用户反馈：音量卡在 17，调低又自动恢复）。
            val preWriteVolume = computePreRestoreVolume(originallyMuted, touched, savedVolume, current)
            val writeVolume = preWriteVolume != null
            if (preWriteVolume != null) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                    preWriteVolume.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
            }
            if (!originallyMuted) {
                // 只解除我们自己的静音；本来静音的流不动，避免覆盖用户设置。
                setMuted(audio, false)
                // 部分电视（小米 / Amlogic 等）对 ADJUST_UNMUTE 的响应不稳定，
                // 额外调用一次 setStreamMute(false) 兜底。
                if (Build.VERSION.SDK_INT >= 23) try { audio.setStreamMute(AudioManager.STREAM_MUSIC, false) } catch (_: Exception) { }
                // 有的电视解除静音时会把档位弹回静音前的值（甚至归 0），Sony BRAVIA 等机型则需要
                // 一次按当前档位的幂等 setStreamVolume 触发 audio_hal 刷新通道静音状态（#197）。
                val nowVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val postWriteVolume = computePostUnmuteVolume(originallyMuted, writeVolume, touched, savedVolume, userVolume, nowVolume)
                if (postWriteVolume != null) {
                    try {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                            postWriteVolume.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
                    } catch (e: SecurityException) {
                        throw e
                    } catch (_: Exception) { }
                }
                // 新版 Android 会限制非前台应用改音量；如果这次没生效，保留记录，
                // 等 Activity 回到前台或下一次 tick 再试，不能把恢复机会一起清掉。
                // 但重试必须有上限：每秒重写一次会把用户刚调低的音量一直顶回原值。
                val restoredVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                // 有的电视解除静音要连按几次才生效：只要流还是静音状态，就继续重试，
                // 不能只看音量读数（读数正常但流仍静音时，解锁后会整机没声音）。
                val stillMuted = if (Build.VERSION.SDK_INT >= 23) try { audio.isStreamMute(AudioManager.STREAM_MUSIC) } catch (_: Exception) { false } else false
                if ((writeVolume && restoredVolume <= 0) || stillMuted) {
                    val tries = state.getInt("media_restore_attempts", 0) + 1
                    if (tries < 10) {
                        state.edit().putInt("media_restore_attempts", tries).apply()
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastRestoreWarnAt > 30000) {
                            lastRestoreWarnAt = now
                            Diag.warn("Audio", "restore deferred: volume=$restoredVolume stillMuted=$stillMuted (saved=$savedVolume try=$tries)")
                        }
                        return false
                    }
                    Diag.warn("Audio", "restore gave up after $tries tries (saved=$savedVolume volume=$restoredVolume stillMuted=$stillMuted)")
                }
            }
            clearMuteRecord(context)
            muted = false
            Diag.info("Audio", "restored volume=$savedVolume wasMuted=$wasMuted originallyMuted=$originallyMuted touched=$touched userVolume=$userVolume holding=$holding")
            true
        } catch (e: SecurityException) {
            markMuteDenied(context, "restore", e)
            true
        } catch (e: Throwable) {
            android.util.Log.w("StudyOnTV", "Restore media volume failed", e)
            Diag.error("Audio", "restore failed", e)
            false
        }
    }

    /** Also used on startup after process death; never undo another currently visible gate's mute. */
    @Synchronized
    fun recover(context: Context) { if (!active) try { restore(context) } catch (_: Throwable) { } }

    @Synchronized
    fun releaseAll(context: Context) {
        owners.clear()
        release(context)
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun release(context: Context) {
        val removed = owners.remove(context)
        if (active) return
        lastReleaseAt = SystemClock.elapsedRealtime()
        if (removed) Diag.info("Audio", "release owner, active=false muted=$muted")
        if (try { restore(context) } catch (_: Throwable) { false }) muted = false
        if (holding || focusRequest != null) audio(context)?.let(::abandonFocus)
        focusRequest = null
        holding = false
        attempts = 0
    }
}
