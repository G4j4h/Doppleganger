package com.doppelganger.clone.regression

import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.doppelganger.clone.data.AndroidAppCatalogRepository
import com.doppelganger.clone.data.AppCatalogDataSource
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.sandbox.AndroidSandboxController
import com.doppelganger.clone.sandbox.CloneAdminReceiver
import com.doppelganger.clone.sandbox.CloneSandboxManager
import com.doppelganger.clone.sandbox.CloneAgentService
import com.doppelganger.clone.sandbox.CrossProfileGuard
import com.doppelganger.clone.sandbox.ICloneAgentService
import com.doppelganger.clone.sandbox.ICloneBridgeCallback
import com.doppelganger.clone.sandbox.PackageOperationStore
import com.doppelganger.clone.sandbox.SandboxBridgeActivity
import com.doppelganger.clone.sandbox.SandboxPackageState
import com.doppelganger.clone.ui.DoppelgangerViewModel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUserManager
import org.robolectric.shadows.ShadowBinder

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FailurePathRegressionTest {
    private lateinit var app: Application
    private lateinit var dir: File
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var store: FileCloneMetadataStore
    private val pkg = "com.example.reviewclone"

    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        dir = Files.createTempDirectory("doppelganger-review-").toFile()
        store = FileCloneMetadataStore(dir, dispatcher)
        Dispatchers.setMain(dispatcher)
    }

    @After fun cleanup() {
        Dispatchers.resetMain()
        dir.deleteRecursively()
    }

    @Test fun pausedRemovalMustKeepMetadataUntilOsRemoval() = runTest {
        store.upsert(CloneMetadata(pkg, "Keep this label", 123L))
        val sandbox = FakeSandbox(paused = true)
        val catalog = object : AppCatalogDataSource {
            override suspend fun loadCatalog(sandboxState: SandboxState) = emptyList<InstalledAppInfo>()
        }
        val vm = DoppelgangerViewModel(catalog, store, sandbox)
        vm.removeClone(cloneRow())
        assertEquals("No OS removal was attempted", 0, sandbox.removalCalls)
        assertTrue("Metadata was deleted although the paused clone still exists", store.loadAll().containsKey(pkg))
    }

    @Test fun workOnlyCloneMustRemainVisibleWhenPaused() = runTest {
        store.upsert(CloneMetadata(pkg, "Work only", 123L))
        val sandbox = FakeSandbox(paused = true)
        val repo = AndroidAppCatalogRepository(app, store, sandbox, dispatcher)
        val rows = repo.loadCatalog(sandbox.detectState())
        assertTrue("A tracked Work-only clone disappeared from the paused catalog", rows.any { it.packageName == pkg })
    }

    @Test fun workOnlyCloneReportsApkSizeAndSplitCountFromSandboxAndOfflineCache() = runTest {
        val workOnlyPkg = "com.example.workonly.sized"
        val sandbox = object : CloneSandboxManager by FakeSandbox(paused = false) {
            override suspend fun listSandboxPackages() = mapOf(
                workOnlyPkg to SandboxPackageState(
                    packageName = workOnlyPkg,
                    label = "Work Vault",
                    versionName = "2.1",
                    isFrozen = false,
                    isSystemApp = false,
                    apkBytes = 42_000_000L,
                    splitCount = 3,
                )
            )
        }
        val repo = AndroidAppCatalogRepository(app, store, sandbox, dispatcher)
        val liveRows = repo.loadCatalog(sandbox.detectState())
        val liveRow = liveRows.first { it.packageName == workOnlyPkg }
        assertEquals(42_000_000L, liveRow.totalApkBytes)
        assertEquals(3, liveRow.splitCount)

        // When Work Profile is paused, offline catalog still shows the cached APK size & split count
        val pausedSandbox = FakeSandbox(paused = true)
        val pausedRepo = AndroidAppCatalogRepository(app, store, pausedSandbox, dispatcher)
        val pausedRow = pausedRepo.loadCatalog(pausedSandbox.detectState()).first { it.packageName == workOnlyPkg }
        assertEquals(42_000_000L, pausedRow.totalApkBytes)
        assertEquals(3, pausedRow.splitCount)
    }

    @Test fun invalidLegacyFileMustNotBeDeletedByRead() = runTest {
        val legacy = File(dir, FileCloneMetadataStore.FILE_LEGACY_V1)
        legacy.writeText("[{\"package\":\"$pkg\",\"name\":\"Recoverable label\"")
        assertTrue(runCatching { store.loadAll() }.isFailure)
        assertTrue("Read failed to parse but still deleted the original legacy file", legacy.exists())
    }

    @Test fun invalidV2MustNotBeSilentlyOverwrittenByRename() = runTest {
        val v2 = File(dir, FileCloneMetadataStore.FILE_V2)
        val original = "{\"schemaVersion\":2,\"items\":[{\"packageName\":\"com.example.other\",\"customLabel\":\"Recover me\"}"
        v2.writeText(original)
        runCatching { store.rename(pkg, "New label") }
        assertTrue("Mutation destroyed the recoverable old bytes without a backup", dir.listFiles()!!.any { it.readText().contains("Recover me") })
    }

    @Test fun pendingInstallMustWaitForFinalResult() = runTest {
        installApkFixture()
        val ctx = RecordingContext(app)
        val controller = AndroidSandboxController(ctx, dispatcher, operationTimeoutMs = 1_000L)
        val agent = FakeAgent().apply { installResult = 42; operationStatus = 2 }
        setAgent(controller, agent)
        val result = async(dispatcher) { controller.clonePackage(pkg) }
        assertFalse("Pending confirmation must not complete the clone", result.isCompleted)
        assertEquals(42, ctx.started.single().getIntExtra(SandboxBridgeActivity.EXTRA_CONFIRM_INSTALL_SESSION, -1))
        agent.operationStatus = -1
        assertFalse(result.await())
    }

    @Test fun pendingInstallCompletesOnlyAfterSuccess() = runTest {
        installApkFixture()
        val controller = AndroidSandboxController(RecordingContext(app), dispatcher, operationTimeoutMs = 1_000L)
        val agent = FakeAgent().apply { installResult = 42; operationStatus = 2 }
        setAgent(controller, agent)
        val result = async(dispatcher) { controller.clonePackage(pkg) }
        assertFalse(result.isCompleted)
        agent.operationStatus = 0
        assertTrue(result.await())
    }

    @Test fun pendingUninstallDoesNotReportSuccessOnPrompt() = runTest {
        val controller = AndroidSandboxController(RecordingContext(app), dispatcher, operationTimeoutMs = 1_000L)
        val agent = FakeAgent().apply { operationStatus = 2 }
        setAgent(controller, agent)
        val result = async(dispatcher) { controller.removeClone(pkg) }
        assertFalse(result.isCompleted)
        agent.operationStatus = -1
        assertFalse(result.await())
    }

    // --- Stale agent Binder: Android freezes the idle Work Profile agent; the cached Binder dies. ---

    @Test fun staleBinderReconnectsOnceAndRetriesOnlyTheStartCall() = runTest {
        val stale = ScriptedAgent(begin = { throw android.os.DeadObjectException() })
        val fresh = ScriptedAgent(begin = { 42 }, status = { PackageOperationStore.SUCCEEDED })
        val ctx = trustedHandshakeContext(fresh)
        val controller = AndroidSandboxController(ctx, dispatcher, operationTimeoutMs = 60_000L)
        setAgent(controller, stale)
        assertTrue(controller.removeClone(pkg))
        assertEquals(1, stale.beginCalls)
        assertEquals(1, fresh.beginCalls)
        assertEquals("Exactly one new handshake", 1, ctx.handshakes)
    }

    @Test fun agentDeathWhileWaitingResumesTheSameOperation() = runTest {
        val first = ScriptedAgent(begin = { 42 }, status = { throw android.os.DeadObjectException() })
        val fresh = ScriptedAgent(begin = { 99 }, status = { id -> if (id == 42) PackageOperationStore.SUCCEEDED else PackageOperationStore.FAILED })
        val ctx = trustedHandshakeContext(fresh)
        val controller = AndroidSandboxController(ctx, dispatcher, operationTimeoutMs = 60_000L)
        setAgent(controller, first)
        assertTrue(controller.removeClone(pkg))
        assertEquals(1, first.beginCalls)
        assertEquals("Reconnecting mid-wait must not start a second uninstall", 0, fresh.beginCalls)
    }

    @Test fun agentDeathWhileWaitingDoesNotStartSecondInstall() = runTest {
        installApkFixture()
        val first = ScriptedAgent(install = { 42 }, status = { throw android.os.DeadObjectException() })
        val fresh = ScriptedAgent(install = { 99 }, status = { id -> if (id == 42) PackageOperationStore.SUCCEEDED else PackageOperationStore.FAILED })
        val ctx = trustedHandshakeContext(fresh)
        val controller = AndroidSandboxController(ctx, dispatcher, operationTimeoutMs = 60_000L)
        setAgent(controller, first)
        assertTrue(controller.clonePackage(pkg))
        assertEquals(1, first.installCalls)
        assertEquals("Reconnecting mid-wait must not stream the APKs again", 0, fresh.installCalls)
    }

    @Test fun unreachableAgentAfterStaleBinderFailsWithoutRepeatingTheStartCall() = runTest {
        val stale = ScriptedAgent(begin = { throw android.os.DeadObjectException() })
        val ctx = trustedHandshakeContext(null) // The bridge never answers.
        val controller = AndroidSandboxController(ctx, dispatcher, operationTimeoutMs = 60_000L)
        setAgent(controller, stale)
        assertFalse(controller.removeClone(pkg))
        assertEquals(1, stale.beginCalls)
        assertEquals(1, ctx.handshakes)
    }

    @Test fun catalogListReconnectsAfterStaleBinder() = runTest {
        val stale = ScriptedAgent(list = { throw android.os.DeadObjectException() })
        val fresh = ScriptedAgent(list = { """[{"packageName":"$pkg","label":"Review","versionName":"1","isFrozen":false,"isSystemApp":false}]""" })
        val ctx = trustedHandshakeContext(fresh)
        val controller = AndroidSandboxController(ctx, dispatcher)
        setAgent(controller, stale)
        assertTrue(pkg in controller.listSandboxPackages())
        assertEquals(1, ctx.handshakes)
    }

    /** Answers bridge handshakes as the signed agent in Work Profile user 10. */
    private fun trustedHandshakeContext(agent: ICloneAgentService?): HandshakeContext {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MANAGED_USERS, true)
        registerActionHandler(app.packageName, SandboxBridgeActivity::class.java.name)
        val users = app.getSystemService(UserManager::class.java)
        shadowOf(users).addProfile(0, 10, "Doppelganger", ShadowUserManager.FLAG_MANAGED_PROFILE)
        val agentUid = 10 * 100000 + Process.myUid() % 100000
        shadowOf(app.packageManager).setPackagesForUid(agentUid, app.packageName)
        shadowOf(app).grantPermissions(CloneAgentService.PERMISSION_CROSS_PROFILE_IPC)
        return HandshakeContext(app, agent, agentUid)
    }
    private fun installApkFixture() {
        val apk = File(dir, "base.apk").apply { writeText("review fixture") }
        val ai = ApplicationInfo().apply { packageName = pkg; sourceDir = apk.absolutePath; flags = ApplicationInfo.FLAG_INSTALLED }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
    }

    @Test fun untrustedActionHandlerMustNotEstablishSandboxConnection() = runTest {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MANAGED_USERS, true)
        registerActionHandler("com.example.untrusted", "FakeBridge")
        val fake = FakeAgent()
        val ctx = object : RecordingContext(app) {
            override fun startActivity(intent: Intent) {
                super.startActivity(intent)
                val callback = intent.getBundleExtra(SandboxBridgeActivity.EXTRA_BUNDLE)
                    ?.getBinder(SandboxBridgeActivity.KEY_CALLBACK_BINDER)
                if (callback != null) {
                    ShadowBinder.setCallingUid(12345)
                    try { ICloneBridgeCallback.Stub.asInterface(callback).onAgentConnected(fake) }
                    finally { ShadowBinder.setCallingUid(Process.myUid()) }
                }
            }
        }
        val state = AndroidSandboxController(ctx, dispatcher).detectState()
        assertFalse("A handler in com.example.untrusted supplied an accepted agent Binder with no Work Profile", state is SandboxState.Provisioned && state.isConnected)
    }

    @Test fun pausedForeignProfileMustNotBecomeOwnedSandbox() = runTest {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MANAGED_USERS, true)
        val um = app.getSystemService(UserManager::class.java)
        shadowOf(um).addProfile(0, 10, "Foreign work", ShadowUserManager.FLAG_MANAGED_PROFILE)
        val handle = um.userProfiles.first { it != Process.myUserHandle() }
        shadowOf(um).enforcePermissionChecks(false)
        um.requestQuietModeEnabled(true, handle)
        val state = AndroidSandboxController(app, dispatcher).detectState()
        assertFalse("Paused foreign Work Profile classified as Doppelganger-owned", state is SandboxState.Provisioned)
    }

    @Test fun quietModePermissionMustBeDeclaredForDocumentedGrant() {
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertTrue("MODIFY_QUIET_MODE is absent from the requested permissions", "android.permission.MODIFY_QUIET_MODE" in permissions)
    }

    @Test fun controlValidLegacyMigrationPreservesMetadata() = runTest {
        File(dir, FileCloneMetadataStore.FILE_LEGACY_V1).writeText("""[{"package":"$pkg","name":"Preserved label"}]""")
        assertEquals("Preserved label", store.loadAll()[pkg]?.customLabel)
        assertFalse(File(dir, FileCloneMetadataStore.FILE_LEGACY_V1).exists())
    }

    @Test fun controlNoHandlerAndNoProfileIsNotProvisioned() = runTest {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MANAGED_USERS, true)
        assertEquals(SandboxState.NotProvisioned, AndroidSandboxController(app, dispatcher).detectState())
    }

    @Test fun controlRealAgentRejectsSameProcessCall() {
        val service = Robolectric.buildService(CloneAgentService::class.java).create().get()
        val agent = ICloneAgentService.Stub.asInterface(service.onBind(Intent()))
        ShadowBinder.setCallingUid(Process.myUid())
        val calls: List<() -> Any?> = listOf(
            { agent.listInstalledPackagesJson() }, { agent.clonePackage(pkg) },
            { agent.cloneFromApks(pkg, null, null) }, { agent.launchPackage(pkg, true) },
            { agent.setPackageFrozen(pkg, true) }, { agent.freezePackages(listOf(pkg)) },
            { agent.removeClone(pkg) }, { agent.beginRemoveClone(pkg) },
            { agent.getOperationStatus(42) }, { agent.openAppDetails(pkg) }, { agent.destroySandbox() },
            { agent.getProtocolVersion() }, { agent.clearCloneData(pkg) },
            { agent.setPrivacyPreset(pkg, 1) }, { agent.getProfileAndroidId() },
            { agent.hasAdsSettings() }, { agent.hasAppLocaleSettings(pkg) },
            { agent.getCrossProfileGuard() },
            { agent.setCrossProfileGuard(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, true) },
        )
        calls.forEach { call -> assertThrows(SecurityException::class.java) { call() } }
    }

    @Test fun realAgentEnforcesCrossProfileGuardBitsAndRejectsUnknownBit() {
        val service = Robolectric.buildService(CloneAgentService::class.java).create().get()
        val agent = ICloneAgentService.Stub.asInterface(service.onBind(Intent()))
        val dpm = service.getSystemService(DevicePolicyManager::class.java)!!
        val admin = CloneAdminReceiver.getComponentName(service)
        shadowOf(dpm).setActiveAdmin(admin)
        shadowOf(dpm).setProfileOwner(admin)
        shadowOf(app).grantPermissions(CloneAgentService.PERMISSION_CROSS_PROFILE_IPC)

        val crossProfileUid = 10 * 100000 + Process.myUid() % 100000
        ShadowBinder.setCallingUid(crossProfileUid)
        try {
            assertEquals(0, agent.getCrossProfileGuard())
            assertFalse("Unknown bit 4 must be rejected", agent.setCrossProfileGuard(4, true))
            assertEquals(0, agent.getCrossProfileGuard())

            assertTrue(agent.setCrossProfileGuard(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, true))
            assertEquals(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, agent.getCrossProfileGuard())

            assertTrue(agent.setCrossProfileGuard(CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD, true))
            assertEquals(CrossProfileGuard.ALL, agent.getCrossProfileGuard())

            assertTrue(agent.setCrossProfileGuard(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, false))
            assertEquals(CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD, agent.getCrossProfileGuard())
        } finally {
            ShadowBinder.setCallingUid(Process.myUid())
        }
    }

    @Test fun previouslyAuthenticatedPausedProfileIsRecognizedBySerial() = runTest {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MANAGED_USERS, true)
        val users = app.getSystemService(UserManager::class.java)
        shadowOf(users).addProfile(0, 10, "Verified work", ShadowUserManager.FLAG_MANAGED_PROFILE)
        val work = users.userProfiles.first { it != Process.myUserHandle() }
        shadowOf(users).enforcePermissionChecks(false)
        users.requestQuietModeEnabled(true, work)
        File(app.noBackupFilesDir, "sandbox-profile-serial").writeText(users.getSerialNumberForUser(work).toString())
        val state = AndroidSandboxController(app, dispatcher).detectState()
        assertTrue(state is SandboxState.Provisioned && state.isQuietModeEnabled && state.workUser == work)
    }

    @Test fun unknownProfileCannotBeToggledThroughController() = runTest {
        val users = app.getSystemService(UserManager::class.java)
        shadowOf(users).addProfile(0, 10, "Foreign work", ShadowUserManager.FLAG_MANAGED_PROFILE)
        val work = users.userProfiles.first { it != Process.myUserHandle() }
        shadowOf(users).enforcePermissionChecks(false)
        assertFalse(AndroidSandboxController(app, dispatcher).requestQuietMode(true))
        assertFalse(users.isQuietModeEnabled(work))
    }

    @Test fun repeatedCloneTapMustNotStartConcurrentInstallForSamePackage() = runTest {
        val gate = CompletableDeferred<Boolean>()
        var calls = 0
        val sandbox = object : CloneSandboxManager by FakeSandbox() {
            override suspend fun clonePackage(packageName: String): Boolean { calls++; return gate.await() }
        }
        val catalog = object : AppCatalogDataSource {
            override suspend fun loadCatalog(sandboxState: SandboxState) = listOf(cloneRow())
        }
        val vm = DoppelgangerViewModel(catalog, store, sandbox)
        vm.cloneApp(cloneRow())
        vm.cloneApp(cloneRow())
        val observedCalls = calls
        gate.complete(false)
        assertEquals("Repeated taps started parallel installer operations for the same package", 1, observedCalls)
    }

    @Test fun oldRefreshMustNotOverwriteNewerCatalog() = runTest {
        val oldResult = CompletableDeferred<List<InstalledAppInfo>>()
        var loads = 0
        val catalog = object : AppCatalogDataSource {
            override suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo> {
                loads++
                return if (loads == 1) oldResult.await() else listOf(cloneRow())
            }
        }
        val vm = DoppelgangerViewModel(catalog, store, FakeSandbox())
        val collectorScope = CoroutineScope(SupervisorJob() + dispatcher)
        collectorScope.launch { vm.uiState.collect {} }
        vm.refresh()
        assertEquals("The newer refresh already showed a clone", 1, vm.uiState.value.totalClonedCount)
        oldResult.complete(emptyList())
        val count = vm.uiState.value.totalClonedCount
        collectorScope.cancel()
        assertEquals("The older in-flight refresh erased the newer catalog", 1, count)
    }

    private fun registerActionHandler(owner: String, name: String) {
        val intent = Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).addCategory(Intent.CATEGORY_DEFAULT)
        val info = ResolveInfo().apply {
            isDefault = true
            activityInfo = ActivityInfo().apply {
                packageName = owner; this.name = name; exported = true; enabled = true
                applicationInfo = ApplicationInfo().apply { packageName = owner; flags = ApplicationInfo.FLAG_INSTALLED; enabled = true }
            }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(intent, info)
    }

    private fun setAgent(controller: AndroidSandboxController, agent: ICloneAgentService) {
        AndroidSandboxController::class.java.getDeclaredField("boundService").apply { isAccessible = true }.set(controller, agent)
    }

    private fun cloneRow() = InstalledAppInfo(pkg, "Review app", "1", 0, 0, false, true, true, true)
}

private open class RecordingContext(base: Context) : ContextWrapper(base) {
    val started = mutableListOf<Intent>()
    override fun getApplicationContext(): Context = this
    override fun startActivity(intent: Intent) { started.add(intent) }
}

private class HandshakeContext(base: Context, private val agent: ICloneAgentService?, private val agentUid: Int) : RecordingContext(base) {
    var handshakes = 0
    override fun startActivity(intent: Intent) {
        super.startActivity(intent)
        val callback = intent.getBundleExtra(SandboxBridgeActivity.EXTRA_BUNDLE)?.getBinder(SandboxBridgeActivity.KEY_CALLBACK_BINDER) ?: return
        handshakes++
        if (agent == null) return
        ShadowBinder.setCallingUid(agentUid)
        try { ICloneBridgeCallback.Stub.asInterface(callback).onAgentConnected(agent.asBinder()) }
        finally { ShadowBinder.setCallingUid(Process.myUid()) }
    }
}

private class ScriptedAgent(
    private val begin: (String?) -> Int = { -1 },
    private val install: () -> Int = { -1 },
    private val status: (Int) -> Int = { PackageOperationStore.FAILED },
    private val list: () -> String = { "[]" },
) : ICloneAgentService.Stub() {
    var beginCalls = 0
    var installCalls = 0
    override fun getProtocolVersion() = CloneAgentService.PROTOCOL_VERSION
    override fun beginRemoveClone(packageName: String?): Int { beginCalls++; return begin(packageName) }
    override fun getOperationStatus(operationId: Int) = status(operationId)
    override fun listInstalledPackagesJson() = list()
    override fun clonePackage(packageName: String?) = false
    override fun cloneFromApks(packageName: String?, apkFds: Array<out ParcelFileDescriptor>?, apkNames: Array<out String>?): Int { installCalls++; return install() }
    override fun launchPackage(packageName: String?, autoUnfreeze: Boolean) = true
    override fun setPackageFrozen(packageName: String?, frozen: Boolean) = true
    override fun freezePackages(packageNames: MutableList<String>?) = 0
    override fun removeClone(packageName: String?) = true
    override fun openAppDetails(packageName: String?) = true
    override fun destroySandbox() {}
    override fun clearCloneData(packageName: String?) = true
    override fun setPrivacyPreset(packageName: String?, presetCode: Int) = true
    override fun getProfileAndroidId() = "test_android_id"
    override fun hasAdsSettings() = false
    override fun hasAppLocaleSettings(packageName: String?) = false
    override fun getCrossProfileGuard() = 0
    override fun setCrossProfileGuard(bit: Int, enabled: Boolean) = true
}

private class FakeAgent : ICloneAgentService.Stub() {
    override fun getProtocolVersion() = CloneAgentService.PROTOCOL_VERSION
    var installResult = 0
    var operationStatus = 0
    override fun beginRemoveClone(packageName: String?) = 42
    override fun getOperationStatus(operationId: Int) = operationStatus
    override fun listInstalledPackagesJson() = "[]"
    override fun clonePackage(packageName: String?) = true
    override fun cloneFromApks(packageName: String?, apkFds: Array<out ParcelFileDescriptor>?, apkNames: Array<out String>?) = installResult
    override fun launchPackage(packageName: String?, autoUnfreeze: Boolean) = true
    override fun setPackageFrozen(packageName: String?, frozen: Boolean) = true
    override fun freezePackages(packageNames: MutableList<String>?) = 0
    override fun removeClone(packageName: String?) = true
    override fun openAppDetails(packageName: String?) = true
    override fun destroySandbox() {}
    override fun clearCloneData(packageName: String?) = true
    override fun setPrivacyPreset(packageName: String?, presetCode: Int) = true
    override fun getProfileAndroidId() = "test_android_id"
    override fun hasAdsSettings() = false
    override fun hasAppLocaleSettings(packageName: String?) = false
    override fun getCrossProfileGuard() = 0
    override fun setCrossProfileGuard(bit: Int, enabled: Boolean) = true
}

private class FakeSandbox(private val paused: Boolean = false) : CloneSandboxManager {
    var removalCalls = 0
    override suspend fun detectState(): SandboxState = SandboxState.Provisioned(Process.myUserHandle(), !paused, paused, false)
    override fun createProvisioningIntent(): Intent? = null
    override fun createCrossProfileConsentIntent(): Intent? = null
    override suspend fun listSandboxPackages() = emptyMap<String, SandboxPackageState>()
    override suspend fun clonePackage(packageName: String) = true
    override suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean) = true
    override suspend fun setPackageFrozen(packageName: String, frozen: Boolean) = true
    override suspend fun freezePackages(packageNames: List<String>) = 0
    override suspend fun removeClone(packageName: String): Boolean { removalCalls++; return true }
    override suspend fun openWorkAppDetails(packageName: String) = true
    override suspend fun requestQuietMode(enabled: Boolean) = true
    override suspend fun destroySandbox() = true
    override fun disconnect() {}
}
