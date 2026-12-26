package com.waveamp.player

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat

/** Full-screen Now Playing page: large cover, visualizer strip, seek, transport, chips, volume, up next. */
class NowPlayingActivity : AppCompatActivity(), PlayerEngine.Listener {

    private lateinit var store: Store
    private lateinit var engine: PlayerEngine
    private lateinit var palette: Palette

    private lateinit var art: ArtworkView
    private lateinit var viz: SpectrumView
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var seek: SeekBar
    private lateinit var cur: TextView
    private lateinit var dur: TextView
    private lateinit var playBtn: ImageButton
    private lateinit var shuffleBtn: ImageButton
    private lateinit var repeatBtn: ImageButton
    private lateinit var heartBtn: ImageButton
    private lateinit var speedChip: TextView
    private lateinit var timerChip: TextView
    private lateinit var volSeek: SeekBar
    private lateinit var upNextBox: LinearLayout

    private var seeking = false
    private var vizTicker: Runnable? = null
    private var sleepRunnable: Runnable? = null
    private var lowSmooth = 0f
    private val handler = Handler(Looper.getMainLooper())
    private val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f, 0.75f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        palette = Skins.byName(store.skin)
        engine = Player.get(this)
        if (engine.current == null) {
            Toast.makeText(this, "Pick a song from your library first", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = palette.isLight

        buildUi()
        engine.addListener(this)
        upNextBox.post { if (!isFinishing) rebuildUpNext() }
        bindTrack(engine.current)
        updatePlaying(engine.isPlaying)
        updateTransportTints()
    }

    override fun onResume() {
        super.onResume()
        if (::viz.isInitialized) startVizLoop()
    }

    override fun onPause() {
        super.onPause()
        vizTicker?.let { handler.removeCallbacks(it) }
        vizTicker = null
    }

    override fun onDestroy() {
        engine.removeListener(this)
        sleepRunnable?.let { handler.removeCallbacks(it) }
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
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(blendColors(palette.bg, palette.accent, 0.20f), palette.bg, palette.bg)
            )
            fitsSystemWindows = true
        }

        // Top bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(2f))
        }
        val down = ImageButton(this).apply {
            tintIcon(R.drawable.ic_down, palette.text); applyRipple(true); contentDescription = "Close"
            setOnClickListener { finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
        }
        top.addView(down, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        top.addView(TextView(this).apply {
            text = "NOW PLAYING"; style(11.5f, palette.subtext, medium = true)
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.CENTER })
        heartBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_heart_outline, palette.text); applyRipple(true); contentDescription = "Like"
            setOnClickListener { toggleLike() }
        }
        top.addView(heartBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        val eqBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_eq, palette.text); applyRipple(true); contentDescription = "Equalizer"
            setOnClickListener { startActivity(Intent(this@NowPlayingActivity, EqActivity::class.java)) }
        }
        top.addView(eqBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        root.addView(top)

        val scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20f), dp(6f), dp(20f), dp(24f))
        }

        // Cover
        val dm = resources.displayMetrics
        val artSize = minOf(dm.widthPixels - dp(56f), (dm.heightPixels * 0.38f).toInt()).coerceAtLeast(dp(180f))
        art = ArtworkView(this).apply {
            setCornerRadiusFraction(0.07f)
            setGlyphScale(0.40f)
            isClickable = true
            contentDescription = "Open visualizer"
            setOnClickListener { openVisualizer() }
            applyRipple(false)
        }
        col.addView(art, LinearLayout.LayoutParams(artSize, artSize))

        // Visualizer strip (tap to open full screen)
        viz = SpectrumView(this).apply {
            accent = palette.accent; accent2 = palette.accent2
            mode = VizMode.BARS
            isClickable = true
            contentDescription = "Open visualizer"
            setOnClickListener { openVisualizer() }
        }
        col.addView(viz, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)).apply {
            topMargin = dp(10f); marginStart = dp(10f); marginEnd = dp(10f)
        })

        title = TextView(this).apply {
            style(22f, palette.text, bold = true)
            gravity = Gravity.CENTER
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8f), 0, 0)
        }
        col.addView(title)
        sub = TextView(this).apply {
            style(13.5f, palette.subtext)
            gravity = Gravity.CENTER
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Seek row
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, 0)
        }
        cur = TextView(this).apply { style(11.5f, palette.subtext); text = "0:00" }
        dur = TextView(this).apply { style(11.5f, palette.subtext); text = "0:00" }
        timeRow.addView(cur, LinearLayout.LayoutParams(dp(44f), -2))
        seek = SeekBar(this).apply {
            max = 1000
            thumbTintList = ColorStateList.valueOf(palette.accent)
            progressTintList = ColorStateList.valueOf(palette.accent)
            progressBackgroundTintList = ColorStateList.valueOf(palette.surfaceHigh)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && seeking) cur.text = formatTime(engine.duration() * p / 1000)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seeking = false
                    engine.seekTo(engine.duration() * (sb?.progress ?: 0) / 1000)
                }
            })
        }
        timeRow.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        timeRow.addView(dur, LinearLayout.LayoutParams(dp(48f), -2).apply { gravity = Gravity.END })
        col.addView(timeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Transport controls
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6f), 0, dp(4f))
        }
        shuffleBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_shuffle, palette.subtext); applyRipple(true); contentDescription = "Shuffle"
            setOnClickListener {
                engine.shuffle = !engine.shuffle
                store.shuffle = engine.shuffle
                updateTransportTints()
                Toast.makeText(this@NowPlayingActivity, if (engine.shuffle) "Shuffle on" else "Shuffle off", Toast.LENGTH_SHORT).show()
            }
        }
        val prevBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_prev, palette.text); applyRipple(true); contentDescription = "Previous"
            setOnClickListener { engine.previous() }
        }
        playBtn = ImageButton(this).apply {
            background = rounded(palette.accent, dp(38f).toFloat())
            tintIcon(R.drawable.ic_play, palette.bg); applyRipple(false); contentDescription = "Play or pause"
            setOnClickListener { engine.togglePlayPause() }
        }
        val nextBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_next, palette.text); applyRipple(true); contentDescription = "Next"
            setOnClickListener { engine.next() }
        }
        repeatBtn = ImageButton(this).apply {
            tintIcon(R.drawable.ic_repeat, palette.subtext); applyRipple(true); contentDescription = "Repeat"
            setOnClickListener {
                engine.repeatMode = (engine.repeatMode + 1) % 3
                store.repeatMode = engine.repeatMode
                updateTransportTints()
                Toast.makeText(this@NowPlayingActivity, listOf("Repeat off", "Repeat all", "Repeat one")[engine.repeatMode], Toast.LENGTH_SHORT).show()
            }
        }
        controls.addView(shuffleBtn, LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(10f) })
        controls.addView(prevBtn, LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginEnd = dp(8f) })
        controls.addView(playBtn, LinearLayout.LayoutParams(dp(76f), dp(76f)))
        controls.addView(nextBtn, LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginStart = dp(8f) })
        controls.addView(repeatBtn, LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginStart = dp(10f) })
        col.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Chips row
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10f), 0, dp(4f))
        }
        speedChip = chip("Speed 1.0×") { cycleSpeed() }
        timerChip = chip("Sleep timer") { showSleepTimerDialog() }
        chips.addView(speedChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) })
        chips.addView(timerChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) })
        chips.addView(chip("◉ Visualizer") { openVisualizer() })
        col.addView(chips)

        // Volume row
        val volRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val volIcon = ImageButton(this).apply {
            tintIcon(R.drawable.ic_volume, palette.subtext); applyRipple(true); contentDescription = "Volume"
            setOnClickListener { /* volume is adjusted with the slider */ }
        }
        volIcon.isFocusable = false
        volRow.addView(volIcon, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        volSeek = SeekBar(this).apply {
            max = 100
            progress = engine.volumePercent()
            thumbTintList = ColorStateList.valueOf(palette.subtext)
            progressTintList = ColorStateList.valueOf(palette.text)
            progressBackgroundTintList = ColorStateList.valueOf(palette.surfaceHigh)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) engine.setVolume(p) }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        volRow.addView(volSeek, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(volRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        // Up next
        col.addView(TextView(this).apply {
            text = "UP NEXT"; style(11f, palette.subtext, medium = true)
            letterSpacing = 0.14f
            setPadding(0, dp(14f), 0, dp(4f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
        upNextBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(upNextBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        style(12.5f, palette.text, medium = true)
        setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        val pill = rounded(palette.surface, dp(20f).toFloat(), palette.surfaceHigh, dp(1f))
        val rippleColor = Color.argb(48, Color.red(palette.text), Color.green(palette.text), Color.blue(palette.text))
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(rippleColor), pill, null)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun updateTransportTints() {
        shuffleBtn.setColorFilter(if (engine.shuffle) palette.accent else palette.subtext, android.graphics.PorterDuff.Mode.SRC_IN)
        repeatBtn.setImageResource(if (engine.repeatMode == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeatBtn.setColorFilter(if (engine.repeatMode > 0) palette.accent else palette.subtext, android.graphics.PorterDuff.Mode.SRC_IN)
    }

    private fun bindTrack(t: Track?) {
        if (t == null) return
        art.setTrack(t)
        title.text = t.title
        sub.text = "${t.artist} • ${t.album}"
        dur.text = formatTime(t.durationMs)
        cur.text = "0:00"
        seek.progress = 0
        updateHeart()
        rebuildUpNext()
    }

    private fun updateHeart() {
        val t = engine.current ?: return
        val liked = store.liked.contains(t.id)
        heartBtn.tintIcon(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline, if (liked) palette.accent else palette.text)
    }

    private fun toggleLike() {
        val t = engine.current ?: return
        val liked = store.liked
        if (liked.contains(t.id)) liked.remove(t.id) else liked.add(t.id)
        store.liked = liked
        updateHeart()
    }

    private fun updatePlaying(playing: Boolean) {
        playBtn.tintIcon(if (playing) R.drawable.ic_pause else R.drawable.ic_play, palette.bg)
    }

    private fun cycleSpeed() {
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - engine.speed) < 0.01f }
        val next = speeds[(idx + 1) % speeds.size]
        engine.changeSpeed(next)
        speedChip.text = "Speed ${next}×"
        val msg = if (engine.current?.isDemo == true) "Demo tracks play at natural speed — speed applies to device audio files"
        else "Playback speed ${next}×"
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun showSleepTimerDialog() {
        val options = arrayOf("Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes")
        AlertDialog.Builder(this)
            .setTitle("Sleep timer")
            .setItems(options) { _, which ->
                sleepRunnable?.let { handler.removeCallbacks(it) }
                sleepRunnable = null
                if (which == 0) {
                    Toast.makeText(this, "Sleep timer off", Toast.LENGTH_SHORT).show()
                } else {
                    val minutes = when (which) { 1 -> 15; 2 -> 30; 3 -> 45; else -> 60 }
                    val r = Runnable {
                        engine.pause()
                        Toast.makeText(this, "Sleep timer: playback paused", Toast.LENGTH_SHORT).show()
                    }
                    sleepRunnable = r
                    handler.postDelayed(r, minutes * 60_000L)
                    Toast.makeText(this, "Sleep timer set for $minutes minutes", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openVisualizer() {
        startActivity(Intent(this, VisualizerActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun rebuildUpNext() {
        upNextBox.removeAllViews()
        val ahead = engine.peekQueueAhead(4)
        if (ahead.isEmpty()) {
            upNextBox.addView(TextView(this).apply {
                text = "Nothing queued after this track"; style(13f, palette.subtext)
                setPadding(0, dp(4f), 0, dp(4f))
            })
            return
        }
        ahead.forEachIndexed { i, t ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, dp(6f))
                applyRipple(false)
                setOnClickListener { engine.play(t, engine.queue) }
            }
            row.addView(TextView(this).apply {
                text = "${i + 1}"; style(12f, palette.subtext, medium = true)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(22f), -2))
            row.addView(TextView(this).apply {
                text = "${t.title} — ${t.artist}"; style(13.5f, palette.text)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply { text = formatTime(t.durationMs); style(12f, palette.subtext) })
            upNextBox.addView(row)
        }
    }

    // ---------- Visualizer strip ----------

    private fun startVizLoop() {
        vizTicker?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                val bars = engine.spectrum(21)
                val low = ((bars.getOrNull(0) ?: 0f) + (bars.getOrNull(1) ?: 0f) + (bars.getOrNull(2) ?: 0f)) / 3f
                val beat = ((low - lowSmooth) * 4f).coerceIn(0f, 1f)
                lowSmooth += (low - lowSmooth) * 0.12f
                viz.push(if (engine.isPlaying) bars else FloatArray(21), beat)
                handler.postDelayed(this, 45)
            }
        }
        vizTicker = r
        handler.post(r)
    }

    // ---------- Engine callbacks ----------

    override fun onTrackChanged(track: Track) {
        bindTrack(track)
        updatePlaying(engine.isPlaying)
        updateTransportTints()
    }

    override fun onPlayingChanged(playing: Boolean) {
        updatePlaying(playing)
    }

    override fun onProgress(positionMs: Long, durationMs: Long) {
        if (!seeking) {
            cur.text = formatTime(positionMs)
            if (durationMs > 0) seek.progress = (positionMs * 1000 / durationMs).toInt()
        }
        dur.text = formatTime(durationMs)
    }
}
