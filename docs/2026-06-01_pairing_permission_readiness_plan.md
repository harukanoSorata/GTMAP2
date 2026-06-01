# 2026-06-01 Pairing Permission Readiness Plan

## Goal

Make pairing failures caused by missing permissions or disabled system switches actionable for the user, with the smallest possible change set.

The app should prefer in-app Android system dialogs whenever Android allows it. If the problem is a system switch or a permanently denied permission, the app should show one clear prompt and route the user to the most relevant system screen.

## Current State

- `MainActivity` already owns runtime permission launchers and prompt UI.
- Startup currently asks for location permission, then startup auto-provisioning checks only `NEARBY_WIFI_DEVICES` and `BLUETOOTH_CONNECT`.
- Scan flow checks camera first, then pairing permissions after a QR payload is parsed.
- `DevicePairingCoordinator` detects several runtime failures, including Bluetooth being off, but it only exposes `errorDetail`.
- Existing permission request history is stored by `SettingsStore`, so the app can decide between a runtime permission dialog and app settings.

## Boundaries

### Files to edit

- `app/src/main/java/com/gtapp/gtmap/MainActivity.kt`
  - Add pairing readiness checks and system-switch prompts.
  - Reuse existing permission launchers and prompt host.
  - Route startup auto-provisioning and QR provisioning through the same readiness gate.
  - Add a small error observer to diagnose permission/system-switch failures after `PairingStatus.Error`.

- `app/src/main/AndroidManifest.xml`
  - Add legacy Bluetooth scan/admin permissions with `maxSdkVersion` only if needed for Android 11 and below compatibility.

- `docs/2026-06-01_pairing_permission_readiness_plan.md`
  - This plan and implementation boundary.

### Files not to edit

- `DevicePairingCoordinator.kt` unless a blocker appears.
- Existing UI layout files.
- Existing permission manager UI.
- Pairing timing constants.
- ESP32 source.

## Additive Design

### Data model

Add private helper types inside `MainActivity.kt`:

- `PairingReadinessAction`
  - `None`
  - `RequestRuntimePermissions`
  - `RequestEnableBluetooth`
  - `OpenLocationSettings`
  - `OpenWirelessSettings`
  - `OpenAppPermissionSettings`

- `PairingReadinessCheck`
  - `ready: Boolean`
  - `action: PairingReadinessAction`
  - prompt title/message/confirm label
  - missing permissions, if any

These types stay private to `MainActivity` to keep the change local.

### Runtime permission rules

- Android 13+:
  - Require `NEARBY_WIFI_DEVICES`.
- Android 12+:
  - Require `BLUETOOTH_CONNECT`.
- Android 11 and below:
  - Require `ACCESS_FINE_LOCATION` for LocalOnlyHotspot reliability.
  - Add legacy manifest permissions with `maxSdkVersion=30` only if missing.

### System switch rules

- Bluetooth hardware missing:
  - Show a non-actionable warning.
- Bluetooth disabled:
  - Prefer `BluetoothAdapter.ACTION_REQUEST_ENABLE`.
  - If no activity handles it, fall back to Bluetooth settings.
- Location services disabled:
  - Open `Settings.ACTION_LOCATION_SOURCE_SETTINGS`.
  - Google Play Services `SettingsClient` is intentionally not introduced in this first pass because the project currently has no Play Services dependency and domestic ROM/GMS availability is inconsistent.
- System hotspot enabled:
  - Open wireless settings as a best-effort route.

### Flow integration

- Startup auto-provisioning:
  - After remembered devices load, call `ensurePairingReadiness`.
  - If ready, continue existing `prepareForAppLaunch` and `startRememberedAutoProvisioning`.
  - If not ready, set `pendingStartupAutoProvision=true` and show the relevant prompt.

- QR provisioning:
  - Keep the existing camera flow.
  - After a QR payload is parsed, call `ensurePairingReadiness`.
  - If ready, start existing `DevicePairingCoordinator.start`.
  - If not ready, save `pendingPairingPayload` and show the relevant prompt.

- Permission callback:
  - On successful pairing permissions, retry the pending payload or pending startup auto-provisioning.

- Activity resume:
  - Refresh permission state.
  - If a pending pairing/startup action exists, rerun readiness and continue if fixed.

- Pairing error observer:
  - When `PairingStatus.Error` changes, run readiness again.
  - If readiness finds a concrete permission/switch issue, show that prompt.
  - If readiness is clean, leave the existing pairing error state alone.

## ROM Compatibility Notes

The first implementation uses standard Android APIs as the primary route because vendor-specific settings components are unstable across OS versions:

- Runtime permissions use `ActivityResultContracts.RequestMultiplePermissions`.
- Bluetooth enable uses `BluetoothAdapter.ACTION_REQUEST_ENABLE`.
- Location services use `Settings.ACTION_LOCATION_SOURCE_SETTINGS`.
- Wireless settings use `Settings.ACTION_WIRELESS_SETTINGS`, with a safe fallback to general settings.
- App permission fallback uses `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`.

Vendor-specific battery/autostart pages are intentionally not opened in this first pass. For Xiaomi/HyperOS, OPPO/ColorOS, vivo/OriginOS, Honor/MagicOS, Huawei, ZTE, and similar ROMs, the first-pass behavior is:

- Fix blocking foreground pairing prerequisites first.
- Detect obvious system switches with standard APIs.
- Use clear prompt copy when the user must leave the app.
- Avoid hardcoded private component names that may crash or silently fail on other ROM builds.

Battery optimization and autostart guidance can be a second pass, because it affects long-running background casting more than the immediate foreground BLE/hotspot provisioning path.

## Verification

- `git diff --check`
- Kotlin compile if the local JDK/Gradle environment permits it.
- Manual tests:
  - Fresh install, all permissions missing.
  - Bluetooth permission granted but Bluetooth disabled.
  - Location permission granted but location services disabled.
  - Android 13+ nearby devices denied.
  - Scan QR with permissions missing.
  - Startup with remembered device and permissions missing.
  - Pairing error caused by Bluetooth disabled.
