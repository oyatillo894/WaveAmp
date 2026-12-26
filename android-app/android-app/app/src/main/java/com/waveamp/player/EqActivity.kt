package com.waveamp.player

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat

/** Equalizer screen: master switch, preset pills, vertical band sliders, bass boost. */
class EqActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var engine: PlayerEngine
    private lateinit var palette: Palette

    private var bandCount = 5
    private var gains = IntArray(5)
    private var presetName = "Flat"
    private val sliders = mutableListOf<VerticalSlider>()
    private val presetChips = mutableMapOf<String, TextView>()
    private lateinit var bassValue: TextView
    private lateinit var masterSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        palette = Skins.byName(store.skin)
        engine = Player.get(this)

        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = palette.isLight

        bandCount = engine.bandCount().coerceIn(3, 10)
        val stored = store.eqBands
        gains = IntArray(bandCount) { stored.getOrNull(it) ?: 0 }
        presetName = if (EqPresets.names.contains(store.eqPreset)) store.eqPreset else "Custom"

        buildUi()
        refreshPresetChips()
    }

    private fun stateList(checked: Int, unchecked: Int): ColorStateList =
        ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(checked, unchecked))

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            fitsSystemWindows = true
        }

        // Top bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(8f), dp(14f), dp(6f))
        }
        val back = ImageButton(this).apply {
            tintIcon(R.drawable.ic_back, palette.text); applyRipple(true); contentDescription = "Back"
            setOnClickListener { finish() }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        top.addView(TextView(this).apply { text = "Equalizer"; style(19f, palette.text, bold = true); setPadding(dp(6f), 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        masterSwitch = Switch(this).apply {
            text = "On"
            style(13f, palette.text, medium = true)
            isChecked = engine.eqOn
            thumbTintList = stateList(palette.accent, palette.subtext)
            trackTintList = stateList(blendColors(palette.accent, palette.bg, 0.45f), palette.surfaceHigh)
            setOnCheckedChangeListener { _, on ->
                engine.eqOn = on
                store.eqEnabled = on
            }
        }
        top.addView(masterSwitch)
        root.addView(top)

        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(4f), dp(16f), dp(28f))
        }

        // Presets
        col.addView(sectionLabel("PRESETS"))
        val presetScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(8f) }
        }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        EqPresets.names.forEach { name ->
            val chip = TextView(this).apply {
                text = name
                style(13f, palette.text, medium = true)
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                setOnClickListener { onPreset(name) }
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) })
            presetChips[name] = chip
        }
        presetScroll.addView(presetRow)
        col.addView(presetScroll)

        // Band sliders
        val sliderCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, dp(20f).toFloat())
            setPadding(dp(4f), dp(14f), dp(4f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(18f) }
        }
        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        for (i in 0 until bandCount) {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val slider = VerticalSlider(this).apply {
                min = -12f; max = 12f; step = 1f
                accent = palette.accent
                trackColor = palette.surfaceHigh
                textColor = palette.text
                value = (gains.getOrNull(i) ?: 0).toFloat()
                onChange = { v ->
                    gains[i] = v.toInt()
                    presetName = "Custom"
                    store.eqBands = gains
                    store.eqPreset = "Custom"
                    engine.setBandGainDb(i, v)
                    refreshPresetChips()
                }
            }
            sliders.add(slider)
            column.addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(216f)))
            column.addView(TextView(this).apply {
                text = freqLabel(i)
                style(11.5f, palette.subtext, medium = true)
                gravity = Gravity.CENTER
                setPadding(0, dp(4f), 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
            sliderRow.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        }
        sliderCard.addView(sliderRow)
        sliderCard.addView(TextView(this).apply {
            text = "Drag a band up or down to shape the sound (−12 to +12 dB)."
            style(11.5f, palette.subtext)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(6f), dp(8f), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
        col.addView(sliderCard)

        // Bass boost
        val bassCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, dp(20f).toFloat())
            setPadding(dp(16f), dp(14f), dp(16f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(16f) }
        }
        val bassHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bassHeader.addView(TextView(this).apply { text = "Bass boost"; style(14.5f, palette.text, medium = true) },
            LinearLayout.LayoutParams(0, -2, 1f))
        bassValue = TextView(this).apply { text = "${store.bass}%"; style(13f, palette.accent, medium = true) }
        bassHeader.addView(bassValue)
        bassCard.addView(bassHeader)
        bassCard.addView(SeekBar(this).apply {
            max = 100
            progress = store.bass
            thumbTintList = ColorStateList.valueOf(palette.accent)
            progressTintList = ColorStateList.valueOf(palette.accent)
            progressBackgroundTintList = ColorStateList.valueOf(palette.surfaceHigh)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    store.bass = p
                    engine.bassPercent = p * 10
                    bassValue.text = "$p%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        col.addView(bassCard)

        // Explainer
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, dp(20f).toFloat(), palette.surfaceHigh, dp(1f))
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(16f) }
        }
        info.addView(TextView(this).apply { text = "About these effects"; style(13.5f, palette.text, medium = true) })
        info.addView(TextView(this).apply {
            text = "• Bands, presets and bass boost drive Android's system audio effects on the playing session.\n" +
                "• Settings are saved on this device and re-applied to every new audio session.\n" +
                "• Effects apply to your device audio files. Demo tracks are generated tones, so the EQ does not process them."
            style(12.5f, palette.subtext)
            setLineSpacing(dp(3f).toFloat(), 1f)
            setPadding(0, dp(6f), 0, 0)
        })
        col.addView(info)

        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        style(11f, palette.subtext, medium = true)
        letterSpacing = 0.14f
        setPadding(dp(4f), dp(6f), 0, 0)
    }

    private fun freqLabel(band: Int): String {
        val hz = engine.bandCenterFreqHz(band)
        return if (hz >= 1000) {
            val k = hz / 1000f
            if (k == k.toInt().toFloat()) "${k.toInt()} kHz" else "%.1f kHz".format(k)
        } else "$hz Hz"
    }

    private fun onPreset(name: String) {
        if (name == "Custom") {
            presetName = "Custom"
            refreshPresetChips()
            return
        }
        presetName = name
        gains = EqPresets.gainsFor(name, bandCount)
        sliders.forEachIndexed { i, s -> s.value = (gains.getOrNull(i) ?: 0).toFloat() }
        store.eqBands = gains
        store.eqPreset = name
        engine.applyBandGainsDb(gains)
        refreshPresetChips()
    }

    private fun refreshPresetChips() {
        presetChips.forEach { (name, chip) ->
            val selected = name == presetName
            chip.setTextColor(if (selected) palette.bg else palette.text)
            chip.background = if (selected) rounded(palette.accent, dp(20f).toFloat())
            else rounded(palette.surface, dp(20f).toFloat(), palette.surfaceHigh, dp(1f))
        }
    }
}
