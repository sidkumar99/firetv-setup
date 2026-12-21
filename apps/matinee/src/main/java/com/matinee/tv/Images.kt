package com.matinee.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Small image loader sized for a 2 GB TV: decoded bitmaps live in a byte-bounded LRU (RGB_565, or ARGB for logos; downsampled to
 * the view size) and downloads are cached on disk, so each poster/backdrop is fetched once.
 */
object Images {
    private lateinit var dir: File
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private const val DISK_LIMIT = 120L * 1024 * 1024

    fun init(ctx: Context) {
        dir = File(ctx.cacheDir, "img").apply { mkdirs() }
        pool.execute { trim() }
    }

    /** Loads [url] into [view] at about [w]×[h] pixels; [done] reports whether an image arrived. */
    fun load(view: ImageView, url: String?, w: Int, h: Int, fade: Boolean = true, alpha: Boolean = false, done: ((Boolean) -> Unit)? = null) {
        view.tag = url
        if (url == null) { view.setImageDrawable(null); done?.invoke(false); return }
        memory.get("$url@$w$alpha")?.let { view.setImageBitmap(it); done?.invoke(true); return }
        view.setImageDrawable(null)
        pool.execute {
            val bitmap = runCatching { decode(fetch(url), w, h, alpha) }.getOrNull()
            if (bitmap != null) memory.put("$url@$w$alpha", bitmap)
            main.post {
                if (view.tag != url) return@post
                if (bitmap != null) {
                    view.setImageBitmap(bitmap)
                    if (fade) { view.alpha = 0f; view.animate().alpha(1f).setDuration(240).start() }
                }
                done?.invoke(bitmap != null)
            }
        }
    }

    /** Downloads to the disk cache without decoding, so the next backdrop is instant. */
    fun prefetch(url: String?) { if (url != null) pool.execute { runCatching { fetch(url) } } }

    private fun fetch(url: String): File {
        val file = File(dir, Integer.toHexString(url.hashCode()) + "_" + url.length)
        if (file.exists() && file.length() > 0) { file.setLastModified(System.currentTimeMillis()); return file }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 6000; conn.readTimeout = 10000
            val tmp = File(dir, file.name + ".part")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file)
        } finally { conn.disconnect() }
        return file
    }

    private fun decode(file: File, w: Int, h: Int, alpha: Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample; inPreferredConfig = if (alpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        })
    }

    /** Keeps the disk cache under [DISK_LIMIT], dropping least recently used files. */
    private fun trim() {
        val files = dir.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) { if (total <= DISK_LIMIT) break; total -= f.length(); f.delete() }
    }
}
