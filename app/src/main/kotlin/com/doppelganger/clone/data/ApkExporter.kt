package com.doppelganger.clone.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import com.doppelganger.clone.provider.ApkProvider
import com.doppelganger.clone.security.PackageNameValidator
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ExportResult(
    val uri: Uri,
    val fileName: String,
    val totalBytes: Long,
    val mimeType: String,
    val isSplitBundle: Boolean,
)

class ApkExporter(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun exportPackage(packageName: String): Result<ExportResult> =
        withContext(ioDispatcher) {
            runCatching {
                PackageNameValidator.requireValidPackageName(packageName)
                val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
                exportApplicationInfo(appInfo)
            }
        }

    internal fun exportApplicationInfo(appInfo: ApplicationInfo): ExportResult {
        val pkg = PackageNameValidator.requireValidPackageName(appInfo.packageName)
        val baseApk = File(requireNotNull(appInfo.sourceDir) { "Missing base APK path" })
        require(baseApk.isFile) { "Base APK not readable: ${baseApk.path}" }

        val splitFiles = appInfo.splitSourceDirs
            ?.map { File(it) }
            ?.filter { it.isFile }
            .orEmpty()

        val exportsDir = ApkProvider.getExportsDir(context)
        pruneStaleExports(exportsDir)

        return if (splitFiles.isEmpty()) {
            val fileName = "$pkg.apk"
            val dest = File(exportsDir, fileName)
            copySingleFile(baseApk, dest)
            ExportResult(
                uri = ApkProvider.buildExportUri(fileName),
                fileName = fileName,
                totalBytes = dest.length(),
                mimeType = ApkProvider.MIME_APK,
                isSplitBundle = false,
            )
        } else {
            val fileName = "$pkg.apks"
            val dest = File(exportsDir, fileName)
            bundleSplitApks(baseApk, splitFiles, dest)
            ExportResult(
                uri = ApkProvider.buildExportUri(fileName),
                fileName = fileName,
                totalBytes = dest.length(),
                mimeType = ApkProvider.MIME_APKS,
                isSplitBundle = true,
            )
        }
    }

    fun buildShareChooserIntent(result: ExportResult, chooserTitle: String): Intent {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = result.mimeType
            putExtra(Intent.EXTRA_STREAM, result.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(share, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun copySingleFile(src: File, dest: File) {
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        BufferedInputStream(FileInputStream(src)).use { input ->
            BufferedOutputStream(FileOutputStream(tmp)).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
        if (dest.exists()) dest.delete()
        check(tmp.renameTo(dest)) { "Failed to finalize exported APK" }
    }

    private fun bundleSplitApks(baseApk: File, splits: List<File>, dest: File) {
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        val allFiles = listOf("base.apk" to baseApk) + splits.mapIndexed { idx, file ->
            val entryName = file.name.takeIf { it.endsWith(".apk") && it != "base.apk" }
                ?: "split_$idx.apk"
            entryName to file
        }
        val seenNames = HashSet<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { zos ->
            for ((rawName, apkFile) in allFiles) {
                val uniqueName = if (seenNames.add(rawName)) rawName else "extra_$rawName"
                zos.putNextEntry(ZipEntry(uniqueName))
                BufferedInputStream(FileInputStream(apkFile)).use { input ->
                    input.copyTo(zos, bufferSize = 32 * 1024)
                }
                zos.closeEntry()
            }
        }
        if (dest.exists()) dest.delete()
        check(tmp.renameTo(dest)) { "Failed to finalize exported APKS archive" }
    }

    private fun pruneStaleExports(exportsDir: File) {
        val cutoff = System.currentTimeMillis() - MAX_EXPORT_AGE_MS
        exportsDir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff || file.name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    companion object {
        private const val MAX_EXPORT_AGE_MS = 60L * 60L * 1000L // 1 hour
    }
}
