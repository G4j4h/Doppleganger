# Review fixes and verification

Verified on 27 November 2026. All ten findings from the project review have corresponding fixes.

| Finding | Resulting behavior |
|---|---|
| F01: destructive metadata recovery | Invalid legacy/v2 JSON raises a recoverable error. Mutations preserve unreadable files. Valid migration keeps the legacy backup; writes keep a v2 backup. Errors remain visible in the UI. |
| F02: system-clone removal disclosure | The action and final dialog say **Hide System Clone (Keep Data)** and disclose that accounts/data return when enabled again. No data-wipe guarantee is made for system packages. |
| F03: unauthenticated Binder callback | Callback UID, signature permission, signing identity, associated profile, active handshake, and agent protocol are checked before accepting the service. The verified profile serial is stored outside backups. Existing AIDL transaction IDs remain stable; new methods are appended. |
| F04: pending install treated as completed | Work Profile operations persist final status. Personal UI waits for the correlated OS result; confirmation alone is not success. Missing confirmation and failed/canceled installs preserve metadata. |
| F05: premature removal metadata deletion | User-app uninstall waits for the final OS result and verifies absence. Canceled/failed uninstall preserves metadata and restores a previously frozen clone. Paused/disconnected removal is rejected. Sandbox wipe metadata is cleared only after profile disappearance is observed. |
| F06: stale refresh overwrites | Generation checks reject stale results, including refreshes overlapping mutations. Catalog snapshot writes are serialized. |
| F07: duplicate concurrent mutation | A synchronous ViewModel gate prevents simultaneous changes, including duplicate installation. UI controls reflect busy/connection state. |
| F08: Work-only clone disappears | A last-known snapshot preserves Work-only rows. PAUSED/UNKNOWN are distinct from verified ACTIVE/FROZEN state. |
| F09: foreign profile mistaken for owned | Quiet Mode and paused-profile recognition use the authenticated profile serial; an unrelated secondary profile cannot be toggled. |
| F10: undeclared Quiet Mode permission | The optional development permission is declared. Resume waits for the profile and authenticated connection instead of requiring a manual Refresh. |

The documented JaCoCo task now exists and generates HTML/XML reports. Package-visibility lint suppression is scoped to the sideload DPC use case. Unsupported banking-compatibility guarantees were removed, and README/testing instructions were updated.

## Automated verification

Command:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:jacocoTestReport :app:assembleDebug :app:assembleRelease --continue --console=plain
```

- **36 tests passed**, zero failures/errors. This includes the original 11 tests, regression scenarios from the review, durable operation-result checks, frozen-state restoration, and system-clone consent semantics.
- **Lint passed: 0 errors, 26 warnings.** Remaining warnings concern versions, SDK/style/resource suggestions; they are not suppressed globally or represented as fixed bugs.
- Debug APK and R8-minified release APK built successfully.
- Coverage HTML/XML generated successfully. Coverage is diagnostic and is not a claim that every Android/OEM behavior was exercised.
- `git diff --check` passed using the repository's normal line-ending configuration.

Generated reports:

- `app/build/reports/tests/testDebugUnitTest/index.html`
- `app/build/reports/lint-results-debug.html`
- `app/build/reports/jacoco/jacocoTestReport/html/index.html`

## Android CLI / real OS verification

Target: `Medium_Phone_API_37.0`, serial `emulator-5554`, with its existing Doppelganger Work Profile. A separate disposable APK, `com.doppelganger.clone.smokefixture`, supplied the test data. No personal phone was modified and no existing Work Profile was wiped.

Passed checks:

1. Install/update Doppelganger and reach **Work Sandbox Active**, exercising authenticated Binder connection on Android API 37. The final minified release also connected successfully.
2. Cancel the system install prompt: the app remains at **0 clones** and reports that cloning was not completed.
3. Allow installation and complete cloning: the fixture appears as a clone.
4. Freeze the fixture: UI shows **FROZEN**.
5. Launch the frozen clone: it unfreezes and the resumed activity is the fixture in **user 10**, confirmed with `dumpsys activity`.
6. Remove only the disposable Personal copy, leaving the Work-only clone.
7. Grant the declared optional Quiet Mode permission on the emulator, pause the profile, and retain the Work-only clone as **PAUSED**. Resume returns the sandbox to active state without needing a manual Refresh in the updated controller.
8. Cancel uninstall of a frozen fixture: the clone and metadata remain, and **FROZEN** is restored. The OS callback reports `DELETE_FAILED_ABORTED: Cancelled by user`.
9. On the final R8 release, confirm uninstall: the OS reports `DELETE_SUCCEEDED`, `dumpsys package` reports the fixture absent, and Doppelganger returns to **0 clones**. The disposable fixture is absent from both profiles.

Evidence was saved under ignored `build/review-probes/`, including the CLI JSON layouts, final build log, and disposable fixture source/APK. That directory may be removed by a clean build; regression tests are kept as source under `app/src/test` for reruns.

## Scope limits

The native checks cover one API 37 emulator. Fresh provisioning, destructive whole-profile wipe, every API 30-36 variant, OEM installers, and banking-app compatibility were not tested. System-clone retention disclosure is checked through source/API semantics and a Compose consent test; actual account data was not created or erased for that check. The JVM consent test checks semantics rather than Robolectric's native-dialog window geometry.
