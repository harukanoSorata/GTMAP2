# 2026-05-12 Secondary Navigation Warmup Fix

## Scope

This change only adjusts how the secondary-display presentation warms up the official AMap navigation view.

It does **not** change:

- pairing flow
- `ScreenCaptureService`
- AMap route planning logic
- AMap navigation SDK call flow

## Problem hypothesis

On some OEM ROMs, the secondary presentation kept the official navigation container at `INVISIBLE` while trying to warm it up before navigation start.

That can leave the embedded AMap navigation surface attached but not fully loaded/rendered, which matches symptoms such as:

- secondary navigation control not entering reliably
- route ready but "waiting for official navigation view" persists
- Samsung / Pixel work, while some Chinese ROMs fail

## Change

In `RideNaviPresentation`:

- warmup state no longer sets the navigation container to `INVISIBLE`
- instead, it keeps the container `VISIBLE` with a very low alpha
- the location container still stays visually on top

This keeps the official navigation view participating in layout/composition during warmup, without exposing it to the user before navigation actually starts.

## File changed

- `app/src/main/java/com/gtapp/gtmap/RideNaviPresentation.kt`
