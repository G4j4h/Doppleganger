package com.doppelganger.clone.sandbox

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.core.content.IntentCompat
import com.doppelganger.clone.security.PackageNameValidator
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Durable final results; confirmation Intents never leave the Work Profile. */
internal class PackageOperationStore(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences("package_operations", Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Serializable
    data class Operation(
        val id: Int, val packageName: String, val uninstall: Boolean,
        val sessionId: Int = -1, val wasFrozen: Boolean = false,
        val status: Int = RUNNING, val createdAt: Long = System.currentTimeMillis(),
        val processToken: String = currentProcess,
        /** Set once the system confirmation was started, so it is never shown a second time. */
        val confirmationShown: Boolean = false,
    )

    fun read(id: Int): Operation? = synchronized(lock) {
        prefs.getString(id.toString(), null)?.let { json.decodeFromString<Operation>(it) }
    }

    fun pending(packageName: String, uninstall: Boolean): Operation? = synchronized(lock) {
        expireLocked()
        prefs.all.values.filterIsInstance<String>().map { json.decodeFromString<Operation>(it) }
            .firstOrNull { it.packageName == packageName && it.uninstall == uninstall && it.status > SUCCEEDED }
    }

    /**
     * Fails operations that can no longer finish (for example a confirmation that was shown and
     * dismissed without a result), so they stop blocking new work on the same package, and drops
     * old final results so the store does not grow without limit.
     */
    private fun expireLocked() {
        val now = clock()
        val all = prefs.all.values.filterIsInstance<String>().map { json.decodeFromString<Operation>(it) }
        for (op in all) {
            val age = now - op.createdAt
            if (op.status > SUCCEEDED && age > STALE_AFTER_MS) {
                if (!op.uninstall && op.sessionId >= 0) {
                    runCatching { context.packageManager.packageInstaller.abandonSession(op.sessionId) }
                }
                android.util.Log.w("PackageOperationStore", "Expired stuck operation ${op.id} for ${op.packageName}")
                finish(op, FAILED)
            }
        }
        val expiredResults = all.filter { it.status <= SUCCEEDED && now - it.createdAt > RETAIN_RESULT_MS }
        if (expiredResults.isNotEmpty()) {
            val editor = prefs.edit()
            expiredResults.forEach { editor.remove(it.id.toString()) }
            check(editor.commit()) { "Could not prune package operations" }
        }
    }

    fun status(id: Int): Int = synchronized(lock) {
        val op = read(id) ?: return@synchronized FAILED
        if (op.status > SUCCEEDED && op.processToken != currentProcess) reattachLocked(op)
        read(id)?.status ?: FAILED
    }

    /**
     * The agent process died while [op] was open. The status PendingIntent is held by the system
     * and still delivers the OS result, so only the in-memory confirmation Intent can be lost.
     * Never re-issue work the OS already finished, or a confirmation the user may still see.
     */
    private fun reattachLocked(op: Operation) {
        confirmations.remove(op.id)
        val installer = context.packageManager.packageInstaller
        when {
            completedInOs(op) -> finish(op, SUCCEEDED)
            !op.uninstall && op.status == RUNNING &&
                runCatching { installer.getSessionInfo(op.sessionId)?.isCommitted }.getOrNull() != true -> {
                // The process died before commit, so no result will ever arrive.
                runCatching { installer.abandonSession(op.sessionId) }
                finish(op, FAILED)
            }
            op.status == RUNNING || op.confirmationShown -> save(op.copy(processToken = currentProcess))
            op.uninstall -> {
                val fresh = op.copy(status = RUNNING, processToken = currentProcess)
                save(fresh)
                try { installer.uninstall(op.packageName, callback(fresh).intentSender) } catch (_: Exception) { finish(fresh, FAILED) }
            }
            else -> {
                // A committed session's lost confirmation cannot be fetched again; free it so Clone can be retried.
                runCatching { installer.abandonSession(op.sessionId) }
                finish(op, FAILED)
            }
        }
    }

    fun create(packageName: String, uninstall: Boolean, sessionId: Int = -1, wasFrozen: Boolean = false): Operation = synchronized(lock) {
        PackageNameValidator.requireValidPackageName(packageName)
        val id = generateSequence { random.nextInt(Int.MAX_VALUE - 1) + 1 }.first { !prefs.contains(it.toString()) }
        val op = Operation(id, packageName, uninstall, sessionId, wasFrozen, createdAt = clock())
        save(op)
        op
    }

    private fun save(op: Operation) {
        check(prefs.edit().putString(op.id.toString(), json.encodeToString(Operation.serializer(), op)).commit()) {
            "Could not persist package operation"
        }
    }

    fun callback(op: Operation): PendingIntent = PendingIntent.getBroadcast(
        context, op.id,
        Intent(context, if (op.uninstall) UninstallStatusReceiver::class.java else InstallStatusReceiver::class.java)
            .putExtra(EXTRA_OPERATION_ID, op.id),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun receive(intent: Intent) = synchronized(lock) {
        val id = intent.getIntExtra(EXTRA_OPERATION_ID, -1)
        val op = read(id) ?: return@synchronized
        if (op.status <= SUCCEEDED) return@synchronized
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        android.util.Log.i("PackageOperationStore", "Operation $id for ${op.packageName}: status=$status, ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirmation == null) finish(op, FAILED)
            else {
                confirmations[id] = confirmation
                save(op.copy(status = NEEDS_CONFIRMATION, confirmationShown = false))
            }
        } else {
            finish(op, if (status == PackageInstaller.STATUS_SUCCESS && completedInOs(op)) SUCCEEDED else FAILED)
        }
    }

    private fun completedInOs(op: Operation): Boolean {
        val ai = try {
            context.packageManager.getApplicationInfo(op.packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        } catch (_: PackageManager.NameNotFoundException) { null }
        val installed = ai != null && ai.flags and ApplicationInfo.FLAG_INSTALLED != 0
        return if (op.uninstall) !installed else installed
    }

    fun fail(id: Int) = synchronized(lock) { read(id)?.let { finish(it, FAILED) } }

    private fun finish(op: Operation, status: Int) {
        var finalStatus = status
        try {
            if (!op.uninstall && status == SUCCEEDED) {
                val dpm = context.getSystemService(DevicePolicyManager::class.java)
                check(dpm != null && dpm.setApplicationHidden(CloneAdminReceiver.getComponentName(context), op.packageName, false))
            }
            if (op.uninstall && op.wasFrozen && status != SUCCEEDED) {
                val dpm = context.getSystemService(DevicePolicyManager::class.java)
                check(dpm != null && dpm.setApplicationHidden(CloneAdminReceiver.getComponentName(context), op.packageName, true))
            }
        } catch (e: Exception) {
            finalStatus = FAILED
            android.util.Log.e("PackageOperationStore", "Could not restore visibility for ${op.packageName}", e)
        }
        save(op.copy(status = finalStatus))
        confirmations.remove(op.id)
        callback(op).cancel()
    }

    fun consumeConfirmation(id: Int): Intent? = synchronized(lock) {
        val confirmation = confirmations.remove(id) ?: return@synchronized null
        read(id)?.let { save(it.copy(confirmationShown = true)) }
        confirmation
    }

    companion object {
        const val FAILED = -1
        const val SUCCEEDED = 0
        const val RUNNING = 1
        const val NEEDS_CONFIRMATION = 2
        const val EXTRA_OPERATION_ID = "package_operation_id"
        /** Longer than the Personal side's 10-minute wait, so a live operation is never expired early. */
        const val STALE_AFTER_MS = 15L * 60L * 1000L
        const val RETAIN_RESULT_MS = 24L * 60L * 60L * 1000L
        private val lock = Any()
        private val random = SecureRandom()
        private val currentProcess = java.util.UUID.randomUUID().toString()
        private val confirmations = ConcurrentHashMap<Int, Intent>()
    }
}
