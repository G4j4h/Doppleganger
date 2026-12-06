# Testing Strategy (`Doppelganger`)

Doppelganger uses a layered test setup designed for fast local verification and real-OS work-profile validation:

## 1. Local Unit & Robolectric UI Tests (`app/src/test`)

Run all local JVM + Robolectric tests:

```powershell
.\gradlew.bat testDebugUnitTest
```

Generate JaCoCo coverage report:

```powershell
.\gradlew.bat :app:jacocoTestReport
```

Run the verification gate (tests, lint, coverage, and both APK variants):

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:jacocoTestReport :app:assembleDebug :app:assembleRelease
```

Reports:

- Tests: `app/build/reports/tests/testDebugUnitTest/index.html`.
- Coverage: `app/build/reports/jacoco/jacocoTestReport/html/index.html`.
- Lint: `app/build/reports/lint-results-debug.html`.

### Test Suites
- **`PackageNameValidatorTest`** — Validates package-name and `.apk`/`.apks` filename allowlists against path traversal and injection.
- **`CloneLabelSanitizerTest`** — Label cleanup, code-point-safe truncation with a trailing ellipsis (no hard cut, no split surrogate pairs), and idempotence of stored labels.
- **`CloneMetadataStoreTest`** — Verifies atomic JSON persistence with special characters (`{}"\n`) and automatic migration from legacy `v1` `clones.json`. Shortcut labels are stored in `shortcutLabel`, never in the clone name `customLabel`, and an over-long label is stored with a clean ellipsis.
- **`ApkExporterAndProviderTest` (Robolectric)** — Verifies single `.apk` and multi-split `.apks` ZIP export, `ApkProvider` `projection` column filtering, read-only enforcement, and canonical path traversal blocking.
- **`DoppelgangerScreenTest` (Robolectric + Compose Test Rule)** — Verifies `NotProvisioned` -> `Provisioned` UI transitions, cloning, freezing, bottom-sheet action reachability, search empty states, and the Customize Shortcut dialog (prefill, ellipsized preview, shortcut label kept apart from the clone name) using `FakeSandboxManager` and `FakeCatalogDataSource`.

- **`FailurePathRegressionTest`** — Preserved corrupt metadata; canceled/pending install and uninstall; untrusted Binder callback; stale agent Binder reconnect; foreign paused profile; Work-only catalog; stale refresh and duplicate install prevention; declared Quiet Mode permission.
- **`PackageOperationStoreTest`** — Durable final OS results, missing-package rejection, one-use confirmation, canceled uninstall freeze restoration, late-result handling, expiry of stuck operations, and pruning of old results.
- **`CloneTrampolineActivityTest`** — Pinned-shortcut trampoline launches only packages recorded in clone metadata.
- **`ShortcutHelperTest` (Robolectric)** — Verifies circular adaptive-icon safe-zone badge placement (`r <= 66px`, bottom-right clear), explicit `FLAG_IMMUTABLE` pin callbacks, trampoline intent allowlist, in-place shortcut updates & failure handling, disable/re-enable lifecycle, Work-only monogram rendering (including supplementary Unicode code points), clean `shortLabel` and `longLabel` truncation with an ellipsis, shortcut-label override versus clone name, and `ShortcutPinnedReceiver` package validation.
- **`IdentityAndPrivacyTest` (Robolectric)** — Privacy preset expansion, durable identity reset, saving a shortcut style without renaming the clone, and the Cross-Profile Guard write queue (taps during a slow write or another operation are applied in order, last tap per bit wins, a slow stale read cannot overwrite a newer toggle).
- **`SystemCloneConsentTest`** — System-clone retention disclosure and explicit confirmation semantics. Robolectric native dialog positioning is not visual verification.

## 2. Emulator / Device Verification (`Android CLI`)

With an emulator (e.g. `Medium_Phone_API_37.0`) or device connected:

```powershell
android build
android install --device=<serial> app\build\outputs\apk\debug\app-debug.apk
adb -s <serial> shell am start -n com.doppelganger.clone/.MainActivity
android layout --device=<serial>
android screen capture --device=<serial> -o build\screen.png
```

### OS-level regression checklist

Use a disposable test APK and an emulator, not personal app data. Verify authenticated connection; cancel install (no success or metadata); complete install; freeze and launch with auto-unfreeze; remove only the Personal copy and pause/resume the Work Profile (clone remains listed); cancel uninstall of a frozen clone (metadata and freeze restored); then confirm uninstall (clone removed). Verify system-clone Hide explicitly retains data. Do not wipe an existing Work Profile to run these checks.

JVM/Robolectric checks do not replace testing Binder routing, background-launch restrictions, OEM installers, or all supported API levels. The optional Quiet Mode permission is a development grant; if the device does not support it, use Work Settings. Lint retains version/style warnings; the package-visibility exception is scoped to the sideload DPC's management use case.
