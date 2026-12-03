package com.doppelganger.virtualcopies.runner

import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import com.doppelganger.virtualcopies.runtime.FixtureArtifact
import com.doppelganger.virtualcopies.runtime.FixtureHostActivity
import com.doppelganger.virtualcopies.runtime.RunnerContract.matchesIdentity
import com.doppelganger.virtualcopies.runtime.RunnerContract.putIdentity
import com.doppelganger.virtualcopies.runtime.RunnerContract as Contract

class RunnerControlProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    @Synchronized
    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireNotNull(context)
        enforceController(app)
        val request = requireNotNull(extras)
        check(request.matchesIdentity()) { "Runner build or protocol mismatch" }
        val installedAt = app.packageManager.getPackageInfo(app.packageName, 0).firstInstallTime
        check(request.getLong(Contract.FIRST_INSTALL_TIME) == installedAt) { "Runner installation changed" }
        val state = app.getSharedPreferences("runner", Context.MODE_PRIVATE)
        val owner = state.getString(Contract.COPY_ID, null)
        val create = state.getString(Contract.OPERATION_ID, null)
        val delete = state.getString(Contract.DELETE_ID, null)

        if (method == Contract.STATUS) {
            val assetReady = owner != null && delete == null && hasVerifiedAsset(app)
            return Bundle().apply {
                putIdentity()
                putLong(Contract.FIRST_INSTALL_TIME, installedAt)
                putString(Contract.COPY_ID, owner)
                putString(Contract.OPERATION_ID, create)
                putString(Contract.DELETE_ID, delete)
                putBoolean(Contract.ASSET_READY, assetReady)
                putBoolean(Contract.LEGACY_ASSET_VERIFIED, assetReady && FixtureArtifact.hasOnlyExpectedArtifact(app))
            }
        }

        val copyId = Contract.requireUuid(request.getString(Contract.COPY_ID))
        val operation = Contract.requireUuid(request.getString(Contract.OPERATION_ID))
        return when (method) {
            Contract.CREATE -> {
                val apk = requireNotNull(request.getParcelable<ParcelFileDescriptor>(Contract.APK))
                ParcelFileDescriptor.AutoCloseInputStream(apk).use { input ->
                    check(delete == null && (owner == null || (owner == copyId && create == operation))) {
                        "Runner belongs to another copy or operation"
                    }
                    if (owner == null) {
                        FixtureArtifact.importFrom(app, input)
                        check(state.edit()
                            .putString(Contract.COPY_ID, copyId)
                            .putString(Contract.OPERATION_ID, operation)
                            .commit()) { "Could not persist the runner assignment" }
                    } else {
                        FixtureArtifact.verifiedFile(app)
                    }
                }
                Bundle.EMPTY
            }
            Contract.OPEN -> {
                check(copyId == owner && operation == create && delete == null) { "Copy is not ready to open" }
                FixtureArtifact.verifiedFile(app)
                Bundle().apply {
                    putParcelable(Contract.LAUNCH, PendingIntent.getActivity(
                        app,
                        0,
                        launchIntent(app, copyId),
                        PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
                    ))
                }
            }
            else -> throw UnsupportedOperationException(method)
        }
    }

    private fun hasVerifiedAsset(app: Context): Boolean = try {
        FixtureArtifact.verifiedFile(app)
        true
    } catch (_: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    private fun enforceController(app: Context) {
        app.enforceCallingPermission(Contract.PERMISSION, "Only the lab controller can access runners")
        val uid = Binder.getCallingUid()
        val expected = app.packageManager.getApplicationInfo(Contract.CONTROLLER, 0).uid
        if (callingPackage != Contract.CONTROLLER || uid != expected || uid == Process.myUid() ||
            app.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Unexpected runner controller")
        }
    }

    private fun launchIntent(app: Context, copyId: String) = Intent(app, FixtureHostActivity::class.java)
        .setData(Uri.parse("lab-fixture://copy/$copyId"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = unsupported()
    override fun getType(uri: Uri): String? = unsupported()
    override fun insert(uri: Uri, values: ContentValues?): Uri? = unsupported()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = unsupported()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Runner commands use call()")

}
