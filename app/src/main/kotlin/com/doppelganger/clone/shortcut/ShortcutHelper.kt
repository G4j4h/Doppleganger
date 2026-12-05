package com.doppelganger.clone.shortcut

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Icon
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.doppelganger.clone.data.AppIconCache
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.security.CloneLabelSanitizer
import com.doppelganger.clone.security.PackageNameValidator
import com.doppelganger.clone.ui.ShortcutSync
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ShortcutHelperSync(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ShortcutSync {
    private val appContext: Context = context.applicationContext

    override suspend fun onCloneStyleChanged(app: InstalledAppInfo) = withContext(ioDispatcher) {
        ShortcutHelper.updateIfPinned(appContext, app)
    }

    override suspend fun onClonesRemoved(packages: List<String>) = withContext(ioDispatcher) {
        ShortcutHelper.disable(
            appContext,
            packages,
            "Clone was removed from Doppelganger.",
        )
    }
}

object ShortcutHelper {

    enum class PinResult {
        REQUESTED,
        UPDATED_EXISTING,
        UPDATE_FAILED,
        UNSUPPORTED,
    }

    private const val CANVAS_SIZE = 216
    private const val SAFE_ZONE_SIZE = 144
    private const val SAFE_ZONE_OFFSET = (CANVAS_SIZE - SAFE_ZONE_SIZE) / 2 // 36
    // Centered at (108, 108), adaptive icons guarantee a circular safe zone of radius 66px.
    // Distance from (108, 108) to (139, 77) is 43.84px; + ring radius 21px = 64.84px <= 65px.
    private const val BADGE_CENTER_X = 139f
    private const val BADGE_CENTER_Y = 77f
    private const val BADGE_RADIUS = 18f
    private const val BADGE_RING_RADIUS = 21f
    private const val DANGLING_TRAILING_CHARS = "([{-–—/:;,•·"

    fun shortcutId(packageName: String): String =
        "clone_${PackageNameValidator.requireValidPackageName(packageName)}"

    fun createPinnedCallback(context: Context, packageName: String): IntentSender {
        val validPkg = PackageNameValidator.requireValidPackageName(packageName)
        val callbackIntent = Intent(context, ShortcutPinnedReceiver::class.java).apply {
            putExtra(ShortcutPinnedReceiver.EXTRA_PACKAGE_NAME, validPkg)
        }
        val requestCode = validPkg.hashCode() and 0x7FFFFFFF
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ).intentSender
    }

    fun buildShortcutInfo(
        context: Context,
        app: InstalledAppInfo,
        icon: Icon?,
    ): ShortcutInfo {
        val validPkg = PackageNameValidator.requireValidPackageName(app.packageName)
        val launchIntent = Intent(context, CloneTrampolineActivity::class.java).apply {
            action = CloneTrampolineActivity.ACTION_LAUNCH_CLONE
            putExtra(CloneTrampolineActivity.EXTRA_PACKAGE_NAME, validPkg)
        }

        val fallback = CloneLabelSanitizer.label(app.label) ?: validPkg
        val sanitizedLong = CloneLabelSanitizer.label(
            app.displayCloneName,
            CloneLabelSanitizer.MAX_LABEL_CODE_POINTS,
        ) ?: fallback.take(CloneLabelSanitizer.MAX_LABEL_CODE_POINTS)
        val sanitizedShort = formatShortLabel(
            sanitizedLong,
            CloneLabelSanitizer.MAX_SHORT_LABEL_CODE_POINTS,
        )

        val builder = ShortcutInfo.Builder(context, shortcutId(validPkg))
            .setShortLabel(sanitizedShort)
            .setLongLabel(sanitizedLong)
            .setIntent(launchIntent)

        if (icon != null) {
            builder.setIcon(icon)
        }
        return builder.build()
    }

    internal fun formatShortLabel(
        sanitizedLong: String,
        maxCodePoints: Int = CloneLabelSanitizer.MAX_SHORT_LABEL_CODE_POINTS,
    ): String {
        val cleaned = CloneLabelSanitizer.label(sanitizedLong) ?: sanitizedLong.trim()
        if (cleaned.isEmpty() || maxCodePoints <= 0) return cleaned
        if (cleaned.codePointCount(0, cleaned.length) <= maxCodePoints) return cleaned
        if (maxCodePoints == 1) {
            return String(Character.toChars(cleaned.codePointAt(0)))
        }

        val endIdx = cleaned.offsetByCodePoints(0, maxCodePoints - 1)
        var prefix = cleaned.substring(0, endIdx).trimEnd()
        // If truncation split an opening parenthesis (e.g. "App Name (Clo"), drop the incomplete group.
        val lastOpen = prefix.lastIndexOf('(')
        val lastClose = prefix.lastIndexOf(')')
        if (lastOpen > lastClose && lastOpen > 0) {
            val beforeParen = prefix.substring(0, lastOpen).trimEnd()
            if (beforeParen.isNotEmpty()) {
                prefix = beforeParen
            }
        }
        prefix = prefix.trimEnd { it.isWhitespace() || it in DANGLING_TRAILING_CHARS }
        if (prefix.isEmpty()) {
            prefix = cleaned.substring(0, endIdx).trimEnd()
        }
        return "$prefix…"
    }

    suspend fun requestPinCloneShortcut(
        context: Context,
        app: InstalledAppInfo,
        callback: IntentSender? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): PinResult = withContext(ioDispatcher) {
        val validPkg = PackageNameValidator.requireValidPackageName(app.packageName)
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
            ?: return@withContext PinResult.UNSUPPORTED
        if (!shortcutManager.isRequestPinShortcutSupported) {
            return@withContext PinResult.UNSUPPORTED
        }

        val icon = buildAdaptiveIcon(context, app, validPkg)
        val info = buildShortcutInfo(context, app, icon)
        val id = shortcutId(validPkg)

        runCatching { shortcutManager.enableShortcuts(listOf(id)) }

        val alreadyPinned = runCatching {
            shortcutManager.pinnedShortcuts.any { it.id == id }
        }.getOrDefault(false)

        if (alreadyPinned) {
            val updated = runCatching {
                shortcutManager.updateShortcuts(listOf(info))
            }.getOrDefault(false)
            return@withContext if (updated) PinResult.UPDATED_EXISTING else PinResult.UPDATE_FAILED
        }

        val requested = runCatching {
            shortcutManager.requestPinShortcut(info, callback)
        }.getOrDefault(false)
        if (requested) PinResult.REQUESTED else PinResult.UNSUPPORTED
    }

    fun updateIfPinned(context: Context, app: InstalledAppInfo) {
        if (!PackageNameValidator.isValidPackageName(app.packageName)) return
        val shortcutManager = context.getSystemService(ShortcutManager::class.java) ?: return
        val id = shortcutId(app.packageName)
        val alreadyPinned = runCatching {
            shortcutManager.pinnedShortcuts.any { it.id == id }
        }.getOrDefault(false)
        if (!alreadyPinned) return

        val icon = buildAdaptiveIcon(context, app, app.packageName)
        val info = buildShortcutInfo(context, app, icon)
        runCatching { shortcutManager.enableShortcuts(listOf(id)) }
        runCatching { shortcutManager.updateShortcuts(listOf(info)) }
    }

    fun disable(context: Context, packageNames: List<String>, message: CharSequence) {
        val ids = packageNames
            .filter { PackageNameValidator.isValidPackageName(it) }
            .map { shortcutId(it) }
            .distinct()
        if (ids.isEmpty()) return
        val shortcutManager = context.getSystemService(ShortcutManager::class.java) ?: return
        runCatching { shortcutManager.disableShortcuts(ids, message) }
    }

    internal fun cropAdaptiveViewport(adaptiveBitmap: Bitmap): Bitmap =
        Bitmap.createBitmap(
            adaptiveBitmap,
            SAFE_ZONE_OFFSET,
            SAFE_ZONE_OFFSET,
            SAFE_ZONE_SIZE,
            SAFE_ZONE_SIZE,
        )

    internal fun extractMonogramInitial(label: String): String {
        val cleaned = CloneLabelSanitizer.label(label)
        if (cleaned.isNullOrEmpty()) return "?"
        return String(Character.toChars(cleaned.codePointAt(0))).uppercase(Locale.ROOT)
    }

    private fun buildAdaptiveIcon(
        context: Context,
        app: InstalledAppInfo,
        validPkg: String,
    ): Icon {
        val sourceBitmap = runCatching {
            val rawDrawable = context.packageManager.getApplicationIcon(validPkg)
            AppIconCache.drawableToBitmap(rawDrawable, sizePx = SAFE_ZONE_SIZE)
        }.getOrNull()
        val rendered = renderShortcutBitmap(
            source = sourceBitmap,
            label = app.label.ifBlank { validPkg },
            color = app.badgeColor,
            char = app.badgeChar,
        )
        return Icon.createWithAdaptiveBitmap(rendered)
    }

    /**
     * Renders a 216x216 ARGB_8888 adaptive-icon bitmap with the app icon (or a monogram fallback)
     * inside the centered 144x144 safe zone and the clone badge positioned top-right inside the
     * safe zone, leaving the bottom-right corner clear for the launcher's OS app badge.
     */
    internal fun renderShortcutBitmap(
        source: Bitmap?,
        label: String,
        color: BadgeColor,
        char: String,
    ): Bitmap {
        val out = createBitmap(CANVAS_SIZE, CANVAS_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val safeRect = RectF(
            SAFE_ZONE_OFFSET.toFloat(),
            SAFE_ZONE_OFFSET.toFloat(),
            (SAFE_ZONE_OFFSET + SAFE_ZONE_SIZE).toFloat(),
            (SAFE_ZONE_OFFSET + SAFE_ZONE_SIZE).toFloat(),
        )

        if (source != null) {
            val scaled = if (source.width == SAFE_ZONE_SIZE && source.height == SAFE_ZONE_SIZE) {
                source
            } else {
                source.scale(SAFE_ZONE_SIZE, SAFE_ZONE_SIZE)
            }
            canvas.drawBitmap(scaled, safeRect.left, safeRect.top, null)
            if (scaled !== source) {
                scaled.recycle()
            }
        } else {
            val monogramBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFFE2E8F0.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(safeRect, 28f, 28f, monogramBg)

            val initial = extractMonogramInitial(label)
            val monogramText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFF1E293B.toInt()
                textSize = 68f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = monogramText.fontMetrics
            val textY = safeRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(initial, safeRect.centerX(), textY, monogramText)
        }

        // Top-right badge inside the circular adaptive safe zone (r <= 66px from center 108,108),
        // keeping the bottom-right quadrant empty for the launcher's OS app badge.
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            style = Paint.Style.FILL
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.argb.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(BADGE_CENTER_X, BADGE_CENTER_Y, BADGE_RING_RADIUS, ringPaint)
        canvas.drawCircle(BADGE_CENTER_X, BADGE_CENTER_Y, BADGE_RADIUS, fillPaint)

        val badgeGlyph = CloneLabelSanitizer.badgeChar(char) ?: "2"
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val badgeFm = badgeTextPaint.fontMetrics
        val badgeTextY = BADGE_CENTER_Y - (badgeFm.ascent + badgeFm.descent) / 2f
        canvas.drawText(badgeGlyph, BADGE_CENTER_X, badgeTextY, badgeTextPaint)

        return out
    }
}
