package com.gtapp.gtmap.screencast

import android.content.Context
import com.gtapp.gtmap.R

fun Context.formatVirtualNaviError(raw: String?): String? {
    if (raw.isNullOrBlank()) {
        return null
    }

    return when {
        raw == "location_permission_missing" -> getString(R.string.location_permission_required)
        raw == "virtual_presentation_missing" -> getString(R.string.virtual_navi_error_presentation)
        raw.startsWith("virtual_display_start:") -> getString(R.string.virtual_navi_error_display_start)
        raw.startsWith("start_foreground_failed:") ||
            raw.startsWith("start_virtual_fgs:") ||
            raw.startsWith("update_virtual_fgs:") -> {
            getString(R.string.virtual_navi_error_service_start)
        }
        raw.startsWith("service_crash:") -> getString(R.string.virtual_navi_error_service_crash)
        else -> raw
    }
}
