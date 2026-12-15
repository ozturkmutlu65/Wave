package com.android.wave.fm

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * Station logos as bitmaps for the notification and the widget.
 */
object LogoBitmaps {
    private val cache = LruCache<String, Bitmap>(16)

    fun cached(url: String?): Bitmap? = url?.let { cache.get(it) }

    suspend fun load(context: Context, url: String?, size: Int = 256): Bitmap? {
        url ?: return null
        cache.get(url)?.let { return it }
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(size)
            .allowHardware(false)
            .build()
        val bitmap = runCatching {
            context.imageLoader.execute(request).image?.toBitmap()
        }.getOrNull() ?: return null
        cache.put(url, bitmap)
        return bitmap
    }
}
