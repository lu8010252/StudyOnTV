package com.studyontv.parent

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 轻量级纯代码 UI 主题与组件工厂（零第三方 UI 库依赖，完整适配浅色/深色系统主题）。
 */
object ParentUi {
    data class Palette(
        val isDark: Boolean,
        val bg: Int,
        val surface: Int,
        val surfaceAlt: Int,
        val border: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textMuted: Int,
        val accent: Int,
        val primaryFg: Int,
        val accentSoft: Int,
        val accentText: Int,
        val green: Int,
        val greenSoft: Int,
        val amber: Int,
        val amberSoft: Int,
        val red: Int,
        val redSoft: Int
    )

    /** 配色与 parent-ui/src/theme.css 保持一致：清爽微冷白底 + 现代主蓝强调，深色采用深邃冷灰底。 */
    fun palette(context: Context): Palette {
        val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val dark = nightMode == Configuration.UI_MODE_NIGHT_YES
        return if (dark) {
            Palette(
                isDark = true,
                bg = Color.parseColor("#0D1017"),
                surface = Color.parseColor("#161B26"),
                surfaceAlt = Color.parseColor("#212838"),
                border = Color.argb(28, 255, 255, 255),
                textPrimary = Color.parseColor("#F5F7FA"),
                textSecondary = Color.parseColor("#CBD5E1"),
                textMuted = Color.parseColor("#8B96A9"),
                accent = Color.parseColor("#2563EB"),
                primaryFg = Color.WHITE,
                accentSoft = Color.parseColor("#1B2D52"),
                accentText = Color.parseColor("#93C5FD"),
                green = Color.parseColor("#34D399"),
                greenSoft = Color.parseColor("#0D3329"),
                amber = Color.parseColor("#FBBF24"),
                amberSoft = Color.parseColor("#36260A"),
                red = Color.parseColor("#F87171"),
                redSoft = Color.parseColor("#450A0A")
            )
        } else {
            Palette(
                isDark = false,
                bg = Color.parseColor("#F7F8FA"),
                surface = Color.parseColor("#FFFFFF"),
                surfaceAlt = Color.parseColor("#EEF1F6"),
                border = Color.parseColor("#E5E7EB"),
                textPrimary = Color.parseColor("#161922"),
                textSecondary = Color.parseColor("#475467"),
                textMuted = Color.parseColor("#667085"),
                accent = Color.parseColor("#2563EB"),
                primaryFg = Color.WHITE,
                accentSoft = Color.parseColor("#EFF6FF"),
                accentText = Color.parseColor("#1D4ED8"),
                green = Color.parseColor("#10B981"),
                greenSoft = Color.parseColor("#ECFDF5"),
                amber = Color.parseColor("#D97706"),
                amberSoft = Color.parseColor("#FFFBEB"),
                red = Color.parseColor("#DC2626"),
                redSoft = Color.parseColor("#FEF2F2")
            )
        }
    }

    @Suppress("DEPRECATION")
    fun applySystemBars(activity: Activity, p: Palette) {
        activity.window.statusBarColor = p.bg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.window.navigationBarColor = p.bg
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val decor = activity.window.decorView
            var flags = decor.systemUiVisibility
            flags = if (p.isDark) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags = if (p.isDark) {
                    flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                } else {
                    flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                }
            }
            decor.systemUiVisibility = flags
        }
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 14,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1,
        clickable: Boolean = false
    ): Drawable {
        val shape = GradientDrawable().apply {
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fillColor)
            if (strokeColor != null) {
                setStroke(dp(context, strokeWidthDp).coerceAtLeast(1), strokeColor)
            }
        }
        return if (clickable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val rippleColor = Color.argb(30, 128, 138, 156)
            RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null)
        } else {
            shape
        }
    }

    fun card(context: Context, p: Palette, paddingDp: Int = 16): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(context, paddingDp)
            setPadding(pad, pad, pad, pad)
            background = roundedBg(context, p.surface, radiusDp = 16, strokeColor = if (p.isDark) p.border else null)
        }

    fun groupedContainer(context: Context, p: Palette): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context, p.surface, radiusDp = 16, strokeColor = if (p.isDark) p.border else null)
        }

    fun hairline(context: Context, p: Palette, insetStartDp: Int = 0): View =
        View(context).apply {
            setBackgroundColor(p.border)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                if (insetStartDp > 0) marginStart = dp(context, insetStartDp)
            }
        }

    fun circleBackButton(context: Context, p: Palette, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = "‹"
            textSize = 22f
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            includeFontPadding = false
            val sz = dp(context, 44)
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            background = roundedBg(context, p.surfaceAlt, radiusDp = 99, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun primaryButton(context: Context, p: Palette, text: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.primaryFg)
            gravity = Gravity.CENTER
            minHeight = dp(context, 44)
            val ph = dp(context, 16)
            val pv = dp(context, 10)
            setPadding(ph, pv, ph, pv)
            background = roundedBg(context, p.accent, radiusDp = 10, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun secondaryButton(context: Context, p: Palette, text: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            val ph = dp(context, 12)
            val pv = dp(context, 10)
            setPadding(ph, pv, ph, pv)
            background = roundedBg(
                context,
                if (p.isDark) p.surfaceAlt else p.surface,
                radiusDp = 12,
                strokeColor = p.border,
                clickable = true
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun tintedButton(
        context: Context,
        fillColor: Int,
        textColor: Int,
        text: String,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textColor)
        gravity = Gravity.CENTER
        val ph = dp(context, 12)
        val pv = dp(context, 10)
        setPadding(ph, pv, ph, pv)
        background = roundedBg(context, fillColor, radiusDp = 10, clickable = true)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun badge(context: Context, text: String, bgColor: Int, textColor: Int): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 11f
            maxLines = 1
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
            val ph = dp(context, 8)
            val pv = dp(context, 3)
            setPadding(ph, pv, ph, pv)
            background = roundedBg(context, bgColor, radiusDp = 99)
        }

    fun sectionTitle(context: Context, p: Palette, text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textMuted)
            val top = dp(context, 14)
            val bottom = dp(context, 8)
            setPadding(dp(context, 2), top, dp(context, 2), bottom)
        }

    fun spacer(context: Context, heightDp: Int = 10, widthDp: Int = 0): View =
        View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                if (widthDp > 0) dp(context, widthDp) else ViewGroup.LayoutParams.MATCH_PARENT,
                if (heightDp > 0) dp(context, heightDp) else 1
            )
        }

    fun showBottomSheet(
        activity: Activity,
        p: Palette,
        title: String,
        subtitle: String = "",
        items: List<Triple<String, String, () -> Unit>>,
        selectedIndex: Int = -1
    ) {
        val sheet = android.app.Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(true)
            window?.let { w ->
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                w.setGravity(Gravity.BOTTOM)
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.setDimAmount(0.55f)
            }
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(if (p.isDark) Color.parseColor("#1A202E") else p.surface)
                val r = dp(activity, 20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                if (p.isDark) setStroke(1, p.border)
            }
            background = bg
            setPadding(0, dp(activity, 10), 0, dp(activity, 6))
            addView(View(activity).apply {
                background = roundedBg(activity, p.border, radiusDp = 99)
                layoutParams = LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(activity, 10)
                }
            })
        }
        card.addView(TextView(activity).apply {
            text = title
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), if (subtitle.isBlank()) dp(activity, 12) else dp(activity, 2))
        })
        if (subtitle.isNotBlank()) {
            card.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(p.textMuted)
                setPadding(dp(activity, 20), 0, dp(activity, 20), dp(activity, 14))
            })
        }
        card.addView(hairline(activity, p))

        val listBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for ((idx, item) in items.withIndex()) {
            if (idx > 0) listBox.addView(hairline(activity, p, insetStartDp = 20))
            val isSelected = idx == selectedIndex
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(activity, 52)
                setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 12))
                background = roundedBg(activity, Color.TRANSPARENT, radiusDp = 0, clickable = true)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    sheet.dismiss()
                    item.third()
                }
            }
            row.addView(TextView(activity).apply {
                text = item.first
                textSize = 15f
                setTextColor(if (isSelected) p.accentText else p.textPrimary)
                if (isSelected) setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val rightLabel = if (isSelected && item.second.isEmpty()) "✓" else item.second
            if (rightLabel.isNotEmpty()) {
                row.addView(TextView(activity).apply {
                    text = rightLabel
                    textSize = if (isSelected) 16f else 13f
                    if (isSelected) setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (isSelected) p.accentText else p.textMuted)
                })
            }
            listBox.addView(row)
        }
        if (items.size > 6) {
            card.addView(android.widget.ScrollView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 360))
                addView(listBox)
            })
        } else {
            card.addView(listBox)
        }
        card.addView(hairline(activity, p))
        card.addView(TextView(activity).apply {
            text = activity.getString(R.string.common_cancel)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            minHeight = dp(activity, 50)
            setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 16))
            background = roundedBg(activity, Color.TRANSPARENT, radiusDp = 0, clickable = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { sheet.dismiss() }
        })
        sheet.setContentView(card)
        sheet.show()
    }

    fun copyToClipboard(context: Context, label: String, text: String, toastMsg: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
    }
}
