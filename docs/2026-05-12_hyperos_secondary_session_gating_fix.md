# 2026-05-12 HyperOS Secondary Session Gating Fix

## Problem

On HyperOS, the app could fall back to `RideNaviActivity` on the phone screen even though the user had already selected stream mode and the device was connected.

The updated log showed:

- `RideNaviActivity` launched on display `0`
- `RideNaviSession.markViewLoaded viewId=main_activity`
- no `RideNaviPresentation` path for the same navigation request
- repeated `destroyService` entries for `ScreenCaptureService`

This means the app was using `sessionRunning` as the hard gate for secondary-only navigation, and once the screencast service briefly dropped, the app gave up and fell back to the primary-screen navigation flow.

## Fix

### 1. Do not auto-disable cast intent when `sessionRunning` briefly becomes false

The previous state logic could clear the active cast request too aggressively on ROMs where the foreground service or virtual display path is slower to stabilize.

### 2. Use "secondary navigation requested" instead of raw `sessionRunning`

Secondary navigation entry now prefers the secondary path when:

- stream mode is selected
- the paired device is in `DeviceReady`
- and either cast has been requested or the session is already running

This avoids falling back to `RideNaviActivity` too early.

### 3. Use `startService(...)` for `ScreenCaptureService.ACTION_UPDATE`

Updating config for an already-running foreground service should not look like a fresh foreground-service launch request on OEM ROMs.

## Files changed

- `app/src/main/java/com/gtapp/gtmap/MainActivity.kt`
- `app/src/main/java/com/gtapp/gtmap/screencast/ScreenCaptureService.kt`
