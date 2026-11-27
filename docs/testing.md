# Testing Strategy (`Doppelganger`)

Doppelganger uses a layered test setup designed for fast local verification and real-OS work-profile validation:

## 1. Local Unit & Robolectric UI Tests (`app/src/test`)

Run all local JVM + Robolectric tests:

```powershell
.\gradlew.bat testDebugUnitTest
```

Generate JaCoCo coverage report:

```powershell
.\gradlew.bat jacocoTestReport
```

### Test Suites
- **`PackageNameValidatorTest`** — Validates package-name and `.apk`/`.apks` filename allowlists against path traversal and injection.
- **`CloneMetadataStoreTest`** — Verifies atomic JSON persistence with special characters (`{}"\n`) and automatic migration from legacy `v1` `clones.json`.
- **`ApkExporterAndProviderTest` (Robolectric)** — Verifies single `.apk` and multi-split `.apks` ZIP export, `ApkProvider` `projection` column filtering, read-only enforcement, and canonical path traversal blocking.
- **`DoppelgangerScreenTest` (Robolectric + Compose Test Rule)** — Verifies `NotProvisioned` -> `Provisioned` UI transitions, cloning, freezing, bottom-sheet action reachability, and search empty states using `FakeSandboxManager` and `FakeCatalogDataSource`.

## 2. Emulator / Device Verification (`Android CLI`)

With an emulator (e.g. `Medium_Phone_API_37.0`) or device connected:

```powershell
android build
android install app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.doppelganger.clone/.MainActivity
android layout
android screen capture -o build\screen.png
```
