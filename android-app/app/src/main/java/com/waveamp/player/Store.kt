package com.waveamp.player

import android.content.Context

/** On-device persistence for liked songs, playlists, EQ settings, skin and sort order. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("waveamp", Context.MODE_PRIVATE)

    var liked: MutableSet<String>
        get() = prefs.getStringSet("liked", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        set(v) { prefs.edit().putStringSet("liked", v).apply() }

    /** Playlists stored as "name\u0001id,id,id\u0002name\u0001..." */
    var playlists: MutableList<Pair<String, MutableList<String>>>
        get() {
            val raw = prefs.getString("playlists", null) ?: return mutableListOf()
            if (raw.isEmpty()) return mutableListOf()
            return raw.split("\u0002").mapNotNull { part ->
                val bits = part.split("\u0001")
                if (bits.size == 2) bits[0] to bits[1].split(",").filter { it.isNotBlank() }.toMutableList() else null
            }.toMutableList()
        }
        set(v) {
            val raw = v.joinToString("\u0002") { (name, ids) -> name + "\u0001" + ids.joinToString(",") }
            prefs.edit().putString("playlists", raw).apply()
        }

    var skin: String
        get() = prefs.getString("skin", "Midnight") ?: "Midnight"
        set(v) { prefs.edit().putString("skin", v).apply() }

    var sortMode: SortMode
        get() = runCatching { SortMode.valueOf(prefs.getString("sort", SortMode.TITLE.name) ?: "TITLE") }.getOrDefault(SortMode.TITLE)
        set(v) { prefs.edit().putString("sort", v.name).apply() }

    var eqEnabled: Boolean
        get() = prefs.getBoolean("eqEnabled", true)
        set(v) { prefs.edit().putBoolean("eqEnabled", v).apply() }

    /** Band gains in dB (one entry per equalizer band, clamped to -12..+12). */
    var eqBands: IntArray
        get() = (prefs.getString("eqBands", "0,0,0,0,0") ?: "0,0,0,0,0").split(",")
            .mapNotNull { it.trim().toIntOrNull() }.toIntArray().let { arr ->
                if (arr.isEmpty()) IntArray(5) else arr.copyOf(minOf(arr.size, 12))
            }
        set(v) { prefs.edit().putString("eqBands", v.joinToString(",")).apply() }

    var eqPreset: String
        get() = prefs.getString("eqPreset", "Flat") ?: "Flat"
        set(v) { prefs.edit().putString("eqPreset", v).apply() }

    var bass: Int
        get() = prefs.getInt("bass", 25)
        set(v) { prefs.edit().putInt("bass", v.coerceIn(0, 100)).apply() }

    var shuffle: Boolean
        get() = prefs.getBoolean("shuffle", false)
        set(v) { prefs.edit().putBoolean("shuffle", v).apply() }

    var repeatMode: Int
        get() = prefs.getInt("repeat", 0)
        set(v) { prefs.edit().putInt("repeat", v.coerceIn(0, 2)).apply() }

    /** Last used full-screen visualizer mode (index into VizMode.values()). */
    var vizMode: Int
        get() = prefs.getInt("vizMode", 0)
        set(v) { prefs.edit().putInt("vizMode", v.coerceIn(0, VizMode.values().size - 1)).apply() }

    /** Last opened library tab (saved so returning to the app feels like a native player). */
    var lastTab: String
        get() = prefs.getString("lastTab", "LIBRARY") ?: "LIBRARY"
        set(v) { prefs.edit().putString("lastTab", v).apply() }
}
