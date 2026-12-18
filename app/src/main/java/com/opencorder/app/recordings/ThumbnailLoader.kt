package com.opencorder.app.recordings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.util.concurrent.Executors

/**
 * Lazily decodes and caches small video thumbnails. Only items currently visible in
 * the lazy list request a thumbnail, decoding runs on one background thread, and the
 * cache is bounded to a small fraction of the heap so the library never loads every
 * video into memory at once.
 */
object ThumbnailLoader {

    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024) / 16).toInt().coerceIn(4096, 32768)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount / 1024)
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "opencorder-thumbnail").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    fun peek(uri: Uri): Bitmap? = cache.get(uri.toString())

    fun load(context: Context, uri: Uri, targetWidthPx: Int = 384, onLoaded: (Bitmap?) -> Unit) {
        val key = uri.toString()
        cache.get(key)?.let { onLoaded(it); return }
        val app = context.applicationContext
        executor.execute {
            val bitmap = decode(app, uri, targetWidthPx)
            if (bitmap != null) cache.put(key, bitmap)
            main.post { onLoaded(bitmap) }
        }
    }

    private fun decode(context: Context, uri: Uri, targetWidthPx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val target = Size(targetWidthPx, targetWidthPx * 9 / 16)
                return context.contentResolver.loadThumbnail(uri, target, null)
            } catch (_: Throwable) {
                // Fall through to MediaMetadataRetriever (also covers some content providers).
            }
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return null
            val w = raw.width
            val h = raw.height
            if (w <= targetWidthPx) {
                raw
            } else {
                val scaledH = (h.toLong() * targetWidthPx / w).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(raw, targetWidthPx, scaledH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            }
        } catch (_: Throwable) {
            null
        } finally {
            try { retriever.release() } catch (_: Throwable) {}
        }
    }

    /** Smallest possible valid decode fallback (unused unless callers need a placeholder). */
    fun decodeFileForTest(path: String): Bitmap? = try {
        BitmapFactory.decodeFile(path)
    } catch (_: Throwable) {
        null
    }
}
