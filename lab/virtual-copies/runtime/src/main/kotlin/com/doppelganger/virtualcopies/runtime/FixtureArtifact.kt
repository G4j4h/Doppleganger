package com.doppelganger.virtualcopies.runtime

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

object FixtureArtifact {
    internal const val ACTIVITY_CLASS = BuildConfig.FIXTURE_ACTIVITY_CLASS
    private const val MAX_APK_BYTES = 8 * 1024 * 1024

    fun file(context: Context): File =
        File(context.noBackupFilesDir, "fixture-${BuildConfig.FIXTURE_APK_SHA256}.apk")

    fun importFrom(context: Context, input: InputStream) {
        val destination = file(context)
        val staged = File.createTempFile("fixture-", ".apk", destination.parentFile)
        try {
            FileOutputStream(staged).use { output ->
                check(staged.setReadOnly()) { "Could not mark the fixture read-only" }
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_APK_BYTES) { "Fixture APK is too large" }
                    output.write(buffer, 0, count)
                }
            }
            verify(context, staged)
            Files.move(
                staged.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } finally {
            staged.delete()
        }
    }

    fun verifiedFile(context: Context): File = file(context).also { verify(context, it) }

    fun hasOnlyExpectedArtifact(context: Context): Boolean {
        val approved = file(context)
        val artifacts = approved.parentFile?.listFiles { _, name ->
            name.startsWith("fixture-") && name.endsWith(".apk")
        }
        return artifacts?.singleOrNull() == approved
    }

    internal fun verifiedEntry(context: Context, apk: File): ActivityInfo = verify(context, apk)

    @Suppress("DEPRECATION")
    private fun verify(context: Context, apk: File): ActivityInfo {
        require(apk.isFile && apk.length() in 1..MAX_APK_BYTES.toLong() && !apk.canWrite()) {
            "No read-only fixture APK of the expected size"
        }
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        require(digest.digest().toHex() == BuildConfig.FIXTURE_APK_SHA256) {
            "Fixture SHA-256 differs from the approved artifact"
        }

        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_ACTIVITIES
        val info = checkNotNull(context.packageManager.getPackageArchiveInfo(apk.path, flags)) {
            "Fixture package could not be read"
        }
        val signer = info.signingInfo?.apkContentsSigners?.singleOrNull()
        require(signer != null && digest.digest(signer.toByteArray()).toHex() == BuildConfig.FIXTURE_SIGNER_SHA256) {
            "Unexpected fixture signing certificate"
        }
        require(info.packageName == BuildConfig.FIXTURE_PACKAGE_NAME) { "Unexpected fixture package" }
        return checkNotNull(info.activities?.singleOrNull { it.name == ACTIVITY_CLASS && it.targetActivity == null }) {
            "The approved Activity is not declared in the fixture APK"
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") {
        (it.toInt() and 0xff).toString(16).padStart(2, '0')
    }
}
