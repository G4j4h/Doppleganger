package com.doppelganger.clone.sandbox

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.core.content.ContextCompat
import com.doppelganger.clone.R
import com.doppelganger.clone.model.SandboxState
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

interface CloneSandboxManager {
    suspend fun detectState(): SandboxState
    fun createProvisioningIntent(): Intent?
    fun createCrossProfileConsentIntent(): Intent?
    suspend fun listSandboxPackages(): Map<String, SandboxPackageState>
    suspend fun clonePackage(packageName: String): Boolean
    suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean = true): Boolean
    suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Boolean
    suspend fun freezePackages(packageNames: List<String>): Int
    suspend fun removeClone(packageName: String): Boolean
    suspend fun openWorkAppDetails(packageName: String): Boolean
    suspend fun requestQuietMode(enabled: Boolean): Boolean
    suspend fun destroySandbox(): Boolean
    fun disconnect()
}

class AndroidSandboxController(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CloneSandboxManager {

    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val bindMutex = Mutex()

    @Volatile
    private var boundService: ICloneAgentService? = null

    override suspend fun detectState(): SandboxState = withContext(ioDispatcher) {
        val pm = appContext.packageManager
        if (!pm.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)) {
            return@withContext SandboxState.NotSupported(
                appContext.getString(R.string.sandbox_unsupported_device)
            )
        }

        val userManager = appContext.getSystemService(UserManager::class.java)
            ?: return@withContext SandboxState.NotSupported("UserManager unavailable")
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
            ?: return@withContext SandboxState.NotSupported("DevicePolicyManager unavailable")

        val canToggleQuiet = ContextCompat.checkSelfPermission(
            appContext,
            PERMISSION_MODIFY_QUIET_MODE
        ) == PackageManager.PERMISSION_GRANTED

        // Check if our cross-profile bridge resolves (true when Doppelganger owns an awake Work Profile)
        if (isBridgeResolvable()) {
            val secondaryHandle = findSecondaryProfile(userManager) ?: Process.myUserHandle()
            val connected = ensureConnected() != null
            return@withContext SandboxState.Provisioned(
                workUser = secondaryHandle,
                isConnected = connected,
                isQuietModeEnabled = false,
                canToggleQuietMode = canToggleQuiet,
            )
        }

        // Check if a secondary profile exists in Quiet Mode (paused)
        val quietProfile = userManager.userProfiles
            .firstOrNull { it != Process.myUserHandle() && userManager.isQuietModeEnabled(it) }
        if (quietProfile != null) {
            disconnect()
            return@withContext SandboxState.Provisioned(
                workUser = quietProfile,
                isConnected = false,
                isQuietModeEnabled = true,
                canToggleQuietMode = canToggleQuiet,
            )
        }

        val canProvision = runCatching {
            dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
        }.getOrDefault(false)

        return@withContext if (canProvision) {
            SandboxState.NotProvisioned
        } else if (userManager.userProfiles.size > 1) {
            SandboxState.ForeignWorkProfileExists
        } else {
            SandboxState.NotProvisioned
        }
    }

    override fun createProvisioningIntent(): Intent? {
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                CloneAdminReceiver.getComponentName(appContext)
            )
        }
        return if (intent.resolveActivity(appContext.packageManager) != null) intent else null
    }

    override fun createCrossProfileConsentIntent(): Intent? = null

    override suspend fun listSandboxPackages(): Map<String, SandboxPackageState> =
        withAgent(emptyMap()) { service ->
            val raw = service.listInstalledPackagesJson()
            if (raw.isBlank()) emptyMap()
            else json.decodeFromString(ListSerializer(SandboxPackageState.serializer()), raw)
                .associateBy { it.packageName }
        }

    override suspend fun clonePackage(packageName: String): Boolean =
        withAgent(false) { service ->
            val appInfo = runCatching {
                appContext.packageManager.getApplicationInfo(packageName, 0)
            }.getOrNull()

            // System apps can be enabled directly without streaming APKs
            val isSystem = appInfo != null &&
                (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem && service.clonePackage(packageName)) {
                return@withAgent true
            }

            // Stream base.apk + all split APKs into Work Profile PackageInstaller.Session
            // (works for all user-installed Play Store / sideloaded apps on BYOD Work Profiles)
            if (appInfo != null) {
                val apkFiles = buildList {
                    appInfo.sourceDir?.let { java.io.File(it) }?.takeIf { it.isFile }?.let { add(it) }
                    appInfo.splitSourceDirs?.forEach { splitPath ->
                        java.io.File(splitPath).takeIf { it.isFile }?.let { add(it) }
                    }
                }
                if (apkFiles.isNotEmpty()) {
                    val fds = ArrayList<android.os.ParcelFileDescriptor>(apkFiles.size)
                    val names = ArrayList<String>(apkFiles.size)
                    try {
                        apkFiles.forEachIndexed { idx, file ->
                            fds.add(
                                android.os.ParcelFileDescriptor.open(
                                    file,
                                    android.os.ParcelFileDescriptor.MODE_READ_ONLY
                                )
                            )
                            names.add(if (idx == 0) "base.apk" else file.name)
                        }
                        val result = service.cloneFromApks(
                            packageName,
                            fds.toTypedArray(),
                            names.toTypedArray()
                        )
                        if (result == 0) {
                            return@withAgent true
                        }
                        if (result > 0) {
                            // Launch system install confirmation from foreground Activity in User 10/11
                            // to satisfy Android 14-17 Background Activity Launch (BAL) rules.
                            val confirmBridge = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                                addCategory(Intent.CATEGORY_DEFAULT)
                                putExtra(SandboxBridgeActivity.EXTRA_CONFIRM_INSTALL_SESSION, result)
                                addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                                )
                            }
                            return@withAgent runCatching {
                                appContext.startActivity(confirmBridge)
                                true
                            }.getOrDefault(false)
                        }
                    } finally {
                        fds.forEach { runCatching { it.close() } }
                    }
                }
            }

            service.clonePackage(packageName)
        }

    override suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean): Boolean =
        withContext(ioDispatcher) {
            if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) {
                return@withContext false
            }
            if (!isBridgeResolvable()) return@withContext false
            val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(SandboxBridgeActivity.EXTRA_LAUNCH_PACKAGE, packageName)
                putExtra(SandboxBridgeActivity.EXTRA_AUTO_UNFREEZE, autoUnfreeze)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            runCatching {
                appContext.startActivity(bridgeIntent)
                true
            }.getOrDefault(false)
        }

    override suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Boolean =
        withAgent(false) { it.setPackageFrozen(packageName, frozen) }

    override suspend fun freezePackages(packageNames: List<String>): Int =
        withAgent(0) { it.freezePackages(packageNames) }

    override suspend fun removeClone(packageName: String): Boolean =
        withContext(ioDispatcher) {
            if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) {
                return@withContext false
            }
            val appInfo = runCatching {
                appContext.packageManager.getApplicationInfo(packageName, 0)
            }.getOrNull()
            val isSystem = appInfo != null &&
                (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem) {
                return@withContext withAgent(false) { it.removeClone(packageName) }
            }
            if (!isBridgeResolvable()) return@withContext false
            val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(SandboxBridgeActivity.EXTRA_UNINSTALL_PACKAGE, packageName)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            runCatching {
                appContext.startActivity(bridgeIntent)
                true
            }.getOrDefault(false)
        }

    override suspend fun openWorkAppDetails(packageName: String): Boolean =
        withContext(ioDispatcher) {
            if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) {
                return@withContext false
            }
            if (!isBridgeResolvable()) return@withContext false
            val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(SandboxBridgeActivity.EXTRA_DETAILS_PACKAGE, packageName)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            runCatching {
                appContext.startActivity(bridgeIntent)
                true
            }.getOrDefault(false)
        }

    override suspend fun requestQuietMode(enabled: Boolean): Boolean = withContext(ioDispatcher) {
        val userManager = appContext.getSystemService(UserManager::class.java) ?: return@withContext false
        val target = findSecondaryProfile(userManager) ?: return@withContext false
        if (enabled) disconnect()
        runCatching {
            userManager.requestQuietModeEnabled(enabled, target)
        }.getOrDefault(false)
    }

    override suspend fun destroySandbox(): Boolean = withContext(ioDispatcher) {
        val ok = withAgent(false) { service ->
            service.destroySandbox()
            true
        }
        disconnect()
        ok
    }

    override fun disconnect() {
        boundService = null
    }

    private suspend fun <T> withAgent(
        fallback: T,
        block: (ICloneAgentService) -> T,
    ): T = withContext(ioDispatcher) {
        val service = ensureConnected() ?: return@withContext fallback
        runCatching { block(service) }.getOrElse {
            disconnect()
            fallback
        }
    }

    private fun isBridgeResolvable(): Boolean {
        val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        return appContext.packageManager.resolveActivity(bridgeIntent, 0) != null
    }

    private fun findSecondaryProfile(userManager: UserManager): UserHandle? {
        return userManager.userProfiles.firstOrNull { it != Process.myUserHandle() }
    }

    private suspend fun ensureConnected(): ICloneAgentService? {
        boundService?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        if (!isBridgeResolvable()) return null

        return bindMutex.withLock {
            boundService?.takeIf { it.asBinder().isBinderAlive }?.let { return@withLock it }
            withTimeoutOrNull(5_000L) {
                suspendCancellableCoroutine { cont ->
                    val callback = object : ICloneBridgeCallback.Stub() {
                        override fun onAgentConnected(agentBinder: IBinder?) {
                            val stub = agentBinder?.let { ICloneAgentService.Stub.asInterface(it) }
                            if (stub != null) {
                                runCatching {
                                    agentBinder.linkToDeath({ boundService = null }, 0)
                                }
                                boundService = stub
                            }
                            if (cont.isActive) {
                                cont.resume(stub)
                            }
                        }
                    }

                    val bundle = Bundle().apply {
                        putBinder(SandboxBridgeActivity.KEY_CALLBACK_BINDER, callback.asBinder())
                    }
                    val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                        addCategory(Intent.CATEGORY_DEFAULT)
                        putExtra(SandboxBridgeActivity.EXTRA_BUNDLE, bundle)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        )
                    }

                    runCatching {
                        appContext.startActivity(bridgeIntent)
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    companion object {
        const val PERMISSION_MODIFY_QUIET_MODE = "android.permission.MODIFY_QUIET_MODE"
    }
}
