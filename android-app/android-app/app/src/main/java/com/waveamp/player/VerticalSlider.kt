package com.waveamp.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** Vertical slider used by the equalizer bands. Value range is configurable. */
class VerticalSlider @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var min = -12f
    var max = 12f
    var value = 0f
        set(v) { field = v.coerceIn(min, max); invalidate() }

    var accent: Int = Color.parseColor("#FF4D7D")
    var trackColor: Int = Color.parseColor("#1E2638")
    var textColor: Int = Color.parseColor("#F2F4F8")
    var step = 1f

    var onChange: ((Float) -> Unit)? = null
    var onCommit: ((Float) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun topY() = dp(26f)
    private fun bottomY() = height - dp(10f)

    private fun yFor(v: Float): Float {
        val f = ((v - min) / (max - min)).coerceIn(0f, 1f)
        return bottomY() - f * (bottomY() - topY())
    }

    private fun valueFor(y: Float): Float {
        val f = ((bottomY() - y) / (bottomY() - topY())).coerceIn(0f, 1f)
        return min + f * (max - min)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(dp(56f).toInt() + paddingLeft + paddingRight, widthMeasureSpec)
        val h = resolveSize(dp(190f).toInt() + paddingTop + paddingBottom, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val top = topY()
        val bottom = bottomY()
        if (bottom <= top) return

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = dp(4f)
        paint.color = trackColor
        canvas.drawLine(cx, top, cx, bottom, paint)

        val y = yFor(value)
        paint.color = accent
        canvas.drawLine(cx, bottom, cx, y, paint)

        paint.style = Paint.Style.FILL
        paint.color = accent
        canvas.drawCircle(cx, y, dp(9f), paint)
        paint.color = Color.WHITE
        canvas.drawCircle(cx, y, dp(3.4f), paint)

        label.textSize = dp(11.5f).toFloat()
        label.color = textColor
        val text = formatValue(value)
        val fm = label.fontMetrics
        canvas.drawText(text, cx, dp(15f) - (fm.ascent + fm.descent) / 2f, label)
    }

    private fun formatValue(v: Float): String {
        val r = Math.round(v)
        return when {
            r > 0 -> "+$r"
            r < 0 -> "$r"
            else -> "0"
        }
    }

    private fun updateFromTouch(y: Float) {
        var v = valueFor(y)
        if (step > 0f) v = Math.round(v / step) * step
        v = v.coerceIn(min, max)
        if (v != value) {
            value = v
            onChange?.invoke(v)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateFromTouch(event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                updateFromTouch(event.y)
                onCommit?.invoke(value)
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }
}
