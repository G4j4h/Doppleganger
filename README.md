# Doppelganger

An Android app that clones any Android app — implemented as a clone manager.

## What it does

- Lists every launchable installed app (icon, name, package, version), sorted A–Z
- Search by app name or package
- Create a clone profile for any app, stored in `clones.json` on the device
- Per clone: Launch, App info, Export APK, Rename, Delete
- Shows clone count and total APK size

## What it is not

Version 1 is a clone manager, not a true second, isolated instance of an app
with separate data. That would need a virtualization engine or a work profile,
which a regular app cannot do on a non-rooted phone.

## Build

No Gradle, no Maven, no downloads. Plain Java, framework Android APIs only.

```sh
./build.sh
```

`build.sh` runs: `aapt2 compile` → `aapt2 link` (against `android.jar`) →
`javac` (JDK 17) → `d8` (classes → dex) → `zipalign` → `apksigner sign`
with a debug keystore. It needs the Android SDK (platform android-34,
build-tools 34.0.0) and JDK 17, with `ANDROID_HOME` set.

The output is `doppelganger-debug.apk`.

## Project layout

- `AndroidManifest.xml` — package `com.doppelganger.clone`, minSdk 26, targetSdk 34
- `src/com/doppelganger/clone/` — `MainActivity`, `AppListAdapter`, `CloneStore`,
  `CloneRecord`, `AppEntry`, `ApkProvider`
- `res/` — layouts and strings
- `build.sh` — the full manual build pipeline
