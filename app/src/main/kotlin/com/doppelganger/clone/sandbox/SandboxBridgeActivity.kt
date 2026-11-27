package com.doppelganger.clone.sandbox

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import com.doppelganger.clone.security.PackageNameValidator

/**
 * Enabled ONLY inside the Work Profile (User 10) and guarded by signature permission
 * CROSS_PROFILE_IPC. Handles both:
 *  1) Binding CloneAgentService and returning its live IBinder to Personal UI.
 *  2) Foreground Activity launches (cloned app launch & work-profile App Info) so Android 14-17
 *     Background Activity Launch (BAL) restrictions never block starting cloned apps.
 */
class SandboxBridgeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        disableTransitionAnimations()
        super.onCreate(savedInstanceState)

        if (intent?.action != ACTION_BIND_AGENT) {
            finishSilently()
            return
        }

        val launchPkg = intent?.getStringExtra(EXTRA_LAUNCH_PACKAGE)
        if (launchPkg != null) {
            handleForegroundLaunch(launchPkg, autoUnfreeze = intent.getBooleanExtra(EXTRA_AUTO_UNFREEZE, true))
            finishSilently()
            return
        }

        val detailsPkg = intent?.getStringExtra(EXTRA_DETAILS_PACKAGE)
        if (detailsPkg != null) {
            handleOpenAppDetails(detailsPkg)
            finishSilently()
            return
        }

        val extraBundle = intent?.getBundleExtra(EXTRA_BUNDLE)
        val callbackBinder = extraBundle?.getBinder(KEY_CALLBACK_BINDER)
        val callback = callbackBinder?.let { ICloneBridgeCallback.Stub.asInterface(it) }
        if (callback == null) {
            finishSilently()
            return
        }

        val appCtx = applicationContext
        val serviceIntent = Intent(appCtx, CloneAgentService::class.java)
        appCtx.startService(serviceIntent)

        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service != null) {
                    runCatching { callback.onAgentConnected(service) }
                }
                runCatching { appCtx.unbindService(this) }
                finishSilently()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                finishSilently()
            }
        }

        val bound = appCtx.bindService(serviceIntent, conn, Context.BIND_AUTO_CREATE)
        if (!bound) {
            finishSilently()
        }
    }

    private fun handleForegroundLaunch(pkg: String, autoUnfreeze: Boolean) {
        if (!PackageNameValidator.isValidPackageName(pkg)) return
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isProfileOwnerApp(packageName)) return
        val admin = CloneAdminReceiver.getComponentName(this)

        if (autoUnfreeze && dpm.isApplicationHidden(admin, pkg)) {
            dpm.setApplicationHidden(admin, pkg, false)
        }

        val launchIntent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        launchIntent.selector = null
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )
        runCatching { startActivity(launchIntent) }
    }

    private fun handleOpenAppDetails(pkg: String) {
        if (!PackageNameValidator.isValidPackageName(pkg)) return
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isProfileOwnerApp(packageName)) return
        val admin = CloneAdminReceiver.getComponentName(this)

        if (dpm.isApplicationHidden(admin, pkg)) {
            dpm.setApplicationHidden(admin, pkg, false)
        }
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (settingsIntent.resolveActivity(packageManager) != null) {
            runCatching { startActivity(settingsIntent) }
        }
    }

    private fun disableTransitionAnimations() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
    }

    private fun finishSilently() {
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val ACTION_BIND_AGENT = "com.doppelganger.clone.action.BIND_SANDBOX_AGENT"
        const val EXTRA_BUNDLE = "extra_bridge_bundle"
        const val KEY_CALLBACK_BINDER = "key_callback_binder"
        const val EXTRA_LAUNCH_PACKAGE = "extra_launch_package"
        const val EXTRA_AUTO_UNFREEZE = "extra_auto_unfreeze"
        const val EXTRA_DETAILS_PACKAGE = "extra_details_package"
    }
}
