package com.waveamp.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** A–Z scrub rail along the right edge of the track list (fast scroll). */
class AlphabetRail @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#".toCharArray()
    var onLetter: ((Char) -> Unit)? = null
    var onRelease: (() -> Unit)? = null
    var accent: Int = Color.parseColor("#FF4D7D")
    var letterColor: Int = Color.parseColor("#8E98A8")

    private var active = -1
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun indexAt(y: Float): Int {
        val slot = height.toFloat() / letters.size
        return (y / slot).toInt().coerceIn(0, letters.size - 1)
    }

    override fun onDraw(canvas: Canvas) {
        if (height == 0) return
        val slot = height.toFloat() / letters.size
        textPaint.textSize = minOf(width * 0.58f, slot * 0.80f)
        val fm = textPaint.fontMetrics
        for (i in letters.indices) {
            val cy = slot * i + slot / 2f
            if (i == active) {
                bubble.color = accent
                canvas.drawCircle(width / 2f, cy, minOf(width.toFloat(), slot) * 0.54f, bubble)
                textPaint.color = Color.WHITE
            } else {
                textPaint.color = letterColor
            }
            canvas.drawText(letters[i].toString(), width / 2f, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }
        // large preview bubble while dragging
        if (active >= 0) {
            val cx = -width * 0.9f
            val cy = slot * active + slot / 2f
            bubble.color = accent
            canvas.drawCircle(cx, cy, width * 1.25f, bubble)
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = width * 1.3f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            }
            val bfm = big.fontMetrics
            canvas.drawText(letters[active].toString(), cx, cy - (bfm.ascent + bfm.descent) / 2f, big)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = indexAt(event.y)
                if (i != active) {
                    active = i
                    invalidate()
                    onLetter?.invoke(letters[i])
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = -1
                invalidate()
                onRelease?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
