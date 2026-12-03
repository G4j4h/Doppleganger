# Doppelganger (`v2`)

An OS-isolated Android app cloner & split-APK manager built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Android Gradle Plugin 9**.

## Capabilities

- **True OS-Level App Cloning (`Work Profile Sandbox`):** Provisions an Android Managed Work Profile (`DevicePolicyManager`) and installs untouched APKs (`PackageInstaller`, with `installExistingPackage` for supported system/affiliated packages) into an isolated user profile (`/data/user/<workId>`) with completely separate accounts/storage, intact original APK signatures, and native App Bundle (split APK) support. Success is reported only after the OS confirms installation.
- **Cross-Profile Bound AIDL Control (`API 30–37`):** Communicates across Personal and Work profiles via `addCrossProfileIntentFilter` (`FLAG_MANAGED_CAN_ACCESS_PARENT`) + `SandboxBridgeActivity` (`ICloneBridgeCallback` / `ICloneAgentService` AIDL) guarded by a custom `signature` permission (`CROSS_PROFILE_IPC`), authenticated callback UID/signature, and a verified profile serial — zero localhost sockets (compatible with Android 17 loopback restrictions) and BAL-compliant foreground clone launches.
- **Zero-Battery Freeze & Auto-Unfreeze Shortcuts:** Freeze individual clones (`setApplicationHidden`) or **Freeze All Clones** in one tap; pin badged home-screen shortcuts that automatically unfreeze and launch your clone on tap.
- **Split-APK Aware Exporter:** Calculates total package size across `base.apk` + `splitSourceDirs` and exports standalone apps as `.apk` or App Bundles as `.apks` archives via a scoped, read-only `ApkProvider`.

## Requirements & Build

- **JDK:** 21
- **Android SDK:** `minSdk 30` (Android 11), `targetSdk 36`, `compileSdk 37.0`
- **Distribution:** GitHub Releases / sideload APK (uses `BIND_DEVICE_ADMIN` + `QUERY_ALL_PACKAGES` for private sandbox management).

```powershell
# Build debug APK
.\gradlew.bat assembleDebug

# Run unit + Robolectric Compose UI tests
.\gradlew.bat testDebugUnitTest

# Or deploy & inspect with Android CLI
android run
```

### Optional 1-Tap Quiet Mode Unlock (ADB)

Android restricts toggling system-wide Work Profile Quiet Mode to the default launcher unless `MODIFY_QUIET_MODE` is granted:

```sh
adb shell pm grant com.doppelganger.clone android.permission.MODIFY_QUIET_MODE
```
Run from the project directory, selecting the intended device explicitly when more than one is connected:

```powershell
adb devices
android install --device=<device-serial> app\build\outputs\apk\release\app-release.apk
```

### Clone lifecycle and recovery

- A canceled or failed install/uninstall preserves clone metadata. Pending operations remain pending until an OS result arrives; reopening the app reconciles installed Work Profile apps.
- Removing a user app uninstalls it after Android confirms removal. **Hide System Clone (Keep Data)** only hides a system package; its accounts and data are retained and will return when enabled again.
- Work-only clones remain visible as **PAUSED** or **UNKNOWN** while their verified profile is unavailable. Resume the sandbox to change or remove them.
- Invalid metadata is reported without deleting or overwriting the source. Successful legacy migration preserves `clones.json.bak`; normal writes preserve `clones_v2.json.bak`. Repair/restore unreadable metadata before editing clones.
- Device Dual Apps support and banking-app compatibility depend on the device and application. Untouched APK signatures are not a compatibility guarantee.

## Documentation

- [Changelog](CHANGELOG.md)
- [Testing Strategy & Commands](docs/testing.md)
