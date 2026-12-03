package com.doppelganger.virtualcopies.companion

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Bundle
import com.doppelganger.virtualcopies.runtime.RunnerContract as Contract
import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import com.doppelganger.virtualcopies.runtime.RunnerContract.matchesIdentity
import com.doppelganger.virtualcopies.runtime.RunnerContract.putIdentity
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RunnerPairingTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val slot = Slot.A
    private val copyId = UUID.randomUUID().toString()
    private val operationId = UUID.randomUUID().toString()
    private val journalFile get() = File(app.noBackupFilesDir, "copies.json")
    private val calls = mutableListOf<String>()
    private val signer = Signature("010203")

    @Before
    fun registerController() {
        installPackage(app.packageName)
    }

    @Test
    fun missingRunnerAndOldProtocolAreDistinctAndNeverReceiveCommands() {
        val connection = RunnerConnection(app)
        assertEquals(RunnerCheck.Problem(CopyStatus.MISSING), connection.read(slot))
        registerRunner(manifestIdentity = Bundle()) { error("Old runner should not be contacted") }

        val board = CopyController(app).reconcile()
        assertEquals(CopyStatus.INCOMPATIBLE, board.runnerIssues[slot]?.status)
        assertFalse(board.hasSpace)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun installedDigestMismatchStopsBeforeIpc() {
        val wrongDigest = Bundle().apply {
            putManifestIdentity()
            putString(Contract.GUEST_DIGEST_KEY, "sha256:" + "0".repeat(64))
        }
        registerRunner(manifestIdentity = wrongDigest) { error("Mismatched runner should not be contacted") }

        assertEquals(RunnerCheck.Problem(CopyStatus.INCOMPATIBLE), RunnerConnection(app).read(slot))
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun reportedDigestMismatchLocksPreviouslyReadyCopy() {
        var reply = readyStatus()
        registerRunner { reply }
        val connected = RunnerConnection(app).read(slot) as RunnerCheck.Connected
        val copy = CopyRecord(copyId, slot, "Existing copy", CopyPhase.READY, operationId, connected.identity)
        val journal = CopyJournal(journalFile)
        journal.write(listOf(copy))
        val controller = CopyController(app)
        assertEquals(CopyStatus.READY, controller.reconcile().copies.single().status)

        reply = readyStatus().apply { putString(Contract.GUEST_DIGEST_KEY, "0".repeat(64)) }
        assertEquals(CopyStatus.INCOMPATIBLE, controller.reconcile().copies.single().status)
        assertThrows(IllegalStateException::class.java) { controller.launch(copyId) }
        assertThrows(IllegalStateException::class.java) { controller.rename(copyId, "Wrong rename") }
        assertEquals(listOf(copy), journal.read())
        assertEquals(setOf(Contract.STATUS), calls.toSet())
    }

    @Test
    fun missingVerifiedAssetKeepsTheAssignmentLocked() {
        registerRunner { readyStatus().apply { putBoolean(Contract.ASSET_READY, false) } }
        val connected = RunnerConnection(app).read(slot) as RunnerCheck.Connected
        val copy = CopyRecord(copyId, slot, "Existing copy", CopyPhase.READY, operationId, connected.identity)
        val journal = CopyJournal(journalFile)
        journal.write(listOf(copy))

        val board = CopyController(app).reconcile()
        assertEquals(CopyStatus.NEEDS_VERIFICATION, board.copies.single().status)
        assertFalse(board.hasSpace)
        assertEquals(listOf(copy), journal.read())
    }

    @Test
    fun legacyRecordBindsOnlyWithMatchingAssignmentAndVerifiedArtifacts() {
        registerRunner { readyStatus() }
        val connected = RunnerConnection(app).read(slot) as RunnerCheck.Connected
        journalFile.parentFile?.mkdirs()
        journalFile.writeText(JSONArray().put(JSONObject()
            .put("id", copyId)
            .put("slot", "A")
            .put("label", "Legacy copy")
            .put("phase", "READY")
            .put("operation", operationId)).toString())
        val journal = CopyJournal(journalFile)
        val legacy = journal.read().single()

        assertNull(legacy.runner)
        assertEquals(legacy, legacy.bindLegacy(connected) { false })
        assertEquals(legacy, legacy.bindLegacy(connected.copy(legacyAssetVerified = false)) { true })
        assertEquals(legacy, legacy.bindLegacy(connected.copy(create = UUID.randomUUID().toString())) { true })
        val pending = legacy.copy(phase = CopyPhase.DELETING)
        assertEquals(pending, pending.bindLegacy(connected) { true })

        val unverified = CopyController(app).reconcile().copies.single()
        assertEquals(CopyStatus.NEEDS_VERIFICATION, unverified.status)
        assertEquals(legacy, journal.read().single())

        val migrated = legacy.bindLegacy(connected) { true }
        assertEquals(legacy.copy(runner = connected.identity), migrated)
        val protocolOne = legacy.copy(runner = connected.identity.copy(protocol = 1, uid = null))
        assertEquals(migrated, protocolOne.bindLegacy(connected) { true })
        journal.write(listOf(migrated))
        assertEquals(listOf(migrated), journal.read())
    }

    @Test
    fun emptyRunnerWithoutJournalRequiresAndroidReset() {
        registerRunner { emptyStatus() }
        val controller = CopyController(app)
        val initial = controller.reconcile()
        assertFalse(initial.hasSpace)
        assertEquals(CopyStatus.UNLINKED, initial.runnerIssues[slot]?.status)

        val prepared = controller.beginReset(slot, null)
        val restarted = CopyController(app)
        assertFalse(restarted.reconcile().hasSpace)
        restarted.confirmReset(slot, RUNNER_UID + 1, prepared.attempt)
        assertFalse(restarted.reconcile().hasSpace)
        restarted.confirmReset(slot, RUNNER_UID, prepared.attempt)
        assertTrue(restarted.reconcile().hasSpace)
        assertEquals(CopyPhase.DELETED, CopyJournal(journalFile).read().single().phase)
    }

    @Test
    fun replacementRunnerCannotConfirmTheOldPendingReset() {
        registerRunner { emptyStatus() }
        val controller = CopyController(app)
        val first = controller.beginReset(slot, null)
        val resetId = checkNotNull(first.board.runnerIssues[slot]?.resetId)

        registerRunner(installedAt = INSTALLED_AT + 1) { emptyStatus(INSTALLED_AT + 1) }
        controller.confirmReset(slot, RUNNER_UID, first.attempt)
        val replaced = controller.reconcile()
        assertEquals(CopyStatus.NEEDS_VERIFICATION, replaced.runnerIssues[slot]?.status)
        assertFalse(replaced.hasSpace)
        assertEquals(resetId, replaced.runnerIssues[slot]?.resetId)
    }

    @Test
    fun replacementRunnerCannotReuseAnAlreadyConfirmedReset() {
        registerRunner { emptyStatus() }
        val controller = CopyController(app)
        val prepared = controller.beginReset(slot, null)
        controller.confirmReset(slot, RUNNER_UID, prepared.attempt)
        assertTrue(controller.reconcile().hasSpace)

        registerRunner(installedAt = INSTALLED_AT + 1) { emptyStatus(INSTALLED_AT + 1) }
        val replaced = controller.reconcile()
        assertEquals(CopyStatus.UNLINKED, replaced.runnerIssues[slot]?.status)
        assertFalse(replaced.hasSpace)
    }

    @Test
    fun lateResetReceiverCannotConfirmANewerAttempt() {
        registerRunner { emptyStatus() }
        val controller = CopyController(app)
        val first = controller.beginReset(slot, null)
        val recordId = checkNotNull(first.board.runnerIssues[slot]?.resetId)
        val second = controller.beginReset(slot, recordId)

        controller.confirmReset(slot, RUNNER_UID, first.attempt)
        assertFalse(controller.reconcile().hasSpace)
        controller.confirmReset(slot, RUNNER_UID, second.attempt)
        assertTrue(controller.reconcile().hasSpace)
    }

    @Test
    fun recoveredCreateConfirmsSameOperationWithoutReplayingIt() {
        registerRunner { readyStatus() }
        val identity = (RunnerConnection(app).read(slot) as RunnerCheck.Connected).identity
        val pending = CopyRecord(copyId, slot, "Pending copy", CopyPhase.CREATING, operationId, identity)
        val journal = CopyJournal(journalFile)
        journal.write(listOf(pending))
        val reopened = CopyController(app)
        val ready = reopened.reconcile().copies.single()

        assertEquals(CopyStatus.READY, ready.status)
        assertEquals(pending.copy(phase = CopyPhase.READY), journal.read().single())
        assertEquals(setOf(Contract.STATUS), calls.toSet())
    }

    @Test
    fun restoreAndOrdinaryPackageRemovalAreNotResetProof() {
        val event = Intent(Intent.ACTION_PACKAGE_DATA_CLEARED, Uri.fromParts("package", slot.packageName, null))
            .putExtra(Intent.EXTRA_UID, RUNNER_UID)
        assertEquals(slot to RUNNER_UID, resetEvent(event))
        assertNull(resetEvent(Intent(event).putExtra("android.intent.extra.IS_RESTORE", true)))
        assertNull(resetEvent(Intent(event).setAction(Intent.ACTION_PACKAGE_REMOVED)))
        assertNull(resetEvent(Intent(event).setData(Uri.parse("package:unrelated.runner"))))
    }

    @Test
    fun resetCanBeCancelledWhenPreviousCopyIsIntact() {
        registerRunner { readyStatus() }
        val identity = (RunnerConnection(app).read(slot) as RunnerCheck.Connected).identity
        val record = CopyRecord(copyId, slot, "Existing copy", CopyPhase.READY, operationId, identity)
        val journal = CopyJournal(journalFile)
        journal.write(listOf(record))
        val controller = CopyController(app)

        val prepared = controller.beginReset(slot, copyId)
        val reset = prepared.board.copies.single()
        assertEquals(CopyStatus.DELETING, reset.status)
        assertThrows(IllegalStateException::class.java) { controller.launch(copyId) }
        val restored = controller.cancelReset(copyId).copies.single()
        assertEquals(CopyStatus.READY, restored.status)
        assertEquals(record, journal.read().single())
        controller.confirmReset(slot, RUNNER_UID, prepared.attempt)
        assertEquals(record, journal.read().single())
    }

    @Test
    fun forgetRemovesOnlyTheUnverifiedAssignment() {
        registerRunner { emptyStatus() }
        val identity = (RunnerConnection(app).read(slot) as RunnerCheck.Connected).identity
        val journal = CopyJournal(journalFile)
        journal.write(listOf(CopyRecord(copyId, slot, "Orphaned copy", CopyPhase.READY, operationId, identity)))
        val board = CopyController(app).forget(copyId)
        assertTrue(board.copies.isEmpty())
        assertEquals(CopyStatus.UNLINKED, board.runnerIssues[slot]?.status)
        assertFalse(board.hasSpace)
        assertEquals(setOf(Contract.STATUS), calls.toSet())
    }

    private fun emptyStatus(installedAt: Long = INSTALLED_AT) = Bundle().apply {
        putIdentity()
        putLong(Contract.FIRST_INSTALL_TIME, installedAt)
        putBoolean(Contract.ASSET_READY, false)
    }

    private fun readyStatus() = emptyStatus().apply {
        putString(Contract.COPY_ID, copyId)
        putString(Contract.OPERATION_ID, operationId)
        putBoolean(Contract.ASSET_READY, true)
        putBoolean(Contract.LEGACY_ASSET_VERIFIED, true)
    }

    private fun Bundle.putManifestIdentity() {
        putIdentity()
        putString(Contract.GUEST_DIGEST_KEY, "sha256:${Contract.GUEST_DIGEST}")
    }

    @Suppress("DEPRECATION")
    private fun installPackage(name: String, provider: ProviderInfo? = null, installedAt: Long = INSTALLED_AT) {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = name
            firstInstallTime = installedAt
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                enabled = true
                uid = RUNNER_UID
            }
            signatures = arrayOf(signer)
            signingInfo = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(signer)) }
            providers = provider?.let { arrayOf(it) }
        })
    }

    private fun registerRunner(
        manifestIdentity: Bundle = Bundle().apply { putManifestIdentity() },
        installedAt: Long = INSTALLED_AT,
        response: () -> Bundle,
    ) {
        val providerInfo = ProviderInfo().apply {
            authority = slot.authority
            packageName = slot.packageName
            name = Contract.PROVIDER_CLASS
            readPermission = Contract.PERMISSION
            writePermission = Contract.PERMISSION
            exported = true
            enabled = true
            metaData = manifestIdentity
        }
        installPackage(slot.packageName, providerInfo, installedAt)
        ShadowContentResolver.registerProviderInternal(slot.authority, object : ContentProvider() {
            override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
                calls += method
                assertTrue(requireNotNull(extras).matchesIdentity())
                assertEquals(installedAt, extras.getLong(Contract.FIRST_INSTALL_TIME))
                return response()
            }

            override fun onCreate() = true
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               selectionArgs: Array<out String>?, sortOrder: String?) = null
            override fun getType(uri: Uri) = null
            override fun insert(uri: Uri, values: ContentValues?) = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?,
                                selectionArgs: Array<out String>?) = 0
        })
    }

    private companion object {
        const val INSTALLED_AT = 12345L
        const val RUNNER_UID = 11087
    }
}
