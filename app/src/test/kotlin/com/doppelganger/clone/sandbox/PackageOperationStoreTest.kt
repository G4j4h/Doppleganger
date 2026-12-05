package com.doppelganger.clone.sandbox

import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackageOperationStoreTest {
    private lateinit var app: Application
    private lateinit var store: PackageOperationStore
    private lateinit var dpm: DevicePolicyManager
    private val pkg = "com.example.operations"

    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("package_operations", 0).edit().clear().commit()
        store = PackageOperationStore(app)
        dpm = app.getSystemService(DevicePolicyManager::class.java)
        shadowOf(dpm).setProfileOwner(CloneAdminReceiver.getComponentName(app))
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                flags = ApplicationInfo.FLAG_INSTALLED
            }
        })
    }

    private fun result(id: Int, status: Int) = Intent()
        .putExtra(PackageOperationStore.EXTRA_OPERATION_ID, id)
        .putExtra(PackageInstaller.EXTRA_STATUS, status)

    @Test fun pendingConfirmationIsNotTerminalAndCanBeConsumedOnlyOnce() {
        val op = store.create(pkg, uninstall = false)
        store.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent("system.confirm")))
        assertEquals(PackageOperationStore.NEEDS_CONFIRMATION, PackageOperationStore(app).status(op.id))
        assertNotNull(store.consumeConfirmation(op.id))
        assertNull(store.consumeConfirmation(op.id))
    }

    @Test fun confirmedInstallPersistsItsFinalResult() {
        val op = store.create(pkg, uninstall = false)
        store.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.SUCCEEDED, PackageOperationStore(app).status(op.id))
    }

    @Test fun reportedInstallSuccessWithoutInstalledPackageIsRejected() {
        val op = store.create("com.example.missing", uninstall = false)
        store.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.FAILED, store.status(op.id))
    }

    @Test fun canceledUninstallRestoresFrozenStateAndPreservesFailure() {
        val admin = CloneAdminReceiver.getComponentName(app)
        val op = store.create(pkg, uninstall = true, wasFrozen = true)
        store.receive(result(op.id, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertTrue(dpm.isApplicationHidden(admin, pkg))
        assertEquals(PackageOperationStore.FAILED, PackageOperationStore(app).status(op.id))
        store.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.FAILED, store.status(op.id))
    }

    @Test fun uninstallSuccessRequiresPackageToBeAbsentInOs() {
        val op = store.create(pkg, uninstall = true)
        store.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.FAILED, store.status(op.id))
    }

    @Test fun removedPackageProducesDurableUninstallSuccess() {
        val op = store.create("com.example.alreadyremoved", uninstall = true)
        store.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.SUCCEEDED, PackageOperationStore(app).status(op.id))
    }

    @Test fun missingConfirmationIntentFailsInsteadOfHanging() {
        val op = store.create(pkg, uninstall = false)
        store.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION))
        assertEquals(PackageOperationStore.FAILED, store.status(op.id))
    }

    @Test fun abandonedConfirmationExpiresAndStopsBlockingThePackage() {
        var now = 1_000_000L
        val clocked = PackageOperationStore(app) { now }
        val op = clocked.create(pkg, uninstall = false)
        clocked.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent("system.confirm")))
        assertNotNull(clocked.consumeConfirmation(op.id)) // Shown, then dismissed with no result.
        assertEquals(op.id, clocked.pending(pkg, uninstall = false)?.id)

        now += PackageOperationStore.STALE_AFTER_MS + 1
        assertNull(clocked.pending(pkg, uninstall = false))
        assertEquals(PackageOperationStore.FAILED, clocked.status(op.id))
    }

    @Test fun recentRunningOperationIsNotExpired() {
        var now = 1_000_000L
        val clocked = PackageOperationStore(app) { now }
        val op = clocked.create(pkg, uninstall = false)
        now += PackageOperationStore.STALE_AFTER_MS - 1
        assertEquals(op.id, clocked.pending(pkg, uninstall = false)?.id)
    }

    @Test fun expiredFrozenUninstallRestoresFreeze() {
        var now = 1_000_000L
        val clocked = PackageOperationStore(app) { now }
        val admin = CloneAdminReceiver.getComponentName(app)
        clocked.create(pkg, uninstall = true, wasFrozen = true)
        now += PackageOperationStore.STALE_AFTER_MS + 1
        assertNull(clocked.pending(pkg, uninstall = true))
        assertTrue(dpm.isApplicationHidden(admin, pkg))
    }

    @Test fun oldFinalResultsArePruned() {
        var now = 1_000_000L
        val clocked = PackageOperationStore(app) { now }
        val op = clocked.create(pkg, uninstall = false)
        clocked.receive(result(op.id, PackageInstaller.STATUS_SUCCESS))
        assertEquals(PackageOperationStore.SUCCEEDED, clocked.status(op.id))

        now += PackageOperationStore.RETAIN_RESULT_MS + 1
        clocked.pending(pkg, uninstall = false)
        assertNull(clocked.read(op.id))
    }

    // --- Agent process death: the status PendingIntent survives, in-memory confirmations do not. ---

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    /** Rewrites [id] as if a previous agent process had created it. */
    private fun fromDeadProcess(id: Int) {
        val prefs = app.getSharedPreferences("package_operations", 0)
        val op = json.decodeFromString(PackageOperationStore.Operation.serializer(), prefs.getString(id.toString(), null)!!)
        prefs.edit().putString(id.toString(), json.encodeToString(PackageOperationStore.Operation.serializer(), op.copy(processToken = "dead"))).commit()
    }

    @Test fun installFinishedInOsBeforeAgentRestartIsSuccessNotRecommit() {
        val op = store.create(pkg, uninstall = false, sessionId = 77)
        fromDeadProcess(op.id)
        assertEquals(PackageOperationStore.SUCCEEDED, PackageOperationStore(app).status(op.id))
    }

    @Test fun uninstallFinishedInOsBeforeAgentRestartIsSuccess() {
        val op = store.create("com.example.goneafterdeath", uninstall = true)
        fromDeadProcess(op.id)
        assertEquals(PackageOperationStore.SUCCEEDED, PackageOperationStore(app).status(op.id))
    }

    @Test fun shownConfirmationIsNotReissuedAfterAgentRestart() {
        val op = store.create(pkg, uninstall = true)
        store.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("system.confirm")))
        assertNotNull(store.consumeConfirmation(op.id))
        fromDeadProcess(op.id)
        val restarted = PackageOperationStore(app)
        assertEquals("The user may still see the first dialog; wait for its result", PackageOperationStore.NEEDS_CONFIRMATION, restarted.status(op.id))
        assertEquals(PackageOperationStore.NEEDS_CONFIRMATION, restarted.status(op.id))
    }

    @Test fun uncommittedInstallFailsAfterAgentRestart() {
        val op = store.create("com.example.neverinstalled", uninstall = false, sessionId = 77)
        fromDeadProcess(op.id)
        assertEquals(PackageOperationStore.FAILED, PackageOperationStore(app).status(op.id))
        assertNull(store.pending("com.example.neverinstalled", uninstall = false))
    }

    @Test fun lostUnshownInstallConfirmationFailsSoCloneCanBeRetried() {
        val op = store.create("com.example.neverinstalled", uninstall = false, sessionId = 77)
        store.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("system.confirm")))
        fromDeadProcess(op.id)
        assertEquals(PackageOperationStore.FAILED, PackageOperationStore(app).status(op.id))
    }

    @Test fun lostUnshownUninstallConfirmationIsRequestedAgain() {
        val op = store.create(pkg, uninstall = true)
        store.receive(result(op.id, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("system.confirm")))
        fromDeadProcess(op.id)
        val restarted = PackageOperationStore(app)
        assertEquals(PackageOperationStore.RUNNING, restarted.status(op.id))
        assertNull("The old process's confirmation must not be shown", restarted.consumeConfirmation(op.id))
    }
}