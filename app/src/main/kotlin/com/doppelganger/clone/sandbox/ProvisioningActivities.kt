package com.doppelganger.clone.sandbox

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle

/**
 * Required on Android 12+ (API 31+) for DPC managed profile provisioning.
 * Guarded by android.permission.BIND_DEVICE_ADMIN in AndroidManifest.xml.
 */
class ProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allowedModes = intent?.getIntegerArrayListExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES
        )
        if (allowedModes != null &&
            !allowedModes.contains(DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE)
        ) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val result = Intent().apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
            )
        }
        setResult(RESULT_OK, result)
        finish()
    }
}

/**
 * Invoked inside the newly created Work Profile on Android 12+ to finalize policy compliance.
 * Guarded by android.permission.BIND_DEVICE_ADMIN in AndroidManifest.xml.
 */
class AdminPolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorkProfileInitializer.finalizeWorkProfile(this)
        setResult(RESULT_OK)
        finish()
    }
}
