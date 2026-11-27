# Doppelganger Agent Guide

- **Architecture:** Single-module `:app` using AGP 9 built-in Kotlin (`jvmToolchain(21)`), Jetpack Compose Material 3 (`enableEdgeToEdge()`), and a two-role Work Profile cloning engine (`MainActivity` + `AndroidSandboxController` in Personal Profile <-> `SandboxBridgeActivity` + `CloneAgentService` Profile Owner in Work Profile over `addCrossProfileIntentFilter` (`FLAG_MANAGED_CAN_ACCESS_PARENT`) + `ICloneBridgeCallback.aidl` / `ICloneAgentService.aidl`).
- **Security Rules:**
  - Never pass or forward arbitrary nested `Intent` extras across profiles; pass only validated `packageName` strings (`PackageNameValidator`).
  - Keep `CloneAgentService` protected with `com.doppelganger.clone.permission.CROSS_PROFILE_IPC` (`signature`) and verify `Binder.getCallingUid() != Process.myUid()` + `enforceCallingPermission()` inside every AIDL method.
  - Keep `ApkProvider` read-only and scoped strictly to `/exports/`.
- **Testing:** See [docs/testing.md](docs/testing.md) for running unit, Robolectric Compose UI, and Android CLI device checks.
