package com.studyontv.parent

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 家长端首页的纯代码视图构建与局部渲染器，
 * 承载顶栏菜单、更新提示卡、下拉刷新设备列表与底部固定操作栏。
 */
internal class ParentHomeViews(
    private val activity: Activity,
    private val p: ParentUi.Palette,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onOpenMenu()
        fun onPullRefresh()
        fun onOpenDevice(dev: DeviceStore.SavedDevice)
        fun onUpgradeDevice(dev: DeviceStore.SavedDevice)
        fun onAddDevice()
        fun onSubmitManualHost(raw: String)
    }

    val rootView: View
    private lateinit var pullRefresh: ParentPullRefreshLayout
    private lateinit var subtitleView: TextView
    private lateinit var scanStatusView: TextView
    private lateinit var updateBannerSlot: LinearLayout
    private lateinit var runtimeOverlaySlot: LinearLayout
    private lateinit var deviceListContainer: LinearLayout
    private lateinit var bottomActionRow: LinearLayout
    private lateinit var manualAddForm: LinearLayout
    private lateinit var manualIpInput: EditText
    private var lastRenderKey: String = ""

    init {
        rootView = buildRoot()
    }

    private fun dp(value: Int): Int = ParentUi.dp(activity, value)

    private fun buildRoot(): View {
        val scroll = ScrollView(activity).apply {
            setBackgroundColor(p.bg)
            isFillViewport = true
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, dp(12), pad, dp(20))
        }
        content.addView(buildHeader())

        updateBannerSlot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(12), 0, 0)
        }
        content.addView(updateBannerSlot)
        runtimeOverlaySlot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(runtimeOverlaySlot)
        content.addView(buildListHeader())

        deviceListContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        content.addView(deviceListContainer)
        scroll.addView(content)

        val outer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        pullRefresh = ParentPullRefreshLayout(activity, p, scroll) {
            callbacks.onPullRefresh()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        outer.addView(pullRefresh)
        outer.addView(ParentUi.hairline(activity, p))
        outer.addView(buildBottomBar())
        return outer
    }

    private fun buildHeader(): LinearLayout {
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(activity).apply {
            text = activity.getString(R.string.brand_short)
            textSize = 22f
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        subtitleView = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(p.textMuted)
            setPadding(0, dp(2), 0, 0)
            visibility = View.GONE
        }
        titleCol.addView(subtitleView)
        header.addView(titleCol)

        val versionBtn = TextView(activity).apply {
            text = "v${BuildConfig.VERSION_NAME}  ···"
            textSize = 12.5f
            isSingleLine = true
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            minHeight = dp(34)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = ParentUi.roundedBg(activity, p.surfaceAlt, radiusDp = 99, strokeColor = p.border, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { callbacks.onOpenMenu() }
        }
        header.addView(versionBtn)
        return header
    }

    private fun buildListHeader(): LinearLayout {
        val listHeader = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(14), 0, dp(8))
        }
        listHeader.addView(TextView(activity).apply {
            text = activity.getString(R.string.home_section_devices)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        scanStatusView = TextView(activity).apply {
            textSize = 12f
            setTextColor(p.textMuted)
        }
        listHeader.addView(scanStatusView)
        return listHeader
    }

    private fun buildBottomBar(): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(16), dp(10), dp(16), dp(14))
        }
        bottomActionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        bottomActionRow.addView(ParentUi.secondaryButton(activity, p, activity.getString(R.string.home_manual_ip_btn)) {
            setManualAddExpanded(true)
        }.apply {
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(46)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        bottomActionRow.addView(ParentUi.spacer(activity, 1, 10))
        bottomActionRow.addView(ParentUi.primaryButton(activity, p, activity.getString(R.string.home_add_device)) {
            callbacks.onAddDevice()
        }.apply {
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(46)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.15f)
        })
        bar.addView(bottomActionRow)

        manualAddForm = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        manualIpInput = EditText(activity).apply {
            hint = activity.getString(if (BuildConfig.LOCAL_ONLY) R.string.home_manual_hint_local else R.string.home_manual_hint_any)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            textSize = 15f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = ParentUi.roundedBg(activity, p.surfaceAlt, radiusDp = 10, strokeColor = p.border)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, actionId, event ->
                val submit = actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                if (submit) callbacks.onSubmitManualHost(text?.toString().orEmpty())
                submit
            }
        }
        manualAddForm.addView(manualIpInput)
        manualAddForm.addView(ParentUi.spacer(activity, 10))
        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(ParentUi.secondaryButton(activity, p, activity.getString(R.string.common_cancel)) {
            setManualAddExpanded(false)
        }.apply {
            isSingleLine = true
            minHeight = dp(44)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        actions.addView(ParentUi.spacer(activity, 1, 8))
        actions.addView(ParentUi.primaryButton(activity, p, activity.getString(R.string.home_manual_connect)) {
            callbacks.onSubmitManualHost(manualIpInput.text?.toString().orEmpty())
        }.apply {
            isSingleLine = true
            minHeight = dp(44)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.4f)
        })
        manualAddForm.addView(actions)
        bar.addView(manualAddForm)
        return bar
    }

    fun setNetworkSubtitle(text: String) {
        subtitleView.text = text
        subtitleView.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    fun setScanStatus(text: String) {
        scanStatusView.text = text
    }

    fun setRefreshing(active: Boolean) {
        pullRefresh.setRefreshing(active)
    }

    fun showUpdateBanner(info: ParentUpdater.UpdateInfo) {
        updateBannerSlot.removeAllViews()
        updateBannerSlot.addView(ParentUpdater.buildUpdateCard(activity, p, info) {
            updateBannerSlot.removeAllViews()
            updateBannerSlot.visibility = View.GONE
        })
        updateBannerSlot.visibility = View.VISIBLE
    }

    fun setRuntimeOverlay(view: View?) {
        runtimeOverlaySlot.removeAllViews()
        if (view != null) {
            runtimeOverlaySlot.addView(view)
            runtimeOverlaySlot.visibility = View.VISIBLE
        } else {
            runtimeOverlaySlot.visibility = View.GONE
        }
    }

    fun setManualAddExpanded(expanded: Boolean) {
        bottomActionRow.visibility = if (expanded) View.GONE else View.VISIBLE
        manualAddForm.visibility = if (expanded) View.VISIBLE else View.GONE
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (expanded) {
            manualIpInput.requestFocus()
            manualIpInput.post { imm?.showSoftInput(manualIpInput, InputMethodManager.SHOW_IMPLICIT) }
        } else {
            manualIpInput.setText("")
            imm?.hideSoftInputFromWindow(manualIpInput.windowToken, 0)
        }
    }

    fun renderDevices(
        devices: List<DeviceStore.SavedDevice>,
        onlineIds: Set<String>,
        isScanning: Boolean,
        latestDeviceVersion: String = "",
        force: Boolean = false
    ) {
        val key = "$isScanning|$latestDeviceVersion|" + devices.joinToString("|") { d ->
            "${d.id}:${d.name}:${d.host}:${d.version}:${d.questions}:${d.pinned}:${d.id in onlineIds}"
        }
        if (!force && key == lastRenderKey && deviceListContainer.childCount > 0) return
        lastRenderKey = key
        deviceListContainer.removeAllViews()
        if (devices.isEmpty()) {
            val emptyCard = ParentUi.card(activity, p, paddingDp = 24).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            emptyCard.addView(TextView(activity).apply {
                text = activity.getString(if (isScanning) R.string.home_scanning else R.string.home_empty_title)
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isScanning) p.textSecondary else p.textPrimary)
            })
            deviceListContainer.addView(emptyCard)
            return
        }

        val groupCard = ParentUi.groupedContainer(activity, p)
        for ((idx, dev) in devices.withIndex()) {
            if (idx > 0) groupCard.addView(ParentUi.hairline(activity, p, insetStartDp = 16))
            groupCard.addView(buildDeviceRow(dev, dev.id in onlineIds, latestDeviceVersion))
        }
        deviceListContainer.addView(groupCard)
    }

    private fun buildDeviceRow(
        dev: DeviceStore.SavedDevice,
        isOnline: Boolean,
        latestDeviceVersion: String
    ): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = ParentUi.roundedBg(activity, Color.TRANSPARENT, radiusDp = 12, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { callbacks.onOpenDevice(dev) }
        }

        val statusDot = View(activity).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (isOnline) p.green else if (p.isDark) Color.parseColor("#525E73") else Color.parseColor("#CBD5E1"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) }
        }
        row.addView(statusDot)

        val titleWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val nameLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        nameLine.addView(TextView(activity).apply {
            text = dev.name
            textSize = 15.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        })
        if (dev.pinned) {
            nameLine.addView(ParentUi.spacer(activity, 1, 8))
            nameLine.addView(ParentUi.badge(activity, activity.getString(R.string.home_badge_pinned), p.amberSoft, p.amber))
        }
        titleWrap.addView(nameLine)

        val metaParts = ArrayList<String>()
        metaParts.add(activity.getString(if (isOnline) R.string.home_badge_online else R.string.home_badge_offline))
        metaParts.add(activity.getString(if (dev.isTv) R.string.home_type_tv else R.string.home_type_mobile))
        if (dev.version.isNotBlank()) metaParts.add("v${dev.version}")
        if (dev.questions > 0) metaParts.add(activity.getString(R.string.home_questions_count, dev.questions))
        titleWrap.addView(TextView(activity).apply {
            text = metaParts.joinToString(" · ")
            textSize = 12.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(if (isOnline) p.textSecondary else p.textMuted)
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(titleWrap)

        val upgradeHint = ParentRuntimeManager.withFallback {
            it.evaluateDeviceUpgrade(dev.version, latestDeviceVersion, isOnline, BuildConfig.LOCAL_ONLY)
        }
        if (upgradeHint.shouldSuggestUpgrade) {
            row.addView(TextView(activity).apply {
                text = activity.getString(R.string.home_upgrade_btn)
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.accentText)
                gravity = Gravity.CENTER
                minHeight = dp(32)
                setPadding(dp(11), dp(4), dp(11), dp(4))
                background = ParentUi.roundedBg(activity, p.accentSoft, radiusDp = 8, clickable = true)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    marginStart = dp(8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { callbacks.onUpgradeDevice(dev) }
            })
        }

        row.addView(TextView(activity).apply {
            text = "›"
            textSize = 20f
            setTextColor(p.textMuted)
            setPadding(dp(8), 0, 0, 0)
        })
        return row
    }
}
