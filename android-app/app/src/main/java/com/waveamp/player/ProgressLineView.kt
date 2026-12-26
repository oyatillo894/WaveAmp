package com.waveamp.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Thin progress line shown at the top edge of the mini player bar. */
class ProgressLineView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var accent: Int = Color.parseColor("#FF4D7D")
    var trackColor: Int = Color.parseColor("#1E2638")

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        paint.color = trackColor
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.color = accent
        canvas.drawRect(0f, 0f, w * fraction, h, paint)
    }
}
