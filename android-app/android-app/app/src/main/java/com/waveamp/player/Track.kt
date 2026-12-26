package com.waveamp.player

import android.net.Uri

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri? = null,          // null = built-in demo tone
    val folder: String = "",       // relative folder path, e.g. "Music/Rock"
    val trackNo: Int = 0,
    val dateAdded: Long = 0,
    val demoFreq: Int = 0,         // demo tone base frequency (Hz)
    val hue: Int = 330             // cover tile hue when no embedded art is available
) {
    val isDemo: Boolean get() = uri == null
    val initial: String get() = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
    val coverKey: String get() = if (isDemo) "demo:$id" else "album:$album|$artist"
}

enum class SortMode(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    DATE("Recently added"),
    DURATION("Duration")
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Deterministic hue from a string, so folders/artists get a stable tile color. */
fun hueFor(text: String): Int = ((text.hashCode() and 0x7FFFFFFF) % 360)
