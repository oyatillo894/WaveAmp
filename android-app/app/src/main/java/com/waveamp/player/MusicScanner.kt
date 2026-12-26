package com.waveamp.player

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

object MusicScanner {

    /** Built-in demo tracks so the app is usable before any permission is granted. */
    fun demoTracks(): List<Track> = listOf(
        Track("demo1", "Neon Skyline", "WaveAmp Studio", "Demo Sessions", 212_000, folder = "WaveAmp Demos", trackNo = 1, demoFreq = 330, hue = 325),
        Track("demo2", "Midnight Drive", "LoFi Coast", "Night Routes", 187_000, folder = "WaveAmp Demos", trackNo = 2, demoFreq = 262, hue = 225),
        Track("demo3", "Solar Bloom", "Paper Suns", "Demo Sessions", 164_000, folder = "WaveAmp Demos", trackNo = 2, demoFreq = 392, hue = 35),
        Track("demo4", "Deep Current", "Mono Reef", "Tides", 231_000, folder = "WaveAmp Demos", trackNo = 1, demoFreq = 220, hue = 190),
        Track("demo5", "Pixel Rain", "Byte Garden", "Tides", 176_000, folder = "WaveAmp Demos", trackNo = 2, demoFreq = 440, hue = 130),
        Track("demo6", "Golden Hour", "Paper Suns", "Night Routes", 198_000, folder = "WaveAmp Demos", trackNo = 1, demoFreq = 349, hue = 55)
    )

    fun scanDeviceAudio(context: Context): List<Track> {
        val tracks = mutableListOf<Track>()
        val collection: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val base = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_ADDED
        )
        // Folder column differs by API level: RELATIVE_PATH on 29+, DATA (deprecated) below.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) base.add(MediaStore.Audio.Media.RELATIVE_PATH)
        else @Suppress("DEPRECATION") base.add(MediaStore.Audio.Media.DATA)

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 3000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        try {
            context.contentResolver.query(collection, base.toTypedArray(), selection, null, sortOrder)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val title = c.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown title"
                    val artist = c.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown artist"
                    val album = c.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Unknown album"
                    val dur = c.getLong(durCol)
                    val trackNo = c.getInt(trackCol)
                    val dateAdded = c.getLong(dateCol)
                    var folder = ""
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        folder = c.getString(c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)) ?: ""
                    } else {
                        @Suppress("DEPRECATION")
                        val path = c.getString(c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)) ?: ""
                        folder = path.substringBeforeLast('/', "")
                    }
                    folder = folder.trimEnd('/').ifBlank { "Internal storage" }
                    tracks.add(Track("media$id", title, artist, album, dur, uri, folder, trackNo, dateAdded, hue = hueFor(album + artist)))
                }
            }
        } catch (e: Exception) {
            // No permission yet or no media store — caller falls back to demo tracks.
        }
        return tracks
    }

    fun sortTracks(list: List<Track>, mode: SortMode): List<Track> = when (mode) {
        SortMode.TITLE -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        SortMode.ARTIST -> list.sortedWith(compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.album }
                .thenBy { it.trackNo }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )
        SortMode.ALBUM -> list.sortedWith(compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.album }
                .thenBy { it.trackNo }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )
        SortMode.DATE -> list.sortedByDescending { it.dateAdded }
        SortMode.DURATION -> list.sortedByDescending { it.durationMs }
    }
}
