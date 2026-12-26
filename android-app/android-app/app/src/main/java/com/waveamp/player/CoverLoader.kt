package com.waveamp.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.util.concurrent.Executors

/** Loads embedded album art for device audio into a small memory cache. */
object CoverLoader {
    private val cache = object : LruCache<String, Bitmap>(32) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1 + value.byteCount / 131072
    }
    private val executor = Executors.newFixedThreadPool(2)

    fun load(context: Context, key: String, uri: Uri?, onLoaded: (Bitmap?) -> Unit) {
        if (uri == null) { onLoaded(null); return }
        cache.get(key)?.let { onLoaded(it); return }
        val app = context.applicationContext
        executor.execute {
            var bmp: Bitmap? = null
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    bmp = app.contentResolver.loadThumbnail(uri, Size(360, 360), null)
                }
            } catch (e: Exception) {
                bmp = null
            }
            if (bmp != null) cache.put(key, bmp)
            Handler(Looper.getMainLooper()).post { onLoaded(bmp) }
        }
    }
}
