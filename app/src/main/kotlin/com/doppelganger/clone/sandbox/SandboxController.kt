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
import com.doppelganger.clone.model.PrivacyPreset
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

enum class ResetCloneOutcome {
    SUCCEEDED,
    WAITING_CONFIRMATION,
    FAILED,
}

interface CloneSandboxManager {
    suspend fun detectState(): SandboxState
    fun createProvisioningIntent(): Intent?
    fun createCrossProfileConsentIntent(): Intent?
    suspend fun listSandboxPackages(): Map<String, SandboxPackageState>
    suspend fun clonePackage(packageName: String): Boolean
    suspend fun clonePackageForReset(packageName: String, timeoutMs: Long = 45_000L): ResetCloneOutcome =
        if (clonePackage(packageName)) ResetCloneOutcome.SUCCEEDED else ResetCloneOutcome.FAILED
    suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean = true): Boolean
    suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Boolean
    suspend fun freezePackages(packageNames: List<String>): Int
    suspend fun removeClone(packageName: String): Boolean
    suspend fun clearCloneData(packageName: String): Boolean = false
    suspend fun setPrivacyPreset(packageName: String, preset: PrivacyPreset): Boolean = false
    suspend fun openWorkAppDetails(packageName: String): Boolean
    suspend fun openWorkAppLocaleSettings(packageName: String): Boolean = false
    suspend fun hasWorkAdsSettings(): Boolean = false
    suspend fun openWorkAdsSettings(): Boolean = false
    suspend fun getProfileAndroidId(): String? = null
    suspend fun getCrossProfileGuard(): Int? = null
    suspend fun setCrossProfileGuard(bit: Int, enabled: Boolean): Boolean = false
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

    override suspend fun listSandboxPackages(): Map<String, SandboxPackageState> {
        val packagesJson = callAgent { it.listInstalledPackagesJson() }
            ?: throw java.io.IOException("Work Sandbox is disconnected")
        return json.decodeFromString(ListSerializer(SandboxPackageState.serializer()), packagesJson)
            .associateBy { it.packageName }
    }

    override suspend fun clonePackage(packageName: String): Boolean {
        val start = callAgent { startClone(it, packageName) } ?: return false
        return when {
            start == 0 -> true
            start < 0 -> false
            else -> awaitOperation(start)
        }
    }

    override suspend fun clonePackageForReset(packageName: String, timeoutMs: Long): ResetCloneOutcome {
        val start = callAgent { startClone(it, packageName) } ?: return ResetCloneOutcome.FAILED
        return when {
            start == 0 -> ResetCloneOutcome.SUCCEEDED
            start < 0 -> ResetCloneOutcome.FAILED
            else -> awaitResetOperation(start, timeoutMs)
        }
    }

    override suspend fun clearCloneData(packageName: String): Boolean {
        if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) return false
        return withAgent(false) { it.clearCloneData(packageName) }
    }

    override suspend fun setPrivacyPreset(packageName: String, preset: PrivacyPreset): Boolean {
        if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) return false
        return withAgent(false) { it.setPrivacyPreset(packageName, preset.code) }
    }

    /** Returns 0 for immediate success, -1 for failure, or a durable operation ID to await. */
    private fun startClone(service: ICloneAgentService, packageName: String): Int {
        val appInfo = runCatching {
            appContext.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull()

        // System apps can be enabled directly without streaming APKs
        val isSystem = appInfo != null &&
            (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        if (isSystem && service.clonePackage(packageName)) return 0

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
                    if (result >= 0) return result
                } finally {
                    fds.forEach { runCatching { it.close() } }
                }
            }
        }

        return if (service.clonePackage(packageName)) 0 else -1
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

    override suspend fun removeClone(packageName: String): Boolean {
        if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) return false
        val operationId = callAgent { it.beginRemoveClone(packageName) } ?: return false
        return when {
            operationId == 0 -> true
            operationId < 0 -> false
            else -> awaitOperation(operationId)
        }
    }

    /**
     * Polls one durable operation. Each poll may reconnect to a restarted agent, but the operation
     * itself is never started again. If the agent stays unreachable the result is unknown: report
     * failure and leave the operation for the agent to finish and the next refresh to reconcile.
     */
    private suspend fun awaitOperation(operationId: Int): Boolean {
        var lastStatus: Int? = null
        var unreachablePolls = 0
        return withTimeoutOrNull(operationTimeoutMs) {
            while (true) {
                val status = callAgent { it.getOperationStatus(operationId) }
                if (status == null) {
                    if (++unreachablePolls >= MAX_UNREACHABLE_POLLS) return@withTimeoutOrNull false
                } else {
                    unreachablePolls = 0
                    when (status) {
                        PackageOperationStore.SUCCEEDED -> return@withTimeoutOrNull true
                        PackageOperationStore.FAILED -> return@withTimeoutOrNull false
                        // Prompt on each entry into this state: a restarted agent may hold a new
                        // confirmation. The bridge shows each confirmation Intent at most once.
                        PackageOperationStore.NEEDS_CONFIRMATION ->
                            if (lastStatus != PackageOperationStore.NEEDS_CONFIRMATION) startConfirmation(operationId)
                    }
                    lastStatus = status
                }
                delay(250L)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: false
    }

    private suspend fun awaitResetOperation(operationId: Int, timeoutMs: Long): ResetCloneOutcome {
        var lastStatus: Int? = null
        var sawConfirmation = false
        var unreachablePolls = 0
        val completed = withTimeoutOrNull(timeoutMs) {
            while (true) {
                val status = callAgent { it.getOperationStatus(operationId) }
                if (status == null) {
                    if (++unreachablePolls >= MAX_UNREACHABLE_POLLS) return@withTimeoutOrNull ResetCloneOutcome.FAILED
                } else {
                    unreachablePolls = 0
                    when (status) {
                        PackageOperationStore.SUCCEEDED -> return@withTimeoutOrNull ResetCloneOutcome.SUCCEEDED
                        PackageOperationStore.FAILED -> return@withTimeoutOrNull ResetCloneOutcome.FAILED
                        PackageOperationStore.NEEDS_CONFIRMATION -> {
                            sawConfirmation = true
                            if (lastStatus != PackageOperationStore.NEEDS_CONFIRMATION) startConfirmation(operationId)
                        }
                    }
                    lastStatus = status
                }
                delay(250L)
            }
            @Suppress("UNREACHABLE_CODE") ResetCloneOutcome.FAILED
        }
        return completed ?: if (sawConfirmation || lastStatus == PackageOperationStore.NEEDS_CONFIRMATION) {
            ResetCloneOutcome.WAITING_CONFIRMATION
        } else {
            ResetCloneOutcome.FAILED
        }
    }

    private fun startConfirmation(operationId: Int) {
        val bridge = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            putExtra(SandboxBridgeActivity.EXTRA_CONFIRM_INSTALL_SESSION, operationId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        runCatching { appContext.startActivity(bridge) }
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

    override suspend fun openWorkAppLocaleSettings(packageName: String): Boolean =
        withContext(ioDispatcher) {
            if (!com.doppelganger.clone.security.PackageNameValidator.isValidPackageName(packageName)) {
                return@withContext false
            }
            if (!isBridgeResolvable()) return@withContext false
            val resolvable = callAgent { it.hasAppLocaleSettings(packageName) } == true
            if (!resolvable) return@withContext false
            val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(SandboxBridgeActivity.EXTRA_APP_LOCALE_PACKAGE, packageName)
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

    override suspend fun hasWorkAdsSettings(): Boolean =
        withAgent(false) { it.hasAdsSettings() }

    override suspend fun openWorkAdsSettings(): Boolean =
        withContext(ioDispatcher) {
            if (!isBridgeResolvable()) return@withContext false
            val resolvable = callAgent { it.hasAdsSettings() } == true
            if (!resolvable) return@withContext false
            val bridgeIntent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(SandboxBridgeActivity.EXTRA_OPEN_ADS_SETTINGS, true)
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

    override suspend fun getProfileAndroidId(): String? =
        callAgent { it.profileAndroidId }?.takeIf { it.isNotBlank() }

    override suspend fun getCrossProfileGuard(): Int? =
        callAgent { it.crossProfileGuard }?.takeIf { it >= 0 }

    override suspend fun setCrossProfileGuard(bit: Int, enabled: Boolean): Boolean {
        if (CrossProfileGuard.restrictionFor(bit) == null) return false
        return withAgent(false) { it.setCrossProfileGuard(bit, enabled) }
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

    private suspend fun <T : Any> withAgent(fallback: T, block: suspend (ICloneAgentService) -> T): T =
        callAgent(block) ?: fallback

    /**
     * Runs one agent call and returns null on failure. Android stops the idle Work Profile agent and
     * freezes its process while the cached Binder can still report alive, so a DeadObjectException
     * reconnects once and repeats only this call. Agent calls that start work return an existing
     * pending operation, so the repeat does not start the same work twice.
     */
    private suspend fun <T : Any> callAgent(block: suspend (ICloneAgentService) -> T): T? = withContext(ioDispatcher) {
        repeat(2) { attempt ->
            val service = ensureConnected() ?: return@withContext null
            try {
                return@withContext block(service)
            } catch (e: CancellationException) {
                throw e
            } catch (e: android.os.DeadObjectException) {
                disconnect()
                if (attempt == 0) android.util.Log.i("SandboxController", "Agent Binder is stale; reconnecting")
                else android.util.Log.w("SandboxController", "Agent Binder died again after reconnect", e)
            } catch (e: Exception) {
                android.util.Log.w("SandboxController", "Agent operation failed", e)
                disconnect()
                return@withContext null
            }
        }
        null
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
                                    require(stub.getProtocolVersion() == CloneAgentService.PROTOCOL_VERSION) {
                                        "Update Doppelganger in both profiles"
                                    }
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
        /** Consecutive failed reconnects (up to 5 s each) before an await gives up. */
        private const val MAX_UNREACHABLE_POLLS = 3
        const val PERMISSION_MODIFY_QUIET_MODE = "android.permission.MODIFY_QUIET_MODE"
    }
}
