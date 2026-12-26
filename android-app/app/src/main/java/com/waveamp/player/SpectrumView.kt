package com.waveamp.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class VizMode(val label: String) { BARS("Bars"), WAVE("Wave"), RINGS("Rings"), BLOCKS("Blocks") }

/**
 * Audio visualizer with four display modes, driven by [push] with spectrum values 0..1.
 * Used both as the full-screen visualizer and as the small strip on Now Playing.
 */
class SpectrumView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var mode: VizMode = VizMode.BARS
        set(v) { field = v; invalidate() }

    var accent: Int = Color.parseColor("#FF4D7D")
    var accent2: Int = Color.parseColor("#FFB020")
    var bgColor: Int = Color.parseColor("#0B0E14")
    var transparentBackground: Boolean = true
    var showMirrorBars: Boolean = true

    private var target = FloatArray(0)
    private var shown = FloatArray(0)
    private var pulse = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val path2 = Path()
    private var grad: LinearGradient? = null
    private var gradFor = 0

    /** Push a new spectrum frame (values 0..1). Smoothing happens here so views stay light. */
    fun push(values: FloatArray, beat: Float = 0f) {
        if (values.isEmpty()) return
        if (shown.size != values.size) {
            shown = values.copyOf()
            target = values.copyOf()
        } else {
            target = values
            for (i in shown.indices) shown[i] += (target[i] - shown[i]) * 0.55f
        }
        pulse = maxOf(beat, pulse * 0.86f)
        invalidate()
    }

    private fun ensureGrad(): LinearGradient {
        val w = maxOf(width, 1)
        if (grad == null || gradFor != w) {
            grad = LinearGradient(0f, 0f, w.toFloat(), 0f, accent2, accent, Shader.TileMode.CLAMP)
            gradFor = w
        }
        return grad!!
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * k).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (!transparentBackground) {
            fill.shader = null
            fill.color = bgColor
            fill.alpha = 255
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        if (shown.isEmpty()) return
        when (mode) {
            VizMode.BARS -> drawBars(canvas, w, h)
            VizMode.WAVE -> drawWave(canvas, w, h)
            VizMode.RINGS -> drawRings(canvas, w, h)
            VizMode.BLOCKS -> drawBlocks(canvas, w, h)
        }
    }

    private fun drawBars(canvas: Canvas, w: Float, h: Float) {
        val n = shown.size
        val slot = w / n
        val gap = slot * 0.34f
        val bw = (slot - gap).coerceAtLeast(1f)
        val cy = h / 2f
        val maxHalf = h * 0.46f
        val minHalf = 1.5f * resources.displayMetrics.density
        fill.shader = ensureGrad()
        fill.alpha = 255
        for (i in 0 until n) {
            val v = (shown[i] + pulse * 0.25f).coerceIn(0f, 1f)
            val bh = maxOf(v * maxHalf, minHalf)
            val x = i * slot + gap / 2f
            if (showMirrorBars) {
                canvas.drawRoundRect(x, cy - bh, x + bw, cy + bh, bw / 2f, bw / 2f, fill)
            } else {
                canvas.drawRoundRect(x, h - bh, x + bw, h, bw / 2f, bw / 2f, fill)
            }
        }
        fill.shader = null
    }

    private fun smoothPath(points: FloatArray, closeTo: Float? = null): Path {
        // points: [x0,y0,x1,y1,...]
        val p = Path()
        val n = points.size / 2
        if (n == 0) return p
        p.moveTo(points[0], points[1])
        var i = 1
        while (i < n) {
            val px = points[2 * (i - 1)]; val py = points[2 * (i - 1) + 1]
            val cx = points[2 * i]; val cy = points[2 * i + 1]
            val mx = (px + cx) / 2f; val my = (py + cy) / 2f
            p.quadTo(px, py, mx, my)
            i++
        }
        p.lineTo(points[2 * (n - 1)], points[2 * (n - 1) + 1])
        return p
    }

    private fun drawWave(canvas: Canvas, w: Float, h: Float) {
        val n = shown.size
        val cy = h / 2f
        val amp = h * 0.42f
        val top = FloatArray(n * 2)
        val bottom = FloatArray(n * 2)
        for (i in 0 until n) {
            val x = w * i / (n - 1).coerceAtLeast(1)
            val v = (shown[i] + pulse * 0.12f).coerceIn(0f, 1f)
            top[2 * i] = x; top[2 * i + 1] = cy - v * amp
            bottom[2 * i] = x; bottom[2 * i + 1] = cy + v * amp
        }
        val pTop = smoothPath(top)
        val pBottom = smoothPath(bottom)

        // filled shape between the two curves
        path.reset()
        path.addPath(pTop)
        val last = n - 1
        path.lineTo(bottom[2 * last], bottom[2 * last + 1])
        // walk the bottom curve right-to-left
        var i = last
        while (i > 0) {
            val px = bottom[2 * i]; val py = bottom[2 * i + 1]
            val cx = bottom[2 * (i - 1)]; val cyv = bottom[2 * (i - 1) + 1]
            path.quadTo(px, py, (px + cx) / 2f, (py + cyv) / 2f)
            i--
        }
        path.lineTo(bottom[0], bottom[1])
        path.close()
        fill.shader = LinearGradient(0f, 0f, 0f, h, Color.argb(110, Color.red(accent2), Color.green(accent2), Color.blue(accent2)),
            Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)), Shader.TileMode.CLAMP)
        fill.alpha = 255
        canvas.drawPath(path, fill)
        fill.shader = null

        val density = resources.displayMetrics.density
        line.color = blend(accent, accent2, 0.5f); line.alpha = 255; line.strokeWidth = 2.5f * density
        canvas.drawPath(pTop, line)
        line.color = accent; line.alpha = 170; line.strokeWidth = 1.6f * density
        canvas.drawPath(pBottom, line)
    }

    private fun drawRings(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f; val cy = h / 2f
        val n = shown.size
        val base = min(w, h) * 0.17f + pulse * min(w, h) * 0.05f
        val maxLen = min(w, h) * 0.30f
        val density = resources.displayMetrics.density
        val stroke = (2 * PI * base / n * 0.42f).toFloat().coerceIn(1.5f * density, 12f * density)

        // glow center
        fill.shader = RadialGradient(cx, cy, base * 1.25f, intArrayOf(blend(accent, Color.WHITE, 0.15f), accent, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        fill.alpha = (70 + pulse * 120).toInt().coerceIn(0, 230)
        canvas.drawCircle(cx, cy, base * 1.25f, fill)
        fill.shader = null; fill.alpha = 255

        line.strokeCap = Paint.Cap.ROUND
        line.strokeWidth = stroke
        for (i in 0 until n) {
            val angle = (i.toFloat() / n) * 2f * PI.toFloat() - PI.toFloat() / 2f
            val v = (shown[i] + pulse * 0.12f).coerceIn(0f, 1f)
            val r0 = base * 1.12f
            val r1 = r0 + maxLen * v
            line.color = blend(accent, accent2, i.toFloat() / n)
            canvas.drawLine(cx + cos(angle) * r0, cy + sin(angle) * r0, cx + cos(angle) * r1, cy + sin(angle) * r1, line)
        }
        line.strokeWidth = 1.2f * density
        line.color = blend(accent, accent2, 0.5f)
        line.alpha = 90
        canvas.drawCircle(cx, cy, base * 0.62f, line)
        line.alpha = 255
    }

    private fun drawBlocks(canvas: Canvas, w: Float, h: Float) {
        val n = shown.size
        val cols = min(n, 18)
        val rows = 9
        val cellW = w / cols
        val cellH = h / rows
        val gapX = cellW * 0.18f
        val gapY = cellH * 0.18f
        for (c in 0 until cols) {
            val v = (shown[(c * n) / cols] + pulse * 0.15f).coerceIn(0f, 1f)
            val lit = v * rows
            for (r in 0 until rows) {
                val x = c * cellW + gapX / 2f
                val y = h - (r + 1) * cellH + gapY / 2f
                val on = (lit - r).coerceIn(0f, 1f)
                fill.color = blend(accent, accent2, r.toFloat() / (rows - 1))
                fill.alpha = (26 + on * 229).toInt()
                canvas.drawRoundRect(x, y, x + cellW - gapX, y + cellH - gapY, gapX, gapX, fill)
            }
        }
        fill.alpha = 255
    }
}
