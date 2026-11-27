package com.doppelganger.clone;

import android.graphics.drawable.Drawable;

/** One launchable installed app, as listed on the main screen. */
public class AppEntry {
    public final String label;
    public final String packageName;
    public final String versionName;
    public final String sourceDir;
    public final long apkSize;
    public final Drawable icon;

    public AppEntry(String label, String packageName, String versionName,
                    String sourceDir, long apkSize, Drawable icon) {
        this.label = label;
        this.packageName = packageName;
        this.versionName = versionName;
        this.sourceDir = sourceDir;
        this.apkSize = apkSize;
        this.icon = icon;
    }
}
