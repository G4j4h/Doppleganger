package com.doppelganger.clone.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppIconCache(
    private val context: Context,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val cache = object : LruCache<String, ImageBitmap>(128) {}

    fun getCached(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun loadIcon(packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(workerDispatcher) {
            cache.get(packageName)?.let { return@withContext it }
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawableToBitmap(drawable, sizePx = 128).asImageBitmap().also {
                    cache.put(packageName, it)
                }
            }.getOrNull()
        }
    }

    companion object {
        fun drawableToBitmap(drawable: Drawable, sizePx: Int = 128): Bitmap {
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                return drawable.bitmap
            }
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx
            val bitmap = Bitmap.createBitmap(
                width.coerceAtMost(sizePx * 2),
                height.coerceAtMost(sizePx * 2),
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            return bitmap
        }
    }
}
