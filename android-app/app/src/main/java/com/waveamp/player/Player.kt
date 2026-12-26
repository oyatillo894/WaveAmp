package com.waveamp.player

import android.content.Context

/** Process-wide playback engine holder so playback survives activity recreation (e.g. skin change). */
object Player {
    @Volatile
    private var instance: PlayerEngine? = null

    fun get(context: Context): PlayerEngine {
        val existing = instance
        if (existing != null) return existing
        synchronized(this) {
            val again = instance
            if (again != null) return again
            val created = PlayerEngine(context.applicationContext)
            instance = created
            return created
        }
    }
}
