package com.doppelganger.clone.sandbox

import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.security.PackageNameValidator
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class IdentityResetStep {
    DESTROYING,
    AWAITING_PROVISION,
    REINSTALLING,
    COMPLETED,
}

@Serializable
data class ResetCloneSnapshot(
    val packageName: String,
    val label: String,
    val customLabel: String? = null,
    val isSystemApp: Boolean = false,
    val wasFrozen: Boolean = false,
    val privacyPreset: PrivacyPreset = PrivacyPreset.OFF,
    val badgeColorKey: String? = null,
    val badgeChar: String? = null,
    val appLocale: String? = null,
    val shortcutLabel: String? = null,
)

@Serializable
data class IdentityResetState(
    val step: IdentityResetStep,
    val clones: List<ResetCloneSnapshot>,
    val restoredPackages: List<String> = emptyList(),
    val waitingPackages: List<String> = emptyList(),
    val failedPackages: List<String> = emptyList(),
    val startedAtEpochMs: Long = System.currentTimeMillis(),
    val crossProfileGuard: Int = 0,
    val failedGuardBits: Int = 0,
) {
    val processedPackages: Set<String>
        get() = buildSet {
            addAll(restoredPackages)
            addAll(waitingPackages)
            addAll(failedPackages)
        }

    val remainingClones: List<ResetCloneSnapshot>
        get() {
            val done = processedPackages
            return clones.filterNot { it.packageName in done }
        }
}

/**
 * Persists an in-progress identity reset in [noBackupDir] so the flow survives process death
 * between destroying the old Work Profile, provisioning a fresh one, and reinstalling clones.
 */
class IdentityResetStore(private val noBackupDir: File) {
    private val file = File(noBackupDir, FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): IdentityResetState? {
        if (!file.exists()) return null
        return runCatching {
            val raw = file.readText(StandardCharsets.UTF_8)
            val parsed = json.decodeFromString(IdentityResetState.serializer(), raw)
            require(parsed.clones.all { PackageNameValidator.isValidPackageName(it.packageName) })
            parsed
        }.getOrNull()
    }

    fun save(state: IdentityResetState) {
        require(state.clones.all { PackageNameValidator.isValidPackageName(it.packageName) })
        if (!noBackupDir.exists()) {
            noBackupDir.mkdirs()
        }
        val tmp = File(noBackupDir, "$FILE_NAME.tmp")
        tmp.writeText(json.encodeToString(IdentityResetState.serializer(), state), StandardCharsets.UTF_8)
        try {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    fun clear() {
        runCatching { file.delete() }
        runCatching { File(noBackupDir, "$FILE_NAME.tmp").delete() }
    }

    companion object {
        const val FILE_NAME = "identity-reset-state.json"
    }
}
