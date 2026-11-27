package com.doppelganger.clone.provider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import com.doppelganger.clone.data.ApkExporter
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApkExporterAndProviderTest {

    private lateinit var context: Context
    private lateinit var provider: ApkProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val info = ProviderInfo().apply {
            authority = ApkProvider.AUTHORITY
            exported = false
            grantUriPermissions = true
        }
        provider = Robolectric.buildContentProvider(ApkProvider::class.java)
            .create(info)
            .get()
    }

    @Test
    fun `exports single APK and serves exact projection columns`() {
        val fakeBase = File(context.cacheDir, "fake_base.apk").apply {
            writeBytes(ByteArray(2048) { 0x42 })
        }
        val appInfo = ApplicationInfo().apply {
            packageName = "com.example.single"
            sourceDir = fakeBase.absolutePath
            splitSourceDirs = null
        }

        val exporter = ApkExporter(context)
        val result = exporter.exportApplicationInfo(appInfo)

        assertFalse(result.isSplitBundle)
        assertEquals(ApkProvider.MIME_APK, provider.getType(result.uri))

        provider.query(
            result.uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null
        ).use { cursor ->
            assertNotNull(cursor)
            assertEquals(1, cursor!!.columnCount)
            assertEquals(OpenableColumns.SIZE, cursor.getColumnName(0))
            assertTrue(cursor.moveToFirst())
            assertEquals(2048L, cursor.getLong(0))
        }
    }

    @Test
    fun `bundles split APKs into valid apks zip archive`() {
        val baseApk = File(context.cacheDir, "base.apk").apply { writeText("BASE_APK_DATA") }
        val splitArm = File(context.cacheDir, "split_config.arm64_v8a.apk").apply { writeText("ARM64_SPLIT") }
        val splitDpi = File(context.cacheDir, "split_config.xxhdpi.apk").apply { writeText("XXHDPI_SPLIT") }

        val appInfo = ApplicationInfo().apply {
            packageName = "com.example.bundled"
            sourceDir = baseApk.absolutePath
            splitSourceDirs = arrayOf(splitArm.absolutePath, splitDpi.absolutePath)
        }

        val exporter = ApkExporter(context)
        val result = exporter.exportApplicationInfo(appInfo)

        assertTrue(result.isSplitBundle)
        assertEquals("com.example.bundled.apks", result.fileName)
        assertEquals(ApkProvider.MIME_APKS, provider.getType(result.uri))

        val exportedFile = File(ApkProvider.getExportsDir(context), result.fileName)
        ZipFile(exportedFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertEquals(
                setOf("base.apk", "split_config.arm64_v8a.apk", "split_config.xxhdpi.apk"),
                names
            )
        }
    }

    @Test
    fun `blocks write mode and path traversal URIs`() {
        val fakeBase = File(context.cacheDir, "ro_test.apk").apply { writeText("APK") }
        val appInfo = ApplicationInfo().apply {
            packageName = "com.example.readonly"
            sourceDir = fakeBase.absolutePath
        }
        val exported = ApkExporter(context).exportApplicationInfo(appInfo)

        assertThrows(SecurityException::class.java) {
            provider.openFile(exported.uri, "w")
        }

        val traversalUri = Uri.parse("content://${ApkProvider.AUTHORITY}/exports/..%2Fsecret.apk")
        assertNull(provider.getType(traversalUri))
        assertNull(provider.query(traversalUri, null, null, null, null))
    }
}
