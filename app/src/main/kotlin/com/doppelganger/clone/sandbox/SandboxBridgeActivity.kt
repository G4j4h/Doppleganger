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

        val localePkg = intent?.getStringExtra(EXTRA_APP_LOCALE_PACKAGE)
        if (localePkg != null) {
            handleOpenAppLocaleSettings(localePkg)
            finishSilently()
            return
        }

        if (intent?.getBooleanExtra(EXTRA_OPEN_ADS_SETTINGS, false) == true) {
            handleOpenAdsSettings()
            finishSilently()
            return
        }

        val confirmSessionId = intent?.getIntExtra(EXTRA_CONFIRM_INSTALL_SESSION, -1) ?: -1
        if (confirmSessionId >= 0) {
            handleConfirmInstallSession(confirmSessionId)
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
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (settingsIntent.resolveActivity(packageManager) != null) {
            runCatching { startActivity(settingsIntent) }
        }
    }

    private fun handleOpenAppLocaleSettings(pkg: String) {
        if (!PackageNameValidator.isValidPackageName(pkg)) return
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isProfileOwnerApp(packageName)) return
        val localeIntent = resolveAppLocaleIntent(packageManager, pkg) ?: return
        localeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(localeIntent) }
    }

    private fun handleOpenAdsSettings() {
        val dpm = getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isProfileOwnerApp(packageName)) return
        val adsIntent = resolveAdsSettingsIntent(packageManager) ?: return
        adsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(adsIntent) }
    }

    private fun handleConfirmInstallSession(operationId: Int) {
        val operations = PackageOperationStore(this)
        val confirmation = operations.consumeConfirmation(operationId) ?: return
        val forbidden = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        val handler = packageManager.resolveActivity(confirmation, 0)?.activityInfo
        val systemHandler = handler != null && (handler.applicationInfo.flags and
            (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        if (confirmation.flags and forbidden != 0 || !systemHandler) {
            android.util.Log.w("SandboxBridge", "Rejected confirmation: flags=${confirmation.flags}, handler=${handler?.packageName}")
            operations.fail(operationId)
            return
        }
        confirmation.selector = null
        confirmation.clipData = null
        confirmation.component = ComponentName(handler.packageName, handler.name)
        confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(confirmation) } catch (_: Exception) { operations.fail(operationId) }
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
        const val EXTRA_APP_LOCALE_PACKAGE = "extra_app_locale_package"
        const val EXTRA_OPEN_ADS_SETTINGS = "extra_open_ads_settings"
        const val EXTRA_CONFIRM_INSTALL_SESSION = "extra_confirm_install_session"

        fun resolveAppLocaleIntent(pm: android.content.pm.PackageManager, pkg: String): Intent? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
            if (!PackageNameValidator.isValidPackageName(pkg)) return null
            val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
            }
            return intent.takeIf { it.resolveActivity(pm) != null }
        }

        fun resolveAdsSettingsIntent(pm: android.content.pm.PackageManager): Intent? {
            val candidates = listOf(
                Intent("com.google.android.gms.settings.ADS_PRIVACY"),
                Intent().setClassName(
                    "com.google.android.gms",
                    "com.google.android.gms.ads.settings.AdsSettingsActivity",
                ),
            )
            return candidates.firstOrNull { it.resolveActivity(pm) != null }
        }
    }
}
