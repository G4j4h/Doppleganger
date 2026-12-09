package com.doppelganger.clone.data

import com.doppelganger.clone.model.CloneMetadata
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloneMetadataStoreTest {

    @Test
    fun `persists labels containing braces quotes and newlines safely`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_store_test").toFile()
        try {
            val store = FileCloneMetadataStore(tempDir)
            val trickyLabel = """Work {"chat"} [2] \ line1
line2"""
            store.upsert(
                CloneMetadata(
                    packageName = "org.telegram.messenger",
                    customLabel = trickyLabel,
                    createdEpochMs = 1700000000000L,
                )
            )

            val reloaded = FileCloneMetadataStore(tempDir).loadAll()
            val entry = reloaded["org.telegram.messenger"]
            assertNotNull(entry)
            assertEquals(trickyLabel, entry?.customLabel)
            assertEquals(1700000000000L, entry?.createdEpochMs)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `migrates legacy v1 clones json automatically`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_v1_migration").toFile()
        try {
            val legacyFile = File(tempDir, FileCloneMetadataStore.FILE_LEGACY_V1)
            legacyFile.writeText(
                """[{"id":"1","package":"com.whatsapp","name":"WhatsApp (Work)","created":"2026-11-27","apkSize":4096}]"""
            )

            val store = FileCloneMetadataStore(tempDir)
            val loaded = store.loadAll()

            assertEquals("WhatsApp (Work)", loaded["com.whatsapp"]?.customLabel)
            assertFalse("Legacy file should be removed after migration", legacyFile.exists())
            assertTrue(File(tempDir, FileCloneMetadataStore.FILE_V2).exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `rename and remove update stored records`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_ops").toFile()
        try {
            val store = FileCloneMetadataStore(tempDir)
            store.upsert(CloneMetadata(packageName = "com.discord", customLabel = "Discord 2"))
            store.rename("com.discord", "Discord Alt")
            assertEquals("Discord Alt", store.loadAll()["com.discord"]?.customLabel)

            store.remove("com.discord")
            assertTrue(store.loadAll().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `decodes v2 file without shortcut style or apk size keys with defaults and round trips new fields`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_v2_defaults").toFile()
        try {
            File(tempDir, FileCloneMetadataStore.FILE_V2).writeText(
                """{"schemaVersion":2,"items":[{"packageName":"com.example.legacy2","customLabel":"Legacy 2","createdEpochMs":42}]}"""
            )
            val store = FileCloneMetadataStore(tempDir)
            val initial = store.loadAll()["com.example.legacy2"]
            assertNotNull(initial)
            assertEquals(null, initial?.badgeColorKey)
            assertEquals(null, initial?.badgeChar)
            assertEquals(0L, initial?.apkBytes)
            assertEquals(0, initial?.splitCount)

            store.upsert(
                initial!!.copy(
                    badgeColorKey = "teal",
                    badgeChar = "W",
                    apkBytes = 12_345_678L,
                    splitCount = 3,
                )
            )
            val reloaded = FileCloneMetadataStore(tempDir).loadAll()["com.example.legacy2"]
            assertEquals("teal", reloaded?.badgeColorKey)
            assertEquals("W", reloaded?.badgeChar)
            assertEquals(12_345_678L, reloaded?.apkBytes)
            assertEquals(3, reloaded?.splitCount)

            val updated = store.updateShortcutStyle(
                packageName = "com.example.legacy2",
                label = "  Work\nLabel\u200B  ",
                badgeColorKey = "rose",
                badgeChar = "b",
            )
            assertTrue(updated)
            val styled = FileCloneMetadataStore(tempDir).loadAll()["com.example.legacy2"]
            assertEquals("WorkLabel", styled?.shortcutLabel)
            assertEquals("The clone name is a separate field", "Legacy 2", styled?.customLabel)
            assertEquals("rose", styled?.badgeColorKey)
            assertEquals("B", styled?.badgeChar)
            assertEquals(12_345_678L, styled?.apkBytes)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `updateShortcutStyle ellipsizes an over-long label, clears it with null, and never touches customLabel`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_style_label").toFile()
        try {
            val store = FileCloneMetadataStore(tempDir)
            store.upsert(CloneMetadata(packageName = "com.example.styled", customLabel = "Renamed"))

            store.updateShortcutStyle(
                packageName = "com.example.styled",
                label = "Virtual Copies Fixture Extremely Long Label Ellipsis Test",
                badgeColorKey = "teal",
                badgeChar = "W",
            )
            val long = store.loadAll().getValue("com.example.styled")
            assertEquals(48, long.shortcutLabel!!.codePointCount(0, long.shortcutLabel!!.length))
            assertTrue(long.shortcutLabel!!.endsWith("…"))
            assertEquals("Renamed", long.customLabel)

            store.updateShortcutStyle(
                packageName = "com.example.styled",
                label = null,
                badgeColorKey = "teal",
                badgeChar = "W",
            )
            val cleared = store.loadAll().getValue("com.example.styled")
            assertNull(cleared.shortcutLabel)
            assertEquals("Renamed", cleared.customLabel)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `updateShortcutStyle is a no-op when clone metadata does not exist`() = runTest {
        val tempDir = Files.createTempDirectory("doppelganger_style_noop").toFile()
        try {
            val store = FileCloneMetadataStore(tempDir)
            val updated = store.updateShortcutStyle(
                packageName = "com.example.removed",
                label = "Ghost Clone",
                badgeColorKey = "teal",
                badgeChar = "G",
            )
            assertFalse("updateShortcutStyle must return false for missing clone", updated)
            assertTrue("updateShortcutStyle must not recreate removed clone metadata", store.loadAll().isEmpty())
            assertFalse("Store file should not be written on no-op", File(tempDir, FileCloneMetadataStore.FILE_V2).exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
