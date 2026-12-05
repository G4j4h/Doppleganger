# Changelog

All notable changes to **Doppelganger** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project follows [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- **Clone Identity & Privacy Controls (Phases 0–6, No Shizuku / No Root):**
  - **Reset Identity (`IdentityResetStore`):** Full Work Profile identity reset flow (destroys old profile, guides fresh Work Profile creation for new `ANDROID_ID` & Advertising ID, and sequentially reinstalls saved clones with custom labels, live frozen state, and privacy presets). Survives process death via atomic state persistence in `noBackupFilesDir`.
  - **Reset Single Clone Data (Agent Protocol v2):** Added `ICloneAgentService.clearCloneData()` using `DevicePolicyManager.clearApplicationUserData()` (handles frozen clones, rejects Doppelganger's own package, automatically reapplies saved `PrivacyPreset`, and records `lastDataResetEpochMs`).
  - **Per-Clone Privacy Presets (`Off` / `Standard` / `Strict`):** Added `PrivacyPermissions` (explicit runtime permission lists across API 30, 31+, 33+, and API 36+ `android.permission.health.*`), `ICloneAgentService.setPrivacyPreset()` filtered to `requestedPermissions`, and a preset picker with an e-wallet/banking compatibility warning.
  - **Per-Clone Language & Advertising ID Shortcuts:** Added Android 13+ `Settings.ACTION_APP_LOCALE_SETTINGS` and fixed-intent Work Profile Google Ads Settings launchers via `SandboxBridgeActivity` (auto-hidden when unavailable).
  - **Identity Inspector:** Added **Sandbox → Identity Inspector** showing Doppelganger's Work Profile `ANDROID_ID`, per-clone preset/language/last data reset summary, and explicitly labelled shared hardware/OS traits (`Build.*`, `ro.*`, Widevine, GPU, sensors, IP, Play Integrity).
  - **Tests & Fixture:** Added `ANDROID_ID` display to `lab/virtual-copies/fixture`, plus unit and Compose UI tests in `IdentityAndPrivacyTest` and `DoppelgangerScreenTest` (59/59 passing) and updated `docs/plan-feature.md` with verified API 36 AVD and HyperOS Android 16 results.

### Fixed
- Reconnect once when the cached Work Profile agent Binder is dead (Android stops the idle agent after about a minute), so actions such as Remove Clone no longer fail silently with `DeadObjectException`.
- Preserve unreadable metadata and recovery copies instead of migrating or mutating an empty fallback.
- Authenticate cross-profile Binder callbacks and remember the verified profile serial outside backups; reject unrelated paused profiles.
- Wait for durable final PackageInstaller results before changing clone metadata, and restore frozen state after canceled uninstall.
- Prevent overlapping clone mutations and stale refresh results; preserve last-known Work-only rows while paused/disconnected.
- Label system-clone removal as Hide (Keep Data), and remove unsupported banking-compatibility guarantees.
- Declare optional Quiet Mode permission, wait for profile resume/reconnection, and scope package-visibility lint exceptions to sideload management.
- Add runnable JaCoCo reporting and regression tests for review findings, package-operation outcomes, and consent semantics.

## [2.0.1] - 2026-11-27

### Added
- **System Dual Apps Shortcut (Copy `#3`, Device-Dependent):** Added an `"Open System Dual Apps (Copy #3)"` entry in the Sandbox dialog and cloned-app action sheet that launches the device's built-in Dual Apps / XSpace / Dual Messenger / App Cloner settings (Xiaomi HyperOS/MIUI, Samsung One UI, OPPO/OnePlus/Realme, Vivo, with Android Settings fallback) so users can run a 3rd OS-native copy with an untouched signature without Shizuku or root.
- **R8 Release Sideload Build & Docs:** Configured `release` build (`versionCode 3`, `versionName 2.0.1`) with explicit AIDL keep rules (`ICloneAgentService`, `ICloneBridgeCallback`) in `proguard-rules.pro` and added ADB install instructions to `README.md`.

### Changed
- **Smooth `LazyColumn` Scrolling Performance:**
  - Added explicit `contentType` to every `LazyColumn` item/list block for Compose slot recycling, pre-computed formatted app subtitles (`rowSubtitle`, `cloneMeta`) off the UI thread, removed redundant `.clip()` passes, and hoisted reusable `RoundedCornerShape` constants.
  - Increased `AppIconCache` `LruCache` from `128` to `384` entries, downscaled oversized bitmaps to `96px`, bounded concurrent icon decodes via `Dispatchers.IO.limitedParallelism(4)`, and bypassed `produceState` coroutine allocation for already-cached icons.
  - Enabled signed R8-minified `release` builds for smooth ART Compose runtime performance.

### Fixed
- **BYOD Third-Party App Cloning (`PackageInstaller.Session`):** Replaced `DevicePolicyManager.installExistingPackage()` (which throws `SecurityException` on non-affiliated BYOD Work Profiles for Play Store/user apps) with `ICloneAgentService.cloneFromApks()`, streaming the untouched `base.apk` + split APKs into `PackageInstaller.Session` inside the Work Profile and clearing `DISALLOW_INSTALL_UNKNOWN_SOURCES`.
- **Android 14–17 `BAL_BLOCK` on Install & Uninstall Prompts:** Routed both `PackageInstaller` `CONFIRM_INSTALL` (`EXTRA_CONFIRM_INSTALL_SESSION` via `InstallStatusReceiver`) and user-app clone removal (`EXTRA_UNINSTALL_PACKAGE` via `Intent.ACTION_DELETE`) through the foreground `SandboxBridgeActivity` in the Work Profile so system install/uninstall confirmation dialogs are never blocked by Background Activity Launch restrictions.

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
