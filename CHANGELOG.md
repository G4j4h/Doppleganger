# Changelog

All notable changes to **Doppelganger** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project follows [Semantic Versioning](https://semver.org/).

## [2.0.0] - 2026-11-27

### Added
- **True OS-Isolated Work Profile Cloning Engine (`API 30–37`):**
  - Guided Android 12–17 compliant Managed Work Profile provisioning (`CloneAdminReceiver`, `ProvisioningModeActivity`, `AdminPolicyComplianceActivity`, and `WorkProfileInitializer`).
  - Profile Owner AIDL service (`ICloneAgentService` / `CloneAgentService`) supporting 1-tap cloning (`installExistingPackage` + `enableSystemApp` fallback), per-app **Freeze / Unfreeze** (`setApplicationHidden`), **Freeze All Clones**, clone removal (`PackageInstaller.uninstall` for user apps / hide for system preloads), work-profile App Info, and **Destroy Work Sandbox** (`wipeData(0)`).
  - Zero-consent cross-profile `IBinder` bridge (`SandboxBridgeActivity` + `ICloneBridgeCallback` via `addCrossProfileIntentFilter` with `FLAG_MANAGED_CAN_ACCESS_PARENT`) and BAL-compliant foreground launching for Android 14–17.
  - System-protected `PackageUpdatedReceiver` (`MY_PACKAGE_REPLACED`, `BOOT_COMPLETED`) to keep work-profile policies synchronized across app updates.
  - Optional 1-tap system **Quiet Mode** toggle when `MODIFY_QUIET_MODE` is granted via ADB.
- **Auto-Unfreeze Pinned Shortcuts:**
  - `ShortcutHelper` creates badged home-screen shortcuts routed through `CloneTrampolineActivity`, which validates package names and automatically unfreezes frozen clones before launching.
- **Split-APK (App Bundle) Export & Size Accounting:**
  - Calculates total package size across `base.apk` and all `splitSourceDirs`.
  - Asynchronous `ApkExporter` extracts standalone apps as `.apk` and split-APK apps as `.apks` ZIP archives on `Dispatchers.IO`.
- **Modern Build & Edge-to-Edge Material 3 UI:**
  - Migrated to Gradle 9.1 + AGP 9.0.1 (built-in Kotlin 2.3, JDK 21) and Jetpack Compose Material 3 (`enableEdgeToEdge()`, dynamic color, search bar, filter chips, sort toggle, scrollable action `ModalBottomSheet`, and empty states).
  - Adaptive twin-card launcher icon (`ic_launcher_foreground.xml` / `ic_launcher_background.xml`) and R8 release minification.
- **Automated Test Suite & Docs:**
  - Added 11 local JVM & Robolectric Compose UI tests (`PackageNameValidatorTest`, `CloneMetadataStoreTest`, `ApkExporterAndProviderTest`, `DoppelgangerScreenTest`), `AGENTS.md`, and `docs/testing.md`.

### Changed
- Raised `minSdk` from `26` to `30` (Android 11), `targetSdk` from `34` to `36`, and `compileSdk` to `37.0`.
- Replaced hand-rolled JSON parsing in `CloneStore` with `FileCloneMetadataStore` (`kotlinx.serialization`, coroutine `Mutex`, atomic temp-file swap) with automatic migration from legacy `v1` `clones.json`.
- Replaced `ListView` + XML layouts with Compose `LazyColumn` and background `AppIconCache`.
- Updated `README.md` and `AGENTS.md` to reflect the Gradle/Compose architecture and Work Profile bridge.

### Fixed
- **Unreachable Clone Actions Menu:** Replaced focus-stealing `ListView` row buttons with clickable Compose clone cards opening a full `ModalBottomSheet` (with `verticalScroll` and `navigationBarsPadding`).
- **Main-Thread ANR Hazards:** Moved metadata disk I/O, APK/APKS export file copies, and `PackageManager` icon decoding off the main thread.
- **JSON Corruption on Special Characters:** Clone labels containing `{`, `}`, `"`, `\`, or newlines now round-trip safely.
- **Loading & Empty States:** Replaced the `v1` header-styled `"Loading apps…"` placeholder with dedicated loading and empty-search states.
- **Edge-to-Edge System Bar Overlap:** Added `enableEdgeToEdge()`, `windowSoftInputMode="adjustResize"`, `Scaffold` inset padding, and `imePadding()`.

### Security
- Protected `SandboxBridgeActivity` and `CloneAgentService` with custom `signature`-level permission `com.doppelganger.clone.permission.CROSS_PROFILE_IPC` plus active Binder UID checks (`Binder.getCallingUid() != Process.myUid()` and `enforceCallingPermission()`).
- Eliminated arbitrary nested-intent forwarding across profiles and shortcuts by enforcing strict regex validation in `PackageNameValidator`.
- Hardened `UninstallStatusReceiver` to validate system package-installer confirmation intents and reject URI permission grant flags.
- Scoped `ApkProvider` URI grants strictly to `/exports/` (`<grant-uri-permission android:pathPrefix="/exports/" />`), added canonical path-traversal blocking, read-only enforcement, and exact `OpenableColumns` projection filtering.

---

## [1.0.0] - 2026-11-27

### Added
- Initial plain-Java, zero-Gradle Android prototype (`build.sh` using `aapt2`, `javac`, `d8`, `zipalign`, `apksigner`).
- Launchable app listing with A–Z sorting and search by app name or package.
- Local JSON clone profile bookmarks (`clones.json`) with Launch (original app), App Info, single-APK Export (`ApkProvider`), Rename, and Delete actions.
