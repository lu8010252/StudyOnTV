package com.studyontv.tv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView

/**
 * 公益视频学习页（全屏沉浸播放）：
 * - 全屏黑底 FrameLayout 居中铺满 VideoView，左上角半透明浮层展示倒计时；
 * - 正常播放时自动隐藏底部按钮，按方向键/确认键/轻点屏幕可临时呼出，倒计时归零或出错时常驻浮出；
 * - 校验第一帧渲染（MEDIA_INFO_VIDEO_RENDERING_START），支持多条视频顺序轮换/随机切换与坏链自动跳过。
 */
class EducationalVideoActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var video: VideoView
    private lateinit var status: TextView
    private lateinit var complete: Button
    private lateinit var backBtn: Button
    private lateinit var controlsBar: LinearLayout
    private var resumed = false
    /** 第一帧是否已经渲染出来（黑屏检测） */
    private var renderStarted = false
    private var preparedAt = 0L
    private var openedAt = 0L
    /** 出错后保留原因：tick 每秒会重写状态栏，不能让错误提示被覆盖掉 */
    private var failure = ""
    private var playlist: List<String> = emptyList()
    private var playOrder: String = VideoLessons.ORDER_SEQUENCE
    private var currentIndex = 0
    private var currentUrl = ""
    private val playedIndices = LinkedHashSet<Int>()
    private var consecutiveFailures = 0
    private val id get() = intent.getStringExtra("lessonId").orEmpty()

    private val hideControlsTask = Runnable {
        if (::controlsBar.isInitialized && failure.isEmpty() && !complete.isEnabled && renderStarted) {
            controlsBar.visibility = View.GONE
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (tickOnce()) handler.postDelayed(this, 1000)
        }
    }

    private fun tickOnce(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!checkPlayback(now)) return false
        try {
            val progress = DeviceRuntime.learning.videoProgress(id, video.isPlaying)
            if (progress.optBoolean("expired")) {
                status.text = getString(R.string.video_expired)
                Diag.info("Video", "lesson expired, leaving player id=$id")
                finish()
                return false
            }
            val seconds = progress.optLong("remainingSeconds")
            val wasReady = complete.isEnabled
            status.text = if (seconds > 0) getString(R.string.video_remaining, seconds) else getString(R.string.video_done_ready)
            complete.isEnabled = seconds == 0L
            if (!wasReady && complete.isEnabled) {
                showControls(autoHide = false, focusClaim = true)
            }
        } catch (e: Exception) {
            fail(e.message ?: getString(R.string.video_task_error))
            return false
        }
        return true
    }

    /** true = 还在正常播；false = 已经报错并停住（不要继续循环） */
    private fun checkPlayback(now: Long): Boolean {
        if (failure.isNotEmpty()) return false
        val playing = ::video.isInitialized && video.isPlaying
        val message = when {
            preparedAt > 0 && !renderStarted && playing && now - preparedAt > RENDER_TIMEOUT_MS ->
                getString(R.string.video_err_audio_only)
            preparedAt > 0 && !renderStarted && now - preparedAt > LOAD_TIMEOUT_MS ->
                getString(R.string.video_err_not_started)
            preparedAt == 0L && now - openedAt > LOAD_TIMEOUT_MS ->
                getString(R.string.video_err_timeout)
            else -> ""
        }
        if (message.isEmpty()) return true
        return handleClipFailure(message)
    }

    private fun handleClipFailure(message: String): Boolean {
        if (playlist.size > 1 && consecutiveFailures + 1 < playlist.size && !complete.isEnabled) {
            consecutiveFailures++
            Diag.warn("Video", "clip failed ($message), skipping to next ($consecutiveFailures/${playlist.size}) url=$currentUrl")
            advanceToNextClip()
            return true
        }
        fail(message)
        return false
    }

    private fun fail(message: String) {
        failure = message
        status.text = message
        complete.isEnabled = false
        try { if (::video.isInitialized) video.pause() } catch (_: Exception) { }
        showControls(autoHide = false, focusClaim = false)
        Diag.warn("Video", "playback failed: $message url=$currentUrl")
    }

    private fun showControls(autoHide: Boolean, focusClaim: Boolean) {
        if (!::controlsBar.isInitialized) return
        handler.removeCallbacks(hideControlsTask)
        controlsBar.visibility = View.VISIBLE
        if (focusClaim && complete.isEnabled) complete.requestFocus()
        else if (!controlsBar.hasFocus()) backBtn.requestFocus()
        if (autoHide && failure.isEmpty() && !complete.isEnabled) {
            handler.postDelayed(hideControlsTask, CONTROLS_HIDE_MS)
        }
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControlsTask)
        if (failure.isEmpty() && !complete.isEnabled) {
            handler.postDelayed(hideControlsTask, CONTROLS_HIDE_MS)
        }
    }

    private fun enterImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    private fun loadClip(index: Int, notifyAdvance: Boolean) {
        val safeIdx = index.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        val target = playlist.getOrElse(safeIdx) { "" }
        currentIndex = safeIdx
        currentUrl = target
        if (playedIndices.size >= playlist.size) playedIndices.clear()
        playedIndices.add(safeIdx)
        preparedAt = 0L
        openedAt = SystemClock.elapsedRealtime()
        renderStarted = false
        if (notifyAdvance && target.isNotEmpty()) {
            try { DeviceRuntime.learning.advanceVideo(id, target, playOrder) } catch (_: Exception) { }
        }
        if (LocalOnlyGuard.enabled && !LocalOnlyGuard.isLocalUrl(target)) {
            fail(getString(R.string.video_err_local_only))
            return
        }
        try { video.stopPlayback() } catch (_: Exception) { }
        video.setVideoPath(target)
    }

    private fun advanceToNextClip() {
        if (playlist.size <= 1) {
            video.start()
            return
        }
        val next = VideoLessons.pickNextIndex(playlist.size, currentIndex, playOrder, playedIndices)
        if (next !in playedIndices || playedIndices.size >= playlist.size) {
            if (playedIndices.size >= playlist.size) playedIndices.clear()
        }
        loadClip(next, notifyAdvance = true)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DeviceRuntime.ensure(this)
        openedAt = SystemClock.elapsedRealtime()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (DeviceBridge.isTv(this)) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener {
                if (controlsBar.visibility == View.VISIBLE && failure.isEmpty() && !complete.isEnabled) {
                    handler.removeCallbacks(hideControlsTask)
                    controlsBar.visibility = View.GONE
                } else {
                    showControls(autoHide = true, focusClaim = complete.isEnabled)
                }
            }
        }

        video = VideoView(this).apply {
            // 公益视频是普通媒体内容，用 USAGE_MEDIA 才能走电视的主音频输出（issue #116）。
            if (Build.VERSION.SDK_INT >= 26) {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
            }
            setOnPreparedListener {
                preparedAt = SystemClock.elapsedRealtime()
                renderStarted = false
                if (resumed) start()
            }
            setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    if (!renderStarted) {
                        renderStarted = true
                        consecutiveFailures = 0
                        scheduleHideControls()
                        Diag.info("Video", "render start duration=${video.duration}ms clip=${currentIndex + 1}/${playlist.size} url=$currentUrl")
                    }
                    true
                } else {
                    false
                }
            }
            setOnCompletionListener {
                when {
                    // 画面正常、时长不够：有多条视频时轮换或随机切下一条，单条则继续重播
                    resumed && renderStarted && failure.isEmpty() && !complete.isEnabled -> advanceToNextClip()
                    failure.isEmpty() && !renderStarted -> handleClipFailure(getString(R.string.video_err_no_picture))
                }
            }
            setOnErrorListener { _, what, extra ->
                handleClipFailure(getString(R.string.video_err_playback, what, extra))
                true
            }
        }
        root.addView(video, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        status = TextView(this).apply {
            text = getString(R.string.video_loading)
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(156, 0, 0, 0))
                cornerRadius = dp(999).toFloat()
            }
        }
        val statusParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply {
            setMargins(dp(20), dp(20), dp(20), 0)
        }
        root.addView(status, statusParams)

        controlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(18))
            setBackgroundColor(Color.argb(168, 0, 0, 0))
        }
        complete = TvUi.button(this, getString(R.string.video_btn_claim), true) {
            try {
                DeviceRuntime.learning.completeVideo(id)
                GateService.refreshNow()
                finish()
            } catch (e: Exception) {
                status.text = e.message
            }
        }.apply { isEnabled = false }
        backBtn = TvUi.button(this, getString(R.string.common_back)) { finish() }
        controlsBar.addView(complete)
        controlsBar.addView(backBtn)
        val barParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
        root.addView(controlsBar, barParams)
        setContentView(root)
        enterImmersiveFullscreen()

        val primaryUrl = intent.getStringExtra("url").orEmpty().trim()
        val extraUrls = intent.getStringArrayListExtra("urls")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        playlist = when {
            extraUrls.isNotEmpty() -> extraUrls
            primaryUrl.isNotEmpty() -> listOf(primaryUrl)
            else -> emptyList()
        }
        playOrder = intent.getStringExtra("playOrder").takeIf { it in VideoLessons.VALID_ORDERS } ?: VideoLessons.ORDER_SEQUENCE
        val startIdx = playlist.indexOf(primaryUrl).takeIf { it >= 0 } ?: 0
        if (playlist.isEmpty()) {
            fail(getString(R.string.video_task_error))
        } else {
            loadClip(startIdx, notifyAdvance = false)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveFullscreen()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_SPACE) {
            if (::video.isInitialized && failure.isEmpty()) {
                if (video.isPlaying) video.pause() else video.start()
                showControls(autoHide = true, focusClaim = complete.isEnabled)
                return true
            }
        }
        val revealKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_MENU
        if (revealKey && ::controlsBar.isInitialized) {
            if (controlsBar.visibility != View.VISIBLE) {
                showControls(autoHide = true, focusClaim = complete.isEnabled)
                return true
            }
            scheduleHideControls()
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        enterImmersiveFullscreen()
        val now = SystemClock.elapsedRealtime()
        if (::video.isInitialized && failure.isEmpty() && !complete.isEnabled) {
            if (!renderStarted) {
                if (preparedAt > 0L) preparedAt = now else openedAt = now
            }
            if (preparedAt > 0L && !video.isPlaying) {
                video.start()
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(tick)
        handler.removeCallbacks(hideControlsTask)
        if (::video.isInitialized) video.pause()
        try { DeviceRuntime.learning.videoProgress(id, false) } catch (_: Exception) { }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(hideControlsTask)
        if (::video.isInitialized) video.stopPlayback()
        super.onDestroy()
    }

    private companion object {
        const val RENDER_TIMEOUT_MS = 20_000L
        const val LOAD_TIMEOUT_MS = 20_000L
        const val CONTROLS_HIDE_MS = 4_000L
    }
}
