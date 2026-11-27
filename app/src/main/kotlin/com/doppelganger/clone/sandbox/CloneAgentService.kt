package com.doppelganger.clone.sandbox

import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.doppelganger.clone.security.PackageNameValidator
import java.io.FileInputStream
import java.util.concurrent.TimeUnit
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
                result.add(
                    SandboxPackageState(
                        packageName = pkg,
                        label = label,
                        versionName = pkgInfo.versionName ?: "",
                        isFrozen = isHidden,
                        isSystemApp = isSystem,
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

            val installer = packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setAppPackageName(validPkg)
            }

            var sessionId = -1
            var session: android.content.pm.PackageInstaller.Session? = null
            return try {
                sessionId = installer.createSession(params)
                val latch = InstallStatusReceiver.registerSession(sessionId)
                session = installer.openSession(sessionId)

                for (i in apkFds.indices) {
                    val safeName = apkNames[i].substringAfterLast('/').substringAfterLast('\\')
                        .ifBlank { "split_$i.apk" }
                    val fd = apkFds[i]
                    session.openWrite(safeName, 0L, -1L).use { out ->
                        FileInputStream(fd.fileDescriptor).use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                        session.fsync(out)
                    }
                }

                // Explicit target component required for FLAG_MUTABLE PendingIntent per android-intent-security
                val callbackIntent = Intent().apply {
                    component = ComponentName(this@CloneAgentService, InstallStatusReceiver::class.java)
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    this@CloneAgentService,
                    sessionId,
                    callbackIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )

                session.commit(pendingIntent.intentSender)
                session.close()
                session = null

                val completed = latch.await(45L, TimeUnit.SECONDS)
                val outcome = InstallStatusReceiver.consumeOutcome(sessionId)
                when {
                    completed && outcome?.status == android.content.pm.PackageInstaller.STATUS_SUCCESS -> {
                        runCatching { dpm.setApplicationHidden(admin, validPkg, false) }
                        0
                    }
                    completed && outcome?.status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        sessionId
                    }
                    else -> {
                        Log.w(TAG, "cloneFromApks failed for $validPkg: outcome=$outcome")
                        -1
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "cloneFromApks exception for $validPkg", t)
                runCatching { session?.abandon() }
                if (sessionId >= 0) {
                    InstallStatusReceiver.consumeOutcome(sessionId)
                    InstallStatusReceiver.consumeConfirmIntent(sessionId)
                    runCatching { installer.abandonSession(sessionId) }
                }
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
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            if (validPkg == this@CloneAgentService.packageName) return false
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            val pm = packageManager

            val appInfo = runCatching {
                pm.getApplicationInfo(validPkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }.getOrNull() ?: return false

            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem) {
                return runCatching { dpm.setApplicationHidden(admin, validPkg, true) }
                    .getOrDefault(false)
            }

            // Ensure unhidden before triggering PackageInstaller.uninstall
            if (dpm.isApplicationHidden(admin, validPkg)) {
                dpm.setApplicationHidden(admin, validPkg, false)
            }

            // Explicit target component required for FLAG_MUTABLE PendingIntent per android-intent-security
            val callbackIntent = Intent().apply {
                component = ComponentName(this@CloneAgentService, UninstallStatusReceiver::class.java)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                this@CloneAgentService,
                validPkg.hashCode(),
                callbackIntent,
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return runCatching {
                pm.packageInstaller.uninstall(validPkg, pendingIntent.intentSender)
                true
            }.onFailure {
                Log.e(TAG, "Failed to uninstall cloned package: $validPkg", it)
            }.getOrDefault(false)
        }

        override fun openAppDetails(packageName: String?): Boolean {
            enforceTrustedCrossProfileCaller()
            val validPkg = PackageNameValidator.requireValidPackageName(packageName)
            val dpm = requireProfileOwnerDpm()
            val admin = CloneAdminReceiver.getComponentName(this@CloneAgentService)
            if (dpm.isApplicationHidden(admin, validPkg)) {
                dpm.setApplicationHidden(admin, validPkg, false)
            }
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
        const val PERMISSION_CROSS_PROFILE_IPC =
            "com.doppelganger.clone.permission.CROSS_PROFILE_IPC"
        val IGNORED_INFRA_PACKAGES = setOf(
            "com.google.android.apps.work.clouddpc",
            "com.android.cli.interact.instrumentation",
        )
    }
}
