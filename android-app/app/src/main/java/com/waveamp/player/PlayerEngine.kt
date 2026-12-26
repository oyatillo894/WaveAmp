package com.waveamp.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Playback core for WaveAmp.
 * - Real files: Android MediaPlayer + system Equalizer / BassBoost / Visualizer.
 * - Demo tracks: a small oscillator running on AudioTrack (so no audio assets are bundled).
 * - Exposes a spectrum() feed for the visualizer screens: derived from the real waveform
 *   of the playing session, or synthesized for demo tracks.
 */
class PlayerEngine(private val context: Context) {

    interface Listener {
        fun onTrackChanged(track: Track)
        fun onPlayingChanged(playing: Boolean)
        fun onProgress(positionMs: Long, durationMs: Long)
    }

    private val listeners = mutableListOf<Listener>()
    fun addListener(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }
    private fun eachListener(block: (Listener) -> Unit) { listeners.toList().forEach(block) }

    var queue: List<Track> = emptyList()
    var index: Int = -1
    var shuffle = false
        set(v) { field = v; if (v) reshuffleUpcoming() }
    var repeatMode = 0 // 0 off, 1 all, 2 one
    var speed = 1f

    // Saved effect settings; (re)applied whenever a new audio session / equalizer is created.
    var eqOn: Boolean = true
        set(v) { field = v; try { eq?.enabled = v } catch (e: Exception) { } }
    var eqBandsDb: IntArray = IntArray(5)
        private set
    var bassPercent: Int = 25
        set(v) {
            field = v.coerceIn(0, 1000)
            try { bassBoost?.setStrength(field.toShort()) } catch (e: Exception) { }
        }

    val current: Track? get() = queue.getOrNull(index)
    val isPlaying: Boolean get() = mediaPlayer?.isPlaying == true || demoPlaying

    private var mediaPlayer: MediaPlayer? = null
    private var eq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var visualizer: Visualizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null

    // Demo tone playback
    private var demoThread: Thread? = null
    @Volatile private var demoPlaying = false
    @Volatile private var demoPositionMs = 0L

    private val audioManager by lazy { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> duck(true)
            AudioManager.AUDIOFOCUS_GAIN -> duck(false)
        }
    }

    private fun requestFocus(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                    AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) { true }
    }

    private fun abandonFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            else @Suppress("DEPRECATION") audioManager.abandonAudioFocus(focusListener)
        } catch (e: Exception) { }
    }

    private fun duck(on: Boolean) {
        try { mediaPlayer?.setVolume(if (on) 0.25f else 1f, if (on) 0.25f else 1f) } catch (e: Exception) { }
    }

    // ---------- Transport ----------

    fun play(track: Track, newQueue: List<Track>) {
        queue = newQueue
        index = newQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        loadCurrent(autoplay = true)
    }

    fun playAt(pos: Int) {
        if (pos in queue.indices) { index = pos; loadCurrent(autoplay = true) }
    }

    fun togglePlayPause() {
        if (current == null) return
        if (isPlaying) pause() else resume()
    }

    fun resume() {
        val t = current ?: return
        if (!requestFocus()) return
        if (t.isDemo) { if (!demoPlaying) startDemoTone(t) }
        else mediaPlayer?.start()
        eachListener { it.onPlayingChanged(isPlaying) }
        startProgressUpdates()
    }

    fun pause() {
        val t = current ?: return
        if (t.isDemo) stopDemoTone() else mediaPlayer?.pause()
        abandonFocus()
        eachListener { it.onPlayingChanged(false) }
    }

    fun next(manual: Boolean = true) {
        if (queue.isEmpty()) return
        if (!manual && repeatMode == 2) { seekTo(0); resume(); return }
        index = when {
            shuffle -> pickShuffledNext()
            index + 1 < queue.size -> index + 1
            repeatMode == 1 || manual -> (index + 1) % queue.size
            else -> { pause(); eachListener { it.onPlayingChanged(false) }; return }
        }
        loadCurrent(autoplay = true)
    }

    fun previous() {
        if (currentPosition() > 3000) { seekTo(0); return }
        if (queue.isEmpty()) return
        index = if (index - 1 >= 0) index - 1 else queue.size - 1
        loadCurrent(autoplay = true)
    }

    fun seekTo(ms: Long) {
        val t = current ?: return
        if (t.isDemo) demoPositionMs = ms.coerceIn(0, t.durationMs)
        else mediaPlayer?.seekTo(ms.toInt())
    }

    fun currentPosition(): Long =
        if (current?.isDemo == true) demoPositionMs else (mediaPlayer?.currentPosition?.toLong() ?: 0L)

    fun duration(): Long = current?.durationMs ?: 0L

    fun setVolume(percent: Int) {
        val v = percent.coerceIn(0, 100) / 100f
        // Show the system volume UI when changing volume programmatically on modern Android.
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).toInt().coerceIn(0, max), 0)
        } catch (e: SecurityException) { /* DND policy may block volume changes */ }
    }

    fun volumePercent(): Int = try {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    } catch (e: Exception) { 80 }

    fun changeSpeed(newSpeed: Float) {
        speed = newSpeed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                mediaPlayer?.let { mp -> mp.playbackParams = mp.playbackParams.setSpeed(newSpeed) }
            } catch (e: Exception) { /* some streams don't support speed */ }
        }
        // Demo tones intentionally play at natural speed.
    }

    private fun pickShuffledNext(): Int {
        if (queue.size <= 1) return 0
        var n = Random.nextInt(queue.size)
        if (n == index) n = (n + 1) % queue.size
        return n
    }

    /** Keeps the upcoming part of the queue in shuffled order when shuffle is enabled mid-playback. */
    private fun reshuffleUpcoming() {
        if (index < 0 || index >= queue.size - 1) return
        val head = queue.subList(0, index + 1)
        val tail = queue.subList(index + 1, queue.size).shuffled()
        queue = head + tail
    }

    // ---------- Effects / EQ ----------

    private fun initEffects(sessionId: Int) {
        try {
            if (eq == null) {
                eq = Equalizer(0, sessionId).apply { enabled = true }
            }
            if (bassBoost == null) {
                bassBoost = BassBoost(0, sessionId).apply { enabled = true }
            }
            if (visualizer == null) {
                visualizer = Visualizer(sessionId).apply {
                    try {
                        captureSize = Visualizer.getCaptureSizeRange()[1]
                        enabled = true
                    } catch (e: Exception) { /* visualizer unsupported for this session */ }
                }
            }
            // Re-apply the user's saved settings to the fresh audio session.
            applyBandGainsDb(eqBandsDb)
            eq?.enabled = eqOn
            try { bassBoost?.setStrength(bassPercent.toShort()) } catch (e: Exception) { }
        } catch (e: Exception) { /* effects unsupported on this device */ }
    }

    fun bandCount(): Int = try { eq?.numberOfBands?.toInt() ?: 5 } catch (e: Exception) { 5 }

    /** Center frequency of a band in Hz (derived from the device equalizer, generic profile fallback). */
    fun bandCenterFreqHz(band: Int): Int {
        return try {
            val e = eq ?: return fallbackFreq(band)
            e.getCenterFreq(band.toShort()) / 1000
        } catch (e: Exception) { fallbackFreq(band) }
    }
    private fun fallbackFreq(band: Int): Int = when (band) { 0 -> 60; 1 -> 250; 2 -> 1000; 3 -> 4000; else -> 12000 }

    /** Set a band's gain in dB (clamped to the device range, typically -15..+15 dB). */
    fun setBandGainDb(band: Int, db: Float) {
        val e = eq ?: return
        try {
            if (band >= e.numberOfBands) return
            val range = e.bandLevelRange
            val millibels = (db * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
            e.setBandLevel(band.toShort(), millibels.toShort())
        } catch (ex: Exception) { }
    }

    /** Apply a list of dB gains (length = bandCount) — used for presets and restoring saved state. */
    fun applyBandGainsDb(gainsDb: IntArray) {
        eqBandsDb = gainsDb.copyOf()
        for (i in 0 until bandCount()) setBandGainDb(i, (gainsDb.getOrNull(i) ?: 0).toFloat())
    }

    private fun releaseEffects() {
        try { eq?.release() } catch (e: Exception) { }
        try { bassBoost?.release() } catch (e: Exception) { }
        try { visualizer?.release() } catch (e: Exception) { }
        eq = null; bassBoost = null; visualizer = null
    }

    // ---------- Loading ----------

    private fun loadCurrent(autoplay: Boolean) {
        val t = current ?: return
        stopDemoTone()
        eachListener { it.onTrackChanged(t) }
        if (t.isDemo) {
            demoPositionMs = 0
            if (autoplay && requestFocus()) startDemoTone(t)
        } else {
            playUri(t.uri!!, autoplay)
        }
        eachListener { it.onPlayingChanged(isPlaying) }
        startProgressUpdates()
    }

    private fun playUri(uri: Uri, autoplay: Boolean) {
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                setDataSource(context, uri)
                prepare()
                if (autoplay) { if (requestFocus()) start() }
                setOnCompletionListener {
                    if (repeatMode == 2) { seekTo(0); start() } else next(manual = false)
                }
                setOnErrorListener { _, _, _ -> next(manual = false); true }
                audioSessionId.takeIf { it != 0 }?.let { initEffects(it) }
            }
        } catch (e: Exception) {
            eachListener { it.onPlayingChanged(false) }
        }
    }

    // ---------- Demo tone oscillator ----------

    private fun startDemoTone(track: Track) {
        stopDemoTone()
        demoPlaying = true
        val sr = 44100
        val f0 = track.demoFreq.coerceAtLeast(110).toDouble()
        demoThread = Thread {
            val block = ShortArray(4410) // ~100 ms per write
            val audioTrack = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                    )
                    .setAudioFormat(
                        android.media.AudioFormat.Builder()
                            .setSampleRate(sr)
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()
                    )
                    .setBufferSizeInBytes(block.size * 2 * 4)
                    .build()
            } catch (e: Exception) { null }
            if (audioTrack == null) { demoPlaying = false; return@Thread }
            audioTrack.play()

            // A gentle 8-note loop derived from the track's base frequency.
            val ratios = doubleArrayOf(1.0, 1.25, 1.5, 1.25, 0.84, 1.12, 0.75, 1.0)
            var notes = DoubleArray(ratios.size) { f0 * ratios[it] }
            if (track.demoFreq > 400) notes = notes.reversedArray()
            val noteLenSamples = sr * 0.6
            val samplesPerNoteInBlock = (noteLenSamples / block.size).toInt().coerceAtLeast(1)
            var elapsed = demoPositionMs
            var samplePos = 0L
            var noteCounter = 0
            var noteIdx = 0

            while (demoPlaying) {
                val noteFreq = notes[noteIdx % notes.size]
                val sub = noteFreq * 0.5
                for (i in block.indices) {
                    samplePos++
                    noteCounter++
                    if (noteCounter >= samplesPerNoteInBlock * block.size) { noteCounter = 0; noteIdx++ }
                    val local = (noteCounter.toDouble() / (noteLenSamples)).coerceIn(0.0, 1.0)
                    val env = (1.0 - local * 0.85) * (0.35 + 0.65 * local.coerceAtMost(0.08) / 0.08)
                    val t = samplePos.toDouble() / sr
                    val v = sin(2 * PI * noteFreq * t) * 0.62 + sin(2 * PI * sub * t) * 0.25 +
                        sin(2 * PI * noteFreq * 2 * t) * 0.10
                    block[i] = (v * env * 7000).toInt().toShort()
                }
                val written = try { audioTrack.write(block, 0, block.size) } catch (e: Exception) { -1 }
                if (written <= 0) break
                elapsed += 100
                demoPositionMs = elapsed
                if (elapsed >= track.durationMs) {
                    demoPlaying = false
                    break
                }
            }
            if (demoPlaying) demoPlaying = false
            try { audioTrack.stop() } catch (e: Exception) { }
            audioTrack.release()
            // Natural end of a demo track.
            if (elapsed >= track.durationMs) {
                handler.post { if (current?.id == track.id) next(manual = false) }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    private fun stopDemoTone() { demoPlaying = false; demoThread = null }

    // ---------- Visualizer feed (FFT) ----------

    private val fftBuf = ByteArray(1024)

    /** Band energies (0..1) for the playing audio, using the real capture when available. */
    fun spectrum(bars: Int): FloatArray {
        val out = FloatArray(bars)
        if (bars <= 0) return out
        val playing = isPlaying
        if (!playing) return out

        if (demoPlaying) {
            synthesizeDemoSpectrum(out)
            return out
        }

        val vis = visualizer
        if (vis != null && captureRealSpectrum(out)) return out

        // Fallback: derive bars from the raw waveform (block energy) if FFT isn't readable.
        val wave = ByteArray(1024)
        try {
            if (vis != null && vis.getWaveForm(wave) == Visualizer.SUCCESS) {
                val n = wave.size.coerceAtMost(1024)
                val per = (n / bars).coerceAtLeast(1)
                for (b in 0 until bars) {
                    var sum = 0f
                    for (i in 0 until per) {
                        val idx = b * per + i
                        if (idx < n) sum += abs(wave[idx].toInt())
                    }
                    out[b] = (sqrt(sum / per / 128f) * 1.6f).coerceIn(0f, 1f)
                }
            }
        } catch (e: Exception) { }
        return out
    }

    private fun captureRealSpectrum(out: FloatArray): Boolean {
        val vis = visualizer ?: return false
        return try {
            if (vis.getFft(fftBuf) != Visualizer.SUCCESS) return false
            val bars = out.size
            val n = 1024
            val sr = 44100f
            val maxFreq = 14000f
            val minFreq = 40f
            // map log-spaced bar ranges onto FFT bins (each bin = 21.5 Hz for 44.1 kHz / 1024-point FFT)
            for (b in 0 until bars) {
                val f0 = minFreq * (maxFreq / minFreq).pow(b.toFloat() / bars)
                val f1 = minFreq * (maxFreq / minFreq).pow((b + 1).toFloat() / bars)
                val k0 = (f0 / (sr / 2f) * n / 2f).toInt().coerceIn(1, n / 2 - 1)
                val k1 = (f1 / (sr / 2f) * n / 2f).toInt().coerceIn(k0 + 1, n / 2)
                var peak = 0f
                for (k in k0 until k1) {
                    // FFT bytes are interleaved re/im pairs starting at index 2.
                    val re = fftBuf[2 * k].toInt()
                    val im = fftBuf[2 * k + 1].toInt()
                    val mag = sqrt((re * re + im * im).toFloat())
                    if (mag > peak) peak = mag
                }
                // Android's FFT magnitudes are small signed values; scale with sqrt for a musical curve.
                out[b] = (sqrt(peak / 128f) * 1.15f).coerceIn(0f, 1f)
            }
            true
        } catch (e: Exception) { false }
    }

    private fun synthesizeDemoSpectrum(out: FloatArray) {
        // Demo tracks are oscillator tones rather than real audio sessions, so their
        // visualizer feed is synthesized (labeled "Demo synth" in the UI).
        val bars = out.size
        val now = System.currentTimeMillis()
        val beat = 0.65f + 0.35f * sin((now / 420.0).toFloat())
        val wobble = 0.75f + 0.25f * sin((now / 1700.0).toFloat())
        val twoPi = PI.toFloat()
        for (b in 0 until bars) {
            val x = b.toFloat() / bars
            // low-end weight with a mid hump, plus per-bar shimmer
            val shape = (0.35f + 0.65f * sin((x * 2.6f + 0.2f) * twoPi)).coerceAtLeast(0f)
            val shimmer = 0.55f + 0.45f * sin((now / 240.0 + b * 0.85).toFloat()) * sin((now / 610.0 + b * 0.31).toFloat())
            out[b] = (shape * beat * wobble * shimmer * 0.95f).coerceIn(0f, 1f)
        }
    }

    // ---------- Progress ----------

    private fun startProgressUpdates() {
        progressRunnable?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                val t = current
                if (t != null) eachListener { it.onProgress(currentPosition(), duration()) }
                handler.postDelayed(this, 250)
            }
        }
        progressRunnable = r
        handler.post(r)
    }

    fun release() {
        progressRunnable?.let { handler.removeCallbacks(it) }
        stopDemoTone()
        abandonFocus()
        try { mediaPlayer?.release() } catch (e: Exception) { }
        mediaPlayer = null
        releaseEffects()
        listeners.clear()
    }

    /** Number of tracks that will play after the current one (for "Up next"). */
    fun peekQueueAhead(count: Int = 5): List<Track> {
        if (queue.isEmpty() || index < 0) return emptyList()
        val out = mutableListOf<Track>()
        var i = index + 1
        while (out.size < count && i < queue.size) { out.add(queue[i]); i++ }
        if ((repeatMode == 1 || shuffle) && out.size < count) {
            var j = 0
            while (out.size < count && j < queue.size) { out.add(queue[j]); j++ }
        }
        return out
    }
}
