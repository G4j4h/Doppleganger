package com.doppelganger.clone.data

import com.doppelganger.clone.model.CloneMetadata
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
}
