package com.doppelganger.clone.sandbox

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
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
    private val operationTimeoutMs: Long = 600_000L,
) : CloneSandboxManager {

    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val bindMutex = Mutex()
    private val connectionGeneration = AtomicInteger()
    private val identityFile = File(appContext.noBackupFilesDir, "sandbox-profile-serial")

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

        val trusted = trustedProfile(userManager)
        if (trusted != null && userManager.isQuietModeEnabled(trusted)) {
            disconnect()
            return@withContext SandboxState.Provisioned(trusted, false, true, canToggleQuiet)
        }
        val connected = if (isBridgeResolvable()) ensureConnected() != null else false
        val verified = trustedProfile(userManager)
        if (verified != null) {
            return@withContext SandboxState.Provisioned(verified, connected, userManager.isQuietModeEnabled(verified), canToggleQuiet)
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

    override suspend fun listSandboxPackages(): Map<String, SandboxPackageState> = withContext(ioDispatcher) {
        val service = ensureConnected() ?: throw java.io.IOException("Work Sandbox is disconnected")
        json.decodeFromString(ListSerializer(SandboxPackageState.serializer()), service.listInstalledPackagesJson())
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
                        if (result > 0) return@withAgent awaitOperation(service, result)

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

    override suspend fun removeClone(packageName: String): Boolean = withAgent(false) { service ->
        if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) return@withAgent false
        when (val operationId = service.beginRemoveClone(packageName)) {
            0 -> true
            -1 -> false
            else -> awaitOperation(service, operationId)
        }
    }

    private suspend fun awaitOperation(service: ICloneAgentService, operationId: Int): Boolean {
        var prompted = false
        return withTimeoutOrNull(operationTimeoutMs) {
            while (true) {
                when (service.getOperationStatus(operationId)) {
                    PackageOperationStore.SUCCEEDED -> return@withTimeoutOrNull true
                    PackageOperationStore.FAILED -> return@withTimeoutOrNull false
                    PackageOperationStore.NEEDS_CONFIRMATION -> if (!prompted) {
                        val bridge = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                            addCategory(Intent.CATEGORY_DEFAULT)
                            putExtra(SandboxBridgeActivity.EXTRA_CONFIRM_INSTALL_SESSION, operationId)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                        }
                        appContext.startActivity(bridge)
                        prompted = true
                    }
                }
                delay(250L)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: false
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
        val target = trustedProfile(userManager) ?: return@withContext false
        if (enabled) disconnect()
        if (!userManager.requestQuietModeEnabled(enabled, target)) return@withContext false
        withTimeoutOrNull(15_000L) {
            while (userManager.isQuietModeEnabled(target) != enabled) delay(250L)
            if (!enabled) while (ensureConnected() == null) delay(250L)
            true
        } ?: false
    }

    override suspend fun destroySandbox(): Boolean = withContext(ioDispatcher) {
        val users = appContext.getSystemService(UserManager::class.java) ?: return@withContext false
        val target = trustedProfile(users) ?: return@withContext false
        if (!withAgent(false) { it.destroySandbox(); true }) return@withContext false
        val removed = withTimeoutOrNull(30_000L) {
            while (target in users.userProfiles) delay(250L)
            true
        } ?: false
        disconnect()
        if (removed) identityFile.delete()
        removed
    }

    override fun disconnect() {
        connectionGeneration.incrementAndGet()
        boundService = null
    }

    private suspend fun <T> withAgent(
        fallback: T,
        block: suspend (ICloneAgentService) -> T,
    ): T = withContext(ioDispatcher) {
        val service = ensureConnected() ?: return@withContext fallback
        try { block(service) } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("SandboxController", "Agent operation failed", e)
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

    private fun trustedProfile(users: UserManager): UserHandle? {
        val serial = runCatching { identityFile.readText().toLong() }.getOrNull() ?: return null
        return users.userProfiles.firstOrNull {
            it != Process.myUserHandle() && users.getSerialNumberForUser(it) == serial
        }
    }

    private fun authenticateCallback(): UserHandle {
        val uid = Binder.getCallingUid()
        require(uid != Process.myUid() && uid % 100000 == Process.myUid() % 100000) { "Unexpected agent UID" }
        appContext.enforceCallingPermission(CloneAgentService.PERMISSION_CROSS_PROFILE_IPC, "Untrusted agent callback")
        require(appContext.packageManager.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH)
        val user = UserHandle.getUserHandleForUid(uid)
        val users = appContext.getSystemService(UserManager::class.java) ?: error("UserManager unavailable")
        require(user != Process.myUserHandle() && user in users.userProfiles) { "Agent is not in an associated profile" }
        return user
    }

    private suspend fun ensureConnected(): ICloneAgentService? {
        boundService?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        if (!isBridgeResolvable()) return null

        return bindMutex.withLock {
            boundService?.takeIf { it.asBinder().isBinderAlive }?.let { return@withLock it }
            val generation = connectionGeneration.get()
            withTimeoutOrNull(5_000L) {
                suspendCancellableCoroutine { cont ->
                    val accepted = AtomicBoolean(false)
                    val callback = object : ICloneBridgeCallback.Stub() {
                        override fun onAgentConnected(agentBinder: IBinder?) {
                            val user = try { authenticateCallback() } catch (_: Exception) { return }
                            if (!cont.isActive || generation != connectionGeneration.get() || !accepted.compareAndSet(false, true)) return
                            val stub = agentBinder?.let { ICloneAgentService.Stub.asInterface(it) }
                            if (stub != null) {
                                try {
                                    require(stub.getProtocolVersion() == 1) { "Update Doppelganger in both profiles" }
                                    val users = appContext.getSystemService(UserManager::class.java)!!
                                    val serial = users.getSerialNumberForUser(user)
                                    require(serial >= 0)
                                    agentBinder.linkToDeath({
                                        if (boundService?.asBinder() == agentBinder) boundService = null
                                    }, 0)
                                    identityFile.writeText(serial.toString())
                                    if (generation == connectionGeneration.get() && cont.isActive) boundService = stub
                                } catch (_: Exception) {
                                    if (cont.isActive) cont.resume(null)
                                    return
                                }
                            }
                            if (cont.isActive) cont.resume(stub)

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
