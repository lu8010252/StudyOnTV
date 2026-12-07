package com.studyontv.tv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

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
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!DeviceBridge.isTv(this) && Foreground.learningActivity() != null && now - lastWindowsCheckAt >= 350L) {
                lastWindowsCheckAt = now
                GateService.onForegroundChanged(this, null)
            }
            return
        }
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (pkg != null && (pkg.contains("inputmethod") || pkg.contains("keyboard") || Foreground.isInputMethod(this, pkg))) return
            // 系统栏、音量条、投影自带的悬浮菜单都会弹出临时窗口，真正的前台应用并没有变，不能当成切换
            if (pkg == "com.android.systemui") return
            if (pkg != null && pkg.contains("packageinstaller", ignoreCase = true)) {
                val cls = event.className?.toString().orEmpty()
                val eventTexts = event.text?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }.orEmpty()
                val labels = selfLabels()
                val matched = isSelfUninstallPrompt(cls, eventTexts, labels) ||
                    checkUninstallWithNode(cls, eventTexts, labels, try { event.source } catch (_: Exception) { null }) ||
                    checkUninstallWithNode(cls, eventTexts, labels, try { rootInActiveWindow } catch (_: Exception) { null })
                if (matched && SystemSettingsGuard.onPotentialTamper(this)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return
                }
            }
            val rawCls = event.className?.toString()
            if (shouldIgnoreOverlayWindow(pkg, rawCls, SystemSettingsGuard.isVendorSecurityCenter(pkg))) return
            // countdown / gate 悬浮窗不代表应用 Activity 在前台（#96）。
            val ownOverlay = pkg == packageName && !Foreground.hasResumedActivity()
            if (!ownOverlay && (!GateService.hasGate() || pkg != packageName)) {
                val cls = rawCls?.takeIf { it.isNotBlank() }
                Foreground.update(pkg, cls)
                SystemSettingsGuard.onExternalWindowChanged(this, pkg)
            }
            // 无障碍服务由系统常驻，顺便充当看门狗：管理服务被系统清理后在下一次切换应用时拉起
            if (!GateService.running) GateService.ensureRunning(this, "accessibility")
            if (!ownOverlay) GateService.onForegroundChanged(this, pkg)
        }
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

    private fun checkUninstallWithNode(
        cls: String,
        baseTexts: List<String>,
        labels: Set<String>,
        root: android.view.accessibility.AccessibilityNodeInfo?
    ): Boolean {
        if (root == null) return false
        val merged = ArrayList<String>(baseTexts.size + 16)
        merged.addAll(baseTexts)
        collectNodeTexts(root, merged)
        return isSelfUninstallPrompt(cls, merged, labels)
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
         * 过滤非前台应用的浮层/吐司窗口（ST-001 / GitHub #187）：
         * - Toast / PopupWindow / 输入法窗口不代表前台应用切换；
         * - 国产安全中心（如 com.miui.securitycenter）常在微信等正常应用上方弹出隐私提示条、
         *   剪贴板横幅、游戏加速等非 Activity 浮层，若不拦截会污染前台并触发 reason=settings 循环锁屏；
         *   真正进入安全中心/应用管理/权限设置时其 className 含 Activity 或 Dialog。
         */
        internal fun shouldIgnoreOverlayWindow(
            pkg: String?,
            className: String?,
            isVendorSecurityCenter: Boolean
        ): Boolean {
            if (pkg.isNullOrEmpty()) return true
            val cls = className.orEmpty()
            if (Foreground.isTransientClassName(cls)) return true
            if (cls.startsWith("android.inputmethodservice.") ||
                cls.endsWith("Toast", ignoreCase = true) ||
                cls.contains("PopupWindow", ignoreCase = true) ||
                cls.contains("PopupDecorView", ignoreCase = true)
            ) {
                return true
            }
            if (isVendorSecurityCenter) {
                if (cls.isBlank()) return true
                if (cls.startsWith("android.widget.") || cls.startsWith("android.view.")) return true
                val isRealPage = cls.contains("Activity", ignoreCase = true) ||
                    cls.contains("Dialog", ignoreCase = true)
                if (!isRealPage) return true
            }
            return false
        }

        /**
         * 判断 packageinstaller 窗口是否正在卸载本应用（ST-106）：
         * 同时兼容中文/英文卸载提示、通用 AlertDialog 类名以及本应用本地化名称。
         */
        internal fun isSelfUninstallPrompt(
            className: String,
            texts: Collection<String>,
            selfLabels: Set<String> = DEFAULT_SELF_LABELS
        ): Boolean {
            val effectiveLabels = buildSet {
                addAll(DEFAULT_SELF_LABELS)
                selfLabels.forEach { if (it.isNotBlank()) add(it.trim()) }
            }
            val mentionsSelf = texts.any { t ->
                effectiveLabels.any { label -> t.contains(label, ignoreCase = true) }
            }
            if (!mentionsSelf) return false
            return className.contains("Uninstall", ignoreCase = true) ||
                className.contains("Delete", ignoreCase = true) ||
                texts.any { it.contains("卸载") || it.contains("uninstall", ignoreCase = true) }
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
        ): Boolean {
            val combined = "$manufacturer $brand $model".lowercase(java.util.Locale.US)
            return "hisense" in combined || "vidaa" in combined || "vidda" in combined || "jamdeo" in combined
        }
        internal fun shouldRequestKeyFilter(
            shouldBlockHome: Boolean,
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty(),
            model: String = android.os.Build.MODEL.orEmpty()
        ): Boolean = shouldBlockHome && !isHisenseVendor(manufacturer, brand, model)
        fun keyFilterRequested(): Boolean = connected && ((instance?.serviceInfo?.flags ?: 0) and
            android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
        fun showGate(reason: String): Boolean = instance?.gate?.show(reason) == true
        fun hideGate() { instance?.gate?.hide() }
        fun suspendGate() { instance?.gate?.suspend() }
        internal const val WINDOW_TYPE_APPLICATION = 1

        /**
         * 从当前同屏可见窗口快照中识别浮在基准应用（本应用学习页或桌面）上方的第三方画中画 / 厂商小窗：
         * - 仅匹配 TYPE_APPLICATION 且尺寸非零的外部应用窗口；
         * - 必须满足处于画中画模式，或层级严格高于基准窗口（避免切页过渡帧把底层退出中的应用误判成浮窗）；
         * - 自动排除系统临时窗口、输入法、安全中心、桌面、通话与白名单应用。
         */
        internal fun findFloatingExternalPackage(
            windows: List<WindowSnapshot>,
            anchorPackage: String,
            selfPackage: String,
            isExcluded: (String) -> Boolean
        ): String? {
            val anchorLayer = windows
                .filter { it.windowType == WINDOW_TYPE_APPLICATION && it.pkg == anchorPackage && it.width > 0 && it.height > 0 }
                .maxOfOrNull { it.layer }
            return windows
                .filter { win ->
                    val pkg = win.pkg
                    win.windowType == WINDOW_TYPE_APPLICATION &&
                        win.width > 0 && win.height > 0 &&
                        !pkg.isNullOrEmpty() &&
                        pkg != selfPackage &&
                        pkg != anchorPackage &&
                        !isExcluded(pkg) &&
                        (win.inPictureInPicture || (anchorLayer != null && win.layer > anchorLayer))
                }
                .maxByOrNull { it.layer }
                ?.pkg
        }

        /** 读取同屏窗口列表，检测是否有未豁免的第三方小窗 / 画中画正浮在 [anchorPackage] 上方 */
        @Suppress("DEPRECATION")
        fun floatingExternalPackage(
            context: Context,
            anchorPackage: String,
            isExcluded: (String) -> Boolean
        ): String? {
            val svc = instance ?: return null
            if (!connected) return null
            val rawWindows = try { svc.windows } catch (_: Exception) { null } ?: return null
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
            return findFloatingExternalPackage(snapshots, anchorPackage, context.packageName, isExcluded)
        }

        /**
         * 校验 rootInActiveWindow 读到的窗口是否可作为前台应用（ST-109）：
         * - 排除自身、临时窗口、输入法及非 TYPE_APPLICATION 的系统浮层窗口；
         * - 国产安全中心必须明确为 TYPE_APPLICATION，防止隐私横幅/安全浮层穿透污染前台。
         */
        internal fun isAcceptableActiveWindow(
            pkg: String?,
            selfPackage: String,
            isTransient: Boolean,
            isInputMethod: Boolean,
            isVendorSecurityCenter: Boolean,
            windowType: Int?
        ): Boolean {
            if (pkg.isNullOrEmpty() || pkg == selfPackage || isTransient || isInputMethod) return false
            if (windowType != null && windowType != WINDOW_TYPE_APPLICATION) return false
            if (isVendorSecurityCenter && windowType != WINDOW_TYPE_APPLICATION) return false
            return true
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
                windowType = try {
                    val win = root.window
                    if (win != null) {
                        val type = win.type
                        if (android.os.Build.VERSION.SDK_INT < 34) {
                            try { win.recycle() } catch (_: Exception) { }
                        }
                        type
                    } else null
                } catch (_: Exception) { null }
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
