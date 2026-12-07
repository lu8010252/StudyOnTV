package com.studyontv.parent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * 截图标注画布：按比例铺排截图，支持自由画笔圈画与矩形框选标注，并可无损合成导出位图。
 */
internal class ParentDebugAnnotateView(
    context: Context,
    private val source: Bitmap
) : View(context) {
    enum class Tool { PEN, BOX }

    private sealed class Mark(val color: Int) {
        class Stroke(color: Int, val points: MutableList<Pair<Float, Float>>) : Mark(color)
        class Box(color: Int, val rect: RectF) : Mark(color)
    }

    var tool: Tool = Tool.PEN
    var strokeColor: Int = Color.parseColor("#EF4444")

    private val marks = ArrayList<Mark>()
    private var activeStroke: Mark.Stroke? = null
    private var activeBoxStart: Pair<Float, Float>? = null
    private var activeBox: Mark.Box? = null

    private val imageRect = RectF()
    private val drawMatrix = Matrix()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun annotationCount(): Int = marks.size

    fun undo() {
        if (marks.isNotEmpty()) {
            marks.removeAt(marks.lastIndex)
            invalidate()
        }
    }

    fun clear() {
        marks.clear()
        activeStroke = null
        activeBox = null
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0 || source.width <= 0 || source.height <= 0) return
        val scale = min(w.toFloat() / source.width, h.toFloat() / source.height)
        val dw = source.width * scale
        val dh = source.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        imageRect.set(left, top, left + dw, top + dh)
        drawMatrix.reset()
        drawMatrix.setScale(scale, scale)
        drawMatrix.postTranslate(left, top)
    }

    private fun toNormalized(x: Float, y: Float): Pair<Float, Float>? {
        if (imageRect.width() <= 0f || imageRect.height() <= 0f) return null
        val nx = ((x - imageRect.left) / imageRect.width()).coerceIn(0f, 1f)
        val ny = ((y - imageRect.top) / imageRect.height()).coerceIn(0f, 1f)
        return nx to ny
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pt = toNormalized(event.x, event.y) ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (tool == Tool.PEN) {
                    activeStroke = Mark.Stroke(strokeColor, mutableListOf(pt))
                } else {
                    activeBoxStart = pt
                    activeBox = Mark.Box(strokeColor, RectF(pt.first, pt.second, pt.first, pt.second))
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tool == Tool.PEN) {
                    activeStroke?.points?.add(pt)
                } else {
                    val s = activeBoxStart
                    if (s != null) {
                        activeBox = Mark.Box(
                            strokeColor,
                            RectF(
                                min(s.first, pt.first),
                                min(s.second, pt.second),
                                max(s.first, pt.first),
                                max(s.second, pt.second)
                            )
                        )
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (tool == Tool.PEN) {
                    activeStroke?.let { if (it.points.size >= 2) marks.add(it) }
                    activeStroke = null
                } else {
                    activeBox?.let {
                        if (it.rect.width() > 0.01f || it.rect.height() > 0.01f) marks.add(it)
                    }
                    activeBox = null
                    activeBoxStart = null
                }
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#0B0E14"))
        if (imageRect.width() <= 0f) return
        canvas.drawBitmap(source, drawMatrix, bmpPaint)
        val strokePx = max(4f, imageRect.width() * 0.0075f)
        for (m in marks) drawMark(canvas, m, imageRect, strokePx)
        activeStroke?.let { drawMark(canvas, it, imageRect, strokePx) }
        activeBox?.let { drawMark(canvas, it, imageRect, strokePx) }
    }

    private fun drawMark(canvas: Canvas, mark: Mark, bounds: RectF, strokeWidthPx: Float) {
        markPaint.color = mark.color
        markPaint.strokeWidth = strokeWidthPx
        when (mark) {
            is Mark.Stroke -> {
                if (mark.points.size < 2) return
                val path = Path()
                val first = mark.points.first()
                path.moveTo(bounds.left + first.first * bounds.width(), bounds.top + first.second * bounds.height())
                for (i in 1 until mark.points.size) {
                    val p = mark.points[i]
                    path.lineTo(bounds.left + p.first * bounds.width(), bounds.top + p.second * bounds.height())
                }
                canvas.drawPath(path, markPaint)
            }
            is Mark.Box -> {
                val r = RectF(
                    bounds.left + mark.rect.left * bounds.width(),
                    bounds.top + mark.rect.top * bounds.height(),
                    bounds.left + mark.rect.right * bounds.width(),
                    bounds.top + mark.rect.bottom * bounds.height()
                )
                val radius = max(6f, strokeWidthPx * 1.4f)
                boxFillPaint.color = Color.argb(36, Color.red(mark.color), Color.green(mark.color), Color.blue(mark.color))
                canvas.drawRoundRect(r, radius, radius, boxFillPaint)
                canvas.drawRoundRect(r, radius, radius, markPaint)
            }
        }
    }

    fun exportAnnotatedBitmap(): Bitmap {
        val maxW = 1440
        val scale = if (source.width > maxW) maxW.toFloat() / source.width else 1f
        val outW = max(1, (source.width * scale).toInt())
        val outH = max(1, (source.height * scale).toInt())
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        canvas.drawBitmap(source, null, rect, bmpPaint)
        val strokePx = max(5f, outW * 0.007f)
        for (m in marks) drawMark(canvas, m, rect, strokePx)
        return out
    }
}
