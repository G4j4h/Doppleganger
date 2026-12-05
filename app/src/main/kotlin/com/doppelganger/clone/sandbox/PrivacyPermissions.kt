package com.doppelganger.clone.sandbox

import android.Manifest
import com.doppelganger.clone.model.PrivacyPreset

/**
 * Single source of truth for runtime permissions managed by [PrivacyPreset].
 * DevicePolicyManager.setPermissionGrantState accepts individual permissions, not groups.
 */
object PrivacyPermissions {

    private val STANDARD_PERMISSIONS: Set<String> = setOf(
        // Location
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        // Contacts
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.GET_ACCOUNTS,
        // Call log
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        @Suppress("DEPRECATION")
        Manifest.permission.PROCESS_OUTGOING_CALLS,
        // Phone
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_PHONE_NUMBERS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
        Manifest.permission.ADD_VOICEMAIL,
        Manifest.permission.USE_SIP,
        // Calendar
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
    )

    private val STRICT_BASE_PERMISSIONS: Set<String> = setOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.BODY_SENSORS,
    )

    private val STRICT_API_31_PERMISSIONS: Set<String> = setOf(
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_ADVERTISE",
        "android.permission.UWB_RANGING",
    )

    private val STRICT_API_33_PERMISSIONS: Set<String> = setOf(
        "android.permission.NEARBY_WIFI_DEVICES",
        "android.permission.BODY_SENSORS_BACKGROUND",
    )

    // On Android 16 (API 36+), health read permissions replace BODY_SENSORS for apps targeting API 36.
    private val STRICT_API_36_HEALTH_PERMISSIONS: Set<String> = setOf(
        "android.permission.health.READ_HEART_RATE",
        "android.permission.health.READ_OXYGEN_SATURATION",
        "android.permission.health.READ_SKIN_TEMPERATURE",
        "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
    )

    fun permissionsFor(preset: PrivacyPreset, sdkInt: Int): Set<String> = when (preset) {
        PrivacyPreset.OFF -> emptySet()
        PrivacyPreset.STANDARD -> STANDARD_PERMISSIONS
        PrivacyPreset.STRICT -> buildSet {
            addAll(STANDARD_PERMISSIONS)
            addAll(STRICT_BASE_PERMISSIONS)
            if (sdkInt >= 31) addAll(STRICT_API_31_PERMISSIONS)
            if (sdkInt >= 33) addAll(STRICT_API_33_PERMISSIONS)
            if (sdkInt >= 36) addAll(STRICT_API_36_HEALTH_PERMISSIONS)
        }
    }

    fun allManagedPermissions(sdkInt: Int): Set<String> =
        permissionsFor(PrivacyPreset.STRICT, sdkInt)
}
