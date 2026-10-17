package com.gtapp.gtmap

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Opens Android system settings pages without crashing when an OEM lacks the activity. */
internal object SystemSettingsLauncher {
    fun openPermissionSettings(context: Context, type: ManagedPermissionType) {
        val intent = if (type == ManagedPermissionType.NotificationAccess &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
        ) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        } else if (type == ManagedPermissionType.Notifications &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        ) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        }
        launchIntentSafely(context, intent, fallback = { openAppDetailsSettings(context) })
    }

    fun openAppDetailsSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openBluetoothSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openLocationSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun openWirelessSettings(context: Context) {
        launchIntentSafely(
            context,
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            fallback = { launchIntentSafely(context, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    fun launchIntentSafely(
        context: Context,
        intent: Intent,
        fallback: (() -> Unit)? = null,
        launcher: ((Intent) -> Unit)? = null,
    ) {
        val safeIntent = Intent(intent)
        if (safeIntent.resolveActivity(context.packageManager) != null) {
            runCatching {
                if (launcher != null) {
                    launcher(safeIntent)
                } else {
                    context.startActivity(safeIntent)
                }
            }.onFailure {
                fallback?.invoke()
            }
        } else {
            fallback?.invoke()
        }
    }
}
