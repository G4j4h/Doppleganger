package com.doppelganger.virtualcopies.companion

import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import android.util.Log
import com.doppelganger.virtualcopies.runtime.FixtureArtifact
import com.doppelganger.virtualcopies.runtime.RunnerContract as Contract
import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.TimeoutException

internal enum class CopyPhase { CREATING, READY, DELETING, DELETED }

internal enum class CopyStatus {
    CREATING, READY, DELETING, MISSING, UNAVAILABLE, INCOMPATIBLE, NEEDS_VERIFICATION, UNLINKED
}

internal data class CopyRecord(
    val id: String,
    val slot: Slot,
    val label: String,
    val phase: CopyPhase,
    val operation: String,
    val runner: RunnerIdentity? = null,
    val reset: String? = null,
) {
    fun bindLegacy(connected: RunnerCheck.Connected, hasVerifiedImport: () -> Boolean): CopyRecord =
        if ((runner == null || (runner.protocol == 1 && runner.copy(protocol = Contract.PROTOCOL).matches(connected.identity))) &&
            phase == CopyPhase.READY && connected.readyFor(this) &&
            connected.legacyAssetVerified && hasVerifiedImport()
        ) copy(runner = connected.identity) else this
}

internal data class SlotIssue(val status: CopyStatus, val canReset: Boolean, val resetId: String? = null)

internal data class CopyView(val record: CopyRecord, val status: CopyStatus, val canCancelReset: Boolean = false) {
    val awaitingRunner get() = when (status) {
        CopyStatus.CREATING, CopyStatus.DELETING -> true
        CopyStatus.UNAVAILABLE -> record.runner != null &&
            (record.phase == CopyPhase.CREATING || record.phase == CopyPhase.DELETING)
        else -> false
    }
}

internal data class CopyBoard(
    val copies: List<CopyView>,
    val hasSpace: Boolean,
    val runnerIssues: Map<Slot, SlotIssue> = emptyMap(),
)

internal data class ResetPreparation(val board: CopyBoard, val attempt: String)

/** The caller serializes journal access. IPC runs off that worker with per-slot deadlines. */
internal class CopyController(
    private val app: Context,
    private val calls: RunnerCalls = RunnerCalls(),
) {
    private val journal = CopyJournal(File(app.noBackupFilesDir, "copies.json"))
    private val connection = RunnerConnection(app)

    fun create(label: String): CopyBoard {
        val name = validatedLabel(label)
        val records = journal.read()
        val apk = FixtureArtifact.verifiedFile(app)
        val runners = calls.readAll(connection::read)
        val (slot, runner) = checkNotNull(runners.entries.firstNotNullOfOrNull { (slot, check) ->
            (check as? RunnerCheck.Connected)?.takeIf { canCreate(records, slot, it) }?.let { slot to it }
        }) { "No verified clean runner is available" }
        val record = CopyRecord(newId(), slot, name, CopyPhase.CREATING, newId(), runner.identity)
        journal.write(records.filterNot { it.slot == slot && it.phase == CopyPhase.DELETED } + record)
        submitCreate(record, apk)
        return reconcile()
    }

    fun rename(id: String, label: String): CopyBoard {
        val name = validatedLabel(label)
        replaceReady(id) { it.copy(label = name) }
        return reconcile()
    }

    fun retryCreate(id: String): CopyBoard {
        val copy = journal.read().active().firstOrNull {
            it.id == id && it.phase == CopyPhase.CREATING && it.runner != null
        } ?: error("No creation can be retried")
        val runner = readSlot(copy.slot) as? RunnerCheck.Connected ?: return reconcile()
        if (copy.runner?.matches(runner.identity) == true && runner.isEmpty) {
            submitCreate(copy, FixtureArtifact.verifiedFile(app))
        }
        return reconcile()
    }

    fun beginReset(slot: Slot, copyId: String?): ResetPreparation {
        val records = journal.read()
        val active = records.active().singleOrNull { it.slot == slot }
        check(active?.id == copyId) { "Runner assignment changed" }
        val identity = calls.call(slot) { connection.inspect(slot) }
        check(identity.uid != null) { "Runner UID is unavailable" }
        val request = active ?: CopyRecord(newId(), slot, "", CopyPhase.DELETING, newId())
        val reset = newId()
        val pending = request.copy(phase = CopyPhase.DELETING, runner = identity, reset = reset)
        journal.write(records.filterNot { it.slot == slot } + pending)
        return ResetPreparation(reconcile(), reset)
    }

    fun cancelReset(id: String): CopyBoard {
        val records = journal.read()
        val pending = records.single { it.id == id && it.phase == CopyPhase.DELETING && it.reset != null }
        val previous = pending.copy(phase = CopyPhase.READY, reset = null)
        if (pending.label.isEmpty()) {
            journal.write(records - pending)
        } else {
            check(status(previous, readSlot(pending.slot)) == CopyStatus.READY) {
                "The previous assignment could not be verified"
            }
            journal.write(records.map { if (it == pending) previous else it })
        }
        return reconcile()
    }

    fun forget(id: String): CopyBoard {
        val records = journal.read()
        val copy = records.active().single { it.id == id && it.label.isNotEmpty() }
        val state = status(copy, readSlot(copy.slot))
        check(state != CopyStatus.READY && state != CopyStatus.CREATING) { "Copy is still assigned" }
        val remaining = if (copy.reset == null) records - copy
            else records.map { if (it == copy) it.copy(label = "") else it }
        journal.write(remaining)
        return reconcile()
    }

    /** Called only for the protected Android broadcast. Runner preferences cannot confirm deletion. */
    fun confirmReset(slot: Slot, broadcastUid: Int, attempt: String) {
        val records = journal.read()
        val pending = records.singleOrNull {
            it.slot == slot && it.phase == CopyPhase.DELETING && it.reset == attempt
        } ?: return
        val identity = runCatching { connection.inspect(slot) }.getOrNull() ?: return
        if (identity.uid != broadcastUid || pending.runner != identity) return
        journal.write(records.map { if (it == pending) it.copy(phase = CopyPhase.DELETED) else it })
    }

    fun reconcile(): CopyBoard {
        val before = journal.read()
        val runners = calls.readAll(connection::read)
        val legacyImportVerified by lazy {
            FixtureArtifact.hasOnlyExpectedArtifact(app) &&
                runCatching { FixtureArtifact.verifiedFile(app) }.isSuccess
        }
        val after = before.map { copy ->
            val runner = runners[copy.slot] as? RunnerCheck.Connected ?: return@map copy
            if (copy.runner == null || copy.runner.protocol == 1) {
                // The legacy journal did not bind an artifact or installation to pending operations.
                return@map copy.bindLegacy(runner) { legacyImportVerified }
            }
            if (copy.runner.matches(runner.identity) && copy.phase == CopyPhase.CREATING && runner.readyFor(copy)) {
                copy.copy(phase = CopyPhase.READY)
            } else {
                copy
            }
        }
        if (after != before) {
            journal.write(after)
            before.zip(after).filter { (old, current) -> old.phase != current.phase }.forEach { (_, current) ->
                Log.i(TAG, "Journal confirmed ${current.phase} for ${current.id} (${current.operation})")
            }
        }
        val active = after.active()
        val assigned = active.filter { it.label.isNotEmpty() }
        val items = assigned.map { copy ->
            val runner = runners.getValue(copy.slot)
            CopyView(copy, status(copy, runner), copy.reset != null &&
                status(copy.copy(phase = CopyPhase.READY, reset = null), runner) == CopyStatus.READY)
        }
        val used = assigned.map { it.slot }.toSet()
        val issues = runners.filterKeys { it !in used }.mapNotNull { (slot, runner) ->
            val reset = active.singleOrNull { it.slot == slot }
            val problem = runner as? RunnerCheck.Problem
            val issue = when {
                reset != null -> SlotIssue(status(reset, runner), problem == null, reset.id)
                problem != null -> SlotIssue(problem.status, false)
                runner is RunnerCheck.Connected && !canCreate(after, slot, runner) ->
                    SlotIssue(CopyStatus.UNLINKED, true)
                else -> null
            }
            issue?.let { slot to it }
        }.toMap()
        return CopyBoard(items, runners.any { (slot, runner) ->
            runner is RunnerCheck.Connected && canCreate(after, slot, runner)
        }, issues)
    }

    @Suppress("DEPRECATION")
    fun launch(id: String): PendingIntent {
        val copy = verifiedReady(journal.read(), id)
        val identity = checkNotNull(copy.runner)
        val response = calls.call(copy.slot) { connection.call(copy.slot, identity, Contract.OPEN, request(copy)) }
        return checkNotNull(response.getParcelable<PendingIntent>(Contract.LAUNCH))
            .also {
                check(it.creatorPackage == identity.packageName)
                if (Build.VERSION.SDK_INT >= 31) check(it.isImmutable)
            }
    }

    private fun submitCreate(copy: CopyRecord, apk: File) {
        try {
            val identity = checkNotNull(copy.runner)
            calls.call(copy.slot) {
                ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use {
                    val args = request(copy).apply { putParcelable(Contract.APK, it) }
                    connection.call(copy.slot, identity, Contract.CREATE, args)
                }
            }
        } catch (exception: Exception) {
            // The remote effect may have completed before its Binder response was lost.
            Log.w(TAG, "Pending create for ${copy.id} will be reconciled", exception)
        }
    }

    private fun readSlot(slot: Slot): RunnerCheck = try {
        calls.call(slot) { connection.read(slot) }
    } catch (_: TimeoutException) {
        RunnerCheck.Problem(CopyStatus.UNAVAILABLE)
    }

    private fun canCreate(records: List<CopyRecord>, slot: Slot, runner: RunnerCheck.Connected) =
        runner.isEmpty && records.active().none { it.slot == slot } && records.any {
            it.slot == slot && it.phase == CopyPhase.DELETED && it.reset != null && it.runner == runner.identity
        }

    private fun request(copy: CopyRecord) = Bundle().apply {
        putString(Contract.COPY_ID, copy.id)
        putString(Contract.OPERATION_ID, copy.operation)
    }

    private fun status(copy: CopyRecord, check: RunnerCheck): CopyStatus {
        if (check is RunnerCheck.Problem) return check.status
        val runner = check as RunnerCheck.Connected
        if (copy.runner?.matches(runner.identity) != true) return CopyStatus.NEEDS_VERIFICATION
        if (copy.reset != null && copy.phase == CopyPhase.DELETING) return CopyStatus.DELETING
        if (runner.owner != null && runner.owner != copy.id) return CopyStatus.INCOMPATIBLE
        return when (copy.phase) {
            CopyPhase.READY -> if (runner.readyFor(copy)) CopyStatus.READY else CopyStatus.NEEDS_VERIFICATION
            CopyPhase.CREATING -> if (runner.isEmpty) CopyStatus.CREATING else CopyStatus.NEEDS_VERIFICATION
            CopyPhase.DELETING -> CopyStatus.NEEDS_VERIFICATION
            CopyPhase.DELETED -> error("Deleted copies are excluded from the board")
        }
    }

    private fun replaceReady(id: String, transform: (CopyRecord) -> CopyRecord) {
        val records = journal.read()
        val copy = verifiedReady(records, id)
        journal.write(records.map { if (it.id == copy.id) transform(it) else it })
    }

    private fun verifiedReady(records: List<CopyRecord>, id: String): CopyRecord {
        val copy = records.firstOrNull { it.id == id && it.phase == CopyPhase.READY }
            ?: error("Copy is no longer ready")
        check(status(copy, readSlot(copy.slot)) == CopyStatus.READY) { "Copy pairing needs verification" }
        return copy
    }

    private fun List<CopyRecord>.active() = filter { it.phase != CopyPhase.DELETED }

    private fun validatedLabel(value: String): String =
        value.trim().also { require(it.length in 1..48) { "Use a name with 1–48 characters" } }

    private fun newId() = UUID.randomUUID().toString()

    private companion object {
        const val TAG = "VirtualCopiesJournal"
    }
}

internal class CopyJournal(private val path: File) {
    private val storage = AtomicFile(path)

    fun read(): List<CopyRecord> {
        val bytes = try {
            storage.readFully()
        } catch (missing: java.io.FileNotFoundException) {
            if (storage.baseFile.exists()) throw missing
            return emptyList()
        }
        val items = JSONArray(bytes.toString(Charsets.UTF_8))
        val records = List(items.length()) { index ->
            val row = items.getJSONObject(index)
            CopyRecord(
                Contract.requireUuid(row.getString("id")),
                Slot.valueOf(row.getString("slot")),
                row.getString("label"),
                CopyPhase.valueOf(row.getString("phase")),
                Contract.requireUuid(row.getString("operation")),
                if (row.has("runner")) readIdentity(row.getJSONObject("runner")) else null,
                if (row.has("reset")) Contract.requireUuid(row.getString("reset")) else null,
            )
        }
        check(records.distinctBy(CopyRecord::id).size == records.size) { "Duplicate copy ID" }
        val active = records.filter { it.phase != CopyPhase.DELETED }
        check(active.distinctBy(CopyRecord::slot).size == active.size) { "Runner slot assigned more than once" }
        return records
    }

    fun write(records: List<CopyRecord>) {
        val data = JSONArray()
        records.forEach { record ->
            data.put(JSONObject()
                .put("id", record.id)
                .put("slot", record.slot.name)
                .put("label", record.label)
                .put("phase", record.phase.name)
                .put("operation", record.operation)
                .put("runner", record.runner?.let(::writeIdentity))
                .put("reset", record.reset))
        }
        val temporary = File.createTempFile("copies-", ".tmp", path.parentFile)
        try {
            FileOutputStream(temporary).use {
                it.write(data.toString().toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            Files.move(temporary.toPath(), path.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun readIdentity(data: JSONObject) = RunnerIdentity(
        data.getString("package"),
        data.getString("signerDigest"),
        data.getLong("installedAt"),
        data.getInt("protocol"),
        data.getString("guestPackage"),
        data.getString("guestDigest"),
        if (data.has("uid")) data.getInt("uid") else null,
    )

    private fun writeIdentity(runner: RunnerIdentity) = JSONObject()
        .put("package", runner.packageName)
        .put("signerDigest", runner.signerDigest)
        .put("installedAt", runner.installedAt)
        .put("protocol", runner.protocol)
        .put("guestPackage", runner.guestPackage)
        .put("guestDigest", runner.guestDigest)
        .put("uid", runner.uid)
}
