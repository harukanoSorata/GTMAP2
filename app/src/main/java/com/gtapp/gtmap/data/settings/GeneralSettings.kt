/**
 * 通用开关、权限请求标记与高级选项持久化。
 *
 * 边界：设置持久化；供业务层调用。
 */
package com.gtapp.gtmap.data.settings

import android.content.Context

/** Small general-purpose preferences: GPS info, permissions, advanced/log toggles. */
object GeneralSettings {
    private const val KEY_SHOW_GPS_INFO = "show_gps_info"
    private const val KEY_PERMISSION_REQUESTED_PREFIX = "permission_requested_"
    private const val KEY_ADVANCED_OPTIONS_UNLOCKED = "advanced_options_unlocked"
    private const val KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS = "show_bike_lock_communication_logs"
    private const val KEY_EXPERIENCE_PLAN_ENABLED = "experience_plan_enabled"
    private const val KEY_OPEN_LAST_VEHICLE_ON_LAUNCH = "open_last_vehicle_on_launch"
    private const val KEY_DEV_SIM_ENABLED = "dev_sim_enabled"

    fun isShowGpsInfo(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_GPS_INFO, false)
    }

    fun setShowGpsInfo(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_GPS_INFO, enabled)
            .apply()
    }

    fun hasRequestedPermission(context: Context, permission: String): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(permissionRequestKey(permission), false)
    }

    fun markPermissionRequested(context: Context, permission: String) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(permissionRequestKey(permission), true)
            .apply()
    }

    fun isAdvancedOptionsUnlocked(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ADVANCED_OPTIONS_UNLOCKED, false)
    }

    fun setAdvancedOptionsUnlocked(context: Context, unlocked: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ADVANCED_OPTIONS_UNLOCKED, unlocked)
            .apply()
    }

    fun isBikeLockCommunicationLogsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS, false)
    }

    fun setBikeLockCommunicationLogsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_BIKE_LOCK_COMMUNICATION_LOGS, enabled)
            .apply()
    }

    fun isExperiencePlanEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXPERIENCE_PLAN_ENABLED, true)
    }

    fun setExperiencePlanEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXPERIENCE_PLAN_ENABLED, enabled)
            .apply()
    }

    /** 启动后是否直接进入上次使用的车辆容器；默认开启。 */
    fun isOpenLastVehicleOnLaunchEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OPEN_LAST_VEHICLE_ON_LAUNCH, true)
    }

    fun setOpenLastVehicleOnLaunchEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPEN_LAST_VEHICLE_ON_LAUNCH, enabled)
            .apply()
    }

    /** 是否显示控制页的“模拟”按钮；调试时希望跨启动保留。 */
    fun isDevSimEnabled(context: Context): Boolean {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DEV_SIM_ENABLED, false)
    }

    fun setDevSimEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEV_SIM_ENABLED, enabled)
            .apply()
    }

    private fun permissionRequestKey(permission: String): String {
        return KEY_PERMISSION_REQUESTED_PREFIX + permission.replace('.', '_')
    }
}
