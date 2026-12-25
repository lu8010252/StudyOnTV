package com.studyontv.parent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端首页：
 * 1. 自动扫描并记住家里运行「题了个题」的电视与平板（支持按 deviceId 自动跟进 IP 变化）；
 * 2. 一键打开任意设备的 `/admin/` 家长管理后台；
 * 3. 一键进入「无线 ADB 一键装电视 / 修权限」向导；
 * 4. 支持底部手动输入局域网 IP 探测与连接。
 */
class ParentHomeActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)

    private lateinit var views: ParentHomeViews
    private var devices: List<DeviceStore.SavedDevice> = emptyList()
    private var onlineIds: Set<String> = emptySet()
    private var pendingRefreshDevice: DeviceStore.SavedDevice? = null
    private var lastUpdateInfo: ParentUpdater.UpdateInfo? = null
    private var usingCustomRuntimeRoot = false
    private val onSelfApkReady: (String) -> Unit = {
        runOnUiThread {
            if (!isFinishing && !isDestroyed && !usingCustomRuntimeRoot) {
                lastUpdateInfo?.let { info ->
                    if (!ParentUpdater.isDismissed(this, info.version)) showUpdateBanner(info)
                }
            }
        }
    }
    private val onRuntimeChanged: () -> Unit = {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                if (usingCustomRuntimeRoot) recreate() else refreshHomeViews(force = true)
            }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ParentLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParentDiag.init(this)
        ParentRuntimeManager.init(this)
        ParentApkPreloader.cleanupObsoleteSelfApk(this)
        val palette = ParentUi.palette(this)
        ParentUi.applySystemBars(this, palette)
        devices = DeviceStore.load(this)
        ParentRuntimeManager.addChangedListener(onRuntimeChanged)
        ParentApkPreloader.addSelfReadyListener(onSelfApkReady)
        val customRoot = ParentRuntimeManager.withFallback { it.replaceHomeContentView(this, ParentHostBridgeImpl(this)) }
        if (customRoot != null) {
            usingCustomRuntimeRoot = true
            setContentView(customRoot)
            ParentRuntimeManager.markBootHealthy(this)
            ParentRuntimeManager.startCheck(this)
            ParentApkPreloader.preDownloadTargetApksIfNeeded(this)
            return
        }
        views = ParentHomeViews(
            activity = this,
            p = palette,
            callbacks = object : ParentHomeViews.Callbacks {
                override fun onOpenMenu() {
                    ParentDiag.showMenuDialog(
                        activity = this@ParentHomeActivity,
                        onChangeLanguage = { showLanguageDialog() },
                        onUpdateFound = { info -> showUpdateBanner(info) }
                    )
                }

                override fun onPullRefresh() = triggerLanScan(fromPull = true)
                override fun onOpenDevice(dev: DeviceStore.SavedDevice) = openDeviceConsole(dev)
                override fun onUpgradeDevice(dev: DeviceStore.SavedDevice) =
                    openAdbWizard(prefillIp = dev.ip, fixOnly = false, flavor = if (dev.isTv) "tv" else "mobile")
                override fun onAddDevice() = openAdbWizard(prefillIp = null, fixOnly = false)
                override fun onSubmitManualHost(raw: String) = submitManualHost(raw)
            }
        )
        setContentView(views.rootView)
        updateNetworkSubtitle()
        refreshHomeViews(force = true)
        triggerLanScan()
        checkAppUpdate()
        ParentRuntimeManager.startCheck(this)
    }

    private fun refreshHomeViews(force: Boolean = false) {
        if (usingCustomRuntimeRoot || !::views.isInitialized) return
        val latest = ParentUpdater.knownLatestDeviceVersion(this)
        views.renderDevices(devices, onlineIds, scanning.get(), latest, force)
        val stateJson = org.json.JSONObject()
            .put("onlineCount", onlineIds.size)
            .put("deviceCount", devices.size)
            .put("latestDeviceVersion", latest)
            .toString()
        val overlay = ParentRuntimeManager.withFallback {
            it.createHomeOverlayView(this, ParentHostBridgeImpl(this), stateJson)
        }
        views.setRuntimeOverlay(overlay)
    }

    override fun onResume() {
        super.onResume()
        if (usingCustomRuntimeRoot) return
        devices = DeviceStore.load(this)
        updateNetworkSubtitle()
        refreshHomeViews()
        ParentDebugFab.attach(this, { "parent-home" })
        ParentRuntimeManager.notifyEvent("home_resumed")
        val returning = pendingRefreshDevice
        pendingRefreshDevice = null
        if (returning != null && !scanning.get()) {
            refreshSingleDeviceSilently(returning)
        }
    }

    private fun refreshSingleDeviceSilently(dev: DeviceStore.SavedDevice) {
        io.execute {
            val found = LanNet.probeHello(dev.ip, dev.port, timeoutMs = 1500, scheme = dev.scheme) ?: return@execute
            val merged = DeviceStore.recordDiscovered(this, listOf(found))
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                devices = merged
                onlineIds = onlineIds + found.id
                refreshHomeViews()
            }
        }
    }

    override fun onDestroy() {
        ParentRuntimeManager.removeChangedListener(onRuntimeChanged)
        ParentApkPreloader.removeSelfReadyListener(onSelfApkReady)
        io.shutdownNow()
        super.onDestroy()
    }

    private fun showLanguageDialog() {
        val codes = listOf(ParentLocale.SYSTEM) + ParentLocale.OPTIONS.map { it.code }
        val labels = listOf(getString(R.string.lang_follow_system)) + ParentLocale.OPTIONS.map { it.nativeLabel }
        val currentIdx = codes.indexOf(ParentLocale.getSetting(this)).coerceAtLeast(0)
        val items = codes.indices.map { i ->
            Triple(labels[i], "") {
                val chosen = codes[i]
                if (chosen != ParentLocale.getSetting(this)) {
                    ParentLocale.setSetting(this, chosen)
                    recreate()
                }
            }
        }
        ParentUi.showBottomSheet(
            activity = this,
            p = ParentUi.palette(this),
            title = getString(R.string.lang_dialog_title),
            items = items,
            selectedIndex = currentIdx
        )
    }

    private fun updateNetworkSubtitle() {
        val ips = LanNet.localPrivateIpv4Addresses()
        views.setNetworkSubtitle(if (ips.isEmpty()) getString(R.string.home_no_wifi) else "")
    }

    private fun checkAppUpdate() {
        ParentUpdater.check(this, forceRefresh = false) { info, _ ->
            ParentApkPreloader.preDownloadTargetApksIfNeeded(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                lastUpdateInfo = info
                refreshHomeViews()
                if (info != null && !ParentUpdater.isDismissed(this, info.version)) {
                    showUpdateBanner(info)
                }
            }
        }
    }

    private fun showUpdateBanner(info: ParentUpdater.UpdateInfo) {
        if (isFinishing || isDestroyed) return
        views.showUpdateBanner(info)
    }

    private fun triggerLanScan(fromPull: Boolean = false) {
        if (!scanning.compareAndSet(false, true)) {
            if (fromPull) runOnUiThread { views.setRefreshing(false) }
            return
        }
        runOnUiThread {
            views.setScanStatus(getString(R.string.home_scanning))
            if (devices.isEmpty()) views.renderDevices(devices, onlineIds, isScanning = true, force = true)
        }
        io.execute {
            try {
                val res = ParentLanScanner.scan(this) { merged, liveIds ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        devices = merged
                        onlineIds = liveIds
                        views.setScanStatus(
                            if (liveIds.isNotEmpty()) getString(R.string.home_online_count, liveIds.size)
                            else getString(R.string.home_scanning)
                        )
                        refreshHomeViews()
                    }
                }
                ParentDiag.info("LanScan", "udp=${res.udpCount} mdns=${res.mdnsCount} subnet=${res.subnetCount} live=${res.liveIds.size} total=${res.merged.size}")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    devices = res.merged
                    onlineIds = res.liveIds
                    views.setScanStatus(
                        when {
                            res.liveIds.isNotEmpty() -> getString(R.string.home_online_count, res.liveIds.size)
                            res.merged.isNotEmpty() -> getString(R.string.home_total_count, res.merged.size)
                            else -> ""
                        }
                    )
                    updateNetworkSubtitle()
                    refreshHomeViews(force = true)
                    views.setRefreshing(false)
                }
            } catch (e: Exception) {
                ParentDiag.warn("LanScan", "scan failed: ${e.javaClass.simpleName} ${e.message}")
                runOnUiThread {
                    views.setScanStatus("")
                    refreshHomeViews(force = true)
                    views.setRefreshing(false)
                }
            } finally {
                scanning.set(false)
            }
        }
    }

    private fun submitManualHost(raw: String) {
        val parsed = LanNet.parseManualHost(raw.trim(), LanNet.DEFAULT_HTTP_PORT)
        if (parsed == null) {
            val tip = getString(if (BuildConfig.LOCAL_ONLY) R.string.home_manual_err_local else R.string.home_manual_err_any)
            Toast.makeText(this, tip, Toast.LENGTH_SHORT).show()
        } else {
            views.setManualAddExpanded(false)
            probeSingleHost(parsed.baseUrl, openOnSuccess = true)
        }
    }

    private fun probeSingleHost(rawHost: String, openOnSuccess: Boolean) {
        val parsed = LanNet.parseManualHost(rawHost, LanNet.DEFAULT_HTTP_PORT) ?: return
        Toast.makeText(this, getString(R.string.home_connecting, parsed.host), Toast.LENGTH_SHORT).show()
        io.execute {
            val found = LanNet.probeHelloTarget(parsed, timeoutMs = 4000)
            runOnUiThread {
                if (found != null) {
                    devices = DeviceStore.recordDiscovered(this, listOf(found))
                    onlineIds = onlineIds + found.id
                    refreshHomeViews()
                    Toast.makeText(this, getString(R.string.home_connected, found.name), Toast.LENGTH_SHORT).show()
                    if (openOnSuccess) {
                        devices.firstOrNull { it.id == found.id }?.let { openDeviceConsole(it) }
                    }
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.home_connect_failed, parsed.host),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun openDeviceConsole(dev: DeviceStore.SavedDevice) {
        pendingRefreshDevice = dev
        startActivity(
            Intent(this, DeviceConsoleActivity::class.java)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_ID, dev.id)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_NAME, dev.name)
                .putExtra(DeviceConsoleActivity.EXTRA_IP, dev.ip)
                .putExtra(DeviceConsoleActivity.EXTRA_PORT, dev.port)
                .putExtra(DeviceConsoleActivity.EXTRA_SCHEME, dev.scheme)
        )
    }

    private fun openAdbWizard(prefillIp: String?, fixOnly: Boolean, flavor: String = "tv") {
        startActivity(
            Intent(this, AdbWizardActivity::class.java)
                .putExtra(AdbWizardActivity.EXTRA_PREFILL_IP, prefillIp.orEmpty())
                .putExtra(AdbWizardActivity.EXTRA_FIX_ONLY, fixOnly)
                .putExtra(AdbWizardActivity.EXTRA_TARGET_FLAVOR, flavor)
        )
    }
}
