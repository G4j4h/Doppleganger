package com.doppelganger.clone.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.sandbox.CloneSandboxManager
import com.doppelganger.clone.sandbox.SandboxPackageState
import com.doppelganger.clone.util.FormatUtils
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AppCatalogDataSource {
    suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo>
}

class AndroidAppCatalogRepository(
    private val context: Context,
    private val metadataRepo: CloneMetadataRepository,
    private val sandboxManager: CloneSandboxManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppCatalogDataSource {

    override suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo> =
        withContext(ioDispatcher) {
            val pm = context.packageManager
            val metadataMap: Map<String, CloneMetadata> = metadataRepo.loadAll()

            val sandboxPackages: Map<String, SandboxPackageState> = when (sandboxState) {
                is SandboxState.Provisioned -> {
                    if (!sandboxState.isQuietModeEnabled && sandboxState.isConnected) {
                        sandboxManager.listSandboxPackages()
                    } else {
                        emptyMap()
                    }
                }
                else -> emptyMap()
            }

            val isQuietProvisioned =
                (sandboxState as? SandboxState.Provisioned)?.isQuietModeEnabled == true

            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            val seenPersonal = HashSet<String>(resolved.size)
            val out = ArrayList<InstalledAppInfo>(resolved.size + sandboxPackages.size)

            for (info in resolved) {
                val ai = info.activityInfo?.applicationInfo ?: continue
                val pkg = ai.packageName
                if (pkg == context.packageName ||
                    pkg in com.doppelganger.clone.sandbox.CloneAgentService.IGNORED_INFRA_PACKAGES ||
                    !seenPersonal.add(pkg)
                ) continue

                val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
                val version = runCatching { pm.getPackageInfo(pkg, 0).versionName ?: "" }
                    .getOrDefault("")
                val (totalBytes, splitCount) = FormatUtils.calculateTotalApkBytes(ai)
                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0

                val meta = metadataMap[pkg]
                val sandboxEntry = sandboxPackages[pkg]

                // Show as cloned if explicitly tracked by user metadata OR if it's a user-installed
                // package inside the work sandbox (preloaded system apps in User 10 only appear as
                // clones once the user explicitly clones them).
                val isCloned = when {
                    sandboxEntry != null -> !sandboxEntry.isSystemApp || meta != null
                    isQuietProvisioned -> meta != null
                    sandboxState !is SandboxState.Provisioned -> meta != null
                    else -> false
                }
                val isFrozen = when {
                    sandboxEntry != null -> sandboxEntry.isFrozen
                    isQuietProvisioned && isCloned -> true
                    else -> false
                }

                out.add(
                    InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        versionName = version,
                        totalApkBytes = totalBytes,
                        splitCount = splitCount,
                        isSystemApp = isSystem,
                        isInstalledInPersonal = true,
                        isClonedInSandbox = isCloned,
                        isFrozenInSandbox = isFrozen,
                        customCloneLabel = meta?.customLabel,
                        cloneCreatedEpochMs = meta?.createdEpochMs,
                    )
                )
            }

            // Include sandbox-only apps (cloned into Work Profile, then uninstalled from Personal)
            for ((pkg, sandboxEntry) in sandboxPackages) {
                if (pkg in seenPersonal || pkg == context.packageName) continue
                val meta = metadataMap[pkg]
                if (sandboxEntry.isSystemApp && meta == null) continue
                out.add(
                    InstalledAppInfo(
                        packageName = pkg,
                        label = sandboxEntry.label,
                        versionName = sandboxEntry.versionName,
                        totalApkBytes = 0L,
                        splitCount = 0,
                        isSystemApp = sandboxEntry.isSystemApp,
                        isInstalledInPersonal = false,
                        isClonedInSandbox = true,
                        isFrozenInSandbox = sandboxEntry.isFrozen,
                        customCloneLabel = meta?.customLabel,
                        cloneCreatedEpochMs = meta?.createdEpochMs,
                    )
                )
            }

            out.sortedBy { it.label.lowercase(Locale.ROOT) }
        }
}
