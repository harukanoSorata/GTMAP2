package com.gtapp.gtmap

import com.journeyapps.barcodescanner.CaptureActivity

/**
 * Stable local wrapper around the embedded ZXing capture activity.
 * This keeps scan-launch configuration under our control and avoids
 * relying on the library's default landscape-only activity entry.
 */
class QrScanActivity : CaptureActivity()
