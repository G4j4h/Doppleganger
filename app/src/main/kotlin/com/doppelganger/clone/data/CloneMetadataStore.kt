package com.doppelganger.clone.data

import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.CloneMetadataFile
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
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return@withContext
        mutex.withLock {
            val current = readLocked().associateBy { it.packageName }.toMutableMap()
            val existing = current[packageName]
            current[packageName] = (existing ?: CloneMetadata(packageName = packageName))
                .copy(customLabel = trimmed)
            writeAtomicallyLocked(current.values.toList())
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
            writeAtomicallyLocked(emptyList())
        }
    }

    private fun readLocked(): List<CloneMetadata> {
        if (storeFile.exists()) {
            return runCatching {
                val raw = storeFile.readText(StandardCharsets.UTF_8)
                if (raw.isBlank()) emptyList()
                else json.decodeFromString(CloneMetadataFile.serializer(), raw)
                    .items
                    .filter { PackageNameValidator.isValidPackageName(it.packageName) }
            }.getOrDefault(emptyList())
        }

        if (legacyFile.exists()) {
            val migrated = migrateLegacyV1(legacyFile)
            writeAtomicallyLocked(migrated)
            legacyFile.delete()
            return migrated
        }

        return emptyList()
    }

    private fun migrateLegacyV1(file: File): List<CloneMetadata> {
        return runCatching {
            val raw = file.readText(StandardCharsets.UTF_8)
            val element = json.parseToJsonElement(raw)
            if (element !is JsonArray) return emptyList()
            element.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val pkg = obj["package"]?.jsonPrimitive?.content ?: return@mapNotNull null
                if (!PackageNameValidator.isValidPackageName(pkg)) return@mapNotNull null
                val label = obj["name"]?.jsonPrimitive?.content
                CloneMetadata(packageName = pkg, customLabel = label)
            }
        }.getOrDefault(emptyList())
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
