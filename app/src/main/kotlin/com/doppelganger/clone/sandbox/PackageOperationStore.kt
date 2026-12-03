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
internal class PackageOperationStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("package_operations", Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Serializable
    data class Operation(
        val id: Int, val packageName: String, val uninstall: Boolean,
        val sessionId: Int = -1, val wasFrozen: Boolean = false,
        val status: Int = RUNNING, val createdAt: Long = System.currentTimeMillis(),
        val processToken: String = currentProcess,
    )

    fun read(id: Int): Operation? = synchronized(lock) {
        prefs.getString(id.toString(), null)?.let { json.decodeFromString<Operation>(it) }
    }

    fun pending(packageName: String, uninstall: Boolean): Operation? = synchronized(lock) {
        prefs.all.values.filterIsInstance<String>().map { json.decodeFromString<Operation>(it) }
            .firstOrNull { it.packageName == packageName && it.uninstall == uninstall && it.status > SUCCEEDED }
    }

    fun status(id: Int): Int = synchronized(lock) {
        var op = read(id) ?: return@synchronized FAILED
        if (op.status > SUCCEEDED && op.processToken != currentProcess) {
            // Reattach the status receiver after process death; never trust a missing in-memory Intent.
            op = op.copy(status = RUNNING, processToken = currentProcess)
            save(op)
            try {
                if (op.uninstall) context.packageManager.packageInstaller.uninstall(op.packageName, callback(op).intentSender)
                else context.packageManager.packageInstaller.openSession(op.sessionId).use { it.commit(callback(op).intentSender) }
            } catch (_: Exception) { finish(op, FAILED) }
        }
        read(id)?.status ?: FAILED
    }

    fun create(packageName: String, uninstall: Boolean, sessionId: Int = -1, wasFrozen: Boolean = false): Operation = synchronized(lock) {
        PackageNameValidator.requireValidPackageName(packageName)
        val id = generateSequence { random.nextInt(Int.MAX_VALUE - 1) + 1 }.first { !prefs.contains(it.toString()) }
        val op = Operation(id, packageName, uninstall, sessionId, wasFrozen)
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
                save(op.copy(status = NEEDS_CONFIRMATION))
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

    fun consumeConfirmation(id: Int): Intent? = synchronized(lock) { confirmations.remove(id) }

    companion object {
        const val FAILED = -1
        const val SUCCEEDED = 0
        const val RUNNING = 1
        const val NEEDS_CONFIRMATION = 2
        const val EXTRA_OPERATION_ID = "package_operation_id"
        private val lock = Any()
        private val random = SecureRandom()
        private val currentProcess = java.util.UUID.randomUUID().toString()
        private val confirmations = ConcurrentHashMap<Int, Intent>()
    }
}
