package com.doppelganger.clone.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.doppelganger.clone.security.PackageNameValidator
import java.io.File
import java.io.FileNotFoundException

/**
 * Hardened read-only ContentProvider serving exported .apk and .apks archives
 * strictly from the scoped /exports/ subpath.
 */
class ApkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? {
        val name = resolveValidatedName(uri) ?: return null
        return when {
            name.endsWith(".apks", ignoreCase = true) -> MIME_APKS
            name.endsWith(".apk", ignoreCase = true) -> MIME_APK
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("ApkProvider is strictly read-only")
        }
        val target = resolveSafeExportFile(uri)
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val target = try {
            resolveSafeExportFile(uri)
        } catch (_: Exception) {
            return null
        }

        val requestedColumns = if (projection.isNullOrEmpty()) {
            ALLOWED_COLUMNS
        } else {
            projection.filter { it in ALLOWED_COLUMNS }.toTypedArray()
        }

        val cursor = MatrixCursor(requestedColumns, 1)
        val row: Array<Any?> = requestedColumns.map<String, Any?> { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> target.name
                OpenableColumns.SIZE -> target.length()
                else -> null
            }
        }.toTypedArray<Any?>()
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri =
        throw UnsupportedOperationException("ApkProvider is read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("ApkProvider is read-only")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("ApkProvider is read-only")

    private fun resolveValidatedName(uri: Uri): String? {
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != SUBPATH_EXPORTS) return null
        val fileName = segments[1]
        if (!PackageNameValidator.isValidExportFileName(fileName)) return null
        return fileName
    }

    private fun resolveSafeExportFile(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val fileName = resolveValidatedName(uri)
            ?: throw FileNotFoundException("Invalid export URI path")
        val exportsDir = getExportsDir(ctx)
        val canonicalDir = exportsDir.canonicalFile
        val target = File(canonicalDir, fileName).canonicalFile
        if (target.parentFile != canonicalDir) {
            throw SecurityException("Path traversal blocked")
        }
        if (!target.isFile || !target.exists()) {
            throw FileNotFoundException("Exported file not found: $fileName")
        }
        return target
    }

    companion object {
        const val AUTHORITY = "com.doppelganger.clone.apkprovider"
        const val SUBPATH_EXPORTS = "exports"
        const val MIME_APK = "application/vnd.android.package-archive"
        const val MIME_APKS = "application/zip"

        private val ALLOWED_COLUMNS = arrayOf(
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE
        )

        fun getExportsDir(context: Context): File {
            val base = context.getExternalFilesDir(SUBPATH_EXPORTS)
                ?: File(context.cacheDir, SUBPATH_EXPORTS)
            if (!base.exists()) {
                base.mkdirs()
            }
            return base
        }

        fun buildExportUri(fileName: String): Uri {
            require(PackageNameValidator.isValidExportFileName(fileName)) {
                "Invalid export file name: $fileName"
            }
            return Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(SUBPATH_EXPORTS)
                .appendPath(fileName)
                .build()
        }
    }
}
