# 2026-05-12 Secondary Display Stabilization Plan

## Scope boundary

This round only stabilizes the secondary-display host layer and capture pipeline.

We intentionally do **not** change:

- AMap route planning logic
- AMap location logic
- `MapView` / `AMapNaviView` business behavior
- ride navigation UI flow that is already working on Samsung / Pixel

This round only touches:

- `ScreenCaptureService`
- foreground-service startup semantics
- virtual-display lifecycle observation
- first-frame timeout handling
- diagnostic logging for OEM ROM failure analysis

## Problem summary

Current failures on HyperOS / ColorOS / vivo-like ROMs are most consistent with host-layer instability around:

1. foreground service lifecycle
2. `VirtualDisplay` creation and teardown
3. `Presentation` attach timing
4. no first frame produced while the app still reports a running session

One concrete bug found in current code:

- `ScreenCaptureService.updateConfig(...)` used `startForegroundService(...)` even though `ACTION_UPDATE` does not call `startForeground(...)` again.
- On OEM ROMs, this can be interpreted as an incomplete foreground-service start and may lead to the capture service being killed.

## Three-step repair plan

### Step 1: Stabilize and instrument the current host layer

Implemented in this round:

- `ACTION_UPDATE` now uses `startService(...)` instead of `startForegroundService(...)`
- inactive `ACTION_UPDATE` in secondary mode is promoted to a real secondary capture start
- media-projection mode enters foreground explicitly with media-projection service type
- secondary-display mode enters foreground without falsely claiming media-projection type
- added structured service logs for:
  - `onStartCommand`
  - foreground entry
  - projection / secondary pipeline start
  - virtual-display creation
  - presentation show
  - first frame acquired
  - first frame sent
  - display removed / changed
  - service destroy
- added a first-frame watchdog:
  - waits 4 seconds for first frame
  - retries the secondary pipeline once
  - stops the session if the pipeline still never produces frames

### Step 2: Re-host the secondary navigation UI if OEM failures remain

If Step 1 confirms that `Presentation` attach is still the unstable point on Chinese ROMs, the next move is:

- keep secondary display as the main route
- move the secondary navigation host from `Presentation` toward a display-launched activity host
- keep `ScreenCaptureService` focused on capture / encode / send only

This keeps the secondary-display architecture, but moves UI lifecycle back into Android's normal activity/window model.

### Step 3: Add product-level fallback and ROM strategy

After the main secondary path is stable:

- detect startup failure patterns by log / timeout
- rebuild the secondary pipeline automatically once
- only for repeated OEM-specific failures, expose a controlled fallback path

Fallback is not the main design. Secondary display remains the default architecture.

## Files changed in Step 1

- `app/src/main/java/com/gtapp/gtmap/screencast/ScreenCaptureService.kt`

## Validation focus for the next test round

1. HyperOS / ColorOS / vivo logs should now show exactly where startup stops
2. `ScreenCaptureService` should no longer be restarted through the broken `ACTION_UPDATE` foreground path
3. if the pipeline never produces a first frame, the failure should be visible in logs as:
   - `first_frame_timeout:secondary_nav_display`
   - optional single retry
   - clean stop instead of fake running state
