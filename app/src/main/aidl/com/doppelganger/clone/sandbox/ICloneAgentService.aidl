package com.doppelganger.clone.sandbox;

import android.os.ParcelFileDescriptor;

interface ICloneAgentService {
    String listInstalledPackagesJson();
    boolean clonePackage(String packageName);
    // Returns: 0 = installed immediately, >0 = pending user confirmation sessionId, -1 = failed
    int cloneFromApks(String packageName, in ParcelFileDescriptor[] apkFds, in String[] apkNames);
    boolean launchPackage(String packageName, boolean autoUnfreeze);
    boolean setPackageFrozen(String packageName, boolean frozen);
    int freezePackages(in List<String> packageNames);
    boolean removeClone(String packageName);
    boolean openAppDetails(String packageName);
    void destroySandbox();
}
