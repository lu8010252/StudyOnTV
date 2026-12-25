package com.studyontv.tv

import android.content.Context
import android.os.SystemClock

object DeviceRuntime {
    private var server: LanServer? = null
    lateinit var store: LocalStore
        private set
    lateinit var appContext: Context
        private set
    lateinit var learning: LearningEngine
        private set

    @Synchronized
    fun ensure(context: Context) {
        if (server != null) return
        val t0 = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        appContext = app
        Diag.installCrashHandler()
        CrashDetector.install(app)   // 在 Diag handler 之后安装，确保我们的 handler 在最外层
        Diag.info("App", "start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) sdk=${android.os.Build.VERSION.SDK_INT} model=${android.os.Build.MODEL}")
        // 要在 GateService.onCreate 之前读：用未清除的「服务在跑」标记判断上一个进程是不是被系统清理（#120）
        ProcessHealth.noteProcessStart(app)
        RuntimeManager.init(app)
        (app as android.app.Application).registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) {
                Foreground.resumeOwn(activity)
                if (activity is MainActivity) AnswerInput.onHostActivityResumed()
                GateService.onOwnActivityResumed(
                    isLearningActivity = activity is MainActivity,
                    isMultiWindow = Foreground.isActivityMultiWindow(activity)
                )
                DebugCaptureOverlay.attachToActivity(activity)
            }
            override fun onActivityPaused(activity: android.app.Activity) {
                Foreground.pauseOwn(activity)
                AnswerInput.onActivityPaused(activity)
            }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        val tStore = SystemClock.elapsedRealtime()
        store = LocalStore(app)
        val storeMs = SystemClock.elapsedRealtime() - tStore

        val tSeed = SystemClock.elapsedRealtime()
        SeedAssets.ensureQuestions(app, store)
        val seedMs = SystemClock.elapsedRealtime() - tSeed

        val tEngine = SystemClock.elapsedRealtime()
        learning = LearningEngine(store)
        LearningNavigation.start(learning)
        // 上次在线安装交接后本进程可能被系统直接杀掉：启动时先恢复安装状态，再开放 HTTP 接口，
        // 避免家长面板在重启窗口里看到 installState 回到 idle。
        UpdateDownload.attach(app)
        UpdateDownload.restoreInstallState(app)
        val engineMs = SystemClock.elapsedRealtime() - tEngine

        val tServer = SystemClock.elapsedRealtime()
        server = LanServer(app, store, app.assets).also {
            it.start()
            Prefs.setLocalPort(app, it.boundPort)
        }
        WebShell.PrefsHolder.baseUrl = Prefs.localBase(app)
        // 积分同步：断网期间攒下的账本定时补传，同时刷新星星屋里的最新余额（家长加扣分、兑换后这里也会变）
        Thread {
            while (true) {
                try { Thread.sleep(120_000) } catch (e: InterruptedException) { break }
                try { PointsSync.syncNow(store) } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; name = "points-sync" }.start()
        val serverMs = SystemClock.elapsedRealtime() - tServer
        val totalMs = SystemClock.elapsedRealtime() - t0
        Diag.info("Startup", "runtime=${totalMs}ms store=${storeMs}ms seed=${seedMs}ms engine=${engineMs}ms server=${serverMs}ms")
        RuntimeManager.markBootHealthy(app)

        // 将不阻塞首屏呈现的自愈、批改恢复、诊断上报与静默检查更新移出冷启动主线程
        Thread({
            val bgStart = SystemClock.elapsedRealtime()
            runCatching {
                Diag.uploadPendingCrash(
                    context = app,
                    endpoint = Prefs.crashEndpoint(app),
                    token = Prefs.crashToken(app)
                )
            }
            runCatching {
                GuardSync.ensure(app)
                GuardSync.heal(app)
                RevivalListener.requestRebindIfStalled(app)
            }
            runCatching {
                if (GradingService.settings(store).optString("mode") == "ai") {
                    val pending = store.reviews("pending")
                    for (i in 0 until pending.length()) {
                        GradingService.enqueue(store, learning, pending.getJSONObject(i).getString("id"))
                    }
                }
            }
            runCatching { Diag.uploadRuntimeLogsIfDue(app) }
            runCatching { Updater.check(app) { } }
            runCatching { RuntimeManager.startCheck(app) }
            val bgMs = SystemClock.elapsedRealtime() - bgStart
            Diag.info("Startup", "postInit=${bgMs}ms")
        }, "sotv-post-init").apply {
            isDaemon = true
            start()
        }
    }

    fun connection(context: Context): org.json.JSONObject {
        ensure(context)
        return org.json.JSONObject().put("ip", server?.localIp() ?: "")
            .put("port", Prefs.localPort(context)).put("token", store.adminToken())
    }
}
