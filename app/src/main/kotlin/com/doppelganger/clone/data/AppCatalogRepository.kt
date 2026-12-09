package com.doppelganger.clone.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.doppelganger.clone.model.BadgeColor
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface AppCatalogDataSource {
    suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo>
}

class AndroidAppCatalogRepository(
    private val context: Context,
    private val metadataRepo: CloneMetadataRepository,
    private val sandboxManager: CloneSandboxManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppCatalogDataSource {
    private val catalogMutex = Mutex()

    override suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo> =
        withContext(ioDispatcher) {
            catalogMutex.withLock {
                val pm = context.packageManager
                val metadataMap = metadataRepo.loadAll().toMutableMap()
                var sandboxKnown = false

                val sandboxPackages: Map<String, SandboxPackageState> = when (sandboxState) {
                    is SandboxState.Provisioned -> {
                        if (!sandboxState.isQuietModeEnabled && sandboxState.isConnected) {
                            try {
                                sandboxManager.listSandboxPackages().also { sandboxKnown = true }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyMap()
                            }
                        } else {
                            emptyMap()
                        }
                    }
                    else -> emptyMap()
                }

                val isQuietProvisioned =
                    (sandboxState as? SandboxState.Provisioned)?.isQuietModeEnabled == true

                // Persist a last-known snapshot, including Work-only apps, for paused/offline browsing.
                for ((pkg, entry) in sandboxPackages) {
                    val previous = metadataMap[pkg]
                    if (entry.isSystemApp && previous == null) continue
                    val updated = (previous ?: CloneMetadata(pkg)).copy(
                        label = entry.label,
                        versionName = entry.versionName,
                        isSystemApp = entry.isSystemApp,
                        isFrozen = entry.isFrozen,
                        apkBytes = entry.apkBytes.takeIf { it > 0L } ?: (previous?.apkBytes ?: 0L),
                        splitCount = if (entry.apkBytes > 0L) entry.splitCount else (previous?.splitCount ?: 0),
                    )
                    if (updated != previous) metadataRepo.upsert(updated)
                    metadataMap[pkg] = updated
                }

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
                        !sandboxKnown -> meta != null
                        else -> false
                    }
                    val isFrozen = when {
                        sandboxEntry != null -> sandboxEntry.isFrozen
                        else -> meta?.isFrozen ?: false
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
                            shortcutLabel = meta?.shortcutLabel,
                            cloneCreatedEpochMs = meta?.createdEpochMs,
                            isSandboxStateKnown = sandboxKnown,
                            isSandboxPaused = isQuietProvisioned,
                            privacyPreset = meta?.privacyPreset ?: com.doppelganger.clone.model.PrivacyPreset.OFF,
                            lastDataResetEpochMs = meta?.lastDataResetEpochMs,
                            appLocale = meta?.appLocale,
                            badgeColor = BadgeColor.fromKey(meta?.badgeColorKey),
                            badgeChar = meta?.badgeChar ?: "2",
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
                            totalApkBytes = sandboxEntry.apkBytes,
                            splitCount = sandboxEntry.splitCount,
                            isSystemApp = sandboxEntry.isSystemApp,
                            isInstalledInPersonal = false,
                            isClonedInSandbox = true,
                            isFrozenInSandbox = sandboxEntry.isFrozen,
                            customCloneLabel = meta?.customLabel,
                            shortcutLabel = meta?.shortcutLabel,
                            cloneCreatedEpochMs = meta?.createdEpochMs,
                            privacyPreset = meta?.privacyPreset ?: com.doppelganger.clone.model.PrivacyPreset.OFF,
                            lastDataResetEpochMs = meta?.lastDataResetEpochMs,
                            appLocale = meta?.appLocale,
                            badgeColor = BadgeColor.fromKey(meta?.badgeColorKey),
                            badgeChar = meta?.badgeChar ?: "2",
                        )
                    )
                }

                if (!sandboxKnown) {
                    for ((pkg, meta) in metadataMap) {
                        if (pkg in seenPersonal || pkg == context.packageName) continue
                        out.add(InstalledAppInfo(
                            packageName = pkg, label = meta.label ?: pkg, versionName = meta.versionName,
                            totalApkBytes = meta.apkBytes, splitCount = meta.splitCount, isSystemApp = meta.isSystemApp,
                            isInstalledInPersonal = false, isClonedInSandbox = true,
                            isFrozenInSandbox = meta.isFrozen, customCloneLabel = meta.customLabel,
                            shortcutLabel = meta.shortcutLabel,
                            cloneCreatedEpochMs = meta.createdEpochMs, isSandboxStateKnown = false,
                            isSandboxPaused = isQuietProvisioned,
                            privacyPreset = meta.privacyPreset,
                            lastDataResetEpochMs = meta.lastDataResetEpochMs,
                            appLocale = meta.appLocale,
                            badgeColor = BadgeColor.fromKey(meta.badgeColorKey),
                            badgeChar = meta.badgeChar ?: "2",
                        ))
                    }
                }

                out.sortedBy { it.label.lowercase(Locale.ROOT) }
            }
        }
}
