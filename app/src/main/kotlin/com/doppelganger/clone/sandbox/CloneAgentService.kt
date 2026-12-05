package com.doppelganger.clone.sandbox

import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.security.PackageNameValidator
import com.doppelganger.clone.util.FormatUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class SandboxPackageState(
    val packageName: String,
    val label: String,
    val versionName: String,
    val isFrozen: Boolean,
    val isSystemApp: Boolean,
    val apkBytes: Long = 0L,
    val splitCount: Int = 0,
)

/**
 * Bound AIDL service running inside the Work Profile as Profile Owner.
 * Every IPC call verifies Binder.getCallingUid() != myUid() and enforces the
 * signature-level CROSS_PROFILE_IPC permission (never checkCallingOrSelfPermission).
 */
class CloneAgentService : Service() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mainHandler = Handler(Looper.getMainLooper())

    private val binder = object : ICloneAgentService.Stub() {
        override fun getProtocolVersion(): Int {
            enforceTrustedCrossProfileCaller()
            requireProfileOwnerDpm()
            return PROTOCOL_VERSION
        }

        override fun listInstalledPackagesJson(): String {
            enforceTrustedCrossProfileCaller()
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val pm = packageManager

            val packages = pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)
            val result = ArrayList<SandboxPackageState>(packages.size)

            for (pkgInfo in packages) {
                val ai = pkgInfo.applicationInfo ?: continue
                val pkg = pkgInfo.packageName
                if (pkg == packageName || pkg in IGNORED_INFRA_PACKAGES) continue
                val isInstalled = (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                val isHidden = runCatching { dpm.isApplicationHidden(admin, pkg) }.getOrDefault(false)
                if (!isInstalled && !isHidden) continue

                // Only include packages that either have a launcher activity or are hidden by us
                val hasLauncher = pm.getLaunchIntentForPackage(pkg) != null
                if (!hasLauncher && !isHidden) continue

                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
                val (apkBytes, splitCount) = FormatUtils.calculateTotalApkBytes(ai)
                result.add(
                    SandboxPackageState(
                        packageName = pkg,
                        label = label,
                        versionName = pkgInfo.versionName ?: "",
                        isFrozen = isHidden,
                        isSystemApp = isSystem,
                        apkBytes = apkBytes,
                        splitCount = splitCount,
                    )
                )
            }
            return json.encodeToString(ListSerializer(SandboxPackageState.serializer()), result)
        }

        override fun clonePackage(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            if (validPkg == this@CloneAgentService.packageName) return false

            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)

            // 1. Try affiliated installExistingPackage (works on affiliated/DO devices)
            val installed = runCatching {
                dpm.installExistingPackage(admin, validPkg)
            }.getOrDefault(false)

            if (installed) {
                runCatching { dpm.setApplicationHidden(admin, validPkg, false) }
                return true
            }

            // 2. Try enabling a preloaded system package already present in this Work Profile
            return runCatching {
                dpm.enableSystemApp(admin, validPkg)
                dpm.setApplicationHidden(admin, validPkg, false)
                packageManager.getLaunchIntentForPackage(validPkg) != null
            }.getOrDefault(false)
        }

        override fun cloneFromApks(
            packageName: String?,
            apkFds: Array<out ParcelFileDescriptor>?,
            apkNames: Array<out String>?,
        ): Int {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            if (validPkg == this@CloneAgentService.packageName) return -1
            if (apkFds.isNullOrEmpty() || apkNames.isNullOrEmpty() || apkFds.size != apkNames.size) {
                return -1
            }

            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            runCatching {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            }

            val operations = PackageOperationStore(this@CloneAgentService)
            operations.pending(validPkg, uninstall = false)?.let { pending ->
                apkFds.forEach { it.close() }
                return pending.id
            }
            val installer = packageManager.packageInstaller
            var sessionId = -1
            var operationId = -1
            return try {
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
                ).apply { setAppPackageName(validPkg) }
                sessionId = installer.createSession(params)
                val op = operations.create(validPkg, uninstall = false, sessionId = sessionId)
                operationId = op.id
                installer.openSession(sessionId).use { session ->
                    for (i in apkFds.indices) {
                        val name = apkNames[i]
                        require(com.doppelganger.clone.security.PackageNameValidator.isValidExportFileName(name) && name.endsWith(".apk"))
                        session.openWrite(name, 0L, -1L).use { out ->
                            // The stream owns its duplicate; the incoming descriptor is closed once below.
                            ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(apkFds[i].fileDescriptor)).use { input ->
                                input.copyTo(out, bufferSize = 64 * 1024)
                            }
                            session.fsync(out)
                        }
                    }
                    session.commit(operations.callback(op).intentSender)
                }
                op.id
            } catch (e: Exception) {
                Log.e(TAG, "Could not queue clone of $validPkg", e)
                if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
                if (operationId >= 0) operations.fail(operationId)
                -1
            } finally {
                apkFds.forEach { runCatching { it.close() } }
            }
        }

        override fun launchPackage(packageName: String?, autoUnfreeze: Boolean): Boolean {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)

            if (autoUnfreeze && dpm.isApplicationHidden(admin, validPkg)) {
                dpm.setApplicationHidden(admin, validPkg, false)
            }

            val launchIntent = packageManager.getLaunchIntentForPackage(validPkg) ?: return false
            launchIntent.selector = null
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            )
            return runCatching {
                startActivity(launchIntent)
                true
            }.onFailure {
                Log.e(TAG, "Failed to launch cloned app: $validPkg", it)
            }.getOrDefault(false)
        }

        override fun setPackageFrozen(packageName: String?, frozen: Boolean): Boolean {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            if (validPkg == this@CloneAgentService.packageName) return false
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            return runCatching {
                dpm.setApplicationHidden(admin, validPkg, frozen)
            }.getOrDefault(false)
        }

        override fun freezePackages(packageNames: MutableList<String>?): Int {
            enforceTrustedCrossProfileCaller()
            if (packageNames.isNullOrEmpty()) return 0
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            var count = 0
            for (pkg in packageNames) {
                if (!PackageNameValidator.isValidPackageName(pkg) || pkg == packageName) continue
                val ok = runCatching { dpm.setApplicationHidden(admin, pkg, true) }.getOrDefault(false)
                if (ok) count++
            }
            return count
        }

        override fun removeClone(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val pkg = PackageNameValidator.requireValidPackageName(packageName)
            if (pkg == this@CloneAgentService.packageName) return false
            val dpm = requireProfileOwnerDpm()
            val ai = packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            // A synchronous success here is only meaningful for hiding a system clone.
            return ai.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                dpm.setApplicationHidden(CloneAdminReceiver.getComponentName(this@CloneAgentService), pkg, true)
        }

        override fun beginRemoveClone(packageName: String?): Int {
            enforceTrustedCrossProfileCaller()
            val pkg = PackageNameValidator.requireValidPackageName(packageName)
            if (pkg == this@CloneAgentService.packageName) return -1
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val ai = packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) {
                return if (dpm.setApplicationHidden(admin, pkg, true)) 0 else -1
            }
            val operations = PackageOperationStore(this@CloneAgentService)
            operations.pending(pkg, uninstall = true)?.let { return it.id }
            val frozen = dpm.isApplicationHidden(admin, pkg)
            val op = operations.create(pkg, uninstall = true, wasFrozen = frozen)
            return try {
                if (frozen) check(dpm.setApplicationHidden(admin, pkg, false))
                dpm.setUninstallBlocked(admin, pkg, false)
                packageManager.packageInstaller.uninstall(pkg, operations.callback(op).intentSender)
                op.id
            } catch (e: Exception) {
                operations.fail(op.id)
                Log.e(TAG, "Could not queue uninstall of $pkg", e)
                -1
            }
        }

        override fun getOperationStatus(operationId: Int): Int {
            enforceTrustedCrossProfileCaller()
            requireProfileOwnerDpm()
            return PackageOperationStore(this@CloneAgentService).status(operationId)
        }

        override fun openAppDetails(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            requireProfileOwnerDpm()
            val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", validPkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (settingsIntent.resolveActivity(packageManager) == null) return false
            return runCatching {
                startActivity(settingsIntent)
                true
            }.getOrDefault(false)
        }

        override fun destroySandbox() {
            enforceTrustedCrossProfileCaller()
            val dpm = requireProfileOwnerDpm()
            mainHandler.post {
                runCatching { dpm.wipeData(0) }
            }
        }

        override fun clearCloneData(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val pkg = PackageNameValidator.requireValidPackageName(packageName)
            if (pkg == this@CloneAgentService.packageName) return false
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val wasFrozen = runCatching { dpm.isApplicationHidden(admin, pkg) }.getOrDefault(false)
            val executor = Executors.newSingleThreadExecutor()
            return try {
                if (wasFrozen) {
                    runCatching { dpm.setApplicationHidden(admin, pkg, false) }
                }
                val latch = CountDownLatch(1)
                val succeeded = AtomicBoolean(false)
                dpm.clearApplicationUserData(admin, pkg, executor) { _, ok ->
                    succeeded.set(ok)
                    latch.countDown()
                }
                latch.await(15, TimeUnit.SECONDS) && succeeded.get()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear data for $pkg", e)
                false
            } finally {
                executor.shutdown()
                if (wasFrozen) {
                    runCatching { dpm.setApplicationHidden(admin, pkg, true) }
                }
            }
        }

        override fun setPrivacyPreset(packageName: String?, presetCode: Int): Boolean {
            enforceTrustedCrossProfileCaller()
            val pkg = PackageNameValidator.requireValidPackageName(packageName)
            if (pkg == this@CloneAgentService.packageName) return false
            val preset = PrivacyPreset.fromCode(presetCode) ?: return false
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val sdkInt = Build.VERSION.SDK_INT
            val requested = runCatching {
                packageManager.getPackageInfo(
                    pkg,
                    PackageManager.GET_PERMISSIONS or PackageManager.MATCH_UNINSTALLED_PACKAGES,
                ).requestedPermissions?.toSet()
            }.getOrNull() ?: emptySet()

            val toDeny = PrivacyPermissions.permissionsFor(preset, sdkInt).intersect(requested)
            val toReset = (PrivacyPermissions.allManagedPermissions(sdkInt) - toDeny).intersect(requested)

            return runCatching {
                for (perm in toDeny) {
                    runCatching {
                        dpm.setPermissionGrantState(
                            admin,
                            pkg,
                            perm,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
                        )
                    }
                }
                for (perm in toReset) {
                    runCatching {
                        dpm.setPermissionGrantState(
                            admin,
                            pkg,
                            perm,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
                        )
                    }
                }
                true
            }.onFailure {
                Log.e(TAG, "Failed to apply privacy preset $preset for $pkg", it)
            }.getOrDefault(false)
        }

        override fun getProfileAndroidId(): String {
            enforceTrustedCrossProfileCaller()
            requireProfileOwnerDpm()
            return runCatching {
                Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: ""
            }.getOrDefault("")
        }

        override fun hasAdsSettings(): Boolean {
            enforceTrustedCrossProfileCaller()
            requireProfileOwnerDpm()
            return SandboxBridgeActivity.resolveAdsSettingsIntent(packageManager) != null
        }

        override fun hasAppLocaleSettings(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val pkg = PackageNameValidator.requireValidPackageName(packageName)
            requireProfileOwnerDpm()
            return SandboxBridgeActivity.resolveAppLocaleIntent(packageManager, pkg) != null
        }

        override fun getCrossProfileGuard(): Int {
            enforceTrustedCrossProfileCaller()
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val dpmRestrictions = runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
            val userManager = getSystemService(UserManager::class.java)
            if (dpmRestrictions == null && userManager == null) return -1
            var mask = 0
            for (bit in CrossProfileGuard.ALL_BITS) {
                val restriction = CrossProfileGuard.restrictionFor(bit) ?: continue
                if (isRestrictionActive(dpmRestrictions, userManager, restriction)) {
                    mask = mask or bit
                }
            }
            return mask
        }

        override fun setCrossProfileGuard(bit: Int, enabled: Boolean): Boolean {
            enforceTrustedCrossProfileCaller()
            val dpm = requireProfileOwnerDpm()
            val restriction = CrossProfileGuard.restrictionFor(bit) ?: return false
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val userManager = getSystemService(UserManager::class.java)
            return runCatching {
                if (enabled) {
                    dpm.addUserRestriction(admin, restriction)
                } else {
                    dpm.clearUserRestriction(admin, restriction)
                }
                val dpmRestrictions = runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
                isRestrictionActive(dpmRestrictions, userManager, restriction) == enabled
            }.onFailure {
                Log.e(TAG, "Failed to set cross-profile guard bit=$bit enabled=$enabled", it)
            }.getOrDefault(false)
        }
    }

    private fun isRestrictionActive(
        dpmRestrictions: android.os.Bundle?,
        userManager: UserManager?,
        restriction: String,
    ): Boolean {
        if (dpmRestrictions?.getBoolean(restriction, false) == true) return true
        return runCatching { userManager?.hasUserRestriction(restriction) == true }.getOrDefault(false)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun enforceTrustedCrossProfileCaller() {
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) {
            throw SecurityException("Rejected local or cleared-identity call")
        }
        enforceCallingPermission(
            PERMISSION_CROSS_PROFILE_IPC,
            "Caller lacks signature CROSS_PROFILE_IPC permission"
        )
    }

    private fun requireProfileOwnerDpm(): DevicePolicyManager {
        val dpm = getSystemService(DevicePolicyManager::class.java)
            ?: throw SecurityException("DevicePolicyManager unavailable")
        if (!dpm.isProfileOwnerApp(packageName)) {
            throw SecurityException("CloneAgentService is not active Profile Owner")
        }
        return dpm
    }

    companion object {
        private const val TAG = "CloneAgentService"
        const val PROTOCOL_VERSION = 3
        const val PERMISSION_CROSS_PROFILE_IPC =
            "com.doppelganger.clone.permission.CROSS_PROFILE_IPC"
        val IGNORED_INFRA_PACKAGES = setOf(
            "com.google.android.apps.work.clouddpc",
            "com.android.cli.interact.instrumentation",
        )
    }
}
