# Feature plan: clone identity ("fingerprint spoofing") without root

Status: Phases 0 (API 36) and 1–6 implemented and verified; Phase 7 (optional Shizuku fast path) remains deferred. This file replaces the 8-phase draft from the planning conversation. Revised after a second review (see "Second review").

## Goal

Give clones a device identity that is separate from the personal profile, and let the user get a fresh one on demand. Root is not available. Shizuku (adb shell identity) is the only elevated access, and it stays optional.

The feature produces **new real identifiers**. It does not fake values that apps read from the system, and it does not try to hide anything from detection or integrity checks (Play Integrity, root/hook detection, emulator checks). That boundary is fixed.

### Shizuku is not the main path

Shizuku needs wireless debugging, which means Developer options must be on. Many banking and e-wallet apps refuse to run while Developer options or USB/wireless debugging is on, and some also detect the installed Shizuku package (`moe.shizuku.privileged.api`). The owner of this project uses such apps.

So every feature must work without Shizuku. Shizuku only removes taps (the provisioning screens and install prompts). It never unlocks a feature that is otherwise missing. Shizuku work is the last phase and can be skipped entirely.

### What changes per clone

| Identifier | How | Needs Shizuku |
| --- | --- | --- |
| `Settings.Secure.ANDROID_ID` | New value per (signing key, user). A new Work Profile gives every clone a new one. Survives uninstall/reinstall and app data clear. | No. Shizuku only skips the provisioning screens. |
| Advertising ID | Per user in Play services. New profile gives a new ID. Can also be deleted in the profile's Google ads settings (Android 12+). | No |
| App data, accounts, cookies, Firebase installation IDs | Live in the profile. Deleted when the profile is removed, or per clone with `clearApplicationUserData()`. | No |
| Location, contacts, phone, camera, mic, calendar access | Profile Owner denies the runtime permission. | No |
| App language | Per-app language settings screen in the profile (Android 13+), or `cmd locale set-app-locales` with Shizuku. | No (Shizuku makes it one tap) |

### What does not change (shown in the app as-is)

`Build.*` and `ro.*` properties, `Build.FINGERPRINT`, MediaDrm/Widevine device ID, GPU and sensor lists, screen metrics, kernel version, public IP, and the Play Integrity verdict. Clones and the personal profile share these, so an app that links accounts by hardware traits can still link them.

## Review of the draft plan

| Draft item | Finding | Change |
| --- | --- | --- |
| Reset: `pm create-user`, then `dpm set-profile-owner` | Missing step. Doppelganger is not installed in a new user, so `set-profile-owner` fails. | Add `pm install-existing --user <N> com.doppelganger.clone` before `set-profile-owner`. |
| Reset: profile setup | A shell-created profile never gets `ACTION_PROFILE_PROVISIONING_COMPLETE`, so `WorkProfileInitializer.finalizeWorkProfile()` would not run. Without it there is no cross-profile filter and no `setProfileEnabled()`. | See "Second review": start `MainActivity` in the new profile explicitly. |
| Reset: write the new serial to `sandbox-profile-serial` | Not needed and less safe. `ensureConnected()` already writes the serial after `authenticateCallback()` checks UID, permission, and signature. | The shell service never writes the trust file. The existing connect path pins the new profile. |
| Reset: reinstall clones with `pm install-existing`, APK streaming as fallback | Two install paths for one job. `startClone()` already installs from personal-profile APKs. | `startClone()` is the main path. See "Second review" for the Shizuku fast path. |
| Phase 3: `CloneIdentity` record, schema 2 to 3 migration | Not needed. `CloneMetadataStore` uses `ignoreUnknownKeys = true` and `encodeDefaults = true`, so new fields with defaults read and write cleanly under schema 2. | Add defaulted fields to `CloneMetadata`. No schema bump, no migration. |
| Phase 5: `appops set READ_PHONE_STATE ignore` | Little gain. Since Android 10, normal apps cannot read IMEI or serial at all, and the Profile Owner can already deny the Phone permission. | Drop the Shizuku part. Presets use `setPermissionGrantState` only. |
| Phase 7: `wm size`, `wm density`, `device_name` | These change the whole phone, including the personal profile, and are not per clone. | Removed from the plan. |
| Validator: accept only the trusted profile's `userId` | During reset the new profile is not trusted yet, so this rule blocks the reset's own steps. | Accept the trusted profile, or the pending reset profile recorded on disk (see "Second review"). Never user 0. |
| Adding preset AIDL methods to `ICloneAgentService` | `ensureConnected()` requires `getProtocolVersion() == 1`. A new method needs a version bump in both profiles. | Bump the agent protocol to 2 and keep the "Update Doppelganger in both profiles" message. This is separate from the Virtual Copies lab protocol. |
| No device test before app code | The shell steps depend on Android version and OEM rules. Building the UI first risks building on steps that fail. | Add Phase 0: run the shell steps by hand first. |

## Second review

| Item | Finding | Change |
| --- | --- | --- |
| Inspector shows "live `ANDROID_ID` per clone, read by the agent" | Not possible. Since Android 8, `ANDROID_ID` is scoped to the reading app's signing key. The agent gets Doppelganger's own value, and there is no public API to read another app's value. `settings get --user N secure android_id` does not show what apps see either. | The inspector shows Doppelganger's own `ANDROID_ID` in the profile, labelled "changes when the profile is recreated". Device checks measure a real clone with the lab `fixture` app. It does not show `ANDROID_ID` today; add one line that reads and displays it (Phase 0 prerequisite). |
| Pending reset profile "held in memory" | Conflicts with resuming after the app is killed. If the process dies after `createManagedProfile()`, the user ID is lost and even `removeProfile()` is rejected by the validator. | Store the pending user ID and its serial number (`UserManager.getSerialNumberForUser`) in the reset state file in `noBackupFilesDir`. Accept it only if the serial matches, the user is a managed profile of user 0, and its profile owner is none or Doppelganger. Clear it when the reset finishes or is cleaned up. |
| `finalizeWorkProfile()` from `CloneAdminReceiver.onEnabled()` | Unreliable. `set-profile-owner` runs before the user is started, so the admin-enabled broadcast targets a stopped user. A package added with `install-existing` may also be in the stopped state, which blocks `BOOT_COMPLETED`. | After `am start-user`, run `am start --user <N> -n com.doppelganger.clone/.MainActivity`. `MainActivity` already calls `finalizeWorkProfile()` when it is the profile owner, and an explicit start clears the stopped state. Keep `onEnabled()` as a harmless extra hook. |
| Reinstall with `startClone()` only | Each fresh install in the BYOD profile needs a user confirmation, so N clones means N prompts. | Without Shizuku: queue installs one at a time and list unconfirmed ones in the summary. With Shizuku `Ready`: `pm install-existing --user <N> <pkg>` is allowed as a fast path (no prompts, no APK copy), with `startClone()` as the fallback. |
| No per-clone reset | The only reset wipes the whole sandbox. | Add a per-clone "Reset app data" using the Profile Owner's `DevicePolicyManager.clearApplicationUserData()` (API 28+). No Shizuku. |
| Language and advertising ID need Shizuku | Both have a system screen in the profile. | Open them through `SandboxBridgeActivity`. Shizuku only makes language one tap. |
| Shizuku phases come early | Shizuku conflicts with banking apps, and a UID 2000 service is the biggest attack surface in the plan. | Shizuku moves to the last phase and is optional. |

## Final phases

Order: 0, 1, 2, then 3, 4, 5 in any order, then 6. Phase 7 is optional and can be skipped. Phases 1 to 6 need no Shizuku.

### Phase 0: Shell spike (no app code)

Run on the API 36 and API 37 AVDs from [testing.md](testing.md), then on the physical device. Use plain `adb shell`, which has the same identity as Shizuku.

Prerequisite: make the lab `fixture` app (`lab/virtual-copies/fixture`) display its own `Settings.Secure.ANDROID_ID`. It is the only way to see the value a real clone gets.

```powershell
adb shell pm list users
adb shell pm get-max-users
adb shell pm create-user --profileOf 0 --managed Doppelganger
adb shell pm install-existing --user <N> com.doppelganger.clone
adb shell dpm set-profile-owner --user <N> com.doppelganger.clone/.sandbox.CloneAdminReceiver
adb shell am start-user -w <N>
adb shell am start --user <N> -n com.doppelganger.clone/.MainActivity
adb shell pm remove-user <N>
```

Pass criteria:

- Every command succeeds, including when a Doppelganger profile was removed seconds earlier.
- `finalizeWorkProfile()` runs (check logcat), and the personal app reaches `SandboxState.Provisioned` with no extra prompts.
- The lab `fixture` app, installed as a clone, shows a different `ANDROID_ID` after the reset than before it.
- Record whether `onEnabled()` or `BOOT_COMPLETED` fired on its own, so we know if the explicit `MainActivity` start is the only hook that works.
- Record what happens when a second managed profile is attempted. Most devices allow one, which is why reset must remove the old profile before creating the new one.
- Record the user limit. The physical device (Xiaomi HyperOS, Android 16) allows 4 users and already has 4 (0, 10 Security Space, 11 Doppelganger, 999 XSpace), so a new profile can only be created after the old one is gone.
- On Xiaomi, record whether any step needs "USB debugging (Security settings)".

If `set-profile-owner` or setup fails on a target, reset with Shizuku on that target is disabled and the plan records it. Reset without Shizuku (Phase 1) does not depend on Phase 0.

**Phase 0 results (recorded 2026-12-05):**

- **API 36 AVD (`Doppelganger_App_API_36`, PASS):**
  - `pm get-max-users` = `4`.
  - `pm create-user --profileOf 0 --managed Doppelganger`, `pm install-existing`, `dpm set-profile-owner`, `am start-user -w`, `am start --user <N> -n com.doppelganger.clone/.MainActivity`, and `pm remove-user` all succeeded, including creating User `11` immediately after removing User `10`.
  - Attempting a second managed profile while User `10` existed failed as expected (`ServiceSpecificException: Cannot add more profiles of type android.os.usertype.profile.MANAGED for user 0 (code 6)`).
  - Explicit `am start --user <N> -n com.doppelganger.clone/.MainActivity` ran `finalizeWorkProfile()` and enabled `SandboxBridgeActivity`; Personal `MainActivity` connected to User `11` with zero prompts.
  - `FixtureActivity` `ANDROID_ID` values: Personal (`User 0`) = `9f6cea88b9ee4977`, Profile #1 (`User 10`) = `9bfc805ba70c40f0`, Profile #2 (`User 11`) = `e3a2a20345c13c0f` (all three distinct).
- **API 37 AVD (`Medium_Phone_API_37.0`):** Pending.
- **Physical device (Xiaomi HyperOS, Android 16, `85fd02e4`, PASS):**
  - `pm create-user --profileOf 0 --managed Doppelganger` (User `12`), `pm install-existing`, `dpm set-profile-owner`, `am start-user -w`, and `am start --user 12 -n com.doppelganger.clone/.MainActivity` all succeeded **without** enabling "USB debugging (Security settings)".
  - Personal `MainActivity` connected automatically via `SandboxBridgeActivity` (protocol v2, R8 release APK) with zero prompts.
  - `FixtureActivity` `ANDROID_ID`: Personal (`User 0`) = `85afb44ac89d8a1a`, Work Profile (`User 12`) = `b78b4b21b55c1e75` (distinct).
  - Note: HyperOS has a 4-user cap (`0`, `10`, `12`, `999`), so removing the old profile before creating a new one is required.

### Phase 1: Reset identity (no Shizuku)

User flow: a "Reset identity" action. It shows a warning that all clone data, sign-ins, and files in the sandbox will be deleted and cannot be restored. The user must confirm.

1. Save the clone list and per-clone settings from `CloneMetadataStore`, plus each clone's live `isFrozenInSandbox` state from the Work Profile (because `CloneMetadata.isFrozen` is not updated on every freeze/unfreeze).
2. Call `sandboxManager.destroySandbox()` directly (not `DoppelgangerViewModel.destroySandbox()`, which clears `CloneMetadataStore`) and wait for the profile to disappear.
3. Start the normal `ACTION_PROVISION_MANAGED_PROFILE` flow. (Phase 7 adds the Shizuku path here.)
4. Wait for `ensureConnected()` to succeed. It authenticates the new agent and writes the new serial.
5. Reinstall each saved clone with `startClone()`, one at a time, with a shorter per-prompt timeout or a "Skip / Resume later" control so an ignored system prompt does not stall the queue for 10 minutes. After each install succeeds (install status, not the return of `startClone()`), reapply its label, frozen state, preset, and language.
6. Show a summary: which clones came back, which are waiting for install confirmation, and which failed.

The reset must survive the app being killed between steps. Store the reset step, the saved clone list, and (Phase 7) the pending user ID and serial in `noBackupFilesDir`, and resume or clean up on next start, in the same way `PackageOperationStore` handles stuck operations.

### Phase 2: Reset one clone's data (no Shizuku)

- Add a "Reset app data" action per clone, with a warning that its sign-ins and files will be deleted.
- Add `ICloneAgentService.clearCloneData(packageName)` that calls `DevicePolicyManager.clearApplicationUserData(admin, packageName, executor, listener)` and reports the result. Same `enforceTrustedCrossProfileCaller()` and `PackageNameValidator` checks as the other methods. Refuse Doppelganger's own package.
- If the clone is currently frozen (`isApplicationHidden`), temporarily unhide it before clearing data and restore its hidden state afterward (mirroring `beginRemoveClone`).
- Because `clearApplicationUserData()` resets runtime permissions back to default, automatically reapply the clone's saved `privacyPreset` (Phase 3) after a successful data reset.
- This resets Firebase installation IDs, cookies, and accounts kept by the app. The UI states that `ANDROID_ID` and the advertising ID do not change; the full reset (Phase 1) changes those.
- Part of the agent protocol 2 bump.

### Phase 3: Privacy presets (no Shizuku)

- Add `privacyPreset` (enum `OFF`, `STANDARD`, `STRICT`, default `OFF`) to `CloneMetadata`.
  - `STANDARD`: deny location, contacts, call log, phone, and calendar.
  - `STRICT`: `STANDARD` plus camera, microphone, nearby devices, and body sensors.
- `setPermissionGrantState` takes single permissions, not groups. Keep an explicit list per API level in one place:
  - Location: `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`.
  - Contacts: `READ_CONTACTS`, `WRITE_CONTACTS`, `GET_ACCOUNTS`.
  - Call log: `READ_CALL_LOG`, `WRITE_CALL_LOG`, `PROCESS_OUTGOING_CALLS`.
  - Phone: `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `ADD_VOICEMAIL`, `USE_SIP`.
  - Calendar: `READ_CALENDAR`, `WRITE_CALENDAR`.
  - Camera and microphone: `CAMERA`, `RECORD_AUDIO`.
  - Nearby devices: `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`, `NEARBY_WIFI_DEVICES` (API 33+), `UWB_RANGING`.
  - Body sensors: `BODY_SENSORS`, `BODY_SENSORS_BACKGROUND`, and on API 36+ the `android.permission.health.*` read permissions that replace them for apps targeting API 36.
  - Filter the preset's permission list against the clone's declared `requestedPermissions` (`PackageManager.GET_PERMISSIONS`) before calling `setPermissionGrantState()`, avoiding unnecessary blocking Binder calls (each call blocks internally on a `CompletableFuture`). Only permissions the app requests are changed; a `false` result for others is expected.
- Apply through a new `ICloneAgentService.setPrivacyPreset(packageName, preset)` that calls `setPermissionGrantState(..., PERMISSION_GRANT_STATE_DENIED)`. The method uses the same `enforceTrustedCrossProfileCaller()` and package validation as the other methods. Pass the preset as an int and map it back to the enum inside the agent, rejecting unknown values.
- `OFF` sets the state back to `PERMISSION_GRANT_STATE_DEFAULT`. This does not grant anything back; the user can grant again when the app asks. The UI says so.
- The preset picker warns that denying Phone or Location can break apps that bind to the device, such as e-wallet and banking apps.
- Part of the agent protocol 2 bump.

### Phase 4: Per-clone language (no Shizuku)

- Add `appLocale: String? = null` to `CloneMetadata` (the language the user last chose, for display and for reapplying after a reset).
- Android 13+: open `Settings.ACTION_APP_LOCALE_SETTINGS` with the clone's `package:` URI through `SandboxBridgeActivity`, so the screen opens inside the profile. Pass only the validated package name.
- That screen only lists apps that declare their supported languages. If it does not resolve, show a short message.
- Hide the option below Android 13. Phase 7 adds a one-tap version.

### Phase 5: Advertising ID shortcut (no Shizuku)

- Add an "Advertising ID settings" action that opens the Google ads settings inside the profile through `SandboxBridgeActivity`, where Android 12+ offers "Delete advertising ID".
- Use a fixed intent, not a parameter. If it does not resolve (no Play services in the profile), hide the action.

### Phase 6: Identity inspector and tests

- Inspector screen:
  - Profile level: Doppelganger's own `ANDROID_ID` in the profile (read by the agent), labelled "changes when the profile is recreated; each clone has its own value".
  - Per clone: preset, language, and last data reset time.
  - The shared values listed above under "What does not change", labelled as shared.
- Unit tests: permission lists per API level, preset int mapping, reset step resume logic (including a kill after each step), and reading an old metadata file without the new fields.
- Robolectric Compose tests: reset warning dialog, per-clone data reset dialog, preset picker and its warning.
- Device checks per [testing.md](testing.md): reset after force-stopping the app mid-reset, and the lab `fixture` app showing a new `ANDROID_ID` after a full reset and the same `ANDROID_ID` after a per-clone data reset.

### Phase 7 (optional): Shizuku fast path

Only for users who accept Developer options being on. Without Shizuku, the app behaves exactly as after Phase 6.

**Integration**

- Add `dev.rikka.shizuku:api` and `dev.rikka.shizuku:provider` to `gradle/libs.versions.toml`. Use the latest 13.1.x on Maven Central (13.1.5 at the time of writing).
- Declare `rikka.shizuku.ShizukuProvider` in `AndroidManifest.xml` with the attributes from the Shizuku-API README.
- Add `ShizukuState`: `NotInstalled`, `NotRunning`, `NeedsPermission`, `Ready`. Show it in settings with two notes: Shizuku must be restarted after each reboot when started via wireless debugging, and banking apps may refuse to run while Developer options is on.
- Run shell work in a Shizuku `UserService` bound through a new `IShellService.aidl`. Do not use `Shizuku.newProcess`.
- Only the personal-profile copy talks to Shizuku. The Work Profile copy never needs it.

**`IShellService` security rules**

The service runs as shell (UID 2000), which is more privileged than Doppelganger itself. Every rule here is required.

- Typed methods only: `createManagedProfile()`, `installSelf(userId)`, `setProfileOwner(userId)`, `startUser(userId)`, `startAgent(userId)`, `installExistingClone(userId, packageName)`, `removeProfile(userId)`, `setAppLocale(userId, packageName, localeTag)`. No method accepts a command string.
- Build commands as argument arrays and run them with `ProcessBuilder`. Never `sh -c`, never string concatenation.
- The component in `setProfileOwner` and `startAgent` is a constant, not a parameter. `installSelf` installs a constant package name.
- Validate `packageName` with `PackageNameValidator`, and refuse Doppelganger's own package in `installExistingClone`. Validate `localeTag` against an allowlist built from `Locale.forLanguageTag()` round-tripping.
- `userId` must be the trusted Doppelganger profile or the pending reset profile from the reset state file (serial must match, managed profile of user 0, profile owner none or Doppelganger). Reject user 0 and any other user.
- Parse `create-user` output for the new user ID with a strict pattern, and confirm it with `UserManager` before using it. Write the user ID and serial to the reset state file before any further step.
- In every method, check that `Binder.getCallingUid()` is Doppelganger's UID in user 0.
- Do not export the service or route it through any exported component.
- Add these rules to the security section of `AGENTS.md`.

**What Shizuku adds**

- Reset (Phase 1, step 3): `createManagedProfile()`, `installSelf()`, `setProfileOwner()`, `startUser()`, `startAgent()` instead of the provisioning screens. Only on targets that passed Phase 0. If any step fails: `removeProfile()` on the half-created profile and fall back to the normal provisioning flow.
- Reset (Phase 1, step 5): `installExistingClone()` instead of `startClone()`, so there are no install prompts. Fall back to `startClone()` if it fails.
- Language (Phase 4): `cmd locale set-app-locales <pkg> --user <N> --locales <tag>` through `setAppLocale()`, Android 13+.

**Tests**

- Unit tests: command argument builders, `userId` validation including the pending reset profile, locale validation, `create-user` output parsing.
- Robolectric Compose tests: `ShizukuState` messages.
- Device checks: the Phase 0 pass criteria run through the app.

## Later, only if needed

- More than one clone of the same app, using secondary users instead of a managed profile. This needs a separate plan because secondary users have their own lock screen and launcher, and some devices (including the physical test device) are already at their user limit.

## Out of scope

- Changing `Build.*`, `ro.*`, MediaDrm ID, GPU, sensors, or anything that needs root or hooking.
- Hiding the work profile or the reset from apps, and anything aimed at passing integrity or detection checks.
- Device-wide changes such as screen size, density, or device name.

## Rejected: Sync Update (#1)

- **Why rejected:** Android maintains a single installed APK code version per package across all users in `/data/app/` (only installation state, hidden state, and `/data/user/<N>` app data are per user). Updating an app via Play Store in the Personal Profile automatically updates the Work Profile copy to the same `versionCode` whenever the package is installed in both profiles, so the "Personal updated while clone drifted behind" premise does not occur. A Work-only clone has no Personal APK to sync from, and reinstalling the Personal copy upgrades the Work copy automatically.
- **Why `setRequestUpdateOwnership(true)` is harmful:** Package update ownership (API 34+) and installer-of-record metadata are package-wide, not per-user. Claiming update ownership from Doppelganger during cloning would force extra user confirmation prompts on the user's own Personal Play Store updates, while any subsequent Play Store update resets the installer source anyway.
- **Not added:** `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `updateCloneFromApks`, `expectedMinVersionCode` tracking, or batch sync UI.
