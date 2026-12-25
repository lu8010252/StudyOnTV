package com.studyontv.parent

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 无线 ADB 向导页的纯代码视图构建与局部渲染器，
 * 承载品牌指南卡、局域网扫描卡、模式/安装包选择卡与实时进度卡。
 */
internal class AdbWizardViews(
    private val activity: Activity,
    private val p: ParentUi.Palette,
    prefillIp: String,
    private val callbacks: Callbacks
) {
    enum class ApkSource { AUTO_TV, AUTO_MOBILE, LOCAL_FILE }

    interface Callbacks {
        fun onBack()
        fun onScanAdb()
        fun onSelectCandidate(candidate: LanNet.AdbCandidate) {}
        fun onSelectMode(mode: TvProvisioner.Mode)
        fun onSelectApkSource(source: ApkSource)
        fun onStartProvisioning()
        fun onOpenConsole()
    }

    val rootView: View
    private lateinit var mainScroll: ScrollView
    private var selectedBrandIdx = 0
    private var guideExpanded = false
    private lateinit var guideArrowView: TextView
    private lateinit var guideBody: LinearLayout
    private lateinit var brandTabsRow: LinearLayout
    private lateinit var guideStepsView: TextView
    private lateinit var ipInput: EditText
    private lateinit var scanAdbBtn: TextView
    private lateinit var scanAdbStatus: TextView
    private lateinit var candidatesContainer: LinearLayout
    private lateinit var modeInstallBtn: TextView
    private lateinit var modeFixBtn: TextView
    private lateinit var apkSourceBox: LinearLayout
    private lateinit var srcTvBtn: TextView
    private lateinit var srcMobileBtn: TextView
    private lateinit var srcLocalBtn: TextView
    private lateinit var localApkInfoView: TextView
    private lateinit var startBtn: TextView
    private lateinit var progressCard: LinearLayout
    private lateinit var approvalBanner: TextView
    private lateinit var stepsContainer: LinearLayout
    private lateinit var summaryBox: LinearLayout
    private lateinit var summaryText: TextView
    private lateinit var openConsoleBtn: TextView

    init {
        rootView = buildRoot(prefillIp)
    }

    private fun dp(value: Int): Int = ParentUi.dp(activity, value)

    private fun col(block: LinearLayout.() -> Unit = {}): LinearLayout =
        LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; block() }

    private fun row(center: Boolean = false, block: LinearLayout.() -> Unit = {}): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            if (center) gravity = Gravity.CENTER_VERTICAL
            block()
        }

    private fun label(
        text: String = "",
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        lineMult: Float = 0f
    ): TextView = TextView(activity).apply {
        if (text.isNotEmpty()) this.text = text
        textSize = sizeSp
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setTextColor(color)
        if (lineMult > 0f) setLineSpacing(0f, lineMult)
    }

    private fun buildRoot(prefillIp: String): View {
        val outer = col { setBackgroundColor(p.bg) }
        outer.addView(buildTopBar())

        mainScroll = ScrollView(activity).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val content = col { setPadding(dp(16), dp(8), dp(16), dp(20)) }
        content.addView(buildBrandGuideCard())
        content.addView(ParentUi.sectionTitle(activity, p, activity.getString(R.string.adb_section_target)))
        content.addView(buildTargetCard(prefillIp))
        content.addView(ParentUi.sectionTitle(activity, p, activity.getString(R.string.adb_section_action)))
        content.addView(buildModeCard())
        content.addView(buildProgressCard())
        mainScroll.addView(content)
        outer.addView(mainScroll)
        outer.addView(ParentUi.hairline(activity, p))
        outer.addView(buildBottomBar())
        return outer
    }

    private fun buildBottomBar(): LinearLayout = col {
        setBackgroundColor(p.bg)
        setPadding(dp(16), dp(10), dp(16), dp(14))
        startBtn = ParentUi.primaryButton(activity, p, activity.getString(R.string.adb_btn_start_install)) {
            callbacks.onStartProvisioning()
        }.apply {
            minHeight = dp(48)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        addView(startBtn)
    }

    private fun buildTopBar(): LinearLayout = row(center = true) {
        setBackgroundColor(p.bg)
        setPadding(dp(16), dp(10), dp(16), dp(8))
        addView(ParentUi.circleBackButton(activity, p) { callbacks.onBack() })
        addView(label(activity.getString(R.string.adb_title), 16.5f, p.textPrimary, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        addView(ParentUi.spacer(activity, heightDp = 1, widthDp = 44))
    }

    private fun buildBrandGuideCard(): LinearLayout {
        val guideCard = ParentUi.card(activity, p, paddingDp = 12)
        guideArrowView = label("▸", 14f, p.textMuted)
        val header = row(center = true) {
            isClickable = true
            isFocusable = true
            setPadding(dp(2), dp(4), dp(2), dp(4))
            background = ParentUi.roundedBg(activity, android.graphics.Color.TRANSPARENT, radiusDp = 8, clickable = true)
            addView(label(activity.getString(R.string.adb_guide_title), 13.5f, p.textSecondary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            addView(guideArrowView)
            setOnClickListener {
                guideExpanded = !guideExpanded
                renderBrandGuide()
            }
        }
        guideCard.addView(header)
        guideBody = col {
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        brandTabsRow = row()
        guideBody.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(brandTabsRow)
        })
        guideStepsView = label(sizeSp = 13f, color = p.textPrimary, lineMult = 1.35f).apply {
            setPadding(0, dp(10), 0, dp(4))
        }
        guideBody.addView(guideStepsView)
        guideCard.addView(guideBody)
        return guideCard
    }

    private fun buildTargetCard(prefillIp: String): LinearLayout {
        val targetCard = ParentUi.card(activity, p, paddingDp = 14)
        targetCard.addView(label(activity.getString(R.string.adb_ip_label), 12f, p.textMuted).apply {
            setPadding(0, 0, 0, dp(6))
        })
        ipInput = EditText(activity).apply {
            hint = activity.getString(R.string.adb_ip_hint)
            setText(prefillIp)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_DONE
            textSize = 15f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = ParentUi.roundedBg(activity, p.surfaceAlt, radiusDp = 10, strokeColor = p.border)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        scanAdbBtn = ParentUi.tintedButton(activity, p.accentSoft, p.accentText, activity.getString(R.string.adb_scan_btn)) {
            callbacks.onScanAdb()
        }.apply {
            isSingleLine = true
            minHeight = dp(44)
        }
        targetCard.addView(row(center = true) {
            addView(ipInput)
            addView(ParentUi.spacer(activity, 1, 8))
            addView(scanAdbBtn)
        })
        scanAdbStatus = label(sizeSp = 12f, color = p.textMuted).apply {
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        targetCard.addView(scanAdbStatus)
        candidatesContainer = col { setPadding(0, dp(4), 0, 0) }
        targetCard.addView(candidatesContainer)
        return targetCard
    }

    private fun buildModeCard(): LinearLayout {
        val modeCard = ParentUi.card(activity, p, paddingDp = 14)
        modeInstallBtn = makeModeButton(activity.getString(R.string.adb_mode_install)) {
            callbacks.onSelectMode(TvProvisioner.Mode.INSTALL_AND_CONFIGURE)
        }
        modeFixBtn = makeModeButton(activity.getString(R.string.adb_mode_fix)) {
            callbacks.onSelectMode(TvProvisioner.Mode.FIX_PERMISSIONS_ONLY)
        }
        modeCard.addView(row {
            addView(modeInstallBtn)
            addView(ParentUi.spacer(activity, 1, 10))
            addView(modeFixBtn)
        })

        apkSourceBox = col { setPadding(0, dp(12), 0, 0) }
        apkSourceBox.addView(label(activity.getString(R.string.adb_version_label), 12f, p.textMuted).apply {
            setPadding(0, 0, 0, dp(8))
        })
        srcTvBtn = makeChoiceRow(activity.getString(R.string.adb_src_tv)) { callbacks.onSelectApkSource(ApkSource.AUTO_TV) }
        srcMobileBtn = makeChoiceRow(activity.getString(R.string.adb_src_mobile)) { callbacks.onSelectApkSource(ApkSource.AUTO_MOBILE) }
        srcLocalBtn = makeChoiceRow(activity.getString(R.string.adb_src_local)) { callbacks.onSelectApkSource(ApkSource.LOCAL_FILE) }
        apkSourceBox.addView(srcTvBtn)
        apkSourceBox.addView(ParentUi.spacer(activity, 6))
        apkSourceBox.addView(srcMobileBtn)
        apkSourceBox.addView(ParentUi.spacer(activity, 6))
        apkSourceBox.addView(srcLocalBtn)

        localApkInfoView = label(sizeSp = 12f, color = p.green).apply {
            visibility = View.GONE
            setPadding(dp(6), dp(6), 0, 0)
        }
        apkSourceBox.addView(localApkInfoView)
        modeCard.addView(apkSourceBox)
        return modeCard
    }

    private fun buildProgressCard(): LinearLayout {
        progressCard = ParentUi.card(activity, p, paddingDp = 14).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
        }
        progressCard.addView(label(activity.getString(R.string.adb_progress_title), 15f, p.textPrimary, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        approvalBanner = label(
            activity.getString(R.string.adb_approval_banner),
            13.5f, p.amber, bold = true
        ).apply {
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
            background = ParentUi.roundedBg(activity, p.amberSoft, radiusDp = 12, strokeColor = p.amber)
            visibility = View.GONE
        }
        progressCard.addView(approvalBanner)

        stepsContainer = col { setPadding(0, dp(6), 0, 0) }
        progressCard.addView(stepsContainer)

        summaryBox = col {
            visibility = View.GONE
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        summaryText = label(sizeSp = 13f, color = p.textPrimary, lineMult = 1.3f)
        summaryBox.addView(summaryText)
        summaryBox.addView(ParentUi.spacer(activity, 10))
        openConsoleBtn = ParentUi.primaryButton(activity, p, activity.getString(R.string.adb_open_console)) {
            callbacks.onOpenConsole()
        }.apply { visibility = View.GONE }
        summaryBox.addView(openConsoleBtn)
        progressCard.addView(summaryBox)
        return progressCard
    }

    private fun makeModeButton(text: String, onClick: () -> Unit): TextView =
        label(text, 13f, p.textSecondary, bold = true).apply {
            gravity = Gravity.CENTER
            val pad = dp(10)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun makeChoiceRow(text: String, onClick: () -> Unit): TextView =
        label(text, 13f, p.textPrimary).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun currentIpInput(): String = ipInput.text?.toString().orEmpty()

    fun renderBrandGuide() {
        guideArrowView.text = if (guideExpanded) "▾" else "▸"
        guideBody.visibility = if (guideExpanded) View.VISIBLE else View.GONE
        if (!guideExpanded) return
        brandTabsRow.removeAllViews()
        for ((idx, g) in BrandGuides.ALL.withIndex()) {
            val active = idx == selectedBrandIdx
            brandTabsRow.addView(label(g.brand, 12.5f, if (active) p.accentText else p.textSecondary, bold = active).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = ParentUi.roundedBg(activity, if (active) p.accentSoft else p.surfaceAlt, radiusDp = 99, strokeColor = if (active) p.accent else p.border, clickable = true)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (idx > 0) leftMargin = dp(8) }
                setOnClickListener { selectedBrandIdx = idx; renderBrandGuide() }
            })
        }
        val current = BrandGuides.ALL[selectedBrandIdx]
        guideStepsView.text = current.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
    }

    fun renderModeAndSource(
        mode: TvProvisioner.Mode,
        apkSource: ApkSource,
        localApkLabel: String,
        hasLocalApk: Boolean,
        isRunning: Boolean
    ) {
        val isInstall = mode == TvProvisioner.Mode.INSTALL_AND_CONFIGURE
        applyToggleStyle(modeInstallBtn, isInstall)
        applyToggleStyle(modeFixBtn, !isInstall)
        apkSourceBox.visibility = if (isInstall) View.VISIBLE else View.GONE
        applyChoiceStyle(srcTvBtn, apkSource == ApkSource.AUTO_TV)
        applyChoiceStyle(srcMobileBtn, apkSource == ApkSource.AUTO_MOBILE)
        applyChoiceStyle(srcLocalBtn, apkSource == ApkSource.LOCAL_FILE)
        localApkInfoView.visibility = if (apkSource == ApkSource.LOCAL_FILE && hasLocalApk) {
            localApkInfoView.text = activity.getString(R.string.adb_local_selected, localApkLabel)
            View.VISIBLE
        } else View.GONE
        if (!isRunning) {
            startBtn.isEnabled = true
            startBtn.text = activity.getString(if (isInstall) R.string.adb_btn_start_install else R.string.adb_btn_start_fix)
        }
    }

    private fun applyToggleStyle(view: TextView, selected: Boolean) {
        view.setTextColor(if (selected) p.primaryFg else p.textSecondary)
        view.background = ParentUi.roundedBg(
            activity,
            if (selected) p.accent else p.surfaceAlt,
            radiusDp = 11,
            strokeColor = if (selected) null else p.border,
            clickable = true
        )
    }

    private fun applyChoiceStyle(view: TextView, selected: Boolean) {
        val clean = view.text.toString().removePrefix("✓  ").removePrefix("●  ").removePrefix("○  ")
        view.text = if (selected) "✓  $clean" else clean
        view.setTextColor(if (selected) p.accentText else p.textPrimary)
        view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        view.background = ParentUi.roundedBg(
            activity,
            if (selected) p.accentSoft else p.surfaceAlt,
            radiusDp = 11,
            strokeColor = if (selected) p.accent else p.border,
            clickable = true
        )
    }

    fun setScanningState(scanning: Boolean, statusText: String, clearCandidates: Boolean = false) {
        scanAdbBtn.isEnabled = !scanning
        scanAdbStatus.text = statusText
        scanAdbStatus.visibility = if (statusText.isBlank()) View.GONE else View.VISIBLE
        if (clearCandidates) candidatesContainer.removeAllViews()
    }

    fun renderCandidates(list: List<LanNet.AdbCandidate>) {
        candidatesContainer.removeAllViews()
        for ((idx, item) in list.withIndex()) {
            if (idx > 0) candidatesContainer.addView(ParentUi.spacer(activity, 6))
            val addr = if (item.port == LanNet.DEFAULT_ADB_PORT) item.ip else item.host
            val tag = if (item.studyOnTvName.isNotBlank()) " · ${item.studyOnTvName}" else activity.getString(R.string.adb_candidate_not_installed)
            candidatesContainer.addView(ParentUi.tintedButton(activity, p.greenSoft, p.green, "$addr$tag") {
                ipInput.setText(addr)
                callbacks.onSelectCandidate(item)
                Toast.makeText(activity, activity.getString(R.string.adb_toast_filled, addr), Toast.LENGTH_SHORT).show()
            })
        }
    }

    fun beginProgress() {
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(ipInput.windowToken, 0)
        progressCard.visibility = View.VISIBLE
        approvalBanner.visibility = View.GONE
        summaryBox.visibility = View.GONE
        openConsoleBtn.visibility = View.GONE
        stepsContainer.removeAllViews()
        startBtn.isEnabled = false
        startBtn.text = activity.getString(R.string.adb_btn_running)
        scrollToBottom()
    }

    fun setApprovalBannerVisible(visible: Boolean, scroll: Boolean = false) {
        approvalBanner.visibility = if (visible) View.VISIBLE else View.GONE
        if (scroll) scrollToBottom()
    }

    fun showSummary(success: Boolean, text: String, showOpenConsole: Boolean, scroll: Boolean = false) {
        approvalBanner.visibility = View.GONE
        summaryBox.visibility = View.VISIBLE
        summaryBox.background = ParentUi.roundedBg(activity, if (success) p.greenSoft else p.redSoft, radiusDp = 12, strokeColor = if (success) p.green else p.red)
        summaryText.setTextColor(if (success) p.green else p.red)
        summaryText.text = text
        openConsoleBtn.visibility = if (showOpenConsole) View.VISIBLE else View.GONE
        if (scroll) scrollToBottom()
    }

    fun renderSteps(stepOrder: List<String>, stepMap: Map<String, TvProvisioner.StepUpdate>) {
        stepsContainer.removeAllViews()
        for (id in stepOrder) {
            val s = stepMap[id] ?: continue
            val badgeText: String
            val badgeBg: Int
            val badgeFg: Int
            val titleColor: Int
            when (s.state) {
                TvProvisioner.StepState.RUNNING -> {
                    badgeText = activity.getString(R.string.adb_state_running); badgeBg = p.accentSoft; badgeFg = p.accentText; titleColor = p.accentText
                }
                TvProvisioner.StepState.OK -> {
                    badgeText = activity.getString(R.string.adb_state_ok); badgeBg = p.greenSoft; badgeFg = p.green; titleColor = p.textPrimary
                }
                TvProvisioner.StepState.WARN -> {
                    badgeText = activity.getString(R.string.adb_state_warn); badgeBg = p.amberSoft; badgeFg = p.amber; titleColor = p.amber
                }
                TvProvisioner.StepState.FAIL -> {
                    badgeText = activity.getString(R.string.adb_state_fail); badgeBg = p.redSoft; badgeFg = p.red; titleColor = p.red
                }
            }
            val row = col { setPadding(0, dp(5), 0, dp(5)) }
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            line.addView(ParentUi.badge(activity, badgeText, badgeBg, badgeFg))
            line.addView(ParentUi.spacer(activity, 1, 8))
            line.addView(label(s.title, 13.5f, titleColor, bold = s.state == TvProvisioner.StepState.RUNNING))
            row.addView(line)
            if (s.detail.isNotBlank()) {
                row.addView(label(s.detail, 12f, p.textMuted).apply { setPadding(dp(4), dp(3), 0, 0) })
            }
            stepsContainer.addView(row)
        }
    }

    private fun scrollToBottom() {
        mainScroll.post { mainScroll.fullScroll(View.FOCUS_DOWN) }
    }
}
