package com.gtapp.gtmap

import com.journeyapps.barcodescanner.ScanOptions

internal fun buildPairingScanOptions(
    prompt: String,
    tboxOnly: Boolean = false,
    instrumentOnly: Boolean = false,
): ScanOptions {
    return ScanOptions().apply {
        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        setPrompt(prompt)
        setBeepEnabled(false)
        setCaptureActivity(QrScanActivity::class.java)
        setOrientationLocked(true)
        addExtra(QrScanActivity.EXTRA_TBOX_ONLY, tboxOnly)
        addExtra(QrScanActivity.EXTRA_INSTRUMENT_ONLY, instrumentOnly)
    }
}

@Composable
