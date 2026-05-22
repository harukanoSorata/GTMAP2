## Background

Latest HyperOS logs showed the secondary-navigation route was calculated successfully, but
`RideNaviSession` remained blocked on `requiredViewId=secondary_presentation` with
`attached=false`. At the same time, there were no app-side logs proving that
`RideNaviPresentation.onCreate()` or `RideNaviSession.attachView()` ever ran.

This points to a failure earlier in the chain:

1. `MainActivity` requested secondary-display navigation correctly.
2. `ScreenCaptureService` likely started, but the secondary presentation did not attach.
3. Because the required secondary view never attached, route start remained blocked.

## Change

Updated `ScreenCaptureService` and `ScreencastSession` to improve both stability and observability:

- Added service lifecycle logs for:
  - service start/update/stop requests
  - `onStartCommand`
  - capture pipeline creation
  - secondary virtual-display creation
  - `Presentation.show()` attempts, success, and failure
  - service shutdown reason
- Added `ScreencastSession` logs for:
  - running-state transitions
  - surfaced `lastError` changes
- Reworked secondary presentation attach from single-shot to short retry flow:
  - after creating the virtual display, the service now retries `RideNaviPresentation.show()`
    several times with a small delay
  - if attach still fails after retries, the service records a concrete
    `secondary_presentation_attach_failed:*` error and stops cleanly
- Updated foreground-service promotion to use an explicit runtime service type:
  - `MEDIA_PROJECTION` capture now promotes with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION`
  - secondary navigation display now promotes with `FOREGROUND_SERVICE_TYPE_LOCATION`
  - this avoids defaulting to the full manifest-declared type set
    (`location|mediaProjection`) on Android 14+ devices

## Android 14+ hypothesis

Our app targets SDK 35 and the `ScreenCaptureService` manifest declares both
`location|mediaProjection`. Before this change, the service used the 2-argument
`startForeground(...)` call, which can cause Android to treat the service as using the full
manifest-declared type set.

For secondary-display mode, we do **not** use `MediaProjection`. On Android 14 and newer,
foreground-service type enforcement is significantly stricter. A secondary-display session being
implicitly treated as `mediaProjection` is therefore a likely explanation for:

- Android 12 / 13 working
- Android 14 / 15 / 16 failing
- service startup appearing unstable before `RideNaviPresentation` ever attaches

## Why this is low risk

- No AMap navigation business logic was changed.
- No pairing or routing logic was changed.
- The change is isolated to the secondary-display service host path.

## Expected next verification

On the next HyperOS log, we should now be able to answer exactly which branch happens:

- `showSecondaryPresentation success ...` followed by `RideNaviPresentation onCreate ...`
  and `RideNaviSession attachView ...`
- or a concrete repeated attach failure with a specific exception class / reason

That gives us a hard signal instead of inference.
