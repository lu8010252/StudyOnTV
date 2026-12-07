package com.studyontv.parent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端首页：
 * 1. 自动扫描并记住家里运行「题了个题」的电视与平板（支持按 deviceId 自动跟进 IP 变化）；
 * 2. 一键打开任意设备的 `/admin/` 家长管理后台；
 * 3. 一键进入「无线 ADB 一键装电视 / 修权限」向导；
 * 4. 支持手动输入局域网 IP 探测与复制电脑管理网址。
 */
class ParentHomeActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)

    private lateinit var p: ParentUi.Palette
    private lateinit var pullRefresh: ParentPullRefreshLayout
    private lateinit var subtitleView: TextView
    private lateinit var scanStatusView: TextView
    private lateinit var updateBannerSlot: LinearLayout
    private lateinit var deviceListContainer: LinearLayout

    private var devices: List<DeviceStore.SavedDevice> = emptyList()
    private var onlineIds: Set<String> = emptySet()
    private var lastRenderKey: String = ""

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ParentLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParentDiag.init(this)
        p = ParentUi.palette(this)
        ParentUi.applySystemBars(this, p)
        devices = DeviceStore.load(this)
        setContentView(buildContentView())
        renderDevices()
        triggerLanScan()
        checkAppUpdate()
    }

    override fun onResume() {
        super.onResume()
        devices = DeviceStore.load(this)
        updateNetworkSubtitle()
        renderDevices()
        ParentDebugFab.attach(this, { "parent-home" })
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(p.bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ParentUi.dp(this@ParentHomeActivity, 16)
            setPadding(pad, ParentUi.dp(this@ParentHomeActivity, 16), pad, ParentUi.dp(this@ParentHomeActivity, 28))
        }
        scroll.addView(root)

        // 顶部标题栏：左侧「题了个题 + 版本号」，右侧「添加设备」直达无线安装
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = getString(R.string.brand_short)
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        titleRow.addView(ParentUi.spacer(this, 1, 8))
        titleRow.addView(ParentUi.badge(this, "v${BuildConfig.VERSION_NAME}", p.surfaceAlt, p.textMuted).apply {
            isClickable = true
            setOnClickListener { ParentDiag.showMenuDialog(this@ParentHomeActivity) }
        })
        titleCol.addView(titleRow)
        subtitleView = TextView(this).apply {
            textSize = 12.5f
            setTextColor(p.textMuted)
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 2), 0, 0)
        }
        titleCol.addView(subtitleView)
        header.addView(titleCol)
        header.addView(ParentUi.secondaryButton(this, p, getString(R.string.lang_btn)) {
            showLanguageDialog()
        })
        header.addView(ParentUi.spacer(this, 1, 8))
        header.addView(ParentUi.tintedButton(this, p.accentSoft, p.accentText, getString(R.string.home_add_device)) {
            openAdbWizard(prefillIp = null, fixOnly = false)
        })
        root.addView(header)
        updateNetworkSubtitle()

        updateBannerSlot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 12), 0, 0)
        }
        root.addView(updateBannerSlot)

        // 设备列表标题 & 在线计数
        val listHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ParentUi.dp(this@ParentHomeActivity, 2), ParentUi.dp(this@ParentHomeActivity, 18), 0, ParentUi.dp(this@ParentHomeActivity, 8))
        }
        listHeader.addView(TextView(this).apply {
            text = getString(R.string.home_section_devices)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        scanStatusView = TextView(this).apply {
            textSize = 12f
            setTextColor(p.textMuted)
        }
        listHeader.addView(scanStatusView)
        root.addView(listHeader)

        deviceListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(deviceListContainer)

        pullRefresh = ParentPullRefreshLayout(this, p, scroll) {
            triggerLanScan(fromPull = true)
        }
        return pullRefresh
    }

    private fun showLanguageDialog() {
        val codes = listOf(ParentLocale.SYSTEM) + ParentLocale.OPTIONS.map { it.code }
        val labels = (listOf(getString(R.string.lang_follow_system)) + ParentLocale.OPTIONS.map { it.nativeLabel }).toTypedArray()
        val currentIdx = codes.indexOf(ParentLocale.getSetting(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.lang_dialog_title))
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = codes.getOrElse(which) { ParentLocale.SYSTEM }
                dialog.dismiss()
                if (chosen != ParentLocale.getSetting(this)) {
                    ParentLocale.setSetting(this, chosen)
                    recreate()
                }
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show()
    }

    private fun updateNetworkSubtitle() {
        val ips = LanNet.localPrivateIpv4Addresses()
        if (ips.isEmpty()) {
            subtitleView.text = getString(R.string.home_no_wifi)
            subtitleView.visibility = View.VISIBLE
        } else {
            subtitleView.text = ""
            subtitleView.visibility = View.GONE
        }
    }

    private fun checkAppUpdate() {
        ParentUpdater.check(this, forceRefresh = false) { info, _ ->
            if (info == null || ParentUpdater.isDismissed(this, info.version)) return@check
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                updateBannerSlot.removeAllViews()
                updateBannerSlot.addView(ParentUpdater.buildUpdateCard(this, p, info) {
                    updateBannerSlot.removeAllViews()
                    updateBannerSlot.visibility = View.GONE
                })
                updateBannerSlot.visibility = View.VISIBLE
            }
        }
    }

    private fun triggerLanScan(fromPull: Boolean = false) {
        if (!scanning.compareAndSet(false, true)) {
            if (fromPull) runOnUiThread { pullRefresh.setRefreshing(false) }
            return
        }
        runOnUiThread {
            scanStatusView.text = getString(R.string.home_scanning)
            if (devices.isEmpty()) {
                lastRenderKey = ""
                renderDevices()
            }
        }
        io.execute {
            try {
                val res = ParentLanScanner.scan(this) { merged, liveIds ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        devices = merged
                        onlineIds = liveIds
                        scanStatusView.text = if (liveIds.isNotEmpty()) getString(R.string.home_online_count, liveIds.size) else getString(R.string.home_scanning)
                        renderDevices()
                    }
                }
                ParentDiag.info("LanScan", "udp=${res.udpCount} mdns=${res.mdnsCount} live=${res.liveIds.size} total=${res.merged.size}")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    devices = res.merged
                    onlineIds = res.liveIds
                    scanStatusView.text = when {
                        res.liveIds.isNotEmpty() -> getString(R.string.home_online_count, res.liveIds.size)
                        res.merged.isNotEmpty() -> getString(R.string.home_total_count, res.merged.size)
                        else -> ""
                    }
                    updateNetworkSubtitle()
                    lastRenderKey = ""
                    renderDevices()
                    pullRefresh.setRefreshing(false)
                }
            } catch (e: Exception) {
                ParentDiag.warn("LanScan", "scan failed: ${e.javaClass.simpleName} ${e.message}")
                runOnUiThread {
                    scanStatusView.text = ""
                    lastRenderKey = ""
                    renderDevices()
                    pullRefresh.setRefreshing(false)
                }
            } finally {
                scanning.set(false)
            }
        }
    }

    private fun renderDevices() {
        val isScanning = scanning.get()
        val key = "$isScanning|" + devices.joinToString("|") { d ->
            "${d.id}:${d.name}:${d.host}:${d.version}:${d.questions}:${d.pinned}:${d.id in onlineIds}:${DeviceStore.hasSessionToken(this, d.id)}"
        }
        if (key == lastRenderKey && deviceListContainer.childCount > 0) return
        lastRenderKey = key
        deviceListContainer.removeAllViews()
        if (devices.isEmpty()) {
            val emptyCard = ParentUi.card(this, p, paddingDp = 24).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            emptyCard.addView(TextView(this).apply {
                text = getString(if (isScanning) R.string.home_scanning else R.string.home_empty_title)
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isScanning) p.textSecondary else p.textPrimary)
            })
            if (!isScanning) {
                emptyCard.addView(ParentUi.spacer(this, 12))
                emptyCard.addView(ParentUi.tintedButton(this, p.surfaceAlt, p.textSecondary, getString(R.string.home_manual_ip_btn)) {
                    showManualAddDialog()
                })
            }
            deviceListContainer.addView(emptyCard)
            return
        }

        val groupCard = ParentUi.groupedContainer(this, p)
        for ((idx, dev) in devices.withIndex()) {
            if (idx > 0) groupCard.addView(ParentUi.hairline(this, p, insetStartDp = 16))
            groupCard.addView(buildDeviceRow(dev))
        }
        deviceListContainer.addView(groupCard)
    }

    private fun buildDeviceRow(dev: DeviceStore.SavedDevice): View {
        val isOnline = dev.id in onlineIds
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val ph = ParentUi.dp(this@ParentHomeActivity, 16)
            val pv = ParentUi.dp(this@ParentHomeActivity, 14)
            setPadding(ph, pv, ph, pv)
            background = ParentUi.roundedBg(this@ParentHomeActivity, android.graphics.Color.TRANSPARENT, radiusDp = 12, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { openDeviceConsole(dev) }
        }

        val titleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameLine.addView(TextView(this).apply {
            text = dev.name
            textSize = 15.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        nameLine.addView(ParentUi.spacer(this, 1, 8))
        nameLine.addView(
            ParentUi.badge(
                this,
                getString(if (isOnline) R.string.home_badge_online else R.string.home_badge_offline),
                if (isOnline) p.greenSoft else p.surfaceAlt,
                if (isOnline) p.green else p.textMuted
            )
        )
        if (dev.pinned) {
            nameLine.addView(ParentUi.spacer(this, 1, 6))
            nameLine.addView(ParentUi.badge(this, getString(R.string.home_badge_pinned), p.amberSoft, p.amber))
        }
        titleWrap.addView(nameLine)

        val metaParts = ArrayList<String>()
        metaParts.add(getString(if (dev.isTv) R.string.home_type_tv else R.string.home_type_mobile))
        if (dev.version.isNotBlank()) metaParts.add("v${dev.version}")
        if (dev.questions > 0) metaParts.add(getString(R.string.home_questions_count, dev.questions))
        titleWrap.addView(TextView(this).apply {
            text = metaParts.joinToString(" · ")
            textSize = 12.5f
            setTextColor(p.textMuted)
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 4), 0, 0)
        })
        row.addView(titleWrap)

        row.addView(TextView(this).apply {
            text = "›"
            textSize = 20f
            setTextColor(p.textMuted)
            setPadding(ParentUi.dp(this@ParentHomeActivity, 8), 0, 0, 0)
        })

        return row
    }

    private fun showManualAddDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ParentUi.dp(this@ParentHomeActivity, 20)
            setPadding(pad, ParentUi.dp(this@ParentHomeActivity, 10), pad, 0)
        }
        val input = EditText(this).apply {
            hint = getString(if (BuildConfig.LOCAL_ONLY) R.string.home_manual_hint_local else R.string.home_manual_hint_any)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.home_manual_dialog_title))
            .setView(container)
            .setNegativeButton(getString(R.string.common_cancel), null)
            .setPositiveButton(getString(R.string.home_manual_connect)) { _, _ ->
                val raw = input.text?.toString().orEmpty().trim()
                val parsed = LanNet.parseManualHost(raw, LanNet.DEFAULT_HTTP_PORT)
                if (parsed == null) {
                    val tip = getString(if (BuildConfig.LOCAL_ONLY) R.string.home_manual_err_local else R.string.home_manual_err_any)
                    Toast.makeText(this, tip, Toast.LENGTH_SHORT).show()
                } else {
                    probeSingleHost(parsed.baseUrl, openOnSuccess = true)
                }
            }
            .show()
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
                    renderDevices()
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
        startActivity(
            Intent(this, DeviceConsoleActivity::class.java)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_ID, dev.id)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_NAME, dev.name)
                .putExtra(DeviceConsoleActivity.EXTRA_IP, dev.ip)
                .putExtra(DeviceConsoleActivity.EXTRA_PORT, dev.port)
                .putExtra(DeviceConsoleActivity.EXTRA_SCHEME, dev.scheme)
        )
    }

    private fun openAdbWizard(prefillIp: String?, fixOnly: Boolean) {
        startActivity(
            Intent(this, AdbWizardActivity::class.java)
                .putExtra(AdbWizardActivity.EXTRA_PREFILL_IP, prefillIp.orEmpty())
                .putExtra(AdbWizardActivity.EXTRA_FIX_ONLY, fixOnly)
        )
    }
}
