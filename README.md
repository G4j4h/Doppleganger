# Doppelganger (`v2`)

An OS-isolated Android app cloner & split-APK manager built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Android Gradle Plugin 9**.

## Capabilities

- **True OS-Level App Cloning (`Work Profile Sandbox`):** Provisions an Android Managed Work Profile (`DevicePolicyManager`) and installs untouched existing apps (`installExistingPackage`) into an isolated user profile (`/data/user/<workId>`) with completely separate accounts/storage, intact original APK signatures, and native App Bundle (split APK) support.
- **Cross-Profile Bound AIDL Control (`API 30–37`):** Communicates across Personal and Work profiles via `addCrossProfileIntentFilter` (`FLAG_MANAGED_CAN_ACCESS_PARENT`) + `SandboxBridgeActivity` (`ICloneBridgeCallback` / `ICloneAgentService` AIDL) guarded by a custom `signature` permission (`CROSS_PROFILE_IPC`) — zero localhost sockets (compatible with Android 17 loopback restrictions) and BAL-compliant foreground clone launches.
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
```Run from d:\VibeCode\Doppleganger:

powershell
# Install (or update across profiles) on a single connected phone/emulator
adb install -r app\build\outputs\apk\debug\app-debug.apk

If both your phone and the emulator are connected, check adb devices and target your phone's serial with -s:

powershell
adb devices
adb -s <device-serial> install -r app\build\outputs\apk\debug\app-debug.apk
```
## Documentation

- [Changelog](CHANGELOG.md)
- [Testing Strategy & Commands](docs/testing.md)
