package com.doppelganger.clone.model

import android.os.UserHandle
import kotlinx.serialization.Serializable

@Serializable
data class CloneMetadata(
    val packageName: String,
    val customLabel: String? = null,
    val createdEpochMs: Long = System.currentTimeMillis(),
    val label: String? = null,
    val versionName: String = "",
    val isSystemApp: Boolean = false,
    val isFrozen: Boolean = false,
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
