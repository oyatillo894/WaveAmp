package com.waveamp.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Cover tile: shows embedded album art when available, otherwise an original
 * gradient tile built from the track's hue with the title's initial.
 */
class ArtworkView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private var bitmap: Bitmap? = null
    private var hue = 330
    private var initial = "♪"
    private var radiusFraction = 0.14f
    private var glyphScale = 0.42f
    private var glyphAlpha = 215

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val rect = RectF()
    private val dst = RectF()
    private val clip = Path()

    fun setCornerRadiusFraction(f: Float) { radiusFraction = f; invalidate() }
    fun setGlyphScale(s: Float) { glyphScale = s; invalidate() }

    /** Bind a track (loads real art asynchronously when it's a device file). */
    fun setTrack(track: Track?) {
        bitmap = null
        if (track == null) {
            tag = null; hue = 330; initial = "♪"; invalidate(); return
        }
        hue = track.hue
        initial = track.initial
        tag = track.id
        invalidate()
        if (!track.isDemo) {
            val id = track.id
            CoverLoader.load(context, track.coverKey, track.uri) { bmp ->
                if (tag == id) { bitmap = bmp; invalidate() }
            }
        }
    }

    /** Bind by text (folders, artists) using a stable hue. */
    fun setCoverText(text: String, hueValue: Int) {
        bitmap = null; tag = null
        initial = text.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        hue = hueValue
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        val r = minOf(w, h) * radiusFraction
        clip.reset()
        clip.addRoundRect(rect, r, r, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)

        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            val scale = maxOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val left = (w - dw) / 2f
            val top = (h - dh) / 2f
            dst.set(left, top, left + dw, top + dh)
            canvas.drawBitmap(bmp, null, dst, paint)
        } else {
            val c1 = Color.HSVToColor(floatArrayOf((hue % 360).toFloat(), 0.60f, 0.94f))
            val c2 = Color.HSVToColor(floatArrayOf(((hue + 48) % 360).toFloat(), 0.78f, 0.64f))
            paint.shader = LinearGradient(0f, 0f, w, h, c1, c2, Shader.TileMode.CLAMP)
            paint.alpha = 255
            canvas.drawRect(rect, paint)
            paint.shader = null

            // soft diagonal highlight
            paint.color = Color.argb(26, 255, 255, 255)
            val hi = Path()
            hi.moveTo(0f, h)
            hi.lineTo(w, 0f)
            hi.lineTo(w, h * 0.30f)
            hi.lineTo(w * 0.35f, h)
            hi.close()
            canvas.drawPath(hi, paint)

            val size = minOf(w, h)
            textPaint.textSize = size * glyphScale
            textPaint.color = Color.argb(glyphAlpha, 255, 255, 255)
            val fm = textPaint.fontMetrics
            val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(initial, w / 2f, baseline, textPaint)
        }
        canvas.restoreToCount(save)
    }
}
