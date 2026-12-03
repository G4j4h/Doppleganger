package com.doppelganger.virtualcopies.companion

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import com.doppelganger.virtualcopies.runtime.RunnerContract as Contract
import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import com.doppelganger.virtualcopies.runtime.RunnerContract.matchesIdentity
import com.doppelganger.virtualcopies.runtime.RunnerContract.putIdentity
import java.security.MessageDigest

internal data class RunnerIdentity(
    val packageName: String,
    val signerDigest: String,
    val installedAt: Long,
    val protocol: Int,
    val guestPackage: String,
    val guestDigest: String,
    val uid: Int? = null,
) {
    fun matches(current: RunnerIdentity) = (uid == null || uid == current.uid) && copy(uid = current.uid) == current
}

internal sealed interface RunnerCheck {
    data class Problem(val status: CopyStatus) : RunnerCheck

    data class Connected(
        val identity: RunnerIdentity,
        val owner: String?,
        val create: String?,
        val delete: String?,
        val assetReady: Boolean,
        val legacyAssetVerified: Boolean,
    ) : RunnerCheck {
        val isEmpty get() = owner == null && create == null && delete == null

        fun readyFor(copy: CopyRecord) =
            assetReady && owner == copy.id && create == copy.operation && delete == null
    }
}

internal class RunnerConnection(private val app: Context) {
    fun read(slot: Slot): RunnerCheck = try {
        val identity = inspect(slot)
        val reply = invoke(slot, identity, Contract.STATUS, Bundle())
        if (!reply.matchesIdentity() ||
            reply.getLong(Contract.FIRST_INSTALL_TIME) != identity.installedAt ||
            !reply.containsKey(Contract.ASSET_READY)
        ) throw IncompatibleRunner("Status contract mismatch")
        val owner = reply.uuid(Contract.COPY_ID)
        val create = reply.uuid(Contract.OPERATION_ID)
        val delete = reply.uuid(Contract.DELETE_ID)
        val assetReady = reply.getBoolean(Contract.ASSET_READY)
        if ((owner == null) != (create == null) ||
            (owner == null && delete != null) ||
            (assetReady && (owner == null || delete != null))
        ) throw IncompatibleRunner("Inconsistent runner status")
        RunnerCheck.Connected(
            identity, owner, create, delete, assetReady, reply.getBoolean(Contract.LEGACY_ASSET_VERIFIED),
        )
    } catch (_: PackageManager.NameNotFoundException) {
        RunnerCheck.Problem(CopyStatus.MISSING)
    } catch (exception: IncompatibleRunner) {
        Log.w(TAG, "Runner ${slot.name} incompatible: ${exception.message}")
        RunnerCheck.Problem(CopyStatus.INCOMPATIBLE)
    } catch (exception: SecurityException) {
        Log.w(TAG, "Runner ${slot.name} rejected the controller", exception)
        RunnerCheck.Problem(CopyStatus.INCOMPATIBLE)
    } catch (exception: Exception) {
        Log.w(TAG, "Runner ${slot.name} unavailable", exception)
        RunnerCheck.Problem(CopyStatus.UNAVAILABLE)
    }

    fun call(slot: Slot, identity: RunnerIdentity, method: String, args: Bundle): Bundle {
        check(identity.matches(inspect(slot))) { "Runner changed since the copy was assigned" }
        return invoke(slot, identity, method, args)
    }

    @Suppress("DEPRECATION")
    fun inspect(slot: Slot): RunnerIdentity {
        val pm = app.packageManager
        val pkg = pm.getPackageInfo(slot.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signer = pkg.signingInfo?.apkContentsSigners?.singleOrNull()
        val endpoint = pm.resolveContentProvider(slot.authority, PackageManager.GET_META_DATA)
        val meta = endpoint?.metaData
        if (signer == null || pkg.firstInstallTime <= 0 ||
            pm.checkSignatures(app.packageName, slot.packageName) != PackageManager.SIGNATURE_MATCH ||
            endpoint?.packageName != slot.packageName || endpoint.name != Contract.PROVIDER_CLASS ||
            !endpoint.exported || endpoint.readPermission != Contract.PERMISSION ||
            endpoint.writePermission != Contract.PERMISSION ||
            meta?.getInt(Contract.PROTOCOL_KEY) != Contract.PROTOCOL ||
            meta.getString(Contract.GUEST_PACKAGE_KEY) != Contract.GUEST_PACKAGE ||
            meta.getString(Contract.GUEST_DIGEST_KEY) != "sha256:${Contract.GUEST_DIGEST}"
        ) throw IncompatibleRunner("Installed package, provider, or build metadata does not match")
        val digest = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
        return RunnerIdentity(
            pkg.packageName,
            digest.joinToString("") { "%02x".format(it) },
            pkg.firstInstallTime,
            Contract.PROTOCOL,
            Contract.GUEST_PACKAGE,
            Contract.GUEST_DIGEST,
            requireNotNull(pkg.applicationInfo).uid,
        )
    }

    private fun invoke(slot: Slot, identity: RunnerIdentity, method: String, args: Bundle): Bundle {
        args.putIdentity()
        args.putLong(Contract.FIRST_INSTALL_TIME, identity.installedAt)
        return checkNotNull(app.contentResolver.call(slot.uri, method, null, args)) {
            "Runner returned no result"
        }
    }

    private fun Bundle.uuid(key: String): String? = try {
        getString(key)?.let(Contract::requireUuid)
    } catch (_: IllegalArgumentException) {
        throw IncompatibleRunner("Invalid runner UUID")
    }

    private class IncompatibleRunner(message: String) : IllegalStateException(message)

    private companion object {
        const val TAG = "VirtualCopiesConnection"
    }
}
