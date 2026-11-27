package com.doppelganger.clone.shortcut

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import com.doppelganger.clone.data.AppIconCache
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.security.PackageNameValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ShortcutHelper {

    suspend fun requestPinCloneShortcut(
        context: Context,
        app: InstalledAppInfo,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Boolean = withContext(ioDispatcher) {
        val validPkg = PackageNameValidator.requireValidPackageName(app.packageName)
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
            ?: return@withContext false
        if (!shortcutManager.isRequestPinShortcutSupported) {
            return@withContext false
        }

        val iconBitmap = runCatching {
            val rawDrawable = context.packageManager.getApplicationIcon(validPkg)
            val base = AppIconCache.drawableToBitmap(rawDrawable, sizePx = 192)
            drawCloneBadge(base)
        }.getOrNull()

        val launchIntent = Intent(context, CloneTrampolineActivity::class.java).apply {
            action = CloneTrampolineActivity.ACTION_LAUNCH_CLONE
            putExtra(CloneTrampolineActivity.EXTRA_PACKAGE_NAME, validPkg)
        }

        val builder = ShortcutInfo.Builder(context, "clone_$validPkg")
            .setShortLabel(app.displayCloneName.take(24))
            .setLongLabel(app.displayCloneName.take(48))
            .setIntent(launchIntent)

        if (iconBitmap != null) {
            builder.setIcon(Icon.createWithBitmap(iconBitmap))
        }

        runCatching {
            shortcutManager.requestPinShortcut(builder.build(), null)
        }.getOrDefault(false)
    }

    internal fun drawCloneBadge(source: Bitmap): Bitmap {
        val size = source.width.coerceAtLeast(96)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(
            Bitmap.createScaledBitmap(source, size, size, true),
            0f,
            0f,
            null
        )

        val badgeRadius = size * 0.20f
        val cx = size - badgeRadius - (size * 0.04f)
        val cy = size - badgeRadius - (size * 0.04f)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3949AB")
            style = Paint.Style.FILL
        }
        val innerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = (size * 0.03f).coerceAtLeast(2f)
        }

        canvas.drawCircle(cx, cy, badgeRadius + (size * 0.025f), borderPaint)
        canvas.drawCircle(cx, cy, badgeRadius, fillPaint)
        canvas.drawCircle(cx, cy, badgeRadius * 0.42f, innerDotPaint)
        return out
    }
}
