package com.doppelganger.clone.sandbox

import android.Manifest
import android.content.Intent
import android.os.Process
import com.doppelganger.clone.data.AppCatalogDataSource
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.ui.DoppelgangerViewModel
import com.doppelganger.clone.ui.ShortcutSync
import com.doppelganger.clone.ui.UiEvent
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IdentityAndPrivacyTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        tempDir = Files.createTempDirectory("doppelganger_identity_test").toFile()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        tempDir.deleteRecursively()
    }

    @Test
    fun `privacy permissions expand correctly across API levels`() {
        assertTrue(PrivacyPermissions.permissionsFor(PrivacyPreset.OFF, 36).isEmpty())

        val std30 = PrivacyPermissions.permissionsFor(PrivacyPreset.STANDARD, 30)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in std30)
        assertTrue(Manifest.permission.READ_PHONE_STATE in std30)
        assertFalse(Manifest.permission.CAMERA in std30)

        val strict30 = PrivacyPermissions.permissionsFor(PrivacyPreset.STRICT, 30)
        assertTrue(Manifest.permission.CAMERA in strict30)
        assertTrue(Manifest.permission.RECORD_AUDIO in strict30)
        assertFalse("android.permission.BLUETOOTH_SCAN" in strict30)

        val strict31 = PrivacyPermissions.permissionsFor(PrivacyPreset.STRICT, 31)
        assertTrue("android.permission.BLUETOOTH_SCAN" in strict31)
        assertFalse("android.permission.NEARBY_WIFI_DEVICES" in strict31)

        val strict33 = PrivacyPermissions.permissionsFor(PrivacyPreset.STRICT, 33)
        assertTrue("android.permission.NEARBY_WIFI_DEVICES" in strict33)
        assertTrue("android.permission.BODY_SENSORS_BACKGROUND" in strict33)
        assertFalse("android.permission.health.READ_HEART_RATE" in strict33)

        val strict36 = PrivacyPermissions.permissionsFor(PrivacyPreset.STRICT, 36)
        assertTrue("android.permission.health.READ_HEART_RATE" in strict36)
        assertTrue("android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" in strict36)
    }

    @Test
    fun `privacy preset int mapping rejects unknown codes`() {
        assertEquals(PrivacyPreset.OFF, PrivacyPreset.fromCode(0))
        assertEquals(PrivacyPreset.STANDARD, PrivacyPreset.fromCode(1))
        assertEquals(PrivacyPreset.STRICT, PrivacyPreset.fromCode(2))
        assertNull(PrivacyPreset.fromCode(-1))
        assertNull(PrivacyPreset.fromCode(99))
    }

    @Test
    fun `old schema 2 metadata without new fields loads cleanly with defaults`() = runTest {
        File(tempDir, FileCloneMetadataStore.FILE_V2).writeText(
            """{"schemaVersion":2,"items":[{"packageName":"com.example.old","customLabel":"Old Clone","createdEpochMs":1000}]}"""
        )
        val store = FileCloneMetadataStore(tempDir, dispatcher)
        val loaded = store.loadAll()["com.example.old"]
        assertNotNull(loaded)
        assertEquals("Old Clone", loaded!!.customLabel)
        assertEquals(PrivacyPreset.OFF, loaded.privacyPreset)
        assertNull(loaded.lastDataResetEpochMs)
        assertNull(loaded.appLocale)
    }

    @Test
    fun `clearCloneData reapplies saved privacy preset and records reset timestamp`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        metadataStore.upsert(
            CloneMetadata(
                packageName = "com.example.chat",
                customLabel = "Chat #2",
                privacyPreset = PrivacyPreset.STRICT,
            )
        )
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.chat"] = false
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = IdentityResetStore(tempDir),
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

        val app = vm.uiState.value.clonedApps.single()
        vm.clearCloneData(app)

        assertEquals(listOf("com.example.chat"), sandbox.clearedPackages)
        assertEquals(listOf("com.example.chat" to PrivacyPreset.STRICT), sandbox.appliedPresets)
        assertNotNull(metadataStore.loadAll()["com.example.chat"]?.lastDataResetEpochMs)
    }

    @Test
    fun `identity reset survives process kill, restores clones, frozen state, presets, and summarizes outcomes`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val resetStore = IdentityResetStore(tempDir)
        metadataStore.upsert(
            CloneMetadata(
                packageName = "com.example.one",
                customLabel = "Work One",
                privacyPreset = PrivacyPreset.STANDARD,
            )
        )
        metadataStore.upsert(
            CloneMetadata(
                packageName = "com.example.two",
                customLabel = "Work Two",
                privacyPreset = PrivacyPreset.STRICT,
            )
        )
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.one"] = true // frozen in live sandbox!
            installed["com.example.two"] = false
            resetOutcomes["com.example.one"] = ResetCloneOutcome.SUCCEEDED
            resetOutcomes["com.example.two"] = ResetCloneOutcome.WAITING_CONFIRMATION
        }

        // First process starts reset: destroys old sandbox and moves to AWAITING_PROVISION
        val vm1 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        vm1.startIdentityReset()

        val savedAfterDestroy = resetStore.load()
        assertNotNull(savedAfterDestroy)
        assertEquals(IdentityResetStep.AWAITING_PROVISION, savedAfterDestroy!!.step)
        assertTrue(savedAfterDestroy.clones.first { it.packageName == "com.example.one" }.wasFrozen)

        // Simulate process death + user finishes provisioning fresh Work Profile
        sandbox.provisioned = true
        val vm2 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        backgroundScope.launch(dispatcher) { vm2.uiState.collect {} }
        // init() calls refresh(), which sees AWAITING_PROVISION + Provisioned and auto-resumes reinstall!
        val finalState = vm2.uiState.value.identityResetState
        assertNotNull(finalState)
        assertEquals(IdentityResetStep.COMPLETED, finalState!!.step)
        assertEquals(listOf("com.example.one"), finalState.restoredPackages)
        assertEquals(listOf("com.example.two"), finalState.waitingPackages)
        assertTrue(finalState.failedPackages.isEmpty())

        // Verify frozen state, label, and privacy preset were reapplied to restored clone
        assertEquals(true, sandbox.installed["com.example.one"])
        assertEquals(listOf("com.example.one" to PrivacyPreset.STANDARD), sandbox.appliedPresets)
        assertEquals("Work One", metadataStore.loadAll()["com.example.one"]?.customLabel)

        vm2.dismissIdentityResetSummary()
        assertNull(resetStore.load())
    }

    @Test
    fun `identity reset preserves customLabel, badge style, appLocale, lastDataResetEpochMs and does not disable shortcuts`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val resetStore = IdentityResetStore(tempDir)
        metadataStore.upsert(
            CloneMetadata(
                packageName = "com.example.styled",
                customLabel = "Styled Work",
                privacyPreset = PrivacyPreset.STRICT,
                badgeColorKey = BadgeColor.TEAL.key,
                badgeChar = "W",
                appLocale = "ja-JP",
                lastDataResetEpochMs = 1_700_000_000_000L,
            )
        )
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.styled"] = false
        }
        val removedShortcuts = mutableListOf<List<String>>()
        val shortcutSync = object : ShortcutSync {
            override suspend fun onCloneStyleChanged(app: InstalledAppInfo) {}
            override suspend fun onClonesRemoved(packages: List<String>) {
                removedShortcuts += packages
            }
        }

        val vm1 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
            shortcutSync = shortcutSync,
        )
        vm1.startIdentityReset()
        assertTrue("startIdentityReset must not disable pinned shortcuts", removedShortcuts.isEmpty())

        sandbox.provisioned = true
        val vm2 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
            shortcutSync = shortcutSync,
        )
        backgroundScope.launch(dispatcher) { vm2.uiState.collect {} }

        val restored = metadataStore.loadAll()["com.example.styled"]
        assertNotNull(restored)
        assertEquals("Styled Work", restored!!.customLabel)
        assertEquals(BadgeColor.TEAL.key, restored.badgeColorKey)
        assertEquals("W", restored.badgeChar)
        assertEquals("ja-JP", restored.appLocale)
        assertEquals(1_700_000_000_000L, restored.lastDataResetEpochMs)
    }

    @Test
    fun `identity reset reapplies saved Cross-Profile Guard bits before reinstalling clones`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val resetStore = IdentityResetStore(tempDir)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.guarded", customLabel = "Guarded"))

        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.guarded"] = false
            guardMask = CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA
        }

        val vm1 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        vm1.startIdentityReset()

        val savedState = resetStore.load()
        assertNotNull(savedState)
        assertEquals(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, savedState!!.crossProfileGuard)

        // Fresh profile starts with guards cleared (0)
        sandbox.provisioned = true
        sandbox.guardMask = 0
        sandbox.callOrder.clear()

        val vm2 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        backgroundScope.launch(dispatcher) { vm2.uiState.collect {} }

        assertEquals(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, sandbox.guardMask)
        val guardIndex = sandbox.callOrder.indexOf("guard:2:true")
        val cloneIndex = sandbox.callOrder.indexOf("clone:com.example.guarded")
        assertTrue("Expected guard re-apply to run before clone reinstall, order=${sandbox.callOrder}", guardIndex in 0 until cloneIndex)
    }

    @Test
    fun `startIdentityReset reads guard fresh and aborts when getCrossProfileGuard returns null`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val resetStore = IdentityResetStore(tempDir)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.guarded", customLabel = "Guarded"))

        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.guarded"] = false
            guardMask = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        val events = mutableListOf<UiEvent>()
        backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

        // Even though cached profileIdentity had mask=1, fresh read now fails (returns null).
        sandbox.guardMask = null
        vm.startIdentityReset()

        assertEquals("destroySandbox must not be called when guard read returns null", 0, sandbox.destroyCalls)
        assertNull("Reset state must not be persisted when guard read returns null", resetStore.load())
        assertTrue(
            "Expected user-facing error message about Cross-Profile Guard",
            events.any { it is UiEvent.ShowMessage && it.message.contains("Cross-Profile Guard") },
        )
    }

    @Test
    fun `identity reset persists failedGuardBits in COMPLETED state when guard restore fails`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val resetStore = IdentityResetStore(tempDir)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.guarded", customLabel = "Guarded"))

        val bothBits = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD or
            CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.guarded"] = false
            guardMask = bothBits
        }

        val vm1 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        vm1.startIdentityReset()

        // Fresh profile: restoring BLOCK_PERSONAL_TO_WORK_DATA fails.
        sandbox.provisioned = true
        sandbox.guardMask = 0
        sandbox.failGuardBits = setOf(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA)

        val vm2 = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            resetStore = resetStore,
        )
        backgroundScope.launch(dispatcher) { vm2.uiState.collect {} }

        val finalState = vm2.uiState.value.identityResetState
        assertNotNull(finalState)
        assertEquals(IdentityResetStep.COMPLETED, finalState!!.step)
        assertEquals(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, finalState.failedGuardBits)
        assertEquals(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, resetStore.load()?.failedGuardBits)
        assertEquals(CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD, sandbox.guardMask)
    }

    @Test
    fun `saveAndPinShortcut saves style before emitting RequestPinShortcut and skips pin when clone is removed`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.chat", label = "Chat"))
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.chat"] = false
        }
        var styleSyncCalls = 0
        val shortcutSync = object : ShortcutSync {
            override suspend fun onCloneStyleChanged(app: InstalledAppInfo) { styleSyncCalls++ }
            override suspend fun onClonesRemoved(packages: List<String>) {}
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
            shortcutSync = shortcutSync,
        )
        val events = mutableListOf<UiEvent>()
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
        backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

        val app = vm.uiState.value.clonedApps.single()
        vm.saveAndPinShortcut(app, "Work Chat", BadgeColor.TEAL, "W")

        val stored = metadataStore.loadAll()["com.example.chat"]
        assertEquals("Work Chat", stored?.shortcutLabel)
        assertNull("Shortcut label must not rename the clone", stored?.customLabel)
        assertEquals(BadgeColor.TEAL.key, stored?.badgeColorKey)
        assertEquals("W", stored?.badgeChar)
        assertEquals("saveAndPinShortcut must not trigger duplicate onCloneStyleChanged", 0, styleSyncCalls)
        val pinEvent = events.filterIsInstance<UiEvent.RequestPinShortcut>().single()
        assertEquals("Work Chat", pinEvent.app.shortcutLabel)
        assertNull(pinEvent.app.customCloneLabel)
        assertEquals("Chat (Clone)", pinEvent.app.displayCloneName)
        assertEquals(BadgeColor.TEAL, pinEvent.app.badgeColor)
        assertEquals("W", pinEvent.app.badgeChar)

        // Removed clone: saveAndPinShortcut must not recreate metadata or emit RequestPinShortcut.
        events.clear()
        metadataStore.remove("com.example.chat")
        vm.saveAndPinShortcut(app, "Ghost", BadgeColor.ROSE, "G")
        assertTrue(metadataStore.loadAll().isEmpty())
        assertTrue(events.filterIsInstance<UiEvent.RequestPinShortcut>().isEmpty())
    }

    @Test
    fun `shortcut label stays separate from the clone name and unchanged defaults stay null`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.chat", label = "Chat", customLabel = "My Chat"))
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.chat"] = false
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

        val app = vm.uiState.value.clonedApps.single()
        assertEquals("My Chat", app.displayCloneName)

        vm.saveAndPinShortcut(app, "Home Chat", BadgeColor.ROSE, "H")
        var stored = metadataStore.loadAll().getValue("com.example.chat")
        assertEquals("Home Chat", stored.shortcutLabel)
        assertEquals("The clone name must not change", "My Chat", stored.customLabel)
        val styled = vm.uiState.value.clonedApps.single()
        assertEquals("My Chat", styled.displayCloneName)
        assertEquals("Home Chat", styled.shortcutDisplayLabel)

        // The prefilled default (the clone name) clears the override so the shortcut follows renames again.
        vm.saveAndPinShortcut(styled, "My Chat", BadgeColor.ROSE, "H")
        stored = metadataStore.loadAll().getValue("com.example.chat")
        assertNull(stored.shortcutLabel)
        assertEquals("My Chat", stored.customLabel)

        // "<app> (Clone)" is the other default and must also stay null.
        vm.saveAndPinShortcut(styled, "Chat (Clone)", BadgeColor.ROSE, "H")
        assertNull(metadataStore.loadAll().getValue("com.example.chat").shortcutLabel)

        // Renaming the clone leaves an explicit shortcut label alone.
        vm.saveAndPinShortcut(styled, "Home Chat", BadgeColor.ROSE, "H")
        vm.renameClone(vm.uiState.value.clonedApps.single(), "Renamed Chat")
        stored = metadataStore.loadAll().getValue("com.example.chat")
        assertEquals("Renamed Chat", stored.customLabel)
        assertEquals("Home Chat", stored.shortcutLabel)
    }

    @Test
    fun `an over-long shortcut label is stored with a clean ellipsis instead of a hard cut`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.chat", label = "Chat"))
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.chat"] = false
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

        val app = vm.uiState.value.clonedApps.single()
        vm.saveAndPinShortcut(
            app,
            "Virtual Copies Fixture Extremely Long Label Ellipsis Test",
            BadgeColor.TEAL,
            "W",
        )

        val stored = metadataStore.loadAll().getValue("com.example.chat").shortcutLabel!!
        assertEquals(48, stored.codePointCount(0, stored.length))
        assertTrue("Expected a trailing ellipsis in \"$stored\"", stored.endsWith("…"))
        assertFalse(stored.contains("Elli"))
    }

    @Test
    fun `guard toggles tapped while a write is in flight are queued and none is dropped`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val sandbox = TestResetSandbox().apply { provisioned = true }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
        val work = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD
        val personal = CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA
        assertEquals(0, vm.uiState.value.crossProfileGuard)

        val gate = CompletableDeferred<Unit>()
        sandbox.guardWriteGate = gate
        vm.setCrossProfileGuard(work, true)
        // The first write is stuck in Binder, which is what a slow device looks like to the second tap.
        vm.setCrossProfileGuard(personal, true)

        assertTrue(sandbox.callOrder.isEmpty())
        assertEquals("Taps show immediately", work or personal, vm.uiState.value.crossProfileGuard)

        gate.complete(Unit)

        assertEquals(listOf("guard:$work:true", "guard:$personal:true"), sandbox.callOrder)
        assertEquals(work or personal, sandbox.guardMask)
        assertEquals(work or personal, vm.uiState.value.crossProfileGuard)
        assertFalse(vm.uiState.value.isBusy)
    }

    @Test
    fun `guard toggle tapped during an unrelated operation is applied after it finishes`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        metadataStore.upsert(CloneMetadata(packageName = "com.example.chat", label = "Chat"))
        val sandbox = TestResetSandbox().apply {
            provisioned = true
            installed["com.example.chat"] = false
            guardMask = CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA
        }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

        val gate = CompletableDeferred<Unit>()
        sandbox.launchGate = gate
        vm.launchClone(vm.uiState.value.clonedApps.single())
        assertTrue(vm.uiState.value.isBusy)

        vm.setCrossProfileGuard(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, false)
        assertTrue("Nothing is written while the other operation runs", sandbox.callOrder.isEmpty())

        gate.complete(Unit)

        assertEquals(listOf("guard:${CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA}:false"), sandbox.callOrder)
        assertEquals(0, sandbox.guardMask)
        assertEquals(0, vm.uiState.value.crossProfileGuard)
        assertFalse(vm.uiState.value.isBusy)
    }

    @Test
    fun `the last tap on the same guard bit wins when taps queue up`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val sandbox = TestResetSandbox().apply { provisioned = true }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
        val work = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD

        val gate = CompletableDeferred<Unit>()
        sandbox.guardWriteGate = gate
        vm.setCrossProfileGuard(work, true)
        vm.setCrossProfileGuard(work, false)
        gate.complete(Unit)

        assertEquals(0, sandbox.guardMask)
        assertEquals(0, vm.uiState.value.crossProfileGuard)
        assertEquals("guard:$work:true", sandbox.callOrder.first())
    }

    @Test
    fun `a slow guard read that started before a toggle cannot overwrite the new state`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val sandbox = TestResetSandbox().apply { provisioned = true }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
        val work = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD

        val gate = CompletableDeferred<Unit>()
        sandbox.guardReadGateOnce = gate
        vm.refreshCrossProfileGuard() // reads mask 0, then waits
        vm.setCrossProfileGuard(work, true)
        assertEquals(work, vm.uiState.value.crossProfileGuard)

        gate.complete(Unit) // the stale 0 arrives after the toggle completed

        assertEquals(work, vm.uiState.value.crossProfileGuard)
    }

    @Test
    fun `guard writes are dropped and not left queued when the sandbox is no longer ready`() = runTest {
        val metadataStore = FileCloneMetadataStore(tempDir, dispatcher)
        val sandbox = TestResetSandbox().apply { provisioned = true }
        val vm = DoppelgangerViewModel(
            catalogDataSource = TestResetCatalog(sandbox, metadataStore),
            metadataRepo = metadataStore,
            sandboxManager = sandbox,
        )
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

        sandbox.provisioned = false
        vm.refresh()
        vm.setCrossProfileGuard(CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD, true)
        assertTrue(sandbox.callOrder.isEmpty())
        assertFalse(vm.uiState.value.isBusy)

        // The dropped write must not be replayed once the sandbox is back.
        sandbox.provisioned = true
        vm.refresh()
        assertTrue(sandbox.callOrder.isEmpty())
        assertEquals(0, vm.uiState.value.crossProfileGuard)
    }
}
private class TestResetSandbox : CloneSandboxManager {
    var provisioned = false
    /** When set, setCrossProfileGuard suspends until completed (simulates a slow Binder call). */
    var guardWriteGate: CompletableDeferred<Unit>? = null
    /** When set, the next getCrossProfileGuard returns the mask it saw before suspending until completed. */
    var guardReadGateOnce: CompletableDeferred<Unit>? = null
    /** When set, launchPackage suspends until completed (a long-running unrelated operation). */
    var launchGate: CompletableDeferred<Unit>? = null
    val installed = linkedMapOf<String, Boolean>() // pkg -> isFrozen
    val clearedPackages = mutableListOf<String>()
    val appliedPresets = mutableListOf<Pair<String, PrivacyPreset>>()
    val resetOutcomes = mutableMapOf<String, ResetCloneOutcome>()
    var guardMask: Int? = 0
    var failGuardBits: Set<Int> = emptySet()
    var destroyCalls: Int = 0
    val callOrder = mutableListOf<String>()

    override suspend fun detectState(): SandboxState = if (provisioned) {
        SandboxState.Provisioned(Process.myUserHandle(), isConnected = true, isQuietModeEnabled = false, canToggleQuietMode = false)
    } else {
        SandboxState.NotProvisioned
    }

    override fun createProvisioningIntent(): Intent? = Intent("test.PROVISION")
    override fun createCrossProfileConsentIntent(): Intent? = null
    override suspend fun listSandboxPackages(): Map<String, SandboxPackageState> =
        installed.mapValues { (pkg, frozen) -> SandboxPackageState(pkg, pkg, "1.0", frozen, false) }

    override suspend fun clonePackage(packageName: String): Boolean {
        installed[packageName] = false
        return true
    }

    override suspend fun clonePackageForReset(packageName: String, timeoutMs: Long): ResetCloneOutcome {
        callOrder += "clone:$packageName"
        val outcome = resetOutcomes[packageName] ?: ResetCloneOutcome.SUCCEEDED
        if (outcome == ResetCloneOutcome.SUCCEEDED) installed[packageName] = false
        return outcome
    }

    override suspend fun getCrossProfileGuard(): Int? {
        val seen = guardMask
        guardReadGateOnce?.let { gate ->
            guardReadGateOnce = null
            gate.await()
        }
        return seen
    }

    override suspend fun setCrossProfileGuard(bit: Int, enabled: Boolean): Boolean {
        guardWriteGate?.await()
        callOrder += "guard:$bit:$enabled"
        if (bit in failGuardBits) return false
        val current = guardMask ?: 0
        guardMask = if (enabled) current or bit else current and bit.inv()
        return true
    }

    override suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean): Boolean {
        launchGate?.await()
        return true
    }
    override suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Boolean {
        if (packageName !in installed) return false
        installed[packageName] = frozen
        return true
    }

    override suspend fun freezePackages(packageNames: List<String>): Int = 0
    override suspend fun removeClone(packageName: String): Boolean = installed.remove(packageName) != null
    override suspend fun clearCloneData(packageName: String): Boolean {
        clearedPackages += packageName
        return true
    }

    override suspend fun setPrivacyPreset(packageName: String, preset: PrivacyPreset): Boolean {
        appliedPresets += packageName to preset
        return true
    }

    override suspend fun openWorkAppDetails(packageName: String): Boolean = true
    override suspend fun requestQuietMode(enabled: Boolean): Boolean = true
    override suspend fun destroySandbox(): Boolean {
        destroyCalls++
        installed.clear()
        provisioned = false
        return true
    }

    override fun disconnect() {}
}

private class TestResetCatalog(
    private val sandbox: TestResetSandbox,
    private val store: FileCloneMetadataStore,
) : AppCatalogDataSource {
    override suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo> {
        val meta = store.loadAll()
        val pkgs = (sandbox.installed.keys + meta.keys).distinct()
        return pkgs.map { pkg ->
            val m = meta[pkg]
            val frozen = sandbox.installed[pkg] ?: false
            InstalledAppInfo(
                packageName = pkg,
                label = m?.label ?: pkg,
                versionName = "1.0",
                totalApkBytes = 1024L,
                splitCount = 0,
                isSystemApp = false,
                isInstalledInPersonal = true,
                isClonedInSandbox = pkg in sandbox.installed,
                isFrozenInSandbox = frozen,
                customCloneLabel = m?.customLabel,
                shortcutLabel = m?.shortcutLabel,
                cloneCreatedEpochMs = m?.createdEpochMs,
                privacyPreset = m?.privacyPreset ?: PrivacyPreset.OFF,
                lastDataResetEpochMs = m?.lastDataResetEpochMs,
                appLocale = m?.appLocale,
                badgeColor = BadgeColor.fromKey(m?.badgeColorKey),
                badgeChar = m?.badgeChar ?: "2",
            )
        }
    }
}
