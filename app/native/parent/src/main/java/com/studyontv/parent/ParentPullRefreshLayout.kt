package com.studyontv.parent

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 零三方依赖的原生下拉刷新容器：
 * 仅在内部 ScrollView 滚动到顶部（scrollY == 0）时响应向下拖拽，
 * 松手超过阈值触发刷新，结束后平滑收起提示条。
 */
internal class ParentPullRefreshLayout(
    context: Context,
    p: ParentUi.Palette,
    private val scrollView: ScrollView,
    private val onRefresh: () -> Unit
) : LinearLayout(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val maxPullPx = ParentUi.dp(context, 72)
    private val triggerPx = ParentUi.dp(context, 48)
    private val headerView: TextView

    private var downY = 0f
    private var pulling = false
    private var refreshing = false

    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        headerView = TextView(context).apply {
            text = "下拉刷新"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(p.textMuted)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
        }
        addView(headerView)
        addView(
            scrollView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
    }

    fun setRefreshing(active: Boolean) {
        refreshing = active
        if (active) {
            headerView.text = "正在扫描设备…"
            setHeaderHeight(ParentUi.dp(context, 40))
        } else {
            pulling = false
            headerView.text = "下拉刷新"
            setHeaderHeight(0)
        }
    }

    private fun setHeaderHeight(px: Int) {
        val lp = headerView.layoutParams as LayoutParams
        if (lp.height != px) {
            lp.height = px
            headerView.layoutParams = lp
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (refreshing || scrollView.scrollY > 0) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = ev.y
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                if (dy > touchSlop && scrollView.scrollY == 0) {
                    pulling = true
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (refreshing) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = ((ev.y - downY) * 0.5f).toInt().coerceIn(0, maxPullPx)
                setHeaderHeight(dy)
                headerView.text = if (dy >= triggerPx) "松开扫描设备" else "下拉刷新"
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val h = headerView.layoutParams.height
                pulling = false
                if (ev.actionMasked == MotionEvent.ACTION_UP && h >= triggerPx) {
                    setRefreshing(true)
                    onRefresh()
                } else {
                    setHeaderHeight(0)
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }
}
