package com.doppelganger.clone.util

import android.content.pm.ApplicationInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
            else -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
        }
    }

    fun formatDate(epochMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
    }

    fun calculateTotalApkBytes(appInfo: ApplicationInfo): Pair<Long, Int> {
        var total = 0L
        appInfo.sourceDir?.let { path ->
            runCatching { total += File(path).length() }
        }
        val splits = appInfo.splitSourceDirs
        var splitCount = 0
        if (!splits.isNullOrEmpty()) {
            for (splitPath in splits) {
                runCatching {
                    val len = File(splitPath).length()
                    if (len > 0) {
                        total += len
                        splitCount++
                    }
                }
            }
        }
        return total to splitCount
    }
}
