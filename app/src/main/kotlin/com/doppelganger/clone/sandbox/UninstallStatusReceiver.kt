package com.doppelganger.clone.sandbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat

/**
 * Explicit internal receiver for PackageInstaller.uninstall() callbacks inside the Work Profile.
 * Validates confirmation intents per android-intent-security before launching.
 */
class UninstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmIntent = IntentCompat.getParcelableExtra(
                intent,
                Intent.EXTRA_INTENT,
                Intent::class.java
            ) ?: return

            // Strip any URI permission grant flags and selector per android-intent-security
            val forbiddenUriFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            if ((confirmIntent.flags and forbiddenUriFlags) != 0) {
                Log.w(TAG, "Blocked uninstall confirmation intent with URI permission flags")
                return
            }
            confirmIntent.selector = null

            val resolved = confirmIntent.resolveActivity(context.packageManager) ?: return
            // Only allow Android's system package installer activities
            if (!resolved.packageName.contains("packageinstaller", ignoreCase = true) &&
                resolved.packageName != "android"
            ) {
                Log.w(TAG, "Blocked unexpected uninstall handler: ${resolved.packageName}")
                return
            }
            confirmIntent.component = resolved
            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(confirmIntent)
        }
    }

    companion object {
        private const val TAG = "UninstallReceiver"
    }
}
