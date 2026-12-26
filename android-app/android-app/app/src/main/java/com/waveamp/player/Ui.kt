package com.waveamp.player

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat

/** Small programmatic UI helpers shared by all screens. */

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun TextView.style(sizeSp: Float, color: Int, bold: Boolean = false, medium: Boolean = false) {
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    if (bold) setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
    else if (medium) setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
    else setTypeface(Typeface.create("sans-serif", Typeface.NORMAL))
}

fun ImageButton.tintIcon(res: Int, tint: Int) {
    setImageResource(res)
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    setColorFilter(tint, PorterDuff.Mode.SRC_IN)
}

fun View.applyRipple(borderless: Boolean = false) {
    val out = TypedValue()
    val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground
    if (context.theme.resolveAttribute(attr, out, true)) {
        background = ContextCompat.getDrawable(context, out.resourceId)
    }
}

fun rounded(color: Int, radiusPx: Float, strokeColor: Int = 0, strokeWidthPx: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(color)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

fun blendColors(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    return Color.argb(
        (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * k).toInt(),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
    )
}

/** EQ presets, in dB for a 5-band equalizer. */
object EqPresets {
    val names = listOf("Flat", "Rock", "Pop", "Bass", "Treble", "Vocal", "Dance", "Acoustic", "Custom")
    private val map = mapOf(
        "Flat" to intArrayOf(0, 0, 0, 0, 0),
        "Rock" to intArrayOf(5, 3, -1, 3, 5),
        "Pop" to intArrayOf(-1, 3, 5, 3, -1),
        "Bass" to intArrayOf(8, 5, 1, 0, 0),
        "Treble" to intArrayOf(0, 0, 0, 5, 8),
        "Vocal" to intArrayOf(-3, 4, 6, 4, -2),
        "Dance" to intArrayOf(6, 4, -1, 3, 6),
        "Acoustic" to intArrayOf(4, 2, 1, 3, 4)
    )
    fun gains(name: String): IntArray = map[name] ?: intArrayOf(0, 0, 0, 0, 0)

    /** Preset gains adapted to the device's band count (5-band curves stretched/sampled). */
    fun gainsFor(name: String, bands: Int): IntArray {
        val base = gains(name)
        if (bands <= 0) return IntArray(0)
        return IntArray(bands) { i ->
            val src = ((i * base.size) / bands).coerceIn(0, base.size - 1)
            base[src]
        }
    }
}
