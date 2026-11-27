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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class AppIconCache(
    private val context: Context,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(4),
) {
    private val cache = object : LruCache<String, ImageBitmap>(384) {}

    fun getCached(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun loadIcon(packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(workerDispatcher) {
            cache.get(packageName)?.let { return@withContext it }
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawableToBitmap(drawable, sizePx = 96).asImageBitmap().also {
                    cache.put(packageName, it)
                }
            }.getOrNull()
        }
    }

    companion object {
        fun drawableToBitmap(drawable: Drawable, sizePx: Int = 96): Bitmap {
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                val src = drawable.bitmap
                if (src.width <= sizePx && src.height <= sizePx) {
                    return src
                }
                return Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
            }
            val targetW = (drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx).coerceAtMost(sizePx)
            val targetH = (drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx).coerceAtMost(sizePx)
            val bitmap = Bitmap.createBitmap(
                targetW,
                targetH,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            return bitmap
        }
    }
}
