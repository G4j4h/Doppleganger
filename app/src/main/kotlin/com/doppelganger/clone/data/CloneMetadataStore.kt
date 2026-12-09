package com.doppelganger.clone.data

import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.CloneMetadataFile
import com.doppelganger.clone.security.CloneLabelSanitizer
import com.doppelganger.clone.security.PackageNameValidator
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

interface CloneMetadataRepository {
    suspend fun loadAll(): Map<String, CloneMetadata>
    suspend fun upsert(metadata: CloneMetadata)
    suspend fun rename(packageName: String, newLabel: String)
    suspend fun updateShortcutStyle(
        packageName: String,
        label: String?,
        badgeColorKey: String?,
        badgeChar: String?,
    ): Boolean = false
    suspend fun remove(packageName: String)
    suspend fun clearAll()
}

class FileCloneMetadataStore(
    private val storageDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CloneMetadataRepository {

    private val mutex = Mutex()
    private val storeFile = File(storageDir, FILE_V2)
    private val legacyFile = File(storageDir, FILE_LEGACY_V1)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    override suspend fun loadAll(): Map<String, CloneMetadata> = withContext(ioDispatcher) {
        mutex.withLock {
            readLocked().associateBy { it.packageName }
        }
    }

    override suspend fun upsert(metadata: CloneMetadata) = withContext(ioDispatcher) {
        PackageNameValidator.requireValidPackageName(metadata.packageName)
        mutex.withLock {
            val current = readLocked().associateBy { it.packageName }.toMutableMap()
            current[metadata.packageName] = metadata
            writeAtomicallyLocked(current.values.toList())
        }
    }

    override suspend fun rename(packageName: String, newLabel: String) = withContext(ioDispatcher) {
        PackageNameValidator.requireValidPackageName(packageName)
        val sanitized = CloneLabelSanitizer.label(newLabel) ?: return@withContext
        mutex.withLock {
            val current = readLocked().associateBy { it.packageName }.toMutableMap()
            val existing = current[packageName]
            current[packageName] = (existing ?: CloneMetadata(packageName = packageName))
                .copy(customLabel = sanitized)
            writeAtomicallyLocked(current.values.toList())
        }
    }

    override suspend fun updateShortcutStyle(
        packageName: String,
        label: String?,
        badgeColorKey: String?,
        badgeChar: String?,
    ): Boolean = withContext(ioDispatcher) {
        PackageNameValidator.requireValidPackageName(packageName)
        val sanitizedLabel = CloneLabelSanitizer.ellipsizedLabel(label)
        val sanitizedColor = badgeColorKey?.let { BadgeColor.fromKey(it).key }
        val sanitizedChar = CloneLabelSanitizer.badgeChar(badgeChar)
        mutex.withLock {
            val current = readLocked().associateBy { it.packageName }.toMutableMap()
            val existing = current[packageName] ?: return@withContext false
            // The shortcut label is stored apart from customLabel, which is the clone name shown in the app.
            current[packageName] = existing.copy(
                shortcutLabel = sanitizedLabel,
                badgeColorKey = sanitizedColor,
                badgeChar = sanitizedChar,
            )
            writeAtomicallyLocked(current.values.toList())
            true
        }
    }

    override suspend fun remove(packageName: String) = withContext(ioDispatcher) {
        mutex.withLock {
            val filtered = readLocked().filterNot { it.packageName == packageName }
            writeAtomicallyLocked(filtered)
        }
    }

    override suspend fun clearAll() = withContext(ioDispatcher) {
        mutex.withLock {
            readLocked() // Never erase an unreadable store, even through an explicit reset.
            writeAtomicallyLocked(emptyList())
        }
    }

    private fun readLocked(): List<CloneMetadata> {
        if (storeFile.exists()) {
            return readOrThrow(storeFile) {
                val raw = storeFile.readText(StandardCharsets.UTF_8)
                val parsed = json.decodeFromString(CloneMetadataFile.serializer(), raw)
                require(parsed.schemaVersion == 2) { "Unsupported metadata schema" }
                require(parsed.items.all { PackageNameValidator.isValidPackageName(it.packageName) })
                parsed.items
            }
        }

        if (legacyFile.exists()) {
            val migrated = migrateLegacyV1(legacyFile)
            writeAtomicallyLocked(migrated)
            // Keep the original as a recovery copy; only remove the migration input after success.
            Files.move(legacyFile.toPath(), File(storageDir, "$FILE_LEGACY_V1.bak").toPath(), StandardCopyOption.REPLACE_EXISTING)
            return migrated
        }

        return emptyList()
    }

    private fun migrateLegacyV1(file: File): List<CloneMetadata> {
        return readOrThrow(file) {
            val raw = file.readText(StandardCharsets.UTF_8)
            val element = json.parseToJsonElement(raw)
            require(element is JsonArray) { "Expected legacy metadata array" }
            element.map { item ->
                val obj = item as? JsonObject ?: error("Invalid legacy record")
                val pkg = PackageNameValidator.requireValidPackageName(obj["package"]?.jsonPrimitive?.content)
                val label = obj["name"]?.jsonPrimitive?.content
                CloneMetadata(packageName = pkg, customLabel = label)
            }
        }
    }

    private fun <T> readOrThrow(file: File, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        throw java.io.IOException("Cannot read ${file.name}. Original data was preserved; restore or repair this file before editing clones.", e)
    }

    private fun writeAtomicallyLocked(items: List<CloneMetadata>) {
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }
        val tmpFile = File(storageDir, "$FILE_V2.tmp")
        val payload = json.encodeToString(
            CloneMetadataFile.serializer(),
            CloneMetadataFile(schemaVersion = 2, items = items)
        )
        tmpFile.writeText(payload, StandardCharsets.UTF_8)
        if (storeFile.exists()) {
            Files.copy(storeFile.toPath(), File(storageDir, "$FILE_V2.bak").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            Files.move(
                tmpFile.toPath(),
                storeFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            Files.move(
                tmpFile.toPath(),
                storeFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    companion object {
        const val FILE_V2 = "clones_v2.json"
        const val FILE_LEGACY_V1 = "clones.json"
    }
}
