package com.doppelganger.clone.sandbox;

interface ICloneAgentService {
    String listInstalledPackagesJson();
    boolean clonePackage(String packageName);
    boolean launchPackage(String packageName, boolean autoUnfreeze);
    boolean setPackageFrozen(String packageName, boolean frozen);
    int freezePackages(in List<String> packageNames);
    boolean removeClone(String packageName);
    boolean openAppDetails(String packageName);
    void destroySandbox();
}
