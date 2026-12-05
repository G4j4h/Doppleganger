package com.doppelganger.clone.sandbox;

import android.os.ParcelFileDescriptor;

interface ICloneAgentService {
    String listInstalledPackagesJson();
    boolean clonePackage(String packageName);
    // Returns an operation ID (>0), 0 for immediate success, or -1 on failure.
    int cloneFromApks(String packageName, in ParcelFileDescriptor[] apkFds, in String[] apkNames);
    boolean launchPackage(String packageName, boolean autoUnfreeze);
    boolean setPackageFrozen(String packageName, boolean frozen);
    int freezePackages(in List<String> packageNames);
    boolean removeClone(String packageName);
    boolean openAppDetails(String packageName);
    void destroySandbox();
    // Append new transactions to preserve the IDs of existing methods across app updates.
    int beginRemoveClone(String packageName);
    // -1 = failed, 0 = completed successfully, 1 = running, 2 = needs foreground confirmation.
    int getOperationStatus(int operationId);
    int getProtocolVersion();
    // Protocol v2 additions (appended to preserve earlier transaction IDs).
    boolean clearCloneData(String packageName);
    boolean setPrivacyPreset(String packageName, int presetCode);
    String getProfileAndroidId();
    boolean hasAdsSettings();
    boolean hasAppLocaleSettings(String packageName);
    // Protocol v3 additions (appended to preserve earlier transaction IDs).
    // Bitmask of CrossProfileGuard.* bits currently enforced in this profile; -1 if unknown.
    int getCrossProfileGuard();
    // Sets exactly one CrossProfileGuard bit. Unknown bits are rejected.
    boolean setCrossProfileGuard(int bit, boolean enabled);
}
