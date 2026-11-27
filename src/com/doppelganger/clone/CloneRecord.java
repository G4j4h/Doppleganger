package com.doppelganger.clone;

/** One clone profile created by the user. Persisted in clones.json. */
public class CloneRecord {
    public String id;
    public String packageName;
    public String displayName;
    public String created;
    public long apkSize;

    public CloneRecord(String id, String packageName, String displayName,
                       String created, long apkSize) {
        this.id = id;
        this.packageName = packageName;
        this.displayName = displayName;
        this.created = created;
        this.apkSize = apkSize;
    }
}
