package com.doppelganger.clone.model

import android.os.UserHandle
import kotlinx.serialization.Serializable

@Serializable
enum class PrivacyPreset(val code: Int, val displayName: String) {
    OFF(0, "Off"),
    STANDARD(1, "Standard"),
    STRICT(2, "Strict");

    companion object {
        fun fromCode(code: Int): PrivacyPreset? = entries.firstOrNull { it.code == code }
    }
}

@Serializable
data class CloneMetadata(
    val packageName: String,
    val customLabel: String? = null,
    val createdEpochMs: Long = System.currentTimeMillis(),
    val label: String? = null,
    val versionName: String = "",
    val isSystemApp: Boolean = false,
    val isFrozen: Boolean = false,
    val privacyPreset: PrivacyPreset = PrivacyPreset.OFF,
    val lastDataResetEpochMs: Long? = null,
    val appLocale: String? = null,
)

@Serializable
data class CloneMetadataFile(
    val schemaVersion: Int = 2,
    val items: List<CloneMetadata> = emptyList(),
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val totalApkBytes: Long,
    val splitCount: Int,
    val isSystemApp: Boolean,
    val isInstalledInPersonal: Boolean,
    val isClonedInSandbox: Boolean,
    val isFrozenInSandbox: Boolean,
    val customCloneLabel: String? = null,
    val cloneCreatedEpochMs: Long? = null,
    val isSandboxStateKnown: Boolean = true,
    val isSandboxPaused: Boolean = false,
    val privacyPreset: PrivacyPreset = PrivacyPreset.OFF,
    val lastDataResetEpochMs: Long? = null,
    val appLocale: String? = null,
) {
    val displayCloneName: String
        get() = customCloneLabel?.takeIf { it.isNotBlank() } ?: "$label (Clone)"

    val cloneMeta: String = buildString {
        append(packageName)
        if (totalApkBytes > 0L) {
            append(" • ${com.doppelganger.clone.util.FormatUtils.formatBytes(totalApkBytes)}")
        }
        if (splitCount > 0) {
            append(" ($splitCount splits)")
        }
    }

    val rowSubtitle: String = buildString {
        append(packageName)
        if (versionName.isNotBlank()) append(" • v$versionName")
        if (totalApkBytes > 0L) {
            append(" • ${com.doppelganger.clone.util.FormatUtils.formatBytes(totalApkBytes)}")
        }
        if (splitCount > 0) append(" • +$splitCount splits")
    }
}

enum class AppFilter {
    ALL,
    CLONED,
    FROZEN,
    USER,
    SYSTEM,
}

enum class AppSort {
    NAME_ASC,
    SIZE_DESC,
}

enum class ThemeMode(val storageValue: String, val displayName: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

sealed interface SandboxState {
    data object Checking : SandboxState
    data class NotSupported(val reason: String) : SandboxState
    data object ForeignWorkProfileExists : SandboxState
    data object NotProvisioned : SandboxState
    data class NeedsCrossProfileConsent(val workUser: UserHandle) : SandboxState
    data class Provisioned(
        val workUser: UserHandle,
        val isConnected: Boolean,
        val isQuietModeEnabled: Boolean,
        val canToggleQuietMode: Boolean,
    ) : SandboxState
}
