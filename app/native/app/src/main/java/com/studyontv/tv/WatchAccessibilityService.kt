package com.studyontv.tv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.studyontv.host.A11yAction
import com.studyontv.host.A11yWindowEvent
import com.studyontv.host.WindowInfo

class WatchAccessibilityService : AccessibilityService() {
    private var gate: GateOverlay? = null
    private val navigationKeys = NavigationKeyFilter { LearningNavigation.shouldBlockHome() }
    /** 当前的按键过滤状态；只在需要拦 Home / 任务键时打开（#162） */
    private var keyFilterOn = false
    private var keyFilterApplied = false
    private var lastWindowsCheckAt = 0L

    /**
     * 打开 / 关闭系统级按键过滤。
     *
     * `FLAG_REQUEST_FILTER_KEY_EVENTS` 是 Android 全局全键开关，无法排除音量键；
     * 海信 VIDAA 上只要打开它，按键（含音量键）会改走无障碍通路，厂商音量面板失效并退回 AOSP 白卡片（#162 / #209）。
     * 因此普通机型仅在学习页拦 Home 时开启，海信 VIDAA 全程保持关闭（靠悬浮层常驻与切窗即时拉回防绕过）。
     */
    fun setKeyFilter(enabled: Boolean) {
        val effective = shouldRequestKeyFilter(enabled)
        if (keyFilterApplied && effective == keyFilterOn) return
        val info = try { serviceInfo } catch (_: Exception) { null } ?: return
        val flag = android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (effective) info.flags or flag else info.flags and flag.inv()
        try {
            setServiceInfo(info)
            keyFilterOn = effective
            keyFilterApplied = true
            Diag.info("A11y", if (effective) "按键过滤已打开（学习页需要拦 Home / 任务键）" else "按键过滤已关闭")
        } catch (e: Exception) {
            Diag.warn("A11y", "切换按键过滤失败 ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
        }
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean {
        val consumed = navigationKeys.handle(event)
        if (consumed && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_HOME -> blockedHomePresses++
                KeyEvent.KEYCODE_APP_SWITCH -> blockedAppSwitchPresses++
            }
            LearningNavigation.notifyBlocked(DeviceRuntime.appContext)
        }
        return consumed
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val isWinChanged = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val isStateChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWinChanged && !isStateChanged) return

        val now = android.os.SystemClock.elapsedRealtime()
        val pkg = if (isStateChanged) event.packageName?.toString() else null
        val rawCls = if (isStateChanged) event.className?.toString() else null
        // (二改) 极米等投影的输入法/系统栏临时窗口不代表前台应用切换
        if (pkg == "com.android.systemui") return
        val isIme = pkg != null && (pkg.contains("inputmethod") || pkg.contains("keyboard") || Foreground.isInputMethod(this, pkg))
        val texts = if (isStateChanged && !isIme && pkg != null && pkg.contains("packageinstaller", ignoreCase = true)) {
            collectInstallerTexts(event)
        } else emptyList()

        val snapshot = A11yWindowEvent(
            isWindowsChanged = isWinChanged,
            isWindowStateChanged = isStateChanged,
            pkg = pkg,
            className = rawCls,
            texts = texts,
            isTv = DeviceBridge.isTv(this),
            isInputMethod = isIme,
            hasLearningActivity = Foreground.learningActivity() != null || Foreground.hasMultiWindowActivity(),
            hasResumedActivity = Foreground.hasResumedActivity(),
            hasGate = GateService.hasGate(),
            selfPackage = packageName,
            selfLabels = selfLabels(),
            nowElapsedMs = now,
            lastWindowsCheckAt = lastWindowsCheckAt
        )
        when (RuntimeManager.withFallback { it.accessibility.decideWindowEvent(snapshot) }) {
            A11yAction.IGNORE -> {
                if (isStateChanged && !GateService.running && pkg != null && !isIme) {
                    GateService.ensureRunning(this, "accessibility")
                }
            }
            A11yAction.CHECK_FLOATING -> {
                lastWindowsCheckAt = now
                GateService.onForegroundChanged(this, null)
            }
            A11yAction.TRIGGER_TAMPER_BACK -> {
                if (SystemSettingsGuard.onPotentialTamper(this)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
            A11yAction.UPDATE_FOREGROUND -> {
                if (!GateService.hasGate() || pkg != packageName) {
                    val cls = rawCls?.takeIf { it.isNotBlank() }
                    Foreground.update(pkg, cls)
                    SystemSettingsGuard.onExternalWindowChanged(this, pkg)
                }
                if (!GateService.running) GateService.ensureRunning(this, "accessibility")
                GateService.onForegroundChanged(this, pkg)
            }
        }
    }

    private fun collectInstallerTexts(event: AccessibilityEvent): List<String> {
        val merged = ArrayList<String>(24)
        event.text?.forEach { t -> t?.toString()?.takeIf { it.isNotBlank() }?.let { merged.add(it) } }
        try { event.source } catch (_: Exception) { null }?.let { collectNodeTexts(it, merged) }
        try { rootInActiveWindow } catch (_: Exception) { null }?.let { collectNodeTexts(it, merged) }
        return merged
    }
    override fun onInterrupt() = Unit

    /**
     * 被解绑（用户/系统关掉无障碍、或服务自身出问题被系统摘掉）时先走这里，
     * 留下一条记录，#120 这类「无障碍自己关闭」才能分清是解绑还是进程被杀（进程被杀不会走到任何回调）。
     */
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        navigationKeys.reset()
        Diag.warn("A11y", "service unbound action=${intent?.action}")
        return super.onUnbind(intent)
    }
    override fun onServiceConnected() {
        instance = this
        connected = true
        GateService.note("无障碍服务已连接")
        Diag.info("A11y", "service connected")
        val overlayType = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP_MR1)
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        gate = GateOverlay(this, overlayType) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        GateService.ensureRunning(this, "accessibility")
        // 连接时按当前状态定一次：升级前 XML 里写死的按键过滤要在这里清掉（#162）
        keyFilterApplied = false
        setKeyFilter(LearningNavigation.shouldBlockHome())
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        trimHiddenGate(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trimHiddenGate(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun onDestroy() {
        navigationKeys.reset()
        Diag.info("A11y", "service destroyed connected=$connected")
        gate?.destroy(); gate = null
        instance = null
        connected = false
        GateService.note("无障碍服务已断开")
        Foreground.clearExternal()
        super.onDestroy()
    }

    private var cachedSelfLabels: Set<String>? = null

    private fun selfLabels(): Set<String> {
        cachedSelfLabels?.let { return it }
        val appLabel = try { applicationInfo.loadLabel(packageManager)?.toString()?.trim() } catch (_: Exception) { null }
        val labels = buildSet {
            addAll(DEFAULT_SELF_LABELS)
            if (!appLabel.isNullOrEmpty()) add(appLabel)
        }
        cachedSelfLabels = labels
        return labels
    }

    /** 有界广度优先收集窗口节点文本与内容描述，防止深层树阻塞回调并兼容 API < 34 节点回收 */
    @Suppress("DEPRECATION")
    private fun collectNodeTexts(
        root: android.view.accessibility.AccessibilityNodeInfo,
        out: MutableList<String>,
        maxNodes: Int = 32,
        maxDepth: Int = 6
    ) {
        val queue = ArrayDeque<Pair<android.view.accessibility.AccessibilityNodeInfo, Int>>()
        queue.addLast(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val (node, depth) = queue.removeFirst()
            visited++
            try {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                if (depth < maxDepth && visited < maxNodes) {
                    val count = try { node.childCount } catch (_: Exception) { 0 }
                    for (i in 0 until count) {
                        if (visited + queue.size >= maxNodes) break
                        val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
                        queue.addLast(child to (depth + 1))
                    }
                }
            } finally {
                if (android.os.Build.VERSION.SDK_INT < 34) {
                    try { node.recycle() } catch (_: Exception) { }
                }
            }
        }
        while (queue.isNotEmpty()) {
            val (node, _) = queue.removeFirst()
            if (android.os.Build.VERSION.SDK_INT < 34) {
                try { node.recycle() } catch (_: Exception) { }
            }
        }
    }

    internal data class WindowSnapshot(
        val pkg: String?,
        val windowType: Int,
        val layer: Int,
        val inPictureInPicture: Boolean,
        val width: Int,
        val height: Int
    )

    companion object {
        private val DEFAULT_SELF_LABELS = setOf("题了个题", "StudyOnTV")

        /**
         * 过滤非前台应用的浮层/吐司窗口（ST-001 / GitHub #187），实际判定交由热更内核实现。
         */
        internal fun shouldIgnoreOverlayWindow(
            pkg: String?,
            className: String?,
            isVendorSecurityCenter: Boolean
        ): Boolean = RuntimeManager.withFallback {
            it.accessibility.shouldIgnoreOverlayWindow(pkg, className, isVendorSecurityCenter)
        }

        /** 判断 packageinstaller 窗口是否正在卸载本应用（ST-106），实际判定交由热更内核实现。 */
        internal fun isSelfUninstallPrompt(
            className: String,
            texts: Collection<String>,
            selfLabels: Set<String> = DEFAULT_SELF_LABELS
        ): Boolean = RuntimeManager.withFallback {
            it.accessibility.isSelfUninstallPrompt(className, texts, selfLabels)
        }
        @Volatile var blockedHomePresses = 0L
            private set
        @Volatile var blockedAppSwitchPresses = 0L
            private set
        @Volatile private var instance: WatchAccessibilityService? = null
        @Volatile var connected = false
            private set
        fun enabled(context: Context): Boolean = try {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
            manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
        } catch (_: Exception) { false }
        fun hasGate(): Boolean = instance?.gate?.isShowing == true
        fun presentedGate(now: Long = android.os.SystemClock.elapsedRealtime()): Boolean = instance?.gate?.presenting(now) == true
        fun lastGateError(): String = instance?.gate?.let { g ->
            g.lastError.ifEmpty { "accessibility gate attached but not visible kind=${g.lastErrorKind}" }
        } ?: ""
        fun showNavigationBlocked(): Boolean = instance?.gate?.showNavigationBlocked() == true
        /** 只在需要拦 Home / 任务键且非海信 VIDAA 时申请按键过滤（#162 / #209），由 GateService 每个 tick 同步 */
        fun setHomeFilter(enabled: Boolean) { instance?.setKeyFilter(enabled) }
        internal fun isHisenseVendor(
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty(),
            model: String = android.os.Build.MODEL.orEmpty()
        ): Boolean = RuntimeManager.withFallback {
            it.accessibility.isHisenseVendor(manufacturer, brand, model)
        }
        internal fun shouldRequestKeyFilter(
            shouldBlockHome: Boolean,
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty(),
            model: String = android.os.Build.MODEL.orEmpty()
        ): Boolean = RuntimeManager.withFallback {
            it.accessibility.shouldRequestKeyFilter(shouldBlockHome, manufacturer, brand, model)
        }
        fun keyFilterRequested(): Boolean = connected && ((instance?.serviceInfo?.flags ?: 0) and
            android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
        fun showGate(reason: String): Boolean = instance?.gate?.show(reason) == true
        fun hideGate() { instance?.gate?.hide() }
        fun suspendGate() { instance?.gate?.suspend() }
        fun trimHiddenGate(level: Int) {
            val g = instance?.gate ?: return
            if (!g.hasCachedWebView || !GateService.shouldTrimHiddenOverlay(level, g.isShowing, InputSupport.active || AnswerInput.isSettling())) return
            runCatching {
                g.destroy()
                Diag.info("Gate", "trimmed hidden accessibility overlay webview level=$level")
            }
        }
        internal const val WINDOW_TYPE_APPLICATION = 1

        /** 从当前同屏可见窗口快照中识别浮在基准应用上方的第三方画中画 / 厂商小窗，策略由热更内核实现。 */
        internal fun findFloatingExternalPackage(
            windows: List<WindowSnapshot>,
            anchorPackage: String,
            selfPackage: String,
            isExcluded: (String) -> Boolean
        ): String? = RuntimeManager.withFallback {
            it.accessibility.findFloatingExternalPackage(
                windows = windows.map { w -> WindowInfo(w.pkg, w.windowType, w.layer, w.inPictureInPicture, w.width, w.height) },
                anchorPackage = anchorPackage,
                selfPackage = selfPackage,
                isExcluded = isExcluded
            )
        }

        /** 从当前同屏可见窗口快照中识别与自家分屏/小窗并排显示的外部应用。 */
        internal fun findCoexistingExternalPackage(
            windows: List<WindowSnapshot>,
            selfPackage: String,
            isExcluded: (String) -> Boolean
        ): String? = windows
            .filter { win ->
                val pkg = win.pkg
                win.windowType == WINDOW_TYPE_APPLICATION &&
                    win.width > 0 && win.height > 0 &&
                    !pkg.isNullOrEmpty() &&
                    pkg != selfPackage &&
                    !isExcluded(pkg)
            }
            .maxByOrNull { it.layer }
            ?.pkg

        @Suppress("DEPRECATION")
        private fun collectApplicationWindows(svc: WatchAccessibilityService): List<WindowSnapshot> {
            val rawWindows = try { svc.windows } catch (_: Throwable) { null } ?: return emptyList()
            val snapshots = ArrayList<WindowSnapshot>(rawWindows.size)
            val rect = android.graphics.Rect()
            for (win in rawWindows) {
                try {
                    val type = win.type
                    win.getBoundsInScreen(rect)
                    val w = rect.width()
                    val h = rect.height()
                    if (type != WINDOW_TYPE_APPLICATION || w <= 0 || h <= 0) continue
                    val root = try { win.root } catch (_: Exception) { null }
                    val pkg = try {
                        root?.packageName?.toString()
                    } finally {
                        if (root != null && android.os.Build.VERSION.SDK_INT < 34) {
                            try { root.recycle() } catch (_: Exception) { }
                        }
                    }
                    val inPip = if (android.os.Build.VERSION.SDK_INT >= 26) {
                        try { win.isInPictureInPictureMode } catch (_: Exception) { false }
                    } else false
                    snapshots.add(WindowSnapshot(pkg, type, win.layer, inPip, w, h))
                } catch (_: Exception) {
                } finally {
                    if (android.os.Build.VERSION.SDK_INT < 34) {
                        try { win.recycle() } catch (_: Exception) { }
                    }
                }
            }
            return snapshots
        }

        /** 读取同屏窗口列表，检测是否有未豁免的第三方应用与自家分屏/小窗同屏显示 */
        fun coexistingExternalPackage(
            context: Context,
            isExcluded: (String) -> Boolean
        ): String? {
            val svc = instance ?: return null
            if (!connected || android.os.Build.VERSION.SDK_INT < 21) return null
            return findCoexistingExternalPackage(collectApplicationWindows(svc), context.packageName, isExcluded)
        }

        /** 读取同屏窗口列表，检测是否有未豁免的第三方小窗 / 画中画正浮在 [anchorPackage] 上方 */
        fun floatingExternalPackage(
            context: Context,
            anchorPackage: String,
            isExcluded: (String) -> Boolean
        ): String? {
            val svc = instance ?: return null
            if (!connected || android.os.Build.VERSION.SDK_INT < 21) return null
            return findFloatingExternalPackage(collectApplicationWindows(svc), anchorPackage, context.packageName, isExcluded)
        }

        /** 校验 rootInActiveWindow 读到的窗口是否可作为前台应用（ST-109），策略由热更内核实现。 */
        internal fun isAcceptableActiveWindow(
            pkg: String?,
            selfPackage: String,
            isTransient: Boolean,
            isInputMethod: Boolean,
            isVendorSecurityCenter: Boolean,
            windowType: Int?
        ): Boolean = RuntimeManager.withFallback {
            it.accessibility.isAcceptableActiveWindow(pkg, selfPackage, isTransient, isInputMethod, isVendorSecurityCenter, windowType)
        }

        /** 实时读取当前活动窗口包名：同一应用停留超过 30 分钟无切窗事件时用于续命，避免白名单应用误掉回 pkg=null */
        @Suppress("DEPRECATION")
        fun activeWindowPackage(context: Context): String? {
            val svc = instance ?: return null
            val root = try { svc.rootInActiveWindow } catch (_: Exception) { null } ?: return null
            var pkg: String? = null
            var windowType: Int? = null
            try {
                pkg = root.packageName?.toString()
                windowType = if (android.os.Build.VERSION.SDK_INT >= 21) {
                    try {
                        val win = root.window
                        if (win != null) {
                            val type = win.type
                            if (android.os.Build.VERSION.SDK_INT < 34) {
                                try { win.recycle() } catch (_: Throwable) { }
                            }
                            type
                        } else null
                    } catch (_: Throwable) { null }
                } else null
            } finally {
                if (android.os.Build.VERSION.SDK_INT < 34) {
                    try { root.recycle() } catch (_: Exception) { }
                }
            }
            if (!isAcceptableActiveWindow(
                    pkg = pkg,
                    selfPackage = context.packageName,
                    isTransient = Foreground.isTransient(pkg),
                    isInputMethod = Foreground.isInputMethod(context, pkg),
                    isVendorSecurityCenter = SystemSettingsGuard.isVendorSecurityCenter(pkg),
                    windowType = windowType
                )
            ) return null
            return pkg
        }
    }
}
