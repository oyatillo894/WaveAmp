package com.waveamp.player

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Full-screen music visualizer driven by the live audio spectrum.
 * Four display modes (Bars, Wave, Rings, Blocks) — device files use the real
 * audio session; built-in demo tracks feed a labeled synthesized spectrum.
 */
class VisualizerActivity : AppCompatActivity(), PlayerEngine.Listener {

    private lateinit var store: Store
    private lateinit var engine: PlayerEngine
    private lateinit var palette: Palette

    private lateinit var viz: SpectrumView
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var playBtn: ImageButton
    private lateinit var sourceChip: TextView
    private val modeChips = mutableMapOf<VizMode, TextView>()

    private var mode = VizMode.BARS
    private var ticker: Runnable? = null
    private var lowSmooth = 0f
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        palette = Skins.byName(store.skin)
        engine = Player.get(this)
        mode = VizMode.values()[store.vizMode.coerceIn(0, VizMode.values().size - 1)]

        // Immersive: draw edge-to-edge and hide the system bars until swiped in.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        buildUi()
        engine.addListener(this)
        bindTrack()
        refreshModeChips()
    }

    override fun onResume() {
        super.onResume()
        if (::viz.isInitialized) startLoop()
    }

    override fun onPause() {
        super.onPause()
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
    }

    override fun onDestroy() {
        engine.removeListener(this)
        super.onDestroy()
    }

    override fun onBackPressed() {
        super.onBackPressed()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    // ---------- UI ----------

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16f), dp(40f), dp(16f), dp(28f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(blendColors(palette.bg, palette.accent, 0.22f), palette.bg)
                gradientRadius = 1100f
            }
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        val close = ImageButton(this).apply {
            tintIcon(R.drawable.ic_down, palette.text); applyRipple(true); contentDescription = "Close visualizer"
            setOnClickListener { finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        header.addView(TextView(this).apply {
            text = "VISUALIZER"; style(11.5f, palette.subtext, medium = true)
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.CENTER })
        sourceChip = TextView(this).apply {
            text = "LIVE"
            style(10.5f, palette.accent, medium = true)
            letterSpacing = 0.08f
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            background = rounded(Color.TRANSPARENT, dp(14f).toFloat(), palette.accent, dp(1f))
        }
        header.addView(sourceChip)
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Canvas
        viz = SpectrumView(this).apply {
            accent = palette.accent
            accent2 = palette.accent2
            bgColor = palette.bg
            transparentBackground = true
            mode = this@VisualizerActivity.mode
            isClickable = true
            contentDescription = "Visualization canvas — tap to play or pause"
            setOnClickListener { engine.togglePlayPause() }
        }
        root.addView(viz, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(8f); bottomMargin = dp(4f)
        })

        // Track info
        title = TextView(this).apply {
            style(19f, palette.text, bold = true)
            gravity = Gravity.CENTER
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
        sub = TextView(this).apply {
            style(13f, palette.subtext)
            gravity = Gravity.CENTER
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, 0)
        }
        root.addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Transport
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, dp(4f))
        }
        val prev = ImageButton(this).apply {
            tintIcon(R.drawable.ic_prev, palette.text); applyRipple(true); contentDescription = "Previous"
            setOnClickListener { engine.previous() }
        }
        playBtn = ImageButton(this).apply {
            background = rounded(palette.accent, dp(32f).toFloat())
            tintIcon(if (engine.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, palette.bg)
            contentDescription = "Play or pause"
            setOnClickListener { engine.togglePlayPause() }
        }
        val next = ImageButton(this).apply {
            tintIcon(R.drawable.ic_next, palette.text); applyRipple(true); contentDescription = "Next"
            setOnClickListener { engine.next() }
        }
        controls.addView(prev, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply { marginEnd = dp(20f) })
        controls.addView(playBtn, LinearLayout.LayoutParams(dp(64f), dp(64f)))
        controls.addView(next, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply { marginStart = dp(20f) })
        root.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Mode chips
        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
        }
        VizMode.values().forEach { m ->
            val chip = TextView(this).apply {
                text = m.label
                style(12.5f, palette.text, medium = true)
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setOnClickListener { setMode(m) }
            }
            modes.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4f); marginEnd = dp(4f) })
            modeChips[m] = chip
        }
        root.addView(modes, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        root.addView(TextView(this).apply {
            text = "Tap the canvas to play or pause"
            style(11.5f, palette.subtext)
            gravity = Gravity.CENTER
            setPadding(0, dp(10f), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        setContentView(root)
    }

    private fun refreshModeChips() {
        val ripple = Color.argb(48, Color.red(palette.text), Color.green(palette.text), Color.blue(palette.text))
        modeChips.forEach { (m, chip) ->
            val selected = m == mode
            chip.setTextColor(if (selected) palette.bg else palette.text)
            val pill = if (selected) rounded(palette.accent, dp(20f).toFloat())
            else rounded(palette.surface, dp(20f).toFloat(), palette.surfaceHigh, dp(1f))
            chip.background = RippleDrawable(ColorStateList.valueOf(ripple), pill, null)
        }
    }

    private fun setMode(m: VizMode) {
        mode = m
        viz.mode = m
        store.vizMode = m.ordinal
        refreshModeChips()
    }

    private fun bindTrack() {
        val t = engine.current
        if (t == null) {
            title.text = "Nothing playing"
            sub.text = "Play a song from your library to start the visualizer"
            sourceChip.text = "PAUSED"
            return
        }
        title.text = t.title
        sub.text = "${t.artist} • ${t.album}"
        playBtn.tintIcon(if (engine.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, palette.bg)
        sourceChip.text = if (t.isDemo) "DEMO SYNTH" else "LIVE SPECTRUM"
        sourceChip.setTextColor(if (t.isDemo) palette.subtext else palette.accent)
        sourceChip.background = rounded(Color.TRANSPARENT, dp(14f).toFloat(),
            if (t.isDemo) palette.subtext else palette.accent, dp(1f))
    }

    // ---------- Animation loop ----------

    private fun startLoop() {
        ticker?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                val bars = engine.spectrum(32)
                val low = ((bars.getOrNull(0) ?: 0f) + (bars.getOrNull(1) ?: 0f) +
                    (bars.getOrNull(2) ?: 0f) + (bars.getOrNull(3) ?: 0f)) / 4f
                val beat = ((low - lowSmooth) * 4.5f).coerceIn(0f, 1f)
                lowSmooth += (low - lowSmooth) * 0.12f
                viz.push(if (engine.isPlaying) bars else FloatArray(32), beat)
                handler.postDelayed(this, 40)
            }
        }
        ticker = r
        handler.post(r)
    }

    // ---------- Engine callbacks ----------

    override fun onTrackChanged(track: Track) {
        bindTrack()
    }

    override fun onPlayingChanged(playing: Boolean) {
        playBtn.tintIcon(if (playing) R.drawable.ic_pause else R.drawable.ic_play, palette.bg)
    }

    override fun onProgress(positionMs: Long, durationMs: Long) {}
}
