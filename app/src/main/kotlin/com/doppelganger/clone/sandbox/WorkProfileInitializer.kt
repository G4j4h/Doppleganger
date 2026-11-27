package com.doppelganger.clone.sandbox

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import com.doppelganger.clone.MainActivity
import com.doppelganger.clone.R

object WorkProfileInitializer {

    fun finalizeWorkProfile(context: Context) {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isProfileOwnerApp(appContext.packageName)) return

        val admin = CloneAdminReceiver.getComponentName(appContext)
        val pm = appContext.packageManager

        dpm.setProfileName(admin, appContext.getString(R.string.sandbox_profile_name))

        // Allow Profile Owner to install user APKs into the Work Sandbox via PackageInstaller.Session
        runCatching {
            dpm.clearUserRestriction(admin, android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        }

        // Enable SandboxBridgeActivity ONLY inside the Work Profile so implicit ACTION_BIND_AGENT
        // intents fired from Personal Profile forward straight into User 10 with zero chooser UI.
        pm.setComponentEnabledSetting(
            ComponentName(appContext, SandboxBridgeActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        // Hide duplicate Doppelganger launcher icon inside the Work Profile app drawer.
        pm.setComponentEnabledSetting(
            ComponentName(appContext, MainActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )

        // Register cross-profile intent filter allowing Personal Profile -> Work Profile bridge.
        // Note Android's naming: FLAG_MANAGED_CAN_ACCESS_PARENT means activities in the managed
        // profile can resolve intents sent from the parent profile.
        dpm.clearCrossProfileIntentFilters(admin)
        val bridgeFilter = IntentFilter(SandboxBridgeActivity.ACTION_BIND_AGENT).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addCrossProfileIntentFilter(
            admin,
            bridgeFilter,
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
        )

        dpm.setProfileEnabled(admin)
    }
}
